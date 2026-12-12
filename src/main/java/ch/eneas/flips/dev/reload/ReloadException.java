package ch.eneas.flips.dev.reload;

/**
 * A hot reload was refused or failed.
 */
public class ReloadException extends Exception {

    ReloadException(String message) {
        super(message);
    }

    ReloadException(String message, Throwable cause) {
        super(message, cause);
    }
}
