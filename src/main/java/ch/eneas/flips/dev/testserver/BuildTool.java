package ch.eneas.flips.dev.testserver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

enum BuildTool {
    MAVEN("target") {
        @Override
        Path rootProject(Path dir) throws IOException {
            var root = dir;
            for (var candidate = dir.getParent(); candidate != null; candidate = candidate.getParent()) {
                for (var module : readModules(candidate.resolve("pom.xml"))) {
                    if (candidate.resolve(module).normalize().equals(root)) {
                        root = candidate;
                        break;
                    }
                }
            }
            return root;
        }

        @Override
        List<String> command(Path root, List<Path> projectDirs) {
            var command = new ArrayList<>(List.of(Builds.WINDOWS ? "mvn.cmd" : "mvn", "-f", root.resolve("pom.xml").toString(),
                "clean", "package", "-DskipTests", "-T", "2.5C"));
            if (!projectDirs.contains(root)) {
                var modules = projectDirs.stream().map(d -> relativePath(root, d)).collect(Collectors.joining(","));
                command.addAll(List.of("-pl", modules, "-am"));
            }
            return command;
        }
    },
    GRADLE("build/libs") {
        @Override
        Path rootProject(Path dir) {
            for (var candidate = dir; candidate != null; candidate = candidate.getParent()) {
                if (hasGradleSettings(candidate)) {
                    return candidate;
                }
            }
            return dir;
        }

        @Override
        List<String> command(Path root, List<Path> projectDirs) {
            var wrapper = root.resolve(Builds.WINDOWS ? "gradlew.bat" : "gradlew");
            var gradle = Files.isRegularFile(wrapper) ? wrapper.toString() : Builds.WINDOWS ? "gradle.bat" : "gradle";
            var command = new ArrayList<>(List.of(gradle, "-p", root.toString(), "--console=plain"));
            for (var dir : projectDirs) {
                var path = relativePath(root, dir);
                command.add(path.isEmpty() ? "assemble" : ":" + path.replace('/', ':') + ":assemble");
            }
            return command;
        }
    };

    private static final Pattern MODULE = Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>");

    private final String jarsDir;

    BuildTool(String jarsDir) {
        this.jarsDir = jarsDir;
    }

    /** @return the build tool of the project, Maven if it has a {@code pom.xml} */
    static Optional<BuildTool> detect(Path dir) {
        if (Files.isRegularFile(dir.resolve("pom.xml"))) {
            return Optional.of(MAVEN);
        }
        if (Files.isRegularFile(dir.resolve("build.gradle")) || Files.isRegularFile(dir.resolve("build.gradle.kts"))
            || hasGradleSettings(dir)) {
            return Optional.of(GRADLE);
        }
        return Optional.empty();
    }

    /** @return the directory with the built jars, relative to the project */
    String jarsDir() {
        return jarsDir;
    }

    /** @return the project that builds the directory as a (nested) module, or the directory itself */
    abstract Path rootProject(Path dir) throws IOException;

    /** @return the command that builds the projects, which all have the given root */
    abstract List<String> command(Path root, List<Path> projectDirs);

    private static boolean hasGradleSettings(Path dir) {
        return Files.isRegularFile(dir.resolve("settings.gradle")) || Files.isRegularFile(dir.resolve("settings.gradle.kts"));
    }

    private static String relativePath(Path root, Path dir) {
        return root.relativize(dir).toString().replace('\\', '/');
    }

    private static List<String> readModules(Path pom) throws IOException {
        if (!Files.isRegularFile(pom)) {
            return List.of();
        }
        var content = Files.readString(pom).replaceAll("(?s)<!--.*?-->", "");
        return MODULE.matcher(content).results().map(r -> r.group(1)).toList();
    }
}
