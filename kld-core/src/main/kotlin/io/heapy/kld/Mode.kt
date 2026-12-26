package io.heapy.kld

import java.io.IOException
import java.util.Locale
import java.util.function.Consumer

/** Only dependency findings may be downgraded. File and verification errors stay fatal. */
class UnsupportedLink @JvmOverloads internal constructor(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)

class Mode private constructor(private val warn: Boolean) {
    companion object {
        @JvmField val ERROR = Mode(false)
        @JvmField val WARN = Mode(true)

        @JvmStatic
        fun parse(value: String): Mode = when (value.lowercase(Locale.ROOT)) {
            "error" -> ERROR
            "warn" -> WARN
            else -> throw IllegalArgumentException("Invalid KLD mode '$value'. Choose error or warn.")
        }
    }

    fun interface Audit {
        @Throws(IOException::class)
        fun run()
    }

    @Throws(IOException::class)
    fun check(audit: Audit, warning: Consumer<String>) {
        try {
            audit.run()
        } catch (blocker: UnsupportedLink) {
            if (!warn) throw blocker
            warning.accept("KLD warning: ${blocker.message} Standalone check failed.")
        }
    }
}
