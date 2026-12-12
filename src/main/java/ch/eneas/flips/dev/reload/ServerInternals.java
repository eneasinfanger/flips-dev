package ch.eneas.flips.dev.reload;

import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The server operations a reload needs that the API does not offer. Each implementation supports the servers whose
 * internals it can resolve, so another server version only needs another implementation in {@link #IMPLEMENTATIONS}.
 */
interface ServerInternals {
    List<Factory> IMPLEMENTATIONS = List.of(PaperInternals::new);

    /** Removes the commands in the namespace, and their labels without it, from the server's dispatcher. */
    void removeCommands(String namespace);

    void clearMetadata(Plugin plugin);

    /** Removes a disabled plugin from the plugin manager, so a new instance with the same name can be loaded. */
    void forget(Plugin plugin);

    /** Runs the Brigadier command registration of the plugins again. */
    void registerCommands(Set<Plugin> plugins);

    /** Sends the updated commands to the players. */
    void syncCommands();

    static Optional<ServerInternals> detect(Logger log) {
        for (var factory : IMPLEMENTATIONS) {
            try {
                var internals = factory.create();
                log.info("Hot reload uses {}", internals.getClass().getSimpleName());
                return Optional.of(internals);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                log.debug("Server internals not supported", e);
            }
        }
        log.warn("Hot reload does not support this server version, only /dev restart works");
        return Optional.empty();
    }

    interface Factory {
        ServerInternals create() throws ReflectiveOperationException;
    }
}
