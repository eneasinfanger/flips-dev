package ch.eneas.flips.dev.reload;

import ch.eneas.flips.dev.FlipsDevPlugin;
import ch.eneas.flips.dev.common.PluginJars;
import ch.eneas.flips.loader.api.Inject;
import ch.eneas.flips.loader.api.Injectable;
import ch.eneas.flips.loader.api.Service;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.InvalidPluginException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.UnknownDependencyException;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Replaces a plugin with a newly built jar while the server keeps running. The plugins that depend on it are reloaded
 * from their current jars.
 */
@Injectable
public class HotReloader implements Service {
    private static final String PAPER_PLUGIN = " is a Paper plugin, which the server cannot load while it runs";
    private static final long SYNC_COMMANDS_DELAY_TICKS = 5;

    @Inject
    private FlipsDevPlugin plugin;
    private Optional<ServerInternals> internals = Optional.empty();

    @Override
    public void startup() {
        internals = ServerInternals.detect(plugin.getSLF4JLogger());
    }

    /**
     * Checks whether the plugin can be hot reloaded, before it is built.
     *
     * @return why the plugin cannot be hot reloaded
     */
    public Optional<String> check(String name) {
        if (internals.isEmpty()) {
            return Optional.of("Hot reload does not support this server version");
        }
        var target = Bukkit.getPluginManager().getPlugin(name);
        if (target == null) {
            return Optional.empty();
        }
        List<String> affected;
        try {
            affected = reloadOrder(target).load();
        } catch (IllegalStateException e) {
            return Optional.of(e.getMessage());
        }
        for (var affectedName : affected) {
            var affectedPlugin = Bukkit.getPluginManager().getPlugin(affectedName);
            if (affectedPlugin == plugin) {
                return Optional.of(target == plugin
                    ? plugin.getName() + " cannot reload itself"
                    : plugin.getName() + " depends on " + target.getName() + " and cannot reload itself");
            }
            if (!(affectedPlugin.getPluginMeta() instanceof PluginDescriptionFile)) {
                return Optional.of(affectedName + PAPER_PLUGIN);
            }
        }
        return Optional.empty();
    }

    /**
     * Replaces the plugin in the jar with the jar's version and reloads the plugins that depend on it. Must run on the
     * main thread.
     *
     * @param jars the plugin jars the build produced
     * @return the reloaded plugins, in the order they were loaded
     * @throws ReloadException if the plugin cannot be hot reloaded, or if reloading failed. In the latter case the
     *                         server may be left with some of the plugins unloaded.
     */
    public List<String> reload(List<Path> jars) throws ReloadException {
        var internals = this.internals.orElseThrow(() -> new ReloadException("Hot reload does not support this server version"));
        if (jars.size() != 1) {
            throw new ReloadException("Expected one plugin jar, but the build produced " + jars.size());
        }
        var jar = jars.getFirst();
        var descriptor = PluginJars.descriptor(jar)
            .orElseThrow(() -> new ReloadException(jar.getFileName() + " is not a plugin jar"));
        if (descriptor.paperPlugin()) {
            throw new ReloadException(descriptor.name() + PAPER_PLUGIN);
        }
        var error = check(descriptor.name());
        if (error.isPresent()) {
            throw new ReloadException(error.get());
        }

        var pluginManager = Bukkit.getPluginManager();
        var target = pluginManager.getPlugin(descriptor.name());
        var targetName = target == null ? descriptor.name() : target.getName();
        var order = target == null ? new ReloadOrder(List.of(targetName)) : reloadOrder(target);
        var files = new LinkedHashMap<String, Path>();
        for (var name : order.load()) {
            if (!name.equals(targetName)) {
                files.put(name, fileOf(pluginManager.getPlugin(name)));
            }
        }
        if (target != null) {
            var commandApi = CommandApiInternals.find();
            for (var name : order.unload()) {
                unload(pluginManager.getPlugin(name), internals, commandApi);
            }
        }
        files.put(targetName, replaceJar(targetName, jar));

        var loaded = new LinkedHashSet<Plugin>();
        for (var name : order.load()) {
            loaded.add(load(files.get(name)));
        }
        internals.registerCommands(loaded);
        Bukkit.getServer().reloadCommandAliases();
        // Paper builds the players' command trees on another thread, which fails if the dispatcher changes meanwhile.
        // The CommandAPI reloads the datapacks one tick after commands were registered, so sync after that.
        Bukkit.getScheduler().runTaskLater(plugin, internals::syncCommands, SYNC_COMMANDS_DELAY_TICKS);
        var failed = loaded.stream().filter(p -> !p.isEnabled()).map(Plugin::getName).toList();
        if (!failed.isEmpty()) {
            throw new ReloadException("Could not enable " + String.join(", ", failed) + ", see the console");
        }
        return order.load();
    }

    private ReloadOrder reloadOrder(Plugin target) {
        var pluginManager = Bukkit.getPluginManager();
        var dependencies = new HashMap<String, Set<String>>();
        for (var loaded : pluginManager.getPlugins()) {
            var meta = loaded.getPluginMeta();
            var own = dependencies.computeIfAbsent(loaded.getName(), n -> new HashSet<>());
            for (var dependency : concat(meta.getPluginDependencies(), meta.getPluginSoftDependencies())) {
                loadedName(dependency).ifPresent(own::add);
            }
            for (var before : meta.getLoadBeforePlugins()) {
                loadedName(before).ifPresent(n -> dependencies.computeIfAbsent(n, k -> new HashSet<>()).add(loaded.getName()));
            }
        }
        return ReloadOrder.of(target.getName(), dependencies);
    }

    private static List<String> concat(List<String> a, List<String> b) {
        return Stream.concat(a.stream(), b.stream()).toList();
    }

    private static Optional<String> loadedName(String nameOrProvided) {
        return Optional.ofNullable(Bukkit.getPluginManager().getPlugin(nameOrProvided)).map(Plugin::getName);
    }

    private static Path fileOf(Plugin plugin) throws ReloadException {
        try {
            var getFile = JavaPlugin.class.getDeclaredMethod("getFile");
            getFile.setAccessible(true);
            return ((File) getFile.invoke(plugin)).toPath();
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new ReloadException("Cannot find the jar of " + plugin.getName(), e);
        }
    }

    private void unload(Plugin unloaded, ServerInternals internals, Optional<CommandApiInternals> commandApi)
        throws ReloadException {
        plugin.getSLF4JLogger().info("Unloading {}", unloaded.getName());
        var pluginManager = Bukkit.getPluginManager();
        pluginManager.disablePlugin(unloaded);

        var namespace = unloaded.getPluginMeta().namespace();
        internals.removeCommands(namespace);
        if (commandApi.isPresent()) {
            try {
                commandApi.get().removeCommands(namespace);
            } catch (ReflectiveOperationException e) {
                throw new ReloadException("Cannot remove the CommandAPI commands of " + unloaded.getName(), e);
            }
        }
        var knownCommands = Bukkit.getCommandMap().getKnownCommands();
        var pluginCommands = knownCommands.entrySet().stream()
            .filter(e -> belongsTo(e.getValue(), unloaded))
            .map(Map.Entry::getKey)
            .toList();
        pluginCommands.forEach(knownCommands::remove);

        unloaded.getPluginMeta().getPermissions().forEach(pluginManager::removePermission);
        internals.clearMetadata(unloaded);
        internals.forget(unloaded);
    }

    private static boolean belongsTo(Command command, Plugin plugin) {
        // Plain commands registered through the command map don't know their plugin, only their class loader does
        return command instanceof PluginIdentifiableCommand c && c.getPlugin() == plugin
            || command.getClass().getClassLoader() == plugin.getClass().getClassLoader();
    }

    private static Path replaceJar(String name, Path jar) throws ReloadException {
        var pluginsDir = Bukkit.getPluginsFolder().toPath();
        try {
            for (var old : PluginJars.jarsOf(pluginsDir, name)) {
                Files.delete(old);
            }
            var deployed = pluginsDir.resolve(jar.getFileName());
            Files.copy(jar, deployed, StandardCopyOption.REPLACE_EXISTING);
            return deployed;
        } catch (IOException e) {
            throw new ReloadException("Cannot replace the jar of " + name + ": " + e, e);
        }
    }

    private Plugin load(Path file) throws ReloadException {
        var pluginManager = Bukkit.getPluginManager();
        Plugin loaded;
        try {
            loaded = pluginManager.loadPlugin(file.toFile());
        } catch (InvalidPluginException | InvalidDescriptionException | UnknownDependencyException e) {
            throw new ReloadException("Cannot load " + file.getFileName() + ": " + e.getMessage(), e);
        }
        if (loaded == null) {
            throw new ReloadException("Cannot load " + file.getFileName());
        }
        for (var permission : loaded.getPluginMeta().getPermissions()) {
            if (pluginManager.getPermission(permission.getName()) == null) {
                pluginManager.addPermission(permission);
            }
        }
        pluginManager.enablePlugin(loaded);
        return loaded;
    }
}
