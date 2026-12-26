package io.heapy.kld;

import java.io.IOException;
import java.util.function.Consumer;

/** Policy for an audit. Artifact production always requires successful verification. */
public enum Mode {
    ERROR, WARN;

    public static Mode parse(String value) {
        return switch (value.toLowerCase(java.util.Locale.ROOT)) {
            case "error" -> ERROR;
            case "warn" -> WARN;
            default -> throw new IllegalArgumentException("Invalid KLD mode '" + value + "'. Choose error or warn.");
        };
    }

    @FunctionalInterface
    public interface Audit {
        void run() throws IOException;
    }

    public void check(Audit audit, Consumer<String> warning) throws IOException {
        try {
            audit.run();
        } catch (UnsupportedLink blocker) {
            if (this == ERROR) throw blocker;
            warning.accept("KLD warning: " + blocker.getMessage() + " Standalone check failed.");
        }
    }
}
