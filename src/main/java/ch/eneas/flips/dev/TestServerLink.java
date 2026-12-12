package ch.eneas.flips.dev;

import ch.eneas.flips.dev.reload.HotReloader;
import ch.eneas.flips.dev.reload.ReloadException;
import ch.eneas.flips.loader.api.Inject;
import ch.eneas.flips.loader.api.Injectable;
import ch.eneas.flips.loader.api.Service;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Exchanges requests with {@code tools/TestServer.java} through files in the server directory. After a build request
 * the plugin hot reloads the built plugin. After a restart request it shuts the server down, so the script can deploy
 * the new jar and start the server again.
 */
@Injectable
public class TestServerLink implements Service {
    private static final int PROTOCOL = 2;
    private static final String PROTOCOL_PROPERTY = "testserver.protocol";
    private static final String PLUGINS_PROPERTY = "testserver.plugins";
    private static final Path REQUEST_FILE = Path.of(".server-request");
    private static final Path RESULT_FILE = Path.of(".server-result");
    private static final String JAR_PREFIX = "jar ";

    @Inject
    private FlipsDevPlugin plugin;
    @Inject
    private HotReloader hotReloader;
    private PendingRequest pending;

    private record PendingRequest(boolean hotReload, String plugin, CommandSender sender) {
    }

    @Override
    public void startup() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::checkResult, 10, 10);
        if (isAvailable()) {
            protocolWarning().ifPresent(w -> plugin.getSLF4JLogger().warn(w));
        }
    }

    boolean isAvailable() {
        return System.getProperty(PLUGINS_PROPERTY) != null;
    }

    /**
     * @return a warning if the script speaks a different protocol than this plugin
     */
    Optional<String> protocolWarning() {
        var script = System.getProperty(PROTOCOL_PROPERTY, "unknown");
        if (script.equals(String.valueOf(PROTOCOL))) {
            return Optional.empty();
        }
        return Optional.of("TestServer.java uses protocol " + script + " but this plugin uses " + PROTOCOL
            + ". Requests may fail, update both from the same release.");
    }

    List<String> plugins() {
        var plugins = System.getProperty(PLUGINS_PROPERTY, "");
        return Arrays.stream(plugins.split(",")).filter(s -> !s.isBlank()).toList();
    }

    /**
     * Asks the script to build the plugin, which is then hot reloaded.
     *
     * @return {@code false} if another request is pending
     */
    boolean requestBuild(String pluginName, CommandSender sender) throws IOException {
        return request("build " + pluginName, new PendingRequest(true, pluginName, sender));
    }

    /**
     * Asks the script to build the plugin, if one is given, and to restart the server.
     *
     * @return {@code false} if another request is pending
     */
    boolean requestRestart(Optional<String> pluginName, CommandSender sender) throws IOException {
        var request = pluginName.map(p -> "restart " + p).orElse("restart");
        return request(request, new PendingRequest(false, pluginName.orElse(null), sender));
    }

    private boolean request(String request, PendingRequest pendingRequest) throws IOException {
        if (pending != null) {
            return false;
        }
        var temp = REQUEST_FILE.resolveSibling(REQUEST_FILE.getFileName() + ".tmp");
        Files.writeString(temp, request);
        Files.move(temp, REQUEST_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        pending = pendingRequest;
        return true;
    }

    private void checkResult() {
        if (pending == null || !Files.exists(RESULT_FILE)) {
            return;
        }
        var request = pending;
        pending = null;
        List<String> lines;
        try {
            lines = Files.readAllLines(RESULT_FILE);
            Files.delete(RESULT_FILE);
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("Could not read the result of TestServer.java", e);
            request.sender().sendMessage(Component.text("Could not read the result, see the console", NamedTextColor.RED));
            return;
        }

        var messages = lines.isEmpty() ? List.<String>of() : lines.subList(1, lines.size());
        if (lines.isEmpty() || !lines.getFirst().equals("ok")) {
            notify(request.sender(), Component.text("Request failed, the server keeps running:", NamedTextColor.RED));
            messages.forEach(m -> notify(request.sender(), Component.text(m, NamedTextColor.GRAY)));
            return;
        }
        if (request.hotReload()) {
            hotReload(request, messages);
            return;
        }
        Bukkit.broadcast(Component.text("Restarting the test server...", NamedTextColor.YELLOW));
        Bukkit.shutdown();
    }

    private void hotReload(PendingRequest request, List<String> messages) {
        var jars = messages.stream()
            .filter(m -> m.startsWith(JAR_PREFIX))
            .map(m -> Path.of(m.substring(JAR_PREFIX.length())))
            .toList();
        var start = System.nanoTime();
        try {
            var reloaded = hotReloader.reload(jars);
            var millis = (System.nanoTime() - start) / 1_000_000;
            notify(request.sender(), Component.text("Reloaded " + String.join(", ", reloaded) + " in " + millis + " ms",
                NamedTextColor.GREEN));
        } catch (ReloadException | RuntimeException e) {
            plugin.getSLF4JLogger().error("Hot reload of {} failed", request.plugin(), e);
            notify(request.sender(), Component.text("Hot reload failed: " + e.getMessage(), NamedTextColor.RED));
            notify(request.sender(), Component.text("Use /dev restart " + request.plugin(), NamedTextColor.GRAY));
        }
    }

    private static void notify(CommandSender sender, Component message) {
        sender.sendMessage(message);
        if (sender instanceof Player) {
            Bukkit.getConsoleSender().sendMessage(message);
        }
    }
}
