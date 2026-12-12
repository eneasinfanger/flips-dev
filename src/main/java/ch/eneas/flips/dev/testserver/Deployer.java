package ch.eneas.flips.dev.testserver;

import ch.eneas.flips.dev.common.PluginJars;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Optional;

/**
 * Copies built plugin jars into the server's plugins folder.
 *
 * @param launcherJar the jar this launcher runs from, if it runs from a jar
 */
record Deployer(Path pluginsDir, Optional<Path> launcherJar) {

    /**
     * Replaces the deployed jars of the plugins with their built jars.
     * <p>
     * If a plugin's deployed jar is the launcher's own jar and the built jar differs, the launcher's jar is
     * overwritten. Then the launcher must stop right away without loading any more classes from its jar, because on
     * Windows the jar may have been overwritten in place while the JVM still reads from it.
     *
     * @return the message to show before stopping, if the launcher's jar was overwritten or could not be
     */
    Optional<String> deploy(List<PluginProject> plugins) throws IOException {
        Files.createDirectories(pluginsDir);
        Optional<LauncherUpdate> launcherUpdate = Optional.empty();
        for (var plugin : plugins) {
            var jars = BuiltJars.of(plugin.jarsDir());
            if (jars.isEmpty()) {
                Log.info("No plugin jar in " + plugin.jarsDir());
                continue;
            }
            for (var jar : jars) {
                PluginJars.descriptor(jar).map(PluginJars.Descriptor::name).filter(n -> !n.equalsIgnoreCase(plugin.name()))
                    .ifPresent(n -> Log.info("Warning: " + jar.getFileName() + " contains the plugin " + n
                        + ", expected " + plugin.name()));
            }
            var old = PluginJars.jarsOf(pluginsDir, plugin.name());
            var launcher = old.stream().filter(this::isLauncher).findFirst();
            if (launcher.isPresent()) {
                if (BuiltJars.sameContent(jars.getFirst(), launcher.get())) {
                    Log.info(plugin.name() + " is unchanged");
                    continue;
                }
                for (var jar : old) {
                    if (!jar.equals(launcher.get())) {
                        Files.delete(jar);
                    }
                }
                launcherUpdate = Optional.of(new LauncherUpdate(jars.getFirst(), launcher.get()));
                continue;
            }
            for (var jar : old) {
                Files.delete(jar);
            }
            for (var jar : jars) {
                Files.copy(jar, pluginsDir.resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                Log.info("Deployed " + jar.getFileName());
            }
        }
        return launcherUpdate.map(u -> replaceLauncher(u.built(), u.launcher()));
    }

    private record LauncherUpdate(Path built, Path launcher) {
    }

    private boolean isLauncher(Path jar) {
        try {
            return launcherJar.isPresent() && Files.isSameFile(jar, launcherJar.get());
        } catch (IOException e) {
            return false;
        }
    }

    private static String replaceLauncher(Path built, Path launcher) {
        try {
            Files.copy(built, launcher, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // Windows does not let a running JVM's jar be replaced, but it can be written to
            try (var out = Files.newOutputStream(launcher, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                Files.copy(built, out);
            } catch (IOException e2) {
                return "Could not replace " + launcher + " (" + e2.getMessage() + "). Copy " + built
                    + " there and start the launcher again.";
            }
        }
        return "Deployed the new " + launcher.getFileName() + ", which this launcher runs from. Start it again.";
    }
}
