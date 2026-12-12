package ch.eneas.flips.dev.testserver;

import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Optional;

/**
 * Parses YAML with the SnakeYAML jar that Paper unpacks into the server's {@code libraries/} folder on its first
 * start. Only JDK types cross the class loader boundary.
 */
@UtilityClass
class YamlLoader {
    private final Path SNAKEYAML_DIR = Path.of("libraries", "org", "yaml", "snakeyaml");

    /** @return the SnakeYAML jar of the newest version in the server's libraries */
    Optional<Path> find(Path serverDir) throws IOException {
        var dir = serverDir.resolve(SNAKEYAML_DIR);
        if (!Files.isDirectory(dir)) {
            return Optional.empty();
        }
        try (var versions = Files.list(dir)) {
            return versions
                .filter(Files::isDirectory)
                .sorted(Comparator.comparing((Path p) -> versionParts(p.getFileName().toString()), Arrays::compare)
                    .reversed())
                .map(v -> v.resolve("snakeyaml-" + v.getFileName() + ".jar"))
                .filter(Files::isRegularFile)
                .findFirst();
        }
    }

    /** @return the parsed document of maps, lists and scalars, or {@code null} if it is empty */
    Object load(Path snakeYamlJar, String yaml) throws IOException, ConfigException {
        try (var loader = new URLClassLoader(new URL[]{snakeYamlJar.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            var yamlClass = loader.loadClass("org.yaml.snakeyaml.Yaml");
            var instance = yamlClass.getConstructor().newInstance();
            return yamlClass.getMethod("load", String.class).invoke(instance, yaml);
        } catch (InvocationTargetException e) {
            throw new ConfigException(e.getCause().getMessage());
        } catch (ReflectiveOperationException e) {
            throw new IOException("Cannot use " + snakeYamlJar + ": " + e, e);
        }
    }

    private int[] versionParts(String version) {
        return Arrays.stream(version.split("\\D+")).filter(s -> !s.isEmpty()).mapToInt(Integer::parseInt).toArray();
    }
}
