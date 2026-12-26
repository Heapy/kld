package io.heapy.kld;

// Each method must be self-contained. Only its Code attribute is transplanted.
final class Shims {
    static int checkRadix(int radix) {
        if (radix < Character.MIN_RADIX || radix > Character.MAX_RADIX) {
            throw new IllegalArgumentException("radix " + radix + " was not in valid range 2..36");
        }
        return radix;
    }

    static void addSuppressed(Throwable cause, Throwable secondary) {
        if (cause != secondary) cause.addSuppressed(secondary);
    }
}
