package pl.poznan.pyrtransit.core.logging

import android.util.Log
import pl.poznan.pyrtransit.BuildConfig

/**
 * Единая обёртка над [android.util.Log], безопасная для локальных JVM-тестов
 * (где методы android.util.Log не замоканы) и отключающая debug-логи в release.
 */
object AppLog {
    fun d(tag: String, message: String) {
        if (!BuildConfig.DEBUG) return
        try {
            Log.d(tag, message)
        } catch (_: RuntimeException) {
        }
    }

    fun i(tag: String, message: String) {
        try {
            Log.i(tag, message)
        } catch (_: RuntimeException) {
        }
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        try {
            if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        } catch (_: RuntimeException) {
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        try {
            if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
        } catch (_: RuntimeException) {
        }
    }
}
