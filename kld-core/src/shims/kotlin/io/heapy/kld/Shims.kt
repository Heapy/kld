@file:JvmName("Shims")
@file:Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")

package io.heapy.kld

// Only the Code attribute is transplanted. No references to the containing file may escape.
fun checkRadix(radix: Int): Int {
    if (radix < Character.MIN_RADIX || radix > Character.MAX_RADIX) {
        throw IllegalArgumentException("radix $radix was not in valid range 2..36")
    }
    return radix
}

// Explicit platform types select the JVM member instead of Kotlin's platform-dispatch extension.
fun addSuppressed(cause: java.lang.Throwable, secondary: Throwable) {
    val primary: Any = cause
    if (primary !== secondary) cause.addSuppressed(secondary)
}
