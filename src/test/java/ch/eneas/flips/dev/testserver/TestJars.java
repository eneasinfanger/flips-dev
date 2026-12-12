package ch.eneas.flips.dev.testserver;

import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@UtilityClass
class TestJars {

    /** Creates a jar with a plugin.yml for the plugin, or without one if the plugin is null. */
    Path create(Path file, String plugin, String classContent) throws IOException {
        Files.createDirectories(file.getParent());
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            if (plugin != null) {
                zip.putNextEntry(new ZipEntry("plugin.yml"));
                zip.write(("name: " + plugin + "\n").getBytes(StandardCharsets.UTF_8));
            }
            zip.putNextEntry(new ZipEntry("a/Main.class"));
            zip.write(classContent.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }
}
