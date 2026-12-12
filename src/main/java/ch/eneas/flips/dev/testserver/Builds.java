package ch.eneas.flips.dev.testserver;

import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

@UtilityClass
class Builds {
    final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

    record Run(List<String> command, Path dir) {
    }

    private record Group(BuildTool tool, Path root) {
    }

    /**
     * Builds the plugins: one build tool run per root project, and one run per plugin with its own build command.
     * The old jars are deleted first, so an outdated jar is never deployed.
     *
     * @return whether all builds succeeded
     */
    boolean build(List<PluginProject> plugins) throws IOException {
        for (var plugin : plugins) {
            deleteJars(plugin.jarsDir());
        }
        for (var run : runs(plugins)) {
            if (!execute(run)) {
                return false;
            }
        }
        return true;
    }

    List<Run> runs(List<PluginProject> plugins) throws IOException {
        var runs = new ArrayList<Run>();
        var groups = new LinkedHashMap<Group, List<Path>>();
        for (var plugin : plugins) {
            if (plugin.buildCommand().isPresent()) {
                runs.add(new Run(shell(plugin.buildCommand().get()), plugin.dir()));
            } else {
                var tool = plugin.tool().orElseThrow();
                groups.computeIfAbsent(new Group(tool, tool.rootProject(plugin.dir())), g -> new ArrayList<>()).add(plugin.dir());
            }
        }
        for (var entry : groups.entrySet()) {
            var root = entry.getKey().root();
            runs.add(new Run(entry.getKey().tool().command(root, entry.getValue()), root));
        }
        return runs;
    }

    private List<String> shell(String command) {
        return WINDOWS ? List.of("cmd", "/c", command) : List.of("sh", "-c", command);
    }

    private void deleteJars(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (var files = Files.list(dir)) {
            for (var jar : files.filter(f -> f.getFileName().toString().endsWith(".jar")).toList()) {
                Files.delete(jar);
            }
        }
    }

    private boolean execute(Run run) {
        Log.info("Running " + String.join(" ", run.command()));
        try {
            var builder = new ProcessBuilder(run.command())
                .directory(run.dir().toFile())
                .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                .redirectError(ProcessBuilder.Redirect.INHERIT);
            builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
            return builder.start().waitFor() == 0;
        } catch (IOException e) {
            Log.info("Could not run the build: " + e);
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
