package ch.eneas.flips.dev.common;

import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * The files and properties through which the plugin and the test server launcher talk to each other.
 */
@UtilityClass
public class Link {
    /** The request the plugin writes into the server directory, e.g. {@code build <plugin>}. */
    public final String REQUEST_FILE = ".server-request";
    /** The launcher's answer to a request, see {@link LinkResult}. */
    public final String RESULT_FILE = ".server-result";
    /** The system property with the comma-separated names of the plugin projects. */
    public final String PLUGINS_PROPERTY = "testserver.plugins";

    /**
     * Writes the file through a temporary file, so the other side never reads a partly written file.
     */
    public void write(Path file, List<String> lines) throws IOException {
        var temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(temp, lines);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
