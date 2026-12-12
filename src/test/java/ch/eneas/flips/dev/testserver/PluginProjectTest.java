package ch.eneas.flips.dev.testserver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PluginProjectTest {
    @TempDir
    Path dir;

    @Test
    void nameOf_whenDescriptor_thenDescriptorName() throws IOException {
        // arrange
        var project = withDescriptor("fun", "name: FlipsFun\n");
        // act
        var name = PluginProject.nameOf(project);
        // assert
        assertThat(name).isEqualTo("FlipsFun");
    }

    @Test
    void nameOf_whenMavenPlaceholder_thenDirectoryName() throws IOException {
        // arrange
        var project = withDescriptor("fun", "name: ${project.name}\n");
        // act
        var name = PluginProject.nameOf(project);
        // assert
        assertThat(name).isEqualTo("fun");
    }

    @Test
    void nameOf_whenGradlePlaceholder_thenDirectoryName() throws IOException {
        // arrange
        var project = withDescriptor("fun", "name: $name\n");
        // act
        var name = PluginProject.nameOf(project);
        // assert
        assertThat(name).isEqualTo("fun");
    }

    private Path withDescriptor(String dirName, String descriptor) throws IOException {
        var resources = Files.createDirectories(dir.resolve(dirName).resolve("src/main/resources"));
        Files.writeString(resources.resolve("plugin.yml"), descriptor);
        return dir.resolve(dirName);
    }
}
