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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

/// Builds the plugins, deploys them to the local test server and runs it.
///
/// Usage: put the FlipsDev jar into the test server's `plugins/` folder and run this script from the server directory
/// (Java 25, no compile step), with `[plugin | --no-build]`:
/// - no argument: clean build of all plugins in `testserver.yml`, deploy them, start
/// - `plugin`: build only that plugin, deploy it, start
/// - `--no-build`: start without building
///
/// The server keeps the console. The FlipsDev plugin sends `/dev rebuild <plugin>` and `/dev restart [plugin]` to this
/// script through files in the server directory. When the server stops on its own, the script exits.
/// The server and the plugin projects are configured in `testserver.yml` in the server directory.
// ---

private static final Path SERVER_DIR = Path.of("").toAbsolutePath();
private static final Path CONFIG_FILE = SERVER_DIR.resolve("testserver.yml");
private static final String MVN = System.getProperty("os.name").startsWith("Windows") ? "mvn.cmd" : "mvn";
private static final Duration STOP_TIMEOUT = Duration.ofSeconds(60);
private static final Duration POLL_INTERVAL = Duration.ofMillis(500);
private static final int PROTOCOL = 2;
private static final String REQUEST_FILE = ".server-request";
private static final String RESULT_FILE = ".server-result";
private static final String HOTSWAP_FLAG = "-XX:+AllowEnhancedClassRedefinition";
private static final String DEFAULT_JVM_ARGS =
    "-Xmx1024M -Xms1024M -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005";
private static final Pattern DESCRIPTOR_NAME = Pattern.compile("(?m)^name:\\s*['\"]?([^'\"#\\s]+)");
private static final String CONFIG_TEMPLATE = """
    # The server jar in this directory
    server-jar: server.jar
    # Optional. With a JVM that supports %s (e.g. the JetBrains Runtime),
    # the script adds that flag, so HotSwap can also change method signatures and add methods or fields.
    #java: /path/to/java
    #jvm-args: %s
    # The plugin projects (directories with a pom.xml), absolute or relative to this directory. Use forward slashes.
    # A module of a multi-module project is built from its root project.
    plugins:
    #  - ../../my-plugin
    #  - ../../my-project/my-module
    """.formatted(HOTSWAP_FLAG, DEFAULT_JVM_ARGS);

void main(String[] args) throws IOException, InterruptedException {
    Config config;
    try {
        config = Config.load(CONFIG_FILE);
    } catch (ConfigException e) {
        log(CONFIG_FILE.getFileName() + ": " + e.getMessage());
        System.exit(1);
        return;
    }
    var server = new Server(config);
    server.stopLeftover();
    Runtime.getRuntime().addShutdownHook(new Thread(server::awaitStop));

    var arg = args.length > 0 ? args[0] : null;
    if (!"--no-build".equals(arg)) {
        var plugins = config.plugins();
        if (arg != null) {
            var plugin = resolvePlugin(arg, config.plugins());
            if (plugin.isEmpty()) {
                log("Unknown plugin '" + arg + "', available: " + names(config.plugins()));
                System.exit(1);
            }
            plugins = List.of(plugin.get());
        }
        if (!build(plugins)) {
            log("Build failed");
            System.exit(1);
        }
        deploy(plugins, server.pluginsDir());
    }
    run(server, config.plugins());
}

private static void run(Server server, List<PluginProject> plugins) throws IOException, InterruptedException {
    Optional<List<PluginProject>> pendingDeploy = Optional.empty();
    server.start();
    while (true) {
        var exited = server.waitForExit(POLL_INTERVAL);
        var request = takeRequest();
        if (request.isPresent()) {
            var deploy = handleRequest(request.get(), plugins);
            if (deploy.isPresent()) {
                pendingDeploy = deploy;
            }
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

/// Answers a request. Returns the plugins to deploy once the server has stopped, or empty if the server keeps running.
private static Optional<List<PluginProject>> handleRequest(String request, List<PluginProject> plugins)
    throws IOException {
    log("Request from the server: " + request);
    var parts = request.trim().split("\\s+");
    var plugin = parts.length > 1 ? resolvePlugin(parts[1], plugins) : Optional.<PluginProject>empty();
    if (parts.length > 1 && plugin.isEmpty()) {
        writeResult(false, List.of("Unknown plugin " + parts[1]));
        return Optional.empty();
    }
    switch (parts[0]) {
        case "build" -> {
            if (plugin.isEmpty()) {
                writeResult(false, List.of("No plugin given"));
            } else if (buildForRequest(plugin.get())) {
                var jars = pluginJars(plugin.get().dir().resolve("target"));
                writeResult(true, jars.stream().map(j -> "jar " + j.toAbsolutePath()).toList());
            }
            return Optional.empty();
        }
        case "restart" -> {
            if (plugin.isEmpty()) {
                writeResult(true, List.of());
                return Optional.of(List.of());
            }
            if (buildForRequest(plugin.get())) {
                writeResult(true, List.of());
                return Optional.of(List.of(plugin.get()));
            }
            return Optional.empty();
        }
        default -> {
            writeResult(false, List.of("Unknown request '" + request + "'"));
            return Optional.empty();
        }
    }
}

/// Builds the plugin and writes a failed result if the build fails.
private static boolean buildForRequest(PluginProject plugin) throws IOException {
    if (build(List.of(plugin))) {
        log("Build succeeded");
        return true;
    }
    log("Build failed, the server keeps running");
    writeResult(false, List.of("Build failed, see the console"));
    return false;
}

private static Optional<String> takeRequest() throws IOException {
    var file = SERVER_DIR.resolve(REQUEST_FILE);
    if (!Files.exists(file)) {
        return Optional.empty();
    }
    var request = Files.readString(file);
    Files.delete(file);
    return Optional.of(request);
}

private static void writeResult(boolean success, List<String> messages) throws IOException {
    var lines = new ArrayList<String>();
    lines.add(success ? "ok" : "failed");
    lines.addAll(messages);
    var temp = SERVER_DIR.resolve(RESULT_FILE + ".tmp");
    Files.write(temp, lines);
    Files.move(temp, SERVER_DIR.resolve(RESULT_FILE), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
}

/// Builds the plugins with one Maven run per root project.
private static boolean build(List<PluginProject> plugins) throws IOException {
    var modulesByRoot = new LinkedHashMap<Path, List<String>>();
    for (var plugin : plugins) {
        var root = rootProject(plugin.dir());
        var module = root.relativize(plugin.dir()).toString().replace('\\', '/');
        modulesByRoot.computeIfAbsent(root, r -> new ArrayList<>()).add(module);
    }
    for (var entry : modulesByRoot.entrySet()) {
        if (!runMaven(entry.getKey(), entry.getValue())) {
            return false;
        }
    }
    return true;
}

private static boolean runMaven(Path root, List<String> modules) {
    var command = new ArrayList<>(List.of(MVN, "-f", root.resolve("pom.xml").toString(), "clean", "package",
        "-DskipTests", "-T", "2.5C"));
    if (!modules.contains("")) {
        command.addAll(List.of("-pl", String.join(",", modules), "-am"));
    }
    log("Running " + String.join(" ", command));
    try {
        var builder = new ProcessBuilder(command)
            .directory(root.toFile())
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

/// Returns the topmost project that lists the directory as a (nested) module, or the directory itself.
private static Path rootProject(Path dir) throws IOException {
    var root = dir;
    for (var candidate = dir.getParent(); candidate != null; candidate = candidate.getParent()) {
        for (var module : readModules(candidate.resolve("pom.xml"))) {
            if (candidate.resolve(module).normalize().equals(root)) {
                root = candidate;
                break;
            }
        }
    }
    return root;
}

private static List<String> readModules(Path pom) throws IOException {
    if (!Files.isRegularFile(pom)) {
        return List.of();
    }
    var content = Files.readString(pom).replaceAll("(?s)<!--.*?-->", "");
    return Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>").matcher(content).results()
        .map(r -> r.group(1))
        .toList();
}

private static void deploy(List<PluginProject> plugins, Path pluginsDir) throws IOException {
    Files.createDirectories(pluginsDir);
    for (var plugin : plugins) {
        var jars = pluginJars(plugin.dir().resolve("target"));
        if (jars.isEmpty()) {
            log("No plugin jar in " + plugin.dir().resolve("target"));
            continue;
        }
        for (var old : listFiles(pluginsDir, n -> n.endsWith(".jar"))) {
            if (descriptorName(old).filter(plugin.name()::equalsIgnoreCase).isPresent()) {
                Files.delete(old);
            }
        }
        for (var jar : jars) {
            descriptorName(jar).filter(n -> !n.equalsIgnoreCase(plugin.name())).ifPresent(n -> log(
                "Warning: " + jar.getFileName() + " contains the plugin " + n + ", expected " + plugin.name()));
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
    return jars.stream().filter(j -> descriptorName(j).isPresent()).toList();
}

/// Returns the name in the jar's `plugin.yml` or `paper-plugin.yml`, or empty if it is not a readable plugin jar.
private static Optional<String> descriptorName(Path jar) {
    try (var zip = new ZipFile(jar.toFile())) {
        for (var descriptor : List.of("paper-plugin.yml", "plugin.yml")) {
            var entry = zip.getEntry(descriptor);
            if (entry != null) {
                try (var in = zip.getInputStream(entry)) {
                    return parseDescriptorName(new String(in.readAllBytes()));
                }
            }
        }
        return Optional.empty();
    } catch (IOException e) {
        return Optional.empty();
    }
}

private static Optional<String> parseDescriptorName(String descriptor) {
    return DESCRIPTOR_NAME.matcher(descriptor).results().map(r -> r.group(1)).findFirst();
}

private static List<Path> listFiles(Path dir, Predicate<String> nameFilter) throws IOException {
    try (var files = Files.list(dir)) {
        return files.filter(p -> nameFilter.test(p.getFileName().toString())).toList();
    }
}

private static Optional<PluginProject> resolvePlugin(String name, List<PluginProject> plugins) {
    return plugins.stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst();
}

private static String names(List<PluginProject> plugins) {
    return plugins.stream().map(PluginProject::name).collect(Collectors.joining(", "));
}

private static void log(String message) {
    IO.println("[TestServer] " + message);
}

/// A plugin project. The name comes from the project's descriptor, or from the directory if the descriptor is missing
/// or filled in by Maven.
private record PluginProject(String name, Path dir) {

    static PluginProject of(Path dir) throws IOException {
        var resources = dir.resolve("src/main/resources");
        for (var descriptor : List.of("paper-plugin.yml", "plugin.yml")) {
            var file = resources.resolve(descriptor);
            if (Files.isRegularFile(file)) {
                var name = parseDescriptorName(Files.readString(file)).filter(n -> !n.contains("${"));
                if (name.isPresent()) {
                    return new PluginProject(name.get(), dir);
                }
            }
        }
        return new PluginProject(dir.getFileName().toString(), dir);
    }
}

private static final class ConfigException extends Exception {

    ConfigException(String message) {
        super(message);
    }

    static ConfigException atLine(int index, String message) {
        return new ConfigException("line " + (index + 1) + ": " + message);
    }
}

private record Config(String serverJar, List<String> jvmArgs, String java, List<PluginProject> plugins) {

    static Config load(Path file) throws IOException, ConfigException {
        if (!Files.exists(file)) {
            Files.writeString(file, CONFIG_TEMPLATE);
            throw new ConfigException("created, add your plugins and run again");
        }
        var yaml = parseYaml(Files.readAllLines(file));
        for (var key : yaml.keySet()) {
            if (!List.of("server-jar", "java", "jvm-args", "plugins").contains(key)) {
                throw new ConfigException("unknown key '" + key + "'");
            }
        }
        var serverJar = scalar(yaml, "server-jar").orElse("server.jar");
        if (!Files.isRegularFile(SERVER_DIR.resolve(serverJar))) {
            throw new ConfigException("no " + serverJar + " in " + SERVER_DIR);
        }
        var java = scalar(yaml, "java").orElse(ProcessHandle.current().info().command().orElse("java"));
        var jvmArgs = new ArrayList<>(List.of(scalar(yaml, "jvm-args").orElse(DEFAULT_JVM_ARGS).split("\\s+")));
        if (!jvmArgs.contains(HOTSWAP_FLAG) && supportsHotSwapFlag(java)) {
            jvmArgs.addFirst(HOTSWAP_FLAG);
            log("The JVM supports " + HOTSWAP_FLAG + ", enabled it for HotSwap");
        }
        return new Config(serverJar, jvmArgs, java, plugins(yaml));
    }

    private static List<PluginProject> plugins(Map<String, Object> yaml) throws IOException, ConfigException {
        var value = yaml.getOrDefault("plugins", List.of());
        if (!(value instanceof List<?> paths)) {
            throw new ConfigException("plugins must be a list of '- path' lines");
        }
        var plugins = new ArrayList<PluginProject>();
        for (var path : paths) {
            var dir = SERVER_DIR.resolve((String) path).normalize();
            if (!Files.isRegularFile(dir.resolve("pom.xml"))) {
                throw new ConfigException("no pom.xml in plugin project " + dir);
            }
            var plugin = PluginProject.of(dir);
            if (resolvePlugin(plugin.name(), plugins).isPresent()) {
                throw new ConfigException("plugin " + plugin.name() + " is listed twice");
            }
            plugins.add(plugin);
        }
        if (plugins.isEmpty()) {
            log("No plugins in " + CONFIG_FILE.getFileName() + ", only starting the server");
        }
        return plugins;
    }

    private static Optional<String> scalar(Map<String, Object> yaml, String key) throws ConfigException {
        var value = yaml.get(key);
        if (value instanceof List<?>) {
            throw new ConfigException(key + " needs a value");
        }
        return Optional.ofNullable((String) value).filter(s -> !s.isBlank());
    }

    private static boolean supportsHotSwapFlag(String java) {
        try {
            return new ProcessBuilder(java, HOTSWAP_FLAG, "-version")
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
                .waitFor() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /// Parses the subset of YAML that `testserver.yml` uses: top-level `key: value` pairs, keys without a value
    /// followed by `- item` lines, comments and quoted values. Values are strings, lists are lists of strings.
    static Map<String, Object> parseYaml(List<String> lines) throws ConfigException {
        var result = new LinkedHashMap<String, Object>();
        List<String> list = null;
        for (int i = 0; i < lines.size(); i++) {
            var line = stripComment(lines.get(i), i);
            if (line.isBlank()) {
                continue;
            }
            var trimmed = line.strip();
            if (trimmed.equals("-") || trimmed.startsWith("- ")) {
                if (list == null) {
                    throw ConfigException.atLine(i, "list item without a key above it");
                }
                var item = unquote(trimmed.substring(1).strip(), i);
                if (item.isEmpty()) {
                    throw ConfigException.atLine(i, "empty list item");
                }
                list.add(item);
                continue;
            }
            if (Character.isWhitespace(line.charAt(0))) {
                throw ConfigException.atLine(i, "unexpected indentation, only '- item' lines may be indented");
            }
            var colon = trimmed.indexOf(':');
            if (colon <= 0) {
                throw ConfigException.atLine(i, "expected 'key: value'");
            }
            var key = trimmed.substring(0, colon).strip();
            var value = trimmed.substring(colon + 1).strip();
            if (result.containsKey(key)) {
                throw ConfigException.atLine(i, "duplicate key '" + key + "'");
            }
            if (value.isEmpty()) {
                list = new ArrayList<>();
                result.put(key, list);
            } else {
                list = null;
                result.put(key, unquote(value, i));
            }
        }
        return result;
    }

    private static String stripComment(String line, int index) throws ConfigException {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            var c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                return line.substring(0, i);
            }
        }
        if (quote != 0) {
            throw ConfigException.atLine(index, "unclosed quote");
        }
        return line;
    }

    private static String unquote(String value, int index) throws ConfigException {
        var first = value.charAt(0);
        if (first != '"' && first != '\'') {
            return value;
        }
        if (value.length() < 2 || value.charAt(value.length() - 1) != first) {
            throw ConfigException.atLine(index, "text after a quoted value");
        }
        return value.substring(1, value.length() - 1);
    }
}

/// Owns the server process. It is volatile because the shutdown hook reads it from another thread.
private static final class Server {

    private final Config config;
    private final Path pidFile;
    private volatile Process process;

    Server(Config config) {
        this.config = config;
        this.pidFile = SERVER_DIR.resolve(".server-pid");
    }

    Path pluginsDir() {
        return SERVER_DIR.resolve("plugins");
    }

    void start() throws IOException {
        Files.deleteIfExists(SERVER_DIR.resolve(REQUEST_FILE));
        Files.deleteIfExists(SERVER_DIR.resolve(RESULT_FILE));
        var command = new ArrayList<String>();
        command.add(config.java());
        command.addAll(config.jvmArgs());
        command.add("-Dtestserver.protocol=" + PROTOCOL);
        command.add("-Dtestserver.plugins=" + config.plugins().stream().map(PluginProject::name).collect(Collectors.joining(",")));
        command.addAll(List.of("-jar", config.serverJar(), "nogui"));
        log("Starting server in " + SERVER_DIR);
        var started = new ProcessBuilder(command)
            .directory(SERVER_DIR.toFile())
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
