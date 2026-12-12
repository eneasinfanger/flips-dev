package ch.eneas.flips.dev;

import ch.eneas.flips.dev.reload.HotReloader;
import ch.eneas.flips.loader.api.CommandRegister;
import ch.eneas.flips.loader.api.Inject;
import ch.eneas.flips.loader.api.Injectable;
import dev.jorel.commandapi.CommandPermission;
import dev.jorel.commandapi.CommandTree;
import dev.jorel.commandapi.arguments.LiteralArgument;
import dev.jorel.commandapi.arguments.MultiLiteralArgument;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Injectable
public class DevCommand implements CommandRegister {
    @Inject
    private TestServerLink link;
    @Inject
    private HotReloader hotReloader;

    @Override
    public List<CommandTree> commands() {
        var plugins = link.plugins().toArray(String[]::new);
        var rebuild = new LiteralArgument("rebuild")
            .executes((sender, args) -> {
                sender.sendMessage(Component.text(plugins.length == 0
                    ? "No plugins in testserver.yml"
                    : "Usage: /dev rebuild <plugin>", NamedTextColor.RED));
            });
        var restart = new LiteralArgument("restart")
            .executes((sender, args) -> {
                restart(sender, Optional.empty());
            });
        if (plugins.length > 0) {
            rebuild.then(new MultiLiteralArgument("plugin", plugins)
                .executes((sender, args) -> {
                    rebuild(sender, (String) args.get("plugin"));
                }));
            restart.then(new MultiLiteralArgument("plugin", plugins)
                .executes((sender, args) -> {
                    restart(sender, Optional.of((String) args.get("plugin")));
                }));
        }
        return List.of(new CommandTree("dev")
            .withPermission(CommandPermission.OP)
            .withShortDescription("Rebuilds and hot reloads plugins or restarts the test server.")
            .then(rebuild)
            .then(restart));
    }

    private void rebuild(CommandSender sender, String plugin) {
        var problem = hotReloader.check(plugin);
        if (problem.isPresent()) {
            sender.sendMessage(Component.text("Cannot hot reload: " + problem.get(), NamedTextColor.RED));
            sender.sendMessage(Component.text("Use /dev restart " + plugin, NamedTextColor.GRAY));
            return;
        }
        send(sender, "Building " + plugin + "...", () -> link.requestBuild(plugin, sender));
    }

    private void restart(CommandSender sender, Optional<String> plugin) {
        var message = plugin.map(p -> "Building " + p + ", then restarting...").orElse("Restarting...");
        send(sender, message, () -> link.requestRestart(plugin, sender));
    }

    private void send(CommandSender sender, String message, Request request) {
        if (!link.isAvailable()) {
            sender.sendMessage(Component.text("The server was not started by the FlipsDev launcher", NamedTextColor.RED));
            return;
        }
        try {
            if (request.send()) {
                sender.sendMessage(Component.text(message, NamedTextColor.YELLOW));
            } else {
                sender.sendMessage(Component.text("Another request is still running", NamedTextColor.RED));
            }
        } catch (IOException e) {
            sender.sendMessage(Component.text("Could not send the request: " + e.getMessage(), NamedTextColor.RED));
        }
    }

    private interface Request {
        boolean send() throws IOException;
    }
}
