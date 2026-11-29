package ch.eneas.flips.dev;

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

@Injectable
public class DevCommand implements CommandRegister {
    @Inject
    private TestServerLink link;

    @Override
    public List<CommandTree> commands() {
        var rebuild = new LiteralArgument("rebuild")
            .executes((sender, args) -> {
                request(sender, "rebuild");
            });
        var modules = link.modules();
        if (!modules.isEmpty()) {
            rebuild.then(new MultiLiteralArgument("module", modules.toArray(String[]::new))
                .executes((sender, args) -> {
                    request(sender, "rebuild " + args.get("module"));
                }));
        }
        return List.of(new CommandTree("dev")
            .withPermission(CommandPermission.OP)
            .withShortDescription("Rebuilds plugins and restarts the test server.")
            .then(rebuild)
            .then(new LiteralArgument("restart")
                .executes((sender, args) -> {
                    request(sender, "restart");
                })));
    }

    private void request(CommandSender sender, String request) {
        if (!link.isAvailable()) {
            sender.sendMessage(Component.text("The server was not started by TestServer.java", NamedTextColor.RED));
            return;
        }
        try {
            if (link.request(request, sender)) {
                sender.sendMessage(Component.text("Running '" + request + "'...", NamedTextColor.YELLOW));
            } else {
                sender.sendMessage(Component.text("Another request is still running", NamedTextColor.RED));
            }
        } catch (IOException e) {
            sender.sendMessage(Component.text("Could not send the request: " + e.getMessage(), NamedTextColor.RED));
        }
    }
}
