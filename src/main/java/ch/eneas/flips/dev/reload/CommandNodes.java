package ch.eneas.flips.dev.reload;

import com.mojang.brigadier.tree.CommandNode;
import lombok.experimental.UtilityClass;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;

@UtilityClass
class CommandNodes {

    /**
     * Returns the labels in the namespace, plus each label without the namespace if it is the same command. A label
     * without the namespace that belongs to another command stays.
     */
    List<String> labelsInNamespace(Collection<? extends CommandNode<?>> rootChildren, String namespace) {
        var prefix = namespace + ":";
        var byName = new HashMap<String, CommandNode<?>>();
        rootChildren.forEach(c -> byName.put(c.getName(), c));
        var labels = new ArrayList<String>();
        for (var node : rootChildren) {
            if (!node.getName().startsWith(prefix)) {
                continue;
            }
            labels.add(node.getName());
            var plain = byName.get(node.getName().substring(prefix.length()));
            if (plain != null && isSameCommand(plain, node)) {
                labels.add(plain.getName());
            }
        }
        return labels;
    }

    private boolean isSameCommand(CommandNode<?> a, CommandNode<?> b) {
        if (a.getRedirect() == b || b.getRedirect() == a) {
            return true;
        }
        if (a.getCommand() != null) {
            return a.getCommand() == b.getCommand();
        }
        var children = Collections.newSetFromMap(new IdentityHashMap<CommandNode<?>, Boolean>());
        children.addAll(a.getChildren());
        return !children.isEmpty() && children.size() == b.getChildren().size() && children.containsAll(b.getChildren());
    }

    /** Removes the labels with {@code removeCommand}, which only the server's Brigadier has. */
    void remove(CommandNode<?> root, Collection<String> labels) throws ReflectiveOperationException {
        var removeCommand = root.getClass().getMethod("removeCommand", String.class);
        for (var label : labels) {
            try {
                removeCommand.invoke(root, label);
            } catch (InvocationTargetException e) {
                throw new IllegalStateException("Could not remove the command " + label, e.getCause());
            }
        }
    }
}
