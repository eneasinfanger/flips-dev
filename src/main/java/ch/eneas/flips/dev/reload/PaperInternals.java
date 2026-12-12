package ch.eneas.flips.dev.reload;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.metadata.MetadataStoreBase;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Paper with the plugin manager {@code PaperPluginInstanceManager} and lifecycle events (1.20.6 and later). */
final class PaperInternals implements ServerInternals {
    private final List<Plugin> plugins;
    private final Map<String, Plugin> lookupNames;
    private final Object dependencyTree;
    private final Method removeFromDependencyTree;
    private final List<MetadataStoreBase<?>> metadataStores = new ArrayList<>();
    private final Method syncCommands;
    private final Object paperCommands;
    private final Method setValid;
    private final Method getDispatcherInternal;
    private final Method getVanillaDispatcher;
    private final Object lifecycleEventRunner;
    private final Method callEvent;
    private final Constructor<?> reloadableRegistrarEvent;

    @SuppressWarnings("unchecked")
    PaperInternals() throws ReflectiveOperationException {
        var manager = Class.forName("io.papermc.paper.plugin.manager.PaperPluginManagerImpl")
            .getMethod("getInstance")
            .invoke(null);
        var instanceManager = Reflection.get(manager, "instanceManager");
        plugins = (List<Plugin>) Reflection.get(instanceManager, "plugins");
        lookupNames = (Map<String, Plugin>) Reflection.get(instanceManager, "lookupNames");
        dependencyTree = Reflection.get(instanceManager, "dependencyTree");
        removeFromDependencyTree = Class.forName("io.papermc.paper.plugin.entrypoint.dependency.MetaDependencyTree")
            .getMethod("remove", PluginMeta.class);

        var server = Bukkit.getServer();
        for (var store : List.of("entityMetadata", "playerMetadata", "worldMetadata")) {
            metadataStores.add((MetadataStoreBase<?>) Reflection.get(server, store));
        }
        syncCommands = server.getClass().getMethod("syncCommands");

        var commandsClass = Class.forName("io.papermc.paper.command.brigadier.PaperCommands");
        paperCommands = commandsClass.getField("INSTANCE").get(null);
        setValid = commandsClass.getMethod("setValid");
        getDispatcherInternal = commandsClass.getMethod("getDispatcherInternal");
        getVanillaDispatcher = Class.forName("io.papermc.paper.command.brigadier.ApiMirrorRootNode").getMethod("getDispatcher");

        var runnerClass = Class.forName("io.papermc.paper.plugin.lifecycle.event.LifecycleEventRunner");
        lifecycleEventRunner = runnerClass.getField("INSTANCE").get(null);
        callEvent = runnerClass.getMethod("callEvent", LifecycleEventType.class,
            Class.forName("io.papermc.paper.plugin.lifecycle.event.PaperLifecycleEvent"), Predicate.class);
        reloadableRegistrarEvent = Class.forName("io.papermc.paper.plugin.lifecycle.event.registrar.RegistrarEventImpl$ReloadableImpl")
            .getConstructor(Class.forName("io.papermc.paper.plugin.lifecycle.event.registrar.PaperRegistrar"), Class.class,
                ReloadableRegistrarEvent.Cause.class);
    }

    @Override
    public void removeCommands(String namespace) {
        var root = vanillaRoot();
        try {
            CommandNodes.remove(root, CommandNodes.labelsInNamespace(root.getChildren(), namespace));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot remove commands", e);
        }
    }

    private CommandNode<?> vanillaRoot() {
        var apiDispatcher = (CommandDispatcher<?>) Reflection.invoke(getDispatcherInternal, paperCommands);
        var vanillaDispatcher = (CommandDispatcher<?>) Reflection.invoke(getVanillaDispatcher, apiDispatcher.getRoot());
        return vanillaDispatcher.getRoot();
    }

    @Override
    public void clearMetadata(Plugin plugin) {
        metadataStores.forEach(s -> s.removeAll(plugin));
    }

    @Override
    public void forget(Plugin plugin) {
        plugins.remove(plugin);
        lookupNames.values().removeIf(p -> p == plugin);
        Reflection.invoke(removeFromDependencyTree, dependencyTree, plugin.getPluginMeta());
    }

    @Override
    public void registerCommands(Set<Plugin> plugins) {
        Reflection.invoke(setValid, paperCommands);
        var event = Reflection.create(reloadableRegistrarEvent, paperCommands, Plugin.class, ReloadableRegistrarEvent.Cause.RELOAD);
        Predicate<Object> owners = plugins::contains;
        Reflection.invoke(callEvent, lifecycleEventRunner, LifecycleEvents.COMMANDS, event, owners);
    }

    @Override
    public void syncCommands() {
        Reflection.invoke(syncCommands, Bukkit.getServer());
    }
}
