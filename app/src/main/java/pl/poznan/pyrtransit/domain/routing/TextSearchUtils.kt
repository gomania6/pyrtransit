package pl.poznan.pyrtransit.domain.routing

import java.text.Normalizer
import java.util.Locale

/**
 * Утилита нормализации польских/европейских диакритических символов и нечёткого поиска остановок.
 * Позволяет искать «Górczyn» по запросу «gorczyn», «Dębiec» по «debiec», «Łazarz» по «lazarz»,
 * «Źródło» по «zrodlo», «Św. Marcin» по «sw marcin», а также допускает мелкие опечатки.
 */
object TextSearchUtils {

    private val DIACRITIC_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    /**
     * Чистая функция нормализации польских диакритических знаков для индексации и сравнения поисковых запросов:
     * - приведение к нижнему регистру (`Locale.ROOT`), тримминг и схлопывание лишних пробелов;
     * - замена польских букв на базовые ASCII-аналоги:
     *   `ą -> a`, `ć -> c`, `ę -> e`, `ł -> l`, `ń -> n`, `ó -> o`, `ś -> s`, `ź -> z`, `ż -> z`.
     * Оригинальные названия остановок при отображении в UI не изменяются.
     */
    fun normalizePolishQuery(text: String): String {
        if (text.isBlank()) return ""
        val sb = StringBuilder(text.length)
        for (ch in text.trim().lowercase(Locale.ROOT)) {
            when (ch) {
                'ą' -> sb.append('a')
                'ć' -> sb.append('c')
                'ę' -> sb.append('e')
                'ł' -> sb.append('l')
                'ń' -> sb.append('n')
                'ó' -> sb.append('o')
                'ś' -> sb.append('s')
                'ź', 'ż' -> sb.append('z')
                else -> sb.append(ch)
            }
        }
        return MULTI_SPACE_REGEX.replace(sb.toString(), " ").trim()
    }

    private val POLISH_TOKEN_SYNONYMS: Map<String, List<String>> = mapOf(
        "sw" to listOf("sw", "swiety", "swieta", "swietego", "swietej"),
        "swiety" to listOf("swiety", "sw"),
        "swieta" to listOf("swieta", "sw"),
        "swietego" to listOf("swietego", "sw"),
        "swietej" to listOf("swietej", "sw"),
        "al" to listOf("al", "aleja", "aleje", "alej"),
        "aleja" to listOf("aleja", "al"),
        "aleje" to listOf("aleje", "al"),
        "os" to listOf("os", "osiedle"),
        "osiedle" to listOf("osiedle", "os"),
        "pl" to listOf("pl", "plac"),
        "plac" to listOf("plac", "pl"),
        "ul" to listOf("ul", "ulica"),
        "ulica" to listOf("ulica", "ul"),
        "gen" to listOf("gen", "generala"),
        "generala" to listOf("generala", "gen"),
        "ks" to listOf("ks", "ksiedza"),
        "ksiedza" to listOf("ksiedza", "ks"),
        "marsz" to listOf("marsz", "marszalka"),
        "marszalka" to listOf("marszalka", "marsz"),
        "rtm" to listOf("rtm", "rotmistrza"),
        "rotmistrza" to listOf("rotmistrza", "rtm"),
        "abp" to listOf("abp", "arcybiskupa"),
        "arcybiskupa" to listOf("arcybiskupa", "abp"),
        "bp" to listOf("bp", "biskupa"),
        "biskupa" to listOf("biskupa", "bp"),
        "kard" to listOf("kard", "kardynala"),
        "kardynala" to listOf("kardynala", "kard"),
        "prof" to listOf("prof", "profesora"),
        "profesora" to listOf("profesora", "prof")
    )

    fun expandTokenVariants(token: String): List<String> {
        val folded = foldDiacritics(token)
        if (folded.isEmpty()) return emptyList()
        return POLISH_TOKEN_SYNONYMS[folded] ?: listOf(folded)
    }

    fun foldDiacritics(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase(Locale.ROOT)) {
            when (ch) {
                'ł' -> sb.append('l')
                'ą' -> sb.append('a')
                'ć' -> sb.append('c')
                'ę' -> sb.append('e')
                'ń' -> sb.append('n')
                'ó' -> sb.append('o')
                'ś' -> sb.append('s')
                'ź', 'ż' -> sb.append('z')
                'ß' -> sb.append("ss")
                'ä' -> sb.append('a')
                'ö' -> sb.append('o')
                'ü' -> sb.append('u')
                else -> sb.append(ch)
            }
        }
        val normalized = Normalizer.normalize(sb.toString(), Normalizer.Form.NFD)
        return DIACRITIC_REGEX.replace(normalized, "").trim()
    }

    fun tokenize(folded: String): List<String> =
        NON_ALNUM_REGEX.split(folded).filter { it.isNotEmpty() }

    /**
     * Возвращает оценку совпадения (чем больше, тем релевантнее), или `0` если совпадения нет.
     */
    fun matchScore(rawQuery: String, candidateName: String, candidateCode: String = ""): Int {
        val foldedQuery = foldDiacritics(rawQuery)
        if (foldedQuery.isEmpty()) return 1

        val foldedName = foldDiacritics(candidateName)
        val foldedCode = foldDiacritics(candidateCode)

        // 1. Точное совпадение
        if (foldedName == foldedQuery || (foldedCode.isNotEmpty() && foldedCode == foldedQuery)) {
            return 1000
        }
        // 2. Название начинается с запроса
        if (foldedName.startsWith(foldedQuery)) {
            return 850 - (foldedName.length - foldedQuery.length).coerceAtMost(200)
        }
        // 3. Прямое вхождение подстроки
        val subIdx = foldedName.indexOf(foldedQuery)
        if (subIdx >= 0) {
            val wordBoundaryBonus = if (subIdx == 0 || !foldedName[subIdx - 1].isLetterOrDigit()) 80 else 0
            return 650 + wordBoundaryBonus - subIdx.coerceAtMost(100)
        }
        if (foldedCode.isNotEmpty() && foldedCode.contains(foldedQuery)) {
            return 600
        }

        // 4. Пословное совпадение (в любом порядке + допуск 1 опечатки для слов >= 4 символов)
        val queryTokens = tokenize(foldedQuery)
        val nameTokens = tokenize(foldedName)
        if (queryTokens.isEmpty() || nameTokens.isEmpty()) return 0

        var totalTokenScore = 0
        for (qTok in queryTokens) {
            val qVariants = expandTokenVariants(qTok)
            var bestTokScore = 0
            for (nTok in nameTokens) {
                for (qVar in qVariants) {
                    val isAlias = qVar != qTok
                    val score = when {
                        nTok == qVar -> if (isAlias) 140 else 150
                        nTok.startsWith(qVar) -> if (isAlias) 115 else 125
                        nTok.contains(qVar) -> if (isAlias) 85 else 95
                        !isAlias && qVar.length >= 4 && isWithinEditDistanceOne(qVar, nTok.take(qVar.length + 1)) -> 70
                        !isAlias && qVar.length >= 4 && isWithinEditDistanceOne(qVar, nTok) -> 65
                        else -> 0
                    }
                    if (score > bestTokScore) bestTokScore = score
                }
            }
            if (bestTokScore == 0) return 0
            totalTokenScore += bestTokScore
        }

        return 300 + totalTokenScore / queryTokens.size
    }

    /**
     * Быстрая проверка расстояния Левенштейна <= 1 (1 вставка, удаление или замена).
     */
    private fun isWithinEditDistanceOne(a: String, b: String): Boolean {
        val lenA = a.length
        val lenB = b.length
        if (kotlin.math.abs(lenA - lenB) > 1) return false

        var i = 0
        var j = 0
        var edits = 0
        while (i < lenA && j < lenB) {
            if (a[i] == b[j]) {
                i++
                j++
            } else {
                edits++
                if (edits > 1) return false
                when {
                    lenA > lenB -> i++
                    lenB > lenA -> j++
                    else -> {
                        i++
                        j++
                    }
                }
            }
        }
        if (i < lenA || j < lenB) edits++
        return edits <= 1
    }
}
