package ch.eneas.flips.dev;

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
 * Exchanges requests with {@code tools/TestServer.java} through files in the server directory. The script writes the
 * result of a request and the plugin then shuts the server down so the script can deploy the new jars and restart it.
 */
@Injectable
public class TestServerLink implements Service {
    private static final int PROTOCOL = 1;
    private static final String PROTOCOL_PROPERTY = "testserver.protocol";
    private static final String MODULES_PROPERTY = "testserver.modules";
    private static final Path REQUEST_FILE = Path.of(".server-request");
    private static final Path RESULT_FILE = Path.of(".server-result");

    @Inject
    private FlipsDevPlugin plugin;
    private CommandSender requester;

    @Override
    public void startup() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::checkResult, 10, 10);
        if (isAvailable()) {
            protocolWarning().ifPresent(w -> plugin.getSLF4JLogger().warn(w));
        }
    }

    boolean isAvailable() {
        return System.getProperty(MODULES_PROPERTY) != null;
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

    List<String> modules() {
        var modules = System.getProperty(MODULES_PROPERTY, "");
        return Arrays.stream(modules.split(",")).filter(s -> !s.isBlank()).toList();
    }

    /**
     * Sends a request to the script unless one is already pending.
     *
     * @return {@code false} if another request is pending
     */
    boolean request(String request, CommandSender sender) throws IOException {
        if (requester != null) {
            return false;
        }
        var temp = REQUEST_FILE.resolveSibling(REQUEST_FILE.getFileName() + ".tmp");
        Files.writeString(temp, request);
        Files.move(temp, REQUEST_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        requester = sender;
        return true;
    }

    private void checkResult() {
        if (requester == null || !Files.exists(RESULT_FILE)) {
            return;
        }
        var sender = requester;
        requester = null;
        List<String> lines;
        try {
            lines = Files.readAllLines(RESULT_FILE);
            Files.delete(RESULT_FILE);
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("Could not read the result of TestServer.java", e);
            sender.sendMessage(Component.text("Could not read the result, see the console", NamedTextColor.RED));
            return;
        }

        if (!lines.isEmpty() && lines.getFirst().equals("ok")) {
            Bukkit.broadcast(Component.text("Restarting the test server...", NamedTextColor.YELLOW));
            Bukkit.shutdown();
            return;
        }
        var messages = lines.isEmpty() ? List.<String>of() : lines.subList(1, lines.size());
        notify(sender, Component.text("Request failed, the server keeps running:", NamedTextColor.RED));
        messages.forEach(m -> notify(sender, Component.text(m, NamedTextColor.GRAY)));
    }

    private static void notify(CommandSender sender, Component message) {
        sender.sendMessage(message);
        if (sender instanceof Player) {
            Bukkit.getConsoleSender().sendMessage(message);
        }
    }
}
