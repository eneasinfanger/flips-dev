package ch.eneas.flips.dev.reload;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReloadOrderTest {

    @Test
    void of_whenNoDependents_thenOnlyPlugin() {
        // arrange
        var dependencies = Map.of("A", List.<String>of(), "B", List.<String>of());
        // act
        var order = ReloadOrder.of("A", dependencies);
        // assert
        assertThat(order.load()).containsExactly("A");
    }

    @Test
    void of_whenTransitiveDependents_thenDependenciesLoadFirst() {
        // arrange
        var dependencies = Map.of("A", List.<String>of(), "B", List.of("A"), "C", List.of("B"));
        // act
        var order = ReloadOrder.of("A", dependencies);
        // assert
        assertThat(order.load()).containsExactly("A", "B", "C");
        assertThat(order.unload()).containsExactly("C", "B", "A");
    }

    @Test
    void of_whenDependentNeedsTwoAffectedPlugins_thenLoadsItAfterBoth() {
        // arrange
        var dependencies = Map.of("A", List.<String>of(), "B", List.of("A"), "C", List.of("A", "B"));
        // act
        var order = ReloadOrder.of("A", dependencies);
        // assert
        assertThat(order.load()).containsExactly("A", "B", "C");
    }

    @Test
    void of_whenUnrelatedPlugins_thenLeavesThemOut() {
        // arrange
        var dependencies = Map.of("A", List.<String>of(), "B", List.of("A"), "X", List.<String>of(), "Y", List.of("X"));
        // act
        var order = ReloadOrder.of("A", dependencies);
        // assert
        assertThat(order.load()).containsExactly("A", "B");
    }

    @Test
    void of_whenPluginDependsOnOthers_thenLeavesItsDependenciesOut() {
        // arrange
        var dependencies = Map.of("A", List.of("Lib"), "Lib", List.<String>of());
        // act
        var order = ReloadOrder.of("A", dependencies);
        // assert
        assertThat(order.load()).containsExactly("A");
    }

    @Test
    void of_whenCycle_thenThrows() {
        // arrange
        var dependencies = Map.of("A", List.of("B"), "B", List.of("A"));
        // act / assert
        assertThatThrownBy(() -> ReloadOrder.of("A", dependencies)).isInstanceOf(IllegalStateException.class);
    }
}
