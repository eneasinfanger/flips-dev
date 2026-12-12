package ch.eneas.flips.dev.testserver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class BuildsTest {
    @TempDir
    Path dir;

    @Test
    void runs_whenModulesOfOneRoot_thenOneRun() throws IOException {
        // arrange
        Files.writeString(dir.resolve("pom.xml"), "<project><modules><module>a</module><module>b</module></modules></project>");
        var a = project(dir.resolve("a"), Optional.empty());
        var b = project(dir.resolve("b"), Optional.empty());
        // act
        var runs = Builds.runs(List.of(a, b));
        // assert
        assertThat(runs).hasSize(1);
        assertThat(runs.getFirst().dir()).isEqualTo(dir);
        assertThat(runs.getFirst().command()).containsSequence("-pl", "a,b");
    }

    @Test
    void runs_whenBuildCommand_thenShellRunInProject() throws IOException {
        // arrange
        var custom = project(dir.resolve("custom"), Optional.of("./gradlew shadowJar"));
        var other = project(dir.resolve("other"), Optional.empty());
        // act
        var runs = Builds.runs(List.of(custom, other));
        // assert
        assertThat(runs).hasSize(2);
        assertThat(runs.getFirst().dir()).isEqualTo(custom.dir());
        assertThat(runs.getFirst().command().getLast()).isEqualTo("./gradlew shadowJar");
        assertThat(runs.getLast().dir()).isEqualTo(other.dir());
    }

    private PluginProject project(Path projectDir, Optional<String> buildCommand) {
        return new PluginProject(projectDir.getFileName().toString(), projectDir, Optional.of(BuildTool.MAVEN), buildCommand,
            projectDir.resolve("target"));
    }
}
