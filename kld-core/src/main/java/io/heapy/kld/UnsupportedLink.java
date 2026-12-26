package io.heapy.kld;

/** A dependency that cannot be made standalone. Invalid inputs and verifier failures stay fatal. */
public final class UnsupportedLink extends IllegalArgumentException {
    UnsupportedLink(String message) { super(message); }
    UnsupportedLink(String message, Throwable cause) { super(message, cause); }
}
