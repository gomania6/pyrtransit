package pl.poznan.pyrtransit.testsupport

/** Вспомогательный перевод `(час, минута, секунда)` в секунды от начала суток для юнит-тестов. */
internal fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s
