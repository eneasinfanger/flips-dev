package ch.eneas.flips.dev.common;

import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Reads the plugin descriptor ({@code plugin.yml} or {@code paper-plugin.yml}) of plugin jars.
 */
@UtilityClass
public class PluginJars {
    private final Pattern DESCRIPTOR_NAME = Pattern.compile("(?m)^name:\\s*['\"]?([^'\"#\\s]+)");

    /**
     * @param name        the plugin name
     * @param paperPlugin whether the descriptor is a {@code paper-plugin.yml}
     */
    public record Descriptor(String name, boolean paperPlugin) {
    }

    /**
     * @return the descriptor of the jar, or empty if it is not a readable plugin jar
     */
    public Optional<Descriptor> descriptor(Path jar) {
        try (var zip = new ZipFile(jar.toFile())) {
            for (var file : List.of("paper-plugin.yml", "plugin.yml")) {
                var entry = zip.getEntry(file);
                if (entry != null) {
                    try (var in = zip.getInputStream(entry)) {
                        var content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                        return parseName(content).map(n -> new Descriptor(n, file.equals("paper-plugin.yml")));
                    }
                }
            }
            return Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /**
     * @return the top-level {@code name} of a plugin descriptor
     */
    public Optional<String> parseName(String descriptor) {
        return DESCRIPTOR_NAME.matcher(descriptor).results().map(r -> r.group(1)).findFirst();
    }

    /**
     * @return the jars in the directory that contain the plugin
     */
    public List<Path> jarsOf(Path dir, String plugin) throws IOException {
        var jars = new ArrayList<Path>();
        try (var files = Files.list(dir)) {
            for (var file : files.filter(f -> f.getFileName().toString().endsWith(".jar")).toList()) {
                if (descriptor(file).filter(d -> d.name().equalsIgnoreCase(plugin)).isPresent()) {
                    jars.add(file);
                }
            }
        }
        return jars;
    }
}
