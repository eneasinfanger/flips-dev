package ch.eneas.flips.dev.testserver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class DeployerTest {
    @TempDir
    Path dir;

    @Test
    void deploy_whenOldVersionDeployed_thenReplaced() throws IOException {
        // arrange
        var plugins = dir.resolve("plugins");
        TestJars.create(plugins.resolve("Fun-1.0.jar"), "Fun", "old");
        TestJars.create(plugins.resolve("Other.jar"), "Other", "other");
        TestJars.create(dir.resolve("fun/target/Fun-1.1.jar"), "Fun", "new");
        var deployer = new Deployer(plugins, Optional.empty());
        // act
        var launcherUpdate = deployer.deploy(List.of(project("Fun")));
        // assert
        assertThat(launcherUpdate).isEmpty();
        assertThat(plugins.resolve("Fun-1.0.jar")).doesNotExist();
        assertThat(plugins.resolve("Fun-1.1.jar")).exists();
        assertThat(plugins.resolve("Other.jar")).exists();
    }

    @Test
    void deploy_whenLauncherJarUnchanged_thenKept() throws IOException {
        // arrange
        var plugins = dir.resolve("plugins");
        var launcher = TestJars.create(plugins.resolve("FlipsDev.jar"), "FlipsDev", "same");
        TestJars.create(dir.resolve("flipsdev/target/FlipsDev-1.1.jar"), "FlipsDev", "same");
        var deployer = new Deployer(plugins, Optional.of(launcher));
        // act
        var launcherUpdate = deployer.deploy(List.of(project("FlipsDev")));
        // assert
        assertThat(launcherUpdate).isEmpty();
        assertThat(plugins.resolve("FlipsDev-1.1.jar")).doesNotExist();
    }

    @Test
    void deploy_whenLauncherJarChanged_thenOverwrittenUnderItsName() throws IOException {
        // arrange
        var plugins = dir.resolve("plugins");
        var launcher = TestJars.create(plugins.resolve("FlipsDev.jar"), "FlipsDev", "old");
        var built = TestJars.create(dir.resolve("flipsdev/target/FlipsDev-1.1.jar"), "FlipsDev", "new");
        TestJars.create(dir.resolve("fun/target/Fun.jar"), "Fun", "fun");
        var deployer = new Deployer(plugins, Optional.of(launcher));
        // act
        var launcherUpdate = deployer.deploy(List.of(project("FlipsDev"), project("Fun")));
        // assert
        assertThat(launcherUpdate).isPresent();
        assertThat(Files.readAllBytes(launcher)).isEqualTo(Files.readAllBytes(built));
        assertThat(plugins.resolve("FlipsDev-1.1.jar")).doesNotExist();
        assertThat(plugins.resolve("Fun.jar")).exists();
    }

    private PluginProject project(String name) {
        var projectDir = dir.resolve(name.toLowerCase());
        return new PluginProject(name, projectDir, Optional.of(BuildTool.MAVEN), Optional.empty(), projectDir.resolve("target"));
    }
}
