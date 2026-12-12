package ch.eneas.flips.dev.reload;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A plugin and every plugin that depends on it, directly or transitively, in the order to load them.
 */
record ReloadOrder(List<String> load) {

    List<String> unload() {
        return load.reversed();
    }

    /**
     * @param dependencies the dependencies and soft dependencies of every loaded plugin
     * @throws IllegalStateException if the affected plugins depend on each other in a cycle
     */
    static ReloadOrder of(String plugin, Map<String, ? extends Collection<String>> dependencies) {
        var affected = new LinkedHashSet<String>();
        affected.add(plugin);
        var changed = true;
        while (changed) {
            changed = false;
            for (var entry : dependencies.entrySet()) {
                if (!affected.contains(entry.getKey()) && entry.getValue().stream().anyMatch(affected::contains)) {
                    affected.add(entry.getKey());
                    changed = true;
                }
            }
        }
        var load = new ArrayList<String>();
        for (var name : affected) {
            visit(name, affected, dependencies, new HashSet<>(), load);
        }
        return new ReloadOrder(List.copyOf(load));
    }

    private static void visit(String name, Set<String> affected, Map<String, ? extends Collection<String>> dependencies,
                              Set<String> visiting, List<String> load) {
        if (load.contains(name)) {
            return;
        }
        if (!visiting.add(name)) {
            throw new IllegalStateException("The plugins " + visiting + " depend on each other in a cycle");
        }
        Collection<String> direct = dependencies.get(name);
        for (var dependency : direct == null ? List.<String>of() : direct) {
            if (affected.contains(dependency)) {
                visit(dependency, affected, dependencies, visiting, load);
            }
        }
        visiting.remove(name);
        load.add(name);
    }
}
