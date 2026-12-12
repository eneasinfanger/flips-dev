package ch.eneas.flips.dev.testserver;

import ch.eneas.flips.dev.common.Link;
import ch.eneas.flips.dev.common.LinkResult;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The launcher in the FlipsDev jar: builds the plugins, deploys them to the local test server and runs it. Run it from
 * the server directory with {@code java -jar plugins/FlipsDev.jar [plugin | --no-build]}.
 * <p>
 * The server keeps the console. The plugin sends {@code /dev rebuild <plugin>} and {@code /dev restart [plugin]} to
 * the launcher through files in the server directory. When the server stops on its own, the launcher exits. This
 * package must not use Bukkit, Paper or other plugin classes, because they don't exist outside the server.
 */
public final class TestServer {
    private static final Duration POLL_INTERVAL = Duration.ofMillis(500);

    private final Path dir;
    private final Config config;
    private final Server server;
    private final Deployer deployer;

    private TestServer(Path dir, Config config, Server server, Deployer deployer) {
        this.dir = dir;
        this.config = config;
        this.server = server;
        this.deployer = deployer;
    }

    /**
     * @param args {@code [plugin | --no-build]}: build all plugins, only the given one, or none
     */
    public static void main(String[] args) throws IOException, InterruptedException {
        var dir = Path.of("").toAbsolutePath();
        Config config;
        try {
            config = Config.load(dir);
        } catch (ConfigException e) {
            Log.info(Config.FILE + ": " + e.getMessage());
            System.exit(1);
            return;
        }
        var server = new Server(dir, config);
        server.stopLeftover();
        Runtime.getRuntime().addShutdownHook(new Thread(server::awaitStop));
        var testServer = new TestServer(dir, config, server, new Deployer(server.pluginsDir(), launcherJar()));
        System.exit(testServer.run(args.length > 0 ? args[0] : null));
    }

    private int run(String arg) throws IOException, InterruptedException {
        if (!"--no-build".equals(arg)) {
            var plugins = config.plugins();
            if (arg != null) {
                var plugin = resolvePlugin(arg);
                if (plugin.isEmpty()) {
                    Log.info("Unknown plugin '" + arg + "', available: "
                        + config.plugins().stream().map(PluginProject::name).collect(Collectors.joining(", ")));
                    return 1;
                }
                plugins = List.of(plugin.get());
            }
            if (!Builds.build(plugins)) {
                Log.info("Build failed");
                return 1;
            }
            var launcherUpdate = deployer.deploy(plugins);
            if (launcherUpdate.isPresent()) {
                Log.info(launcherUpdate.get());
                return 0;
            }
        }
        return runServer();
    }

    private int runServer() throws IOException, InterruptedException {
        Optional<List<PluginProject>> pendingDeploy = Optional.empty();
        server.start();
        while (true) {
            var exited = server.waitForExit(POLL_INTERVAL);
            var request = takeRequest();
            if (request.isPresent()) {
                var deploy = handleRequest(request.get());
                if (deploy.isPresent()) {
                    pendingDeploy = deploy;
                }
            }
            if (exited) {
                if (pendingDeploy.isEmpty()) {
                    return 0;
                }
                var launcherUpdate = deployer.deploy(pendingDeploy.get());
                if (launcherUpdate.isPresent()) {
                    Log.info(launcherUpdate.get());
                    return 0;
                }
                pendingDeploy = Optional.empty();
                server.start();
            }
        }
    }

    /** @return the plugins to deploy once the server has stopped, or empty if the server keeps running */
    private Optional<List<PluginProject>> handleRequest(String request) throws IOException {
        Log.info("Request from the server: " + request);
        var parts = request.trim().split("\\s+");
        var plugin = parts.length > 1 ? resolvePlugin(parts[1]) : Optional.<PluginProject>empty();
        if (parts.length > 1 && plugin.isEmpty()) {
            writeResult(LinkResult.failed("Unknown plugin " + parts[1]));
            return Optional.empty();
        }
        switch (parts[0]) {
            case "build" -> {
                if (plugin.isEmpty()) {
                    writeResult(LinkResult.failed("No plugin given"));
                } else if (buildForRequest(plugin.get())) {
                    writeResult(LinkResult.ok(BuiltJars.of(plugin.get().jarsDir())));
                }
                return Optional.empty();
            }
            case "restart" -> {
                if (plugin.isEmpty()) {
                    writeResult(LinkResult.ok(List.of()));
                    return Optional.of(List.of());
                }
                if (buildForRequest(plugin.get())) {
                    writeResult(LinkResult.ok(List.of()));
                    return Optional.of(List.of(plugin.get()));
                }
                return Optional.empty();
            }
            default -> {
                writeResult(LinkResult.failed("Unknown request '" + request.trim() + "'"));
                return Optional.empty();
            }
        }
    }

    /** Builds the plugin and writes a failed result if the build fails. */
    private boolean buildForRequest(PluginProject plugin) throws IOException {
        if (Builds.build(List.of(plugin))) {
            Log.info("Build succeeded");
            return true;
        }
        Log.info("Build failed, the server keeps running");
        writeResult(LinkResult.failed("Build failed, see the console"));
        return false;
    }

    private Optional<String> takeRequest() throws IOException {
        var file = dir.resolve(Link.REQUEST_FILE);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        var request = Files.readString(file);
        Files.delete(file);
        return Optional.of(request);
    }

    private void writeResult(LinkResult result) throws IOException {
        Link.write(dir.resolve(Link.RESULT_FILE), result.lines());
    }

    private Optional<PluginProject> resolvePlugin(String name) {
        return config.plugins().stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst();
    }

    private static Optional<Path> launcherJar() {
        try {
            var location = Path.of(TestServer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isRegularFile(location) ? Optional.of(location) : Optional.empty();
        } catch (URISyntaxException | RuntimeException e) {
            return Optional.empty();
        }
    }
}
