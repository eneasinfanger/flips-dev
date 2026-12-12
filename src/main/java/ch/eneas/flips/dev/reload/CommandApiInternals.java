package ch.eneas.flips.dev.reload;

import com.mojang.brigadier.CommandDispatcher;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The CommandAPI keeps its commands in its own dispatchers and registers them again on every datapack reload, so the
 * commands of an unloaded plugin have to be removed there as well. It also keeps every registered command in a list,
 * which would keep the unloaded plugin's classes in memory. {@code CommandAPI.unregister} is no option: it remembers
 * the name and removes the command of the reloaded plugin on the next datapack reload.
 */
final class CommandApiInternals {
    private final List<CommandDispatcher<?>> dispatchers = new ArrayList<>();
    private final List<?> registeredCommands;
    private final Method namespaceOfRegistered;

    private CommandApiInternals() throws ReflectiveOperationException {
        var paperClass = Class.forName("dev.jorel.commandapi.CommandAPIPaper");
        var paper = paperClass.getMethod("getPaper").invoke(null);
        if (paper == null) {
            throw new IllegalStateException("The CommandAPI is not loaded");
        }
        var registration = paperClass.getMethod("getPaperCommandRegistrationStrategy").invoke(paper);
        for (var field : List.of("pluginDispatcher", "bootstrapDispatcher")) {
            dispatchers.add((CommandDispatcher<?>) Reflection.get(registration, field));
        }
        var handler = Class.forName("dev.jorel.commandapi.CommandAPIHandler").getMethod("getInstance").invoke(null);
        registeredCommands = (List<?>) Reflection.get(handler, "registeredCommands");
        namespaceOfRegistered = Class.forName("dev.jorel.commandapi.RegisteredCommand").getMethod("namespace");
    }

    /** @return the CommandAPI's internals, or empty if it is not loaded or its internals changed */
    static Optional<CommandApiInternals> find() {
        try {
            return Optional.of(new CommandApiInternals());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return Optional.empty();
        }
    }

    void removeCommands(String namespace) throws ReflectiveOperationException {
        for (var dispatcher : dispatchers) {
            var root = dispatcher.getRoot();
            CommandNodes.remove(root, CommandNodes.labelsInNamespace(root.getChildren(), namespace));
        }
        registeredCommands.removeIf(c -> namespace.equals(Reflection.invoke(namespaceOfRegistered, c)));
    }
}
