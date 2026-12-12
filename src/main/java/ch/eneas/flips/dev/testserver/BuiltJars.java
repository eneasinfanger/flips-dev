package ch.eneas.flips.dev.testserver;

import ch.eneas.flips.dev.common.PluginJars;
import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

@UtilityClass
class BuiltJars {
    private final Set<String> SKIPPED_CLASSIFIERS = Set.of("sources", "javadoc", "plain", "dev", "dev-all");
    private final String SHADOW_SUFFIX = "-all.jar";

    /**
     * Returns the plugin jars a build produced. Jars that are not meant to run on the server are skipped: Maven
     * Shade's {@code original-} jars, sources, javadoc and Paperweight's dev jars. If Shadow built {@code X-all.jar}
     * next to {@code X.jar}, only the former is returned.
     */
    List<Path> of(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<Path> jars;
        try (var files = Files.list(dir)) {
            jars = files.filter(f -> isCandidate(f.getFileName().toString())).sorted().toList();
        }
        var names = jars.stream().map(j -> j.getFileName().toString()).toList();
        return jars.stream()
            .filter(j -> !names.contains(j.getFileName().toString().replaceFirst("\\.jar$", SHADOW_SUFFIX)))
            .filter(j -> PluginJars.descriptor(j).isPresent())
            .toList();
    }

    /**
     * @return whether both jars have the same entries with the same content, ignoring timestamps
     */
    boolean sameContent(Path a, Path b) {
        try {
            return entries(a).equals(entries(b));
        } catch (IOException e) {
            return false;
        }
    }

    private boolean isCandidate(String name) {
        if (!name.endsWith(".jar") || name.startsWith("original-")) {
            return false;
        }
        var base = name.substring(0, name.length() - ".jar".length());
        return SKIPPED_CLASSIFIERS.stream().noneMatch(c -> base.endsWith("-" + c));
    }

    private Map<String, Long> entries(Path jar) throws IOException {
        var entries = new HashMap<String, Long>();
        try (var zip = new ZipFile(jar.toFile())) {
            zip.stream().forEach(e -> entries.put(e.getName(), e.getCrc()));
        }
        return entries;
    }
}
