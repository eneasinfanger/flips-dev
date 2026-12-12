package ch.eneas.flips.dev.reload;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CommandNodesTest {

    private static LiteralCommandNode<Object> copy(String name, CommandNode<Object> node) {
        var builder = LiteralArgumentBuilder.literal(name).executes(node.getCommand());
        node.getChildren().forEach(builder::then);
        return builder.build();
    }

    @Test
    void labelsInNamespace_whenCopyWithSameCommand_thenIncludesPlainLabel() {
        // arrange
        Command<Object> command = c -> 1;
        var plain = LiteralArgumentBuilder.literal("fly").executes(command).build();
        var namespaced = copy("fun:fly", plain);
        // act
        var labels = CommandNodes.labelsInNamespace(List.of(plain, namespaced), "fun");
        // assert
        assertThat(labels).containsExactlyInAnyOrder("fun:fly", "fly");
    }

    @Test
    void labelsInNamespace_whenOnlyChildren_thenComparesChildren() {
        // arrange
        var plain = LiteralArgumentBuilder.literal("dev")
            .then(LiteralArgumentBuilder.literal("restart").executes(c -> 1))
            .build();
        var namespaced = copy("flipsdev:dev", plain);
        // act
        var labels = CommandNodes.labelsInNamespace(List.of(plain, namespaced), "flipsdev");
        // assert
        assertThat(labels).containsExactlyInAnyOrder("flipsdev:dev", "dev");
    }

    @Test
    void labelsInNamespace_whenPlainLabelIsOtherCommand_thenKeepsIt() {
        // arrange
        var plain = LiteralArgumentBuilder.literal("fly").executes(c -> 1).build();
        var namespaced = LiteralArgumentBuilder.literal("fun:fly").executes(c -> 2).build();
        // act
        var labels = CommandNodes.labelsInNamespace(List.of(plain, namespaced), "fun");
        // assert
        assertThat(labels).containsExactly("fun:fly");
    }

    @Test
    void labelsInNamespace_whenRedirect_thenIncludesPlainLabel() {
        // arrange
        var namespaced = LiteralArgumentBuilder.literal("fun:heal").executes(c -> 1).build();
        var plain = LiteralArgumentBuilder.literal("heal").redirect(namespaced).build();
        // act
        var labels = CommandNodes.labelsInNamespace(List.of(plain, namespaced), "fun");
        // assert
        assertThat(labels).containsExactlyInAnyOrder("fun:heal", "heal");
    }

    @Test
    void labelsInNamespace_whenOtherNamespace_thenEmpty() {
        // arrange
        var command = LiteralArgumentBuilder.literal("other:fly").executes(c -> 1).build();
        // act
        var labels = CommandNodes.labelsInNamespace(List.of(command), "fun");
        // assert
        assertThat(labels).isEmpty();
    }
}
