package dev.logros.core.log

import dev.logros.core.ffi.LogConfig
import dev.logros.core.ffi.LogLevel
import dev.logros.core.ffi.beginSession as ffiBeginSession
import dev.logros.core.ffi.endSession as ffiEndSession
import dev.logros.core.ffi.flushLogs
import dev.logros.core.ffi.initLogging
import dev.logros.core.ffi.logDir
import dev.logros.core.ffi.logEvent
import dev.logros.core.ffi.redactLogText
import dev.logros.core.ffi.setLogLevel
import kotlin.concurrent.Volatile

/**
 * Fachada de registros común (KMP) sobre las funciones UniFFI del core en Rust.
 * Ninguna operación propaga excepciones: el registro nunca debe impedir arrancar o cerrar la app.
 */
object AppLog {
    const val LEVEL_SETTING_KEY = "log.level"
    const val LEVEL_DEBUG = "debug"
    const val LEVEL_INFO = "info"
    private const val DEFAULT_MAX_FILES = 7u

    @Volatile
    var mirror: ((level: String, origin: String, message: String) -> Unit)? = null

    val dir: String?
        get() = runCatching { logDir() }.getOrNull()

    fun isVerboseLevel(value: String?): Boolean = value == LEVEL_DEBUG

    fun levelSettingValue(verbose: Boolean): String = if (verbose) LEVEL_DEBUG else LEVEL_INFO

    fun init(dir: String, platformTag: String): Boolean = runCatching {
        initLogging(
            LogConfig(
                dir = dir,
                level = LogLevel.INFO,
                maxFiles = DEFAULT_MAX_FILES,
                platformTag = platformTag,
                alsoStderr = false,
            ),
        )
    }.getOrDefault(false)

    fun info(origin: String, message: String) {
        emit(LogLevel.INFO, "INFO", origin, message)
    }

    fun warn(origin: String, message: String) {
        emit(LogLevel.WARN, "WARN", origin, message)
    }

    fun error(origin: String, message: String, error: Throwable? = null) {
        val formatted = if (error == null) {
            message
        } else {
            val summary = "${error::class.simpleName}: ${error.message}"
            val trace = runCatching { error.stackTraceToString() }.getOrDefault("")
            if (trace.isBlank()) "$message — $summary" else "$message — $summary\n$trace"
        }
        emit(LogLevel.ERROR, "ERROR", origin, formatted)
    }

    fun setVerbose(verbose: Boolean) {
        runCatching {
            setLogLevel(if (verbose) LogLevel.DEBUG else LogLevel.INFO)
        }
    }

    fun flush() {
        runCatching { flushLogs() }
    }

    fun beginSession(): Boolean = runCatching { ffiBeginSession() }.getOrDefault(false)

    fun endSession() {
        runCatching { ffiEndSession() }
    }

    private fun emit(level: LogLevel, label: String, origin: String, message: String) {
        runCatching { logEvent(level, origin, message) }
        val sink = mirror ?: return
        val safe = runCatching { redactLogText(message) }.getOrNull() ?: return
        runCatching { sink.invoke(label, origin, safe) }
    }
}
