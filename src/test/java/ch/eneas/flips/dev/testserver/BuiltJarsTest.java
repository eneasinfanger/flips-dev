package ch.eneas.flips.dev.testserver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class BuiltJarsTest {
    @TempDir
    Path dir;

    @Test
    void of_whenShadedAndOriginal_thenShaded() throws IOException {
        // arrange
        var shaded = TestJars.create(dir.resolve("Fun-1.0.jar"), "Fun", "a");
        TestJars.create(dir.resolve("original-Fun-1.0.jar"), "Fun", "a");
        // act
        var jars = BuiltJars.of(dir);
        // assert
        assertThat(jars).containsExactly(shaded);
    }

    @Test
    void of_whenShadowAllJar_thenOnlyAllJar() throws IOException {
        // arrange
        TestJars.create(dir.resolve("Fun-1.0.jar"), "Fun", "a");
        var all = TestJars.create(dir.resolve("Fun-1.0-all.jar"), "Fun", "a");
        // act
        var jars = BuiltJars.of(dir);
        // assert
        assertThat(jars).containsExactly(all);
    }

    @Test
    void of_whenSourcesJavadocAndDevJars_thenOnlyMainJar() throws IOException {
        // arrange
        var main = TestJars.create(dir.resolve("Fun-1.0.jar"), "Fun", "a");
        TestJars.create(dir.resolve("Fun-1.0-sources.jar"), "Fun", "a");
        TestJars.create(dir.resolve("Fun-1.0-javadoc.jar"), "Fun", "a");
        TestJars.create(dir.resolve("Fun-1.0-dev.jar"), "Fun", "a");
        TestJars.create(dir.resolve("Fun-1.0-dev-all.jar"), "Fun", "a");
        // act
        var jars = BuiltJars.of(dir);
        // assert
        assertThat(jars).containsExactly(main);
    }

    @Test
    void of_whenJarWithoutDescriptor_thenSkipped() throws IOException {
        // arrange
        TestJars.create(dir.resolve("lib.jar"), null, "a");
        // act
        var jars = BuiltJars.of(dir);
        // assert
        assertThat(jars).isEmpty();
    }

    @Test
    void sameContent_whenOnlyTimestampsDiffer_thenTrue() throws IOException {
        // arrange
        var a = TestJars.create(dir.resolve("a.jar"), "Fun", "class");
        var b = TestJars.create(dir.resolve("b.jar"), "Fun", "class");
        Files.setLastModifiedTime(b, FileTime.from(Instant.parse("2020-01-01T00:00:00Z")));
        // act
        var same = BuiltJars.sameContent(a, b);
        // assert
        assertThat(same).isTrue();
    }

    @Test
    void sameContent_whenClassDiffers_thenFalse() throws IOException {
        // arrange
        var a = TestJars.create(dir.resolve("a.jar"), "Fun", "class");
        var b = TestJars.create(dir.resolve("b.jar"), "Fun", "changed class");
        // act
        var same = BuiltJars.sameContent(a, b);
        // assert
        assertThat(same).isFalse();
    }
}
