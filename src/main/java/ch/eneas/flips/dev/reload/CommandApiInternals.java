package ch.eneas.flips.dev.reload;

import com.mojang.brigadier.CommandDispatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The CommandAPI keeps its commands in its own dispatchers and registers them again on every datapack reload, so the
 * commands of an unloaded plugin have to be removed there as well. {@code CommandAPI.unregister} is no option: it
 * remembers the name and removes the command of the reloaded plugin on the next datapack reload.
 */
final class CommandApiInternals {
    private final List<CommandDispatcher<?>> dispatchers = new ArrayList<>();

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
    }
}
