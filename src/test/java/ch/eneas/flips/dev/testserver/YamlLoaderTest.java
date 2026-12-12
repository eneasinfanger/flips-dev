package ch.eneas.flips.dev.testserver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YamlLoaderTest {
    @TempDir
    Path dir;

    @Test
    void find_whenSeveralVersions_thenNewest() throws IOException {
        // arrange
        var libraries = dir.resolve("libraries/org/yaml/snakeyaml");
        for (var version : List.of("1.33", "2.10", "2.2")) {
            Files.createDirectories(libraries.resolve(version));
            Files.writeString(libraries.resolve(version).resolve("snakeyaml-" + version + ".jar"), "");
        }
        // act
        var jar = YamlLoader.find(dir);
        // assert
        assertThat(jar).contains(libraries.resolve("2.10/snakeyaml-2.10.jar"));
    }

    @Test
    void find_whenNoLibraries_thenEmpty() throws IOException {
        // arrange
        var serverDir = dir;
        // act
        var jar = YamlLoader.find(serverDir);
        // assert
        assertThat(jar).isEmpty();
    }

    @Test
    void load_whenValid_thenMapsAndLists() throws Exception {
        // arrange
        var yaml = "server-jar: paper.jar\nplugins:\n  - ../a\n  - path: ../b\n    build: make\n";
        // act
        var result = YamlLoader.load(snakeYamlJar(), yaml);
        // assert
        assertThat(result).isEqualTo(Map.of(
            "server-jar", "paper.jar",
            "plugins", List.of("../a", Map.of("path", "../b", "build", "make"))));
    }

    @Test
    void load_whenInvalid_thenConfigException() {
        // arrange
        var yaml = "plugins:\n  - a\n b: c\n";
        // act
        // assert
        assertThatThrownBy(() -> YamlLoader.load(snakeYamlJar(), yaml)).isInstanceOf(ConfigException.class);
    }

    private static Path snakeYamlJar() throws ClassNotFoundException, URISyntaxException {
        return Path.of(Class.forName("org.yaml.snakeyaml.Yaml").getProtectionDomain().getCodeSource().getLocation().toURI());
    }
}
