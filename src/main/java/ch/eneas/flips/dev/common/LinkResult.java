package ch.eneas.flips.dev.common;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The launcher's answer to a request: {@code ok} or {@code failed}, followed by message lines. A successful build
 * lists the built plugin jars as {@code jar <path>} lines and the build time as a {@code time <text>} line.
 *
 * @param ok       whether the request succeeded
 * @param messages the lines after the first
 */
public record LinkResult(boolean ok, List<String> messages) {
    private static final String OK = "ok";
    private static final String FAILED = "failed";
    private static final String JAR_PREFIX = "jar ";
    private static final String TIME_PREFIX = "time ";

    public static LinkResult succeeded() {
        return new LinkResult(true, List.of());
    }

    /**
     * @param jars      the built plugin jars
     * @param buildTime the build time as shown to the user
     */
    public static LinkResult built(List<Path> jars, String buildTime) {
        var messages = new ArrayList<String>();
        jars.forEach(j -> messages.add(JAR_PREFIX + j.toAbsolutePath()));
        messages.add(TIME_PREFIX + buildTime);
        return new LinkResult(true, messages);
    }

    public static LinkResult failed(String message) {
        return new LinkResult(false, List.of(message));
    }

    /**
     * Parses the lines of a result file. An empty or unknown first line counts as failed.
     */
    public static LinkResult parse(List<String> lines) {
        if (lines.isEmpty()) {
            return new LinkResult(false, List.of());
        }
        return new LinkResult(lines.getFirst().equals(OK), List.copyOf(lines.subList(1, lines.size())));
    }

    /**
     * @return the lines of the result file
     */
    public List<String> lines() {
        var lines = new ArrayList<String>();
        lines.add(ok ? OK : FAILED);
        lines.addAll(messages);
        return lines;
    }

    /**
     * @return the jars listed by {@code jar <path>} lines
     */
    public List<Path> jars() {
        return messages.stream()
            .filter(m -> m.startsWith(JAR_PREFIX))
            .map(m -> Path.of(m.substring(JAR_PREFIX.length())))
            .toList();
    }

    /**
     * @return the build time, or empty if the launcher did not send one
     */
    public Optional<String> buildTime() {
        return messages.stream()
            .filter(m -> m.startsWith(TIME_PREFIX))
            .map(m -> m.substring(TIME_PREFIX.length()))
            .findFirst();
    }
}
