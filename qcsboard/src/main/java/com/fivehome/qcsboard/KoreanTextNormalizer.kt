package com.fivehome.qcsboard

/** Converts numeric STT output to the Hangul form used by the command model. */
object KoreanTextNormalizer {
    private val numberPattern = Regex(
        "([+-]?(?:\\d{1,3}(?:,\\d{3})+|\\d+))(?:\\.(\\d+))?(%|℃|°C|°)?(킬로미터|센티미터|밀리미터|킬로그램|퍼센트|미터|그램|리터|와트|볼트|도|번|층|호|개|명|분|초|시|년|월|일|주|대|살|평|원)?"
    )
    private val punctuationPattern = Regex("[\\p{P}\\p{S}]")
    private val whitespacePattern = Regex("\\s+")

    private val digitWords = listOf("영", "일", "이", "삼", "사", "오", "육", "칠", "팔", "구")
    private val smallUnits = listOf("", "십", "백", "천")
    private val largeUnits = listOf("", "만", "억", "조", "경", "해")

    /**
     * Remove sentence punctuation for QCS/mobile display while retaining useful
     * numeric notation such as 23.5, 1,000, 50% and 23°C.
     */
    fun forDisplay(text: String): String {
        if (text.isBlank()) return ""

        val cleaned = buildString {
            text.forEachIndexed { index, char ->
                val betweenDigits = (char == '.' || char == ',') &&
                    index > 0 && index < text.lastIndex &&
                    text[index - 1].isDigit() && text[index + 1].isDigit()
                val numericSign = (char == '-' || char == '+') &&
                    index < text.lastIndex && text[index + 1].isDigit() &&
                    (index == 0 || !text[index - 1].isLetterOrDigit())
                val numericUnitSymbol = char == '%' || char == '℃' || char == '°'
                append(
                    if (char.isLetterOrDigit() || char.isWhitespace() ||
                        betweenDigits || numericSign || numericUnitSymbol
                    ) char else ' '
                )
            }
        }
        return whitespacePattern.replace(cleaned, " ").trim()
    }

    fun normalize(text: String): String {
        if (text.isBlank()) return ""

        val numbersExpanded = numberPattern.replace(text) { match ->
            val signedInteger = match.groupValues[1]
            val fraction = match.groupValues[2]
            val symbol = match.groupValues[3]
            val unit = match.groupValues[4]
            val negative = signedInteger.startsWith("-")
            val digits = signedInteger.removePrefix("-").removePrefix("+").replace(",", "")

            val words = mutableListOf<String>()
            if (negative) words.add("마이너스")
            words.add(integerToKorean(digits))

            if (fraction.isNotEmpty()) {
                words.add("점")
                words.add(fraction.map { digitWords[it.digitToInt()] }.joinToString(" "))
            }

            when (symbol) {
                "%" -> words.add("퍼센트")
                "℃", "°C" -> words.add("도씨")
                "°" -> words.add("도")
            }
            if (unit.isNotEmpty()) words.add(unit)

            words.joinToString(" ")
        }

        val withoutPunctuation = punctuationPattern.replace(numbersExpanded, " ")
        return whitespacePattern.replace(withoutPunctuation, " ").trim()
    }

    private fun integerToKorean(rawDigits: String): String {
        val digits = rawDigits.trimStart('0').ifEmpty { "0" }
        if (digits == "0") return "영"

        val groups = mutableListOf<Int>()
        var end = digits.length
        while (end > 0) {
            val start = maxOf(0, end - 4)
            groups.add(digits.substring(start, end).toInt())
            end = start
        }

        if (groups.size > largeUnits.size) {
            return digits.map { digitWords[it.digitToInt()] }.joinToString(" ")
        }

        val result = StringBuilder()
        for (index in groups.indices.reversed()) {
            val group = groups[index]
            if (group == 0) continue
            if (result.isNotEmpty()) result.append(' ')
            if (!(group == 1 && index == 1)) {
                result.append(fourDigitGroupToKorean(group))
            }
            result.append(largeUnits[index])
        }
        return result.toString()
    }

    private fun fourDigitGroupToKorean(value: Int): String {
        val digits = value.toString().padStart(4, '0')
        val result = StringBuilder()
        for (index in digits.indices) {
            val digit = digits[index].digitToInt()
            if (digit == 0) continue
            val position = 3 - index
            if (digit != 1 || position == 0) result.append(digitWords[digit])
            result.append(smallUnits[position])
        }
        return result.toString()
    }
}