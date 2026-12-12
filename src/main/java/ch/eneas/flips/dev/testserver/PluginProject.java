package ch.eneas.flips.dev.testserver;

import ch.eneas.flips.dev.common.PluginJars;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * A plugin project from {@code testserver.yml}.
 *
 * @param tool         empty if the project is only built by its build command
 * @param buildCommand replaces the build tool's command, run in the project directory
 * @param jarsDir      the directory with the built jars
 */
record PluginProject(String name, Path dir, Optional<BuildTool> tool, Optional<String> buildCommand, Path jarsDir) {

    static PluginProject of(Path dir, Optional<String> buildCommand, Optional<String> jarsDir) throws IOException, ConfigException {
        var tool = BuildTool.detect(dir);
        if (tool.isEmpty() && (buildCommand.isEmpty() || jarsDir.isEmpty())) {
            throw new ConfigException("no pom.xml or build.gradle(.kts) in plugin project " + dir + ", or set build and jars");
        }
        var jars = dir.resolve(jarsDir.orElseGet(() -> tool.orElseThrow().jarsDir())).normalize();
        return new PluginProject(nameOf(dir), dir, tool, buildCommand, jars);
    }

    /**
     * @return the name in the project's descriptor, or the directory name if it is missing or filled in by the build
     */
    static String nameOf(Path dir) throws IOException {
        var resources = dir.resolve("src/main/resources");
        for (var descriptor : List.of("paper-plugin.yml", "plugin.yml")) {
            var file = resources.resolve(descriptor);
            if (Files.isRegularFile(file)) {
                var name = PluginJars.parseName(Files.readString(file)).filter(n -> !n.contains("$"));
                if (name.isPresent()) {
                    return name.get();
                }
            }
        }
        return dir.getFileName().toString();
    }
}
