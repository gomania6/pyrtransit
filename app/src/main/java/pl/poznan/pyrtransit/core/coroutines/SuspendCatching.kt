package pl.poznan.pyrtransit.core.coroutines

import kotlinx.coroutines.CancellationException

/**
 * Безопасный аналог [runCatching] для suspend-блоков: всегда пробрасывает [CancellationException],
 * не нарушая структурированную конкурентность корутин.
 */
inline fun <T> suspendRunCatching(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Throwable) {
        Result.failure(error)
    }
