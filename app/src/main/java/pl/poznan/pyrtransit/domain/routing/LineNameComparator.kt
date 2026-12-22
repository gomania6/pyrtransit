package pl.poznan.pyrtransit.domain.routing

import java.util.Locale

/** Естественная сортировка номеров линий транспорта (числовые по возрастанию, затем буквенные). */
object LineNameComparator : Comparator<String> {

    private val LEADING_DIGITS_REGEX = Regex("^(\\d+)(.*)$")

    override fun compare(a: String, b: String): Int {
        val trimmedA = a.trim()
        val trimmedB = b.trim()
        val matchA = LEADING_DIGITS_REGEX.matchEntire(trimmedA)
        val matchB = LEADING_DIGITS_REGEX.matchEntire(trimmedB)
        return when {
            matchA != null && matchB != null -> {
                val numCmp = (matchA.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE)
                    .compareTo(matchB.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE)
                if (numCmp != 0) numCmp else matchA.groupValues[2].compareTo(matchB.groupValues[2], ignoreCase = true)
            }
            matchA != null -> -1
            matchB != null -> 1
            else -> trimmedA.lowercase(Locale.ROOT).compareTo(trimmedB.lowercase(Locale.ROOT))
        }
    }

    fun sortKey(name: String): Int {
        val digits = name.takeWhile { it.isDigit() }
        return digits.toIntOrNull() ?: Int.MAX_VALUE
    }
}
