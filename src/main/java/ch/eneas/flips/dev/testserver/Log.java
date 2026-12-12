package ch.eneas.flips.dev.testserver;

import lombok.experimental.UtilityClass;

@UtilityClass
class Log {

    void info(String message) {
        IO.println("[TestServer] " + message);
    }
}
