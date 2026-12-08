// Maintained at https://github.com/eneasinfanger/flips-dev (tools/TestServer.java). Do not edit copies of this file:
// changes get lost on update and can break the FlipsDev plugin, which talks to this script.
// Report issues and send fixes upstream.

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

/// Builds the plugins, deploys them to the local test server and runs it.
///
/// Usage: copy this file into your project (e.g. `tools/TestServer.java`), put the FlipsDev jar into the test server's
/// `plugins/` folder and add `testserver.properties` to your `.gitignore`.
///
/// Run from the project root, the directory with the Maven `pom.xml` (`java tools/TestServer.java`),
/// with `[module | --no-build]`:
/// - no argument: clean build of all modules, deploy all plugins, start
/// - `module`: build only that module (and its dependencies), deploy it, start
/// - `--no-build`: start without building
///
/// The server keeps the console. The FlipsDev plugin sends `/dev rebuild [module]` and `/dev restart` to this script
/// through files in the server directory. When the server stops on its own, the script exits.
/// The server is configured in the untracked `testserver.properties` in the project root.
// ---

private static final Path PROJECT_ROOT = Path.of("").toAbsolutePath();
private static final Path CONFIG_FILE = PROJECT_ROOT.resolve("testserver.properties");
private static final String MVN = System.getProperty("os.name").startsWith("Windows") ? "mvn.cmd" : "mvn";
private static final Duration STOP_TIMEOUT = Duration.ofSeconds(60);
private static final Duration POLL_INTERVAL = Duration.ofMillis(500);
private static final int PROTOCOL = 1;
private static final String REQUEST_FILE = ".server-request";
private static final String RESULT_FILE = ".server-result";
private static final String DEFAULT_JVM_ARGS =
    "-Xmx1024M -Xms1024M -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005";
private static final String CONFIG_TEMPLATE = """
    # Required: server directory, absolute or relative to the project root. Use forward slashes.
    server.dir=
    # Optional:
    #server.jar=server.jar
    #jvm.args=%s
    #java=/path/to/java
    """.formatted(DEFAULT_JVM_ARGS);

void main(String[] args) throws IOException, InterruptedException {
    var config = Config.load(CONFIG_FILE);
    var modules = readModules(PROJECT_ROOT.resolve("pom.xml"));
    var server = new Server(config, modules);
    server.stopLeftover();
    Runtime.getRuntime().addShutdownHook(new Thread(server::awaitStop));

    var arg = args.length > 0 ? args[0] : null;
    if (!"--no-build".equals(arg)) {
        var module = arg == null ? Optional.<String>empty() : resolveModule(arg, modules);
        if (arg != null && module.isEmpty()) {
            log("Unknown module '" + arg + "', available: " + String.join(", ", modules));
            System.exit(1);
        }
        if (!build(module)) {
            log("Build failed");
            System.exit(1);
        }
        deploy(selectedModules(module, modules), server.pluginsDir());
    }
    run(server, modules, config.serverDir());
}

private static void run(Server server, List<String> modules, Path serverDir) throws IOException, InterruptedException {
    Optional<List<String>> pendingDeploy = Optional.empty();
    server.start();
    while (true) {
        var exited = server.waitForExit(POLL_INTERVAL);
        var request = takeRequest(serverDir);
        if (request.isPresent()) {
            pendingDeploy = handleRequest(request.get(), modules, serverDir);
        }
        if (exited) {
            if (pendingDeploy.isEmpty()) {
                return;
            }
            deploy(pendingDeploy.get(), server.pluginsDir());
            pendingDeploy = Optional.empty();
            server.start();
        }
    }
}

/// Returns the modules to deploy once the server has stopped, or empty if the request failed.
private static Optional<List<String>> handleRequest(String request, List<String> modules, Path serverDir)
    throws IOException {
    log("Request from the server: " + request);
    var parts = request.trim().split("\\s+");
    switch (parts[0]) {
        case "restart" -> {
            writeResult(serverDir, true, List.of());
            return Optional.of(List.of());
        }
        case "rebuild" -> {
            var module = parts.length > 1 ? resolveModule(parts[1], modules) : Optional.<String>empty();
            if (parts.length > 1 && module.isEmpty()) {
                writeResult(serverDir, false, List.of("Unknown module " + parts[1]));
                return Optional.empty();
            }
            if (build(module)) {
                log("Build succeeded");
                writeResult(serverDir, true, List.of());
                return Optional.of(selectedModules(module, modules));
            }
            log("Build failed, the server keeps running");
            writeResult(serverDir, false, List.of("Build failed, see the console"));
            return Optional.empty();
        }
        default -> {
            writeResult(serverDir, false, List.of("Unknown request '" + request + "'"));
            return Optional.empty();
        }
    }
}

private static Optional<String> takeRequest(Path serverDir) throws IOException {
    var file = serverDir.resolve(REQUEST_FILE);
    if (!Files.exists(file)) {
        return Optional.empty();
    }
    var request = Files.readString(file);
    Files.delete(file);
    return Optional.of(request);
}

private static void writeResult(Path serverDir, boolean success, List<String> messages) throws IOException {
    var lines = new ArrayList<String>();
    lines.add(success ? "ok" : "failed");
    lines.addAll(messages);
    var temp = serverDir.resolve(RESULT_FILE + ".tmp");
    Files.write(temp, lines);
    Files.move(temp, serverDir.resolve(RESULT_FILE), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
}

private static boolean build(Optional<String> module) {
    var command = new ArrayList<>(List.of(MVN, "clean", "package", "-DskipTests"));
    module.ifPresentOrElse(m -> command.addAll(List.of("-pl", m, "-am")), () -> command.addAll(List.of("-T", "2.5C")));
    log("Running " + String.join(" ", command));
    try {
        var builder = new ProcessBuilder(command)
            .directory(PROJECT_ROOT.toFile())
            .redirectOutput(ProcessBuilder.Redirect.INHERIT)
            .redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        return builder.start().waitFor() == 0;
    } catch (IOException e) {
        log("Could not run Maven: " + e);
        return false;
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
    }
}

private static List<String> selectedModules(Optional<String> module, List<String> modules) {
    return module.map(List::of).orElse(modules);
}

private static void deploy(List<String> modules, Path pluginsDir) throws IOException {
    Files.createDirectories(pluginsDir);
    for (var module : modules) {
        var jars = pluginJars(PROJECT_ROOT.resolve(module).resolve("target"));
        if (jars.isEmpty()) {
            continue;
        }
        var name = moduleName(module);
        for (var old : listFiles(pluginsDir, n -> n.startsWith(name + "-") && n.endsWith(".jar"))) {
            Files.delete(old);
        }
        for (var jar : jars) {
            Files.copy(jar, pluginsDir.resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            log("Deployed " + jar.getFileName());
        }
    }
}

private static List<Path> pluginJars(Path targetDir) throws IOException {
    if (!Files.isDirectory(targetDir)) {
        return List.of();
    }
    var jars = listFiles(targetDir, n -> n.endsWith(".jar") && !n.startsWith("original-"));
    var plugins = new ArrayList<Path>();
    for (var jar : jars) {
        try (var zip = new ZipFile(jar.toFile())) {
            if (zip.getEntry("plugin.yml") != null || zip.getEntry("paper-plugin.yml") != null) {
                plugins.add(jar);
            }
        }
    }
    return plugins;
}

private static List<Path> listFiles(Path dir, Predicate<String> nameFilter) throws IOException {
    try (var files = Files.list(dir)) {
        return files.filter(p -> nameFilter.test(p.getFileName().toString())).toList();
    }
}

private static List<String> readModules(Path pom) throws IOException {
    var content = Files.readString(pom).replaceAll("(?s)<!--.*?-->", "");
    var modules = Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>").matcher(content).results()
        .map(r -> r.group(1))
        .toList();
    return modules.isEmpty() ? List.of(".") : modules;
}

/// Matches the module by its path as listed in the pom or by its directory name.
private static Optional<String> resolveModule(String name, List<String> modules) {
    return modules.stream().filter(m -> m.equalsIgnoreCase(name) || moduleName(m).equalsIgnoreCase(name)).findFirst();
}

private static String moduleName(String module) {
    return PROJECT_ROOT.resolve(module).normalize().getFileName().toString();
}

private static void log(String message) {
    IO.println("[TestServer] " + message);
}

private record Config(Path serverDir, String serverJar, List<String> jvmArgs, String java) {

    static Config load(Path file) throws IOException {
        if (!Files.exists(file)) {
            Files.writeString(file, CONFIG_TEMPLATE);
            log("Created " + file.getFileName() + ", check it and run again");
            System.exit(1);
        }
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        }
        var configuredDir = properties.getProperty("server.dir", "").trim();
        if (configuredDir.isEmpty()) {
            log("server.dir is not set, check " + file.getFileName());
            System.exit(1);
        }
        var serverDir = PROJECT_ROOT.resolve(configuredDir).normalize();
        var serverJar = properties.getProperty("server.jar", "server.jar").trim();
        if (!Files.isRegularFile(serverDir.resolve(serverJar))) {
            log("No " + serverJar + " in " + serverDir + ", check " + file.getFileName());
            System.exit(1);
        }
        var jvmArgs = List.of(properties.getProperty("jvm.args", DEFAULT_JVM_ARGS).trim().split("\\s+"));
        var java = properties.getProperty("java", ProcessHandle.current().info().command().orElse("java")).trim();
        return new Config(serverDir, serverJar, jvmArgs, java);
    }
}

/// Owns the server process. It is volatile because the shutdown hook reads it from another thread.
private static final class Server {

    private final Config config;
    private final List<String> modules;
    private final Path pidFile;
    private volatile Process process;

    Server(Config config, List<String> modules) {
        this.config = config;
        this.modules = modules;
        this.pidFile = config.serverDir().resolve(".server-pid");
    }

    Path pluginsDir() {
        return config.serverDir().resolve("plugins");
    }

    void start() throws IOException {
        Files.deleteIfExists(config.serverDir().resolve(REQUEST_FILE));
        Files.deleteIfExists(config.serverDir().resolve(RESULT_FILE));
        var command = new ArrayList<String>();
        command.add(config.java());
        command.addAll(config.jvmArgs());
        command.add("-Dtestserver.protocol=" + PROTOCOL);
        command.add("-Dtestserver.modules=" + modules.stream().map(m -> moduleName(m)).collect(Collectors.joining(",")));
        command.addAll(List.of("-jar", config.serverJar(), "nogui"));
        log("Starting server in " + config.serverDir());
        var started = new ProcessBuilder(command)
            .directory(config.serverDir().toFile())
            .inheritIO()
            .start();
        var handle = started.toHandle();
        var startTime = handle.info().startInstant().map(Instant::toEpochMilli).orElse(0L);
        Files.writeString(pidFile, handle.pid() + " " + startTime);
        process = started;
    }

    /// Returns `true` once the server has exited.
    boolean waitForExit(Duration timeout) throws InterruptedException {
        var current = process;
        if (!current.waitFor(timeout)) {
            return false;
        }
        log("Server exited with code " + current.exitValue());
        deletePidFile();
        return true;
    }

    /// Waits for the server to stop when the script exits, e.g. on Ctrl+C, which the server receives as well.
    void awaitStop() {
        var current = process;
        if (current == null || !current.isAlive()) {
            return;
        }
        log("Waiting for the server to stop...");
        try {
            if (!current.waitFor(STOP_TIMEOUT)) {
                log("Server did not stop within " + STOP_TIMEOUT.toSeconds() + "s, killing it");
                current.destroyForcibly().waitFor();
            }
        } catch (InterruptedException e) {
            current.destroyForcibly();
        }
        deletePidFile();
    }

    /// Kills a server left over from a run whose script was killed (e.g. by the IDE) without stopping it.
    void stopLeftover() {
        leftoverProcess().ifPresent(h -> {
            log("Stopping leftover server (pid " + h.pid() + ")");
            h.destroy();
            try {
                h.onExit().get(STOP_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                h.destroyForcibly();
                h.onExit().join();
            } catch (InterruptedException | ExecutionException e) {
                h.destroyForcibly();
            }
        });
        deletePidFile();
    }

    private Optional<ProcessHandle> leftoverProcess() {
        try {
            var parts = Files.readString(pidFile).trim().split(" ");
            var startTime = Long.parseLong(parts[1]);
            return ProcessHandle.of(Long.parseLong(parts[0]))
                .filter(h -> h.info().startInstant().map(Instant::toEpochMilli).orElse(-1L) == startTime);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private void deletePidFile() {
        try {
            Files.deleteIfExists(pidFile);
        } catch (IOException e) {
            log("Could not delete " + pidFile + ": " + e);
        }
    }
}
