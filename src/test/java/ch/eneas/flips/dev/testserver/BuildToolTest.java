package ch.eneas.flips.dev.testserver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BuildToolTest {
    @TempDir
    Path dir;

    @Test
    void detect_whenPomAndGradle_thenMaven() throws IOException {
        // arrange
        Files.writeString(dir.resolve("pom.xml"), "<project/>");
        Files.writeString(dir.resolve("build.gradle.kts"), "");
        // act
        var tool = BuildTool.detect(dir);
        // assert
        assertThat(tool).contains(BuildTool.MAVEN);
    }

    @Test
    void detect_whenGradleBuildFile_thenGradle() throws IOException {
        // arrange
        Files.writeString(dir.resolve("build.gradle"), "");
        // act
        var tool = BuildTool.detect(dir);
        // assert
        assertThat(tool).contains(BuildTool.GRADLE);
    }

    @Test
    void detect_whenNoBuildFile_thenEmpty() {
        // arrange
        var project = dir;
        // act
        var tool = BuildTool.detect(project);
        // assert
        assertThat(tool).isEmpty();
    }

    @Test
    void rootProject_whenMavenModule_thenParent() throws IOException {
        // arrange
        var module = Files.createDirectories(dir.resolve("plugin"));
        Files.writeString(dir.resolve("pom.xml"), "<project><modules><!--<module>x</module>--><module>plugin</module></modules></project>");
        Files.writeString(module.resolve("pom.xml"), "<project/>");
        // act
        var root = BuildTool.MAVEN.rootProject(module);
        // assert
        assertThat(root).isEqualTo(dir);
    }

    @Test
    void rootProject_whenMavenNotAModule_thenItself() throws IOException {
        // arrange
        var project = Files.createDirectories(dir.resolve("plugin"));
        Files.writeString(dir.resolve("pom.xml"), "<project><modules><module>other</module></modules></project>");
        // act
        var root = BuildTool.MAVEN.rootProject(project);
        // assert
        assertThat(root).isEqualTo(project);
    }

    @Test
    void rootProject_whenGradleSubproject_thenDirWithSettings() throws IOException {
        // arrange
        var subproject = Files.createDirectories(dir.resolve("plugins/fun"));
        Files.writeString(dir.resolve("settings.gradle.kts"), "include(\"plugins:fun\")");
        // act
        var root = BuildTool.GRADLE.rootProject(subproject);
        // assert
        assertThat(root).isEqualTo(dir);
    }

    @Test
    void command_whenMavenModules_thenProjectList() {
        // arrange
        var modules = List.of(dir.resolve("a"), dir.resolve("b/c"));
        // act
        var command = BuildTool.MAVEN.command(dir, modules);
        // assert
        assertThat(command).containsSequence("-pl", "a,b/c", "-am");
    }

    @Test
    void command_whenMavenRoot_thenNoProjectList() {
        // arrange
        var projects = List.of(dir);
        // act
        var command = BuildTool.MAVEN.command(dir, projects);
        // assert
        assertThat(command).doesNotContain("-pl");
    }

    @Test
    void command_whenGradleSubprojects_thenTaskPaths() {
        // arrange
        var projects = List.of(dir, dir.resolve("plugins/fun"));
        // act
        var command = BuildTool.GRADLE.command(dir, projects);
        // assert
        assertThat(command).containsSequence("-p", dir.toString(), "--console=plain", "assemble", ":plugins:fun:assemble");
    }

    @Test
    void command_whenGradleWrapper_thenWrapper() throws IOException {
        // arrange
        var wrapper = Files.writeString(dir.resolve(Builds.WINDOWS ? "gradlew.bat" : "gradlew"), "");
        // act
        var command = BuildTool.GRADLE.command(dir, List.of(dir));
        // assert
        assertThat(command.getFirst()).isEqualTo(wrapper.toString());
    }
}
