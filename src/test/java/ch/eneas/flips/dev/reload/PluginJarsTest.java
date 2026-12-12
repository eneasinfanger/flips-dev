package ch.eneas.flips.dev.reload;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PluginJarsTest {

    @Test
    void parseName_whenPlain_thenName() {
        // arrange
        var descriptor = "main: a.B\nname: FlipsFun\nversion: '1.0'\n";
        // act
        var name = PluginJars.parseName(descriptor);
        // assert
        assertThat(name).contains("FlipsFun");
    }

    @Test
    void parseName_whenQuotedWithComment_thenName() {
        // arrange
        var descriptor = "name: 'FlipsFun' # the name\n";
        // act
        var name = PluginJars.parseName(descriptor);
        // assert
        assertThat(name).contains("FlipsFun");
    }

    @Test
    void parseName_whenOnlyNestedName_thenEmpty() {
        // arrange
        var descriptor = "commands:\n  fly:\n    name: fly\n";
        // act
        var name = PluginJars.parseName(descriptor);
        // assert
        assertThat(name).isEmpty();
    }
}
