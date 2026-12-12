package ch.eneas.flips.dev.testserver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The contents of {@code testserver.yml} in the server directory.
 */
record Config(String serverJar, List<String> jvmArgs, String java, List<PluginProject> plugins) {
    static final String FILE = "testserver.yml";
    static final String HOTSWAP_FLAG = "-XX:+AllowEnhancedClassRedefinition";
    private static final String DEFAULT_JVM_ARGS =
        "-Xmx1024M -Xms1024M -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005";
    private static final Set<String> KEYS = Set.of("server-jar", "java", "jvm-args", "plugins");
    private static final Set<String> PLUGIN_KEYS = Set.of("path", "build", "jars");
    private static final String TEMPLATE = """
        # The server jar in this directory
        server-jar: server.jar
        # Optional. With a JVM that supports %s (e.g. the JetBrains Runtime),
        # the launcher adds that flag, so HotSwap can also change method signatures and add methods or fields.
        #java: /path/to/java
        #jvm-args: %s
        # The plugin projects (Maven or Gradle), absolute or relative to this directory. Use forward slashes.
        # A module of a multi-module project is built from its root project.
        plugins:
        #  - ../../my-plugin
        #  - ../../my-project/my-module
        # Optional per project: build replaces the build command (run in the project directory),
        # jars is the directory with the built plugin jars, relative to the project.
        #  - path: ../../my-other-plugin
        #    build: ./gradlew shadowJar
        #    jars: build/libs
        """.formatted(HOTSWAP_FLAG, DEFAULT_JVM_ARGS);

    /**
     * Reads the config, or creates it from a template if it does not exist yet.
     */
    static Config load(Path serverDir) throws IOException, ConfigException {
        var file = serverDir.resolve(FILE);
        if (!Files.exists(file)) {
            Files.writeString(file, TEMPLATE);
            throw new ConfigException("created, add your plugins and run again");
        }
        var snakeYaml = YamlLoader.find(serverDir).orElseThrow(() -> new ConfigException(
            "SnakeYAML not found in libraries/. Start the server once with java -jar <server jar>, so Paper unpacks its libraries."));
        var config = parse(YamlLoader.load(snakeYaml, Files.readString(file)), serverDir);
        if (!config.jvmArgs().contains(HOTSWAP_FLAG) && supportsHotSwapFlag(config.java())) {
            var jvmArgs = new ArrayList<>(config.jvmArgs());
            jvmArgs.addFirst(HOTSWAP_FLAG);
            Log.info("The JVM supports " + HOTSWAP_FLAG + ", enabled it for HotSwap");
            return new Config(config.serverJar(), jvmArgs, config.java(), config.plugins());
        }
        return config;
    }

    /**
     * @param yaml the parsed YAML document
     */
    static Config parse(Object yaml, Path serverDir) throws IOException, ConfigException {
        var map = yaml == null ? Map.<String, Object>of() : asMap(yaml, "the config");
        checkKeys(map, KEYS, "");
        var serverJar = string(map, "server-jar").orElse("server.jar");
        if (!Files.isRegularFile(serverDir.resolve(serverJar))) {
            throw new ConfigException("no " + serverJar + " in " + serverDir);
        }
        var java = string(map, "java").orElse(ProcessHandle.current().info().command().orElse("java"));
        var jvmArgs = List.of(string(map, "jvm-args").orElse(DEFAULT_JVM_ARGS).trim().split("\\s+"));
        return new Config(serverJar, jvmArgs, java, plugins(map.get("plugins"), serverDir));
    }

    private static List<PluginProject> plugins(Object value, Path serverDir) throws IOException, ConfigException {
        if (value == null) {
            Log.info("No plugins in " + FILE + ", only starting the server");
            return List.of();
        }
        if (!(value instanceof List<?> entries)) {
            throw new ConfigException("plugins must be a list");
        }
        var plugins = new ArrayList<PluginProject>();
        for (var entry : entries) {
            var plugin = plugin(entry, serverDir);
            if (plugins.stream().anyMatch(p -> p.name().equalsIgnoreCase(plugin.name()))) {
                throw new ConfigException("plugin " + plugin.name() + " is listed twice");
            }
            plugins.add(plugin);
        }
        return plugins;
    }

    private static PluginProject plugin(Object entry, Path serverDir) throws IOException, ConfigException {
        if (entry instanceof String path) {
            return PluginProject.of(serverDir.resolve(path).normalize(), Optional.empty(), Optional.empty());
        }
        var map = asMap(entry, "a plugin entry");
        checkKeys(map, PLUGIN_KEYS, " in plugin entry " + map);
        var path = string(map, "path").orElseThrow(() -> new ConfigException("plugin entry without path: " + map));
        return PluginProject.of(serverDir.resolve(path).normalize(), string(map, "build"), string(map, "jars"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value, String what) throws ConfigException {
        if (!(value instanceof Map<?, ?> map)) {
            throw new ConfigException(what + " must be a map of 'key: value' lines");
        }
        for (var key : map.keySet()) {
            if (!(key instanceof String)) {
                throw new ConfigException("invalid key '" + key + "' in " + what);
            }
        }
        return (Map<String, Object>) map;
    }

    private static void checkKeys(Map<String, Object> map, Set<String> keys, String where) throws ConfigException {
        for (var key : map.keySet()) {
            if (!keys.contains(key)) {
                throw new ConfigException("unknown key '" + key + "'" + where);
            }
        }
    }

    private static Optional<String> string(Map<String, Object> map, String key) throws ConfigException {
        var value = map.get(key);
        if (value instanceof Map<?, ?> || value instanceof List<?>) {
            throw new ConfigException(key + " must be a single value");
        }
        return Optional.ofNullable(value).map(String::valueOf).filter(s -> !s.isBlank());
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
}
