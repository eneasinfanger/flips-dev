package ch.eneas.flips.dev.testserver;

import ch.eneas.flips.dev.common.Link;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Owns the server process. The process is volatile because the shutdown hook reads it from another thread.
 */
final class Server {
    private static final Duration STOP_TIMEOUT = Duration.ofSeconds(60);

    private final Path dir;
    private final Config config;
    private final Path pidFile;
    private volatile Process process;

    Server(Path dir, Config config) {
        this.dir = dir;
        this.config = config;
        this.pidFile = dir.resolve(".server-pid");
    }

    Path pluginsDir() {
        return dir.resolve("plugins");
    }

    void start() throws IOException {
        Files.deleteIfExists(dir.resolve(Link.REQUEST_FILE));
        Files.deleteIfExists(dir.resolve(Link.RESULT_FILE));
        var command = new ArrayList<String>();
        command.add(config.java());
        command.addAll(config.jvmArgs());
        command.add("-D" + Link.PLUGINS_PROPERTY + "="
            + config.plugins().stream().map(PluginProject::name).collect(Collectors.joining(",")));
        command.addAll(List.of("-jar", config.serverJar(), "nogui"));
        Log.info("Starting server in " + dir);
        var started = new ProcessBuilder(command)
            .directory(dir.toFile())
            .inheritIO()
            .start();
        var handle = started.toHandle();
        var startTime = handle.info().startInstant().map(Instant::toEpochMilli).orElse(0L);
        Files.writeString(pidFile, handle.pid() + " " + startTime);
        process = started;
    }

    /** @return {@code true} once the server has exited */
    boolean waitForExit(Duration timeout) throws InterruptedException {
        var current = process;
        if (!current.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            return false;
        }
        Log.info("Server exited with code " + current.exitValue());
        deletePidFile();
        return true;
    }

    /** Waits for the server to stop when the launcher exits, e.g. on Ctrl+C, which the server receives as well. */
    void awaitStop() {
        var current = process;
        if (current == null || !current.isAlive()) {
            return;
        }
        Log.info("Waiting for the server to stop...");
        try {
            if (!current.waitFor(STOP_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                Log.info("Server did not stop within " + STOP_TIMEOUT.toSeconds() + "s, killing it");
                current.destroyForcibly().waitFor();
            }
        } catch (InterruptedException e) {
            current.destroyForcibly();
        }
        deletePidFile();
    }

    /** Kills a server left over from a run whose launcher was killed (e.g. by the IDE) without stopping it. */
    void stopLeftover() {
        leftoverProcess().ifPresent(h -> {
            Log.info("Stopping leftover server (pid " + h.pid() + ")");
            h.destroy();
            try {
                h.onExit().get(STOP_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                h.destroyForcibly();
                h.onExit().join();
            } catch (InterruptedException | ExecutionException e) {
                h.destroyForcibly();
            }
        });
        deletePidFile();
    }

    private Optional<ProcessHandle> leftoverProcess() {
        try {
            var parts = Files.readString(pidFile).trim().split(" ");
            var startTime = Long.parseLong(parts[1]);
            return ProcessHandle.of(Long.parseLong(parts[0]))
                .filter(h -> h.info().startInstant().map(Instant::toEpochMilli).orElse(-1L) == startTime);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private void deletePidFile() {
        try {
            Files.deleteIfExists(pidFile);
        } catch (IOException e) {
            Log.info("Could not delete " + pidFile + ": " + e);
        }
    }
}
