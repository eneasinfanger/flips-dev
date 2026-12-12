package ch.eneas.flips.dev.testserver;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigTest {
    @TempDir
    Path dir;
    Path serverDir;

    @BeforeEach
    void createServer() throws IOException {
        serverDir = Files.createDirectories(dir.resolve("server"));
        Files.writeString(serverDir.resolve("paper.jar"), "");
    }

    @Test
    void parse_whenPathAndMapEntries_thenPlugins() throws Exception {
        // arrange
        var maven = mavenProject("a");
        var custom = Files.createDirectories(dir.resolve("b"));
        var yaml = Map.of("server-jar", "paper.jar", "plugins", List.of(
            "../a",
            Map.of("path", "../b", "build", "make", "jars", "out")));
        // act
        var config = Config.parse(yaml, serverDir);
        // assert
        assertThat(config.plugins()).containsExactly(
            new PluginProject("a", maven, Optional.of(BuildTool.MAVEN), Optional.empty(), maven.resolve("target")),
            new PluginProject("b", custom, Optional.empty(), Optional.of("make"), custom.resolve("out")));
    }

    @Test
    void parse_whenUnknownKey_thenConfigException() {
        // arrange
        var yaml = Map.of("server-jar", "paper.jar", "plugin", List.of());
        // act
        // assert
        assertThatThrownBy(() -> Config.parse(yaml, serverDir)).isInstanceOf(ConfigException.class).hasMessageContaining("plugin");
    }

    @Test
    void parse_whenUnknownPluginKey_thenConfigException() throws IOException {
        // arrange
        mavenProject("a");
        var yaml = Map.of("server-jar", "paper.jar", "plugins", List.of(Map.of("path", "../a", "command", "make")));
        // act
        // assert
        assertThatThrownBy(() -> Config.parse(yaml, serverDir)).isInstanceOf(ConfigException.class).hasMessageContaining("command");
    }

    @Test
    void parse_whenBuildWithoutJarsAndNoBuildTool_thenConfigException() throws IOException {
        // arrange
        Files.createDirectories(dir.resolve("b"));
        var yaml = Map.of("server-jar", "paper.jar", "plugins", List.of(Map.of("path", "../b", "build", "make")));
        // act
        // assert
        assertThatThrownBy(() -> Config.parse(yaml, serverDir)).isInstanceOf(ConfigException.class).hasMessageContaining("jars");
    }

    @Test
    void parse_whenPluginListedTwice_thenConfigException() throws IOException {
        // arrange
        mavenProject("a");
        var yaml = Map.of("server-jar", "paper.jar", "plugins", List.of("../a", "../a"));
        // act
        // assert
        assertThatThrownBy(() -> Config.parse(yaml, serverDir)).isInstanceOf(ConfigException.class).hasMessageContaining("twice");
    }

    @Test
    void parse_whenPluginsNotAList_thenConfigException() {
        // arrange
        var yaml = Map.of("server-jar", "paper.jar", "plugins", "../a");
        // act
        // assert
        assertThatThrownBy(() -> Config.parse(yaml, serverDir)).isInstanceOf(ConfigException.class);
    }

    @Test
    void parse_whenServerJarMissing_thenConfigException() {
        // arrange
        var yaml = Map.of("server-jar", "missing.jar");
        // act
        // assert
        assertThatThrownBy(() -> Config.parse(yaml, serverDir)).isInstanceOf(ConfigException.class).hasMessageContaining("missing.jar");
    }

    private Path mavenProject(String name) throws IOException {
        var project = Files.createDirectories(dir.resolve(name));
        Files.writeString(project.resolve("pom.xml"), "<project/>");
        return project;
    }
}
