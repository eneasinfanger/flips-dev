package ch.eneas.flips.dev.common;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LinkResultTest {

    @Test
    void parse_whenOkWithJars_thenJars() {
        // arrange
        var jar = Path.of("target", "Fun.jar").toAbsolutePath();
        var lines = LinkResult.ok(List.of(jar)).lines();
        // act
        var result = LinkResult.parse(lines);
        // assert
        assertThat(result.ok()).isTrue();
        assertThat(result.jars()).containsExactly(jar);
    }

    @Test
    void parse_whenFailed_thenMessages() {
        // arrange
        var lines = LinkResult.failed("Build failed").lines();
        // act
        var result = LinkResult.parse(lines);
        // assert
        assertThat(result.ok()).isFalse();
        assertThat(result.messages()).containsExactly("Build failed");
        assertThat(result.jars()).isEmpty();
    }

    @Test
    void parse_whenEmpty_thenFailed() {
        // arrange
        List<String> lines = List.of();
        // act
        var result = LinkResult.parse(lines);
        // assert
        assertThat(result.ok()).isFalse();
    }
}
