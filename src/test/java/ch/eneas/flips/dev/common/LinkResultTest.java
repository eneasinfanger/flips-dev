package ch.eneas.flips.dev.common;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LinkResultTest {

    @Test
    void parse_whenBuilt_thenJarsAndBuildTime() {
        // arrange
        var jar = Path.of("target", "Fun.jar").toAbsolutePath();
        var lines = LinkResult.built(List.of(jar), "4.2 s").lines();
        // act
        var result = LinkResult.parse(lines);
        // assert
        assertThat(result.ok()).isTrue();
        assertThat(result.jars()).containsExactly(jar);
        assertThat(result.buildTime()).contains("4.2 s");
    }

    @Test
    void parse_whenNothingBuilt_thenNoJarsAndNoBuildTime() {
        // arrange
        var lines = LinkResult.succeeded().lines();
        // act
        var result = LinkResult.parse(lines);
        // assert
        assertThat(result.ok()).isTrue();
        assertThat(result.jars()).isEmpty();
        assertThat(result.buildTime()).isEmpty();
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
