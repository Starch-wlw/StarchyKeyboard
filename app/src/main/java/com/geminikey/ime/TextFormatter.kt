package com.geminikey.ime

/**
 * Cleans LaTeX and Markdown syntax out of AI responses so math and notes
 * render as readable plain text inside phone keyboards and messages.
 */
object TextFormatter {

    private const val MAX_BALANCED_PASSES = 6

    private val CODE_FENCE_LINE = Regex("""(?m)^[ \t]*```[a-zA-Z0-9_+-]*[ \t]*(?:\n|$)""")
    private val INLINE_BACKTICK = Regex("""`([^`\n]+)`""")
    private val DISPLAY_DOLLAR = Regex("""(?s)\$\$(.+?)\$\$""")
    private val DISPLAY_BRACKET = Regex("""(?s)\\\[(.+?)\\\]""")
    private val INLINE_PAREN = Regex("""(?s)\\\((.+?)\\\)""")
    private val INLINE_DOLLAR = Regex("""(?<!\\)\$(?!\s)([^$\n]*?\S|\S)\$(?![0-9])""")

    private val ENV_TAG = Regex("""\\(?:begin|end)\{[^}]+\}""")
    private val LEFT_RIGHT = Regex("""\\(?:left|right)(?=[^A-Za-z])""")
    private val DEGREE_EXP = Regex("""\^\{\\circ\}|\^\\circ(?![A-Za-z])""")
    private val WORD_CMD = Regex("""\\([A-Za-z]+)""")

    private val TRAILING_NEWLINE_SLASH = Regex("""\\\\(?=[ \t]*(?:\n|$))""")
    private val REMAINING_DOUBLE_SLASH = Regex("""\\\\[ \t]*""")
    private val SPACE_MODIFIERS = Regex("""\\[,;:]""")
    private val THIN_NEGATIVE_SPACE = Regex("""\\!""")

    private val BARE_POW_2 = Regex("""([A-Za-z0-9)\]])\^2(?![0-9])""")
    private val BARE_POW_3 = Regex("""([A-Za-z0-9)\]])\^3(?![0-9])""")

    private val MD_HEADING = Regex("""(?m)^[ \t]*#{1,6}[ \t]+""")
    private val MD_HRULE = Regex("""(?m)^[ \t]*([-*_]){3,}[ \t]*$""")
    private val MD_BULLET = Regex("""(?m)^([ \t]*)[\*\-][ \t]+""")
    private val MD_BOLD_ITALIC = Regex("""\*\*\*(?!\s)([^*\n]+?)(?<!\s)\*\*\*""")
    private val MD_BOLD = Regex("""\*\*(?!\s)([^*\n]+?)(?<!\s)\*\*""")
    private val MD_UNDER_BOLD = Regex("""__(?!\s)([^_\n]+?)(?<!\s)__""")
    private val MD_ITALIC = Regex("""(?<!\*)\*(?!\s)([^*\n]+?)(?<!\s)\*(?!\*)""")
    private val MULTI_BULLET_SPACE = Regex("""•[ \t]{2,}""")
    private val TRAILING_LINE_SPACE = Regex("""(?m)[ \t]+$""")
    private val EXCESS_NEWLINES = Regex("""\n{3,}""")

    private val SIMPLE_ATOM = Regex("""^[A-Za-z0-9.]+$""")

    private val FRAC_COMMANDS = setOf("frac", "dfrac", "tfrac", "cfrac")
    private val UNWRAP_COMMANDS = setOf(
        "text", "textrm", "textbf", "textit",
        "mathrm", "mathbf", "mathit", "mathsf", "mathtt", "mathcal", "mathbb",
        "operatorname", "boxed", "overline", "underline", "hat", "vec", "bar"
    )

    private val SYMBOL_MAP = mapOf(
        "times" to "×",
        "cdot" to "×",
        "div" to "÷",
        "pm" to "±",
        "mp" to "∓",
        "leq" to "≤",
        "le" to "≤",
        "geq" to "≥",
        "ge" to "≥",
        "neq" to "≠",
        "ne" to "≠",
        "approx" to "≈",
        "equiv" to "≡",
        "sim" to "~",
        "infty" to "∞",
        "pi" to "π",
        "theta" to "θ",
        "alpha" to "α",
        "beta" to "β",
        "gamma" to "γ",
        "delta" to "δ",
        "Delta" to "Δ",
        "epsilon" to "ε",
        "varepsilon" to "ε",
        "lambda" to "λ",
        "mu" to "μ",
        "sigma" to "σ",
        "Sigma" to "Σ",
        "omega" to "ω",
        "Omega" to "Ω",
        "phi" to "φ",
        "varphi" to "φ",
        "circ" to "°",
        "degree" to "°",
        "longrightarrow" to "→",
        "rightarrow" to "→",
        "to" to "→",
        "leftarrow" to "←",
        "gets" to "←",
        "leftrightarrow" to "↔",
        "Rightarrow" to "⇒",
        "implies" to "⇒",
        "Leftrightarrow" to "⇔",
        "iff" to "⇔",
        "therefore" to "∴",
        "because" to "∵",
        "in" to "∈",
        "notin" to "∉",
        "subset" to "⊂",
        "subseteq" to "⊆",
        "cup" to "∪",
        "cap" to "∩",
        "emptyset" to "∅",
        "varnothing" to "∅",
        "angle" to "∠",
        "triangle" to "△",
        "perp" to "⊥",
        "parallel" to "∥",
        "ldots" to "...",
        "cdots" to "...",
        "dots" to "...",
        "qquad" to " ",
        "quad" to " "
    )

    private val SUPERSCRIPT_MAP = mapOf(
        '0' to '⁰',
        '1' to '¹',
        '2' to '²',
        '3' to '³',
        '4' to '⁴',
        '5' to '⁵',
        '6' to '⁶',
        '7' to '⁷',
        '8' to '⁸',
        '9' to '⁹',
        '+' to '⁺',
        '-' to '⁻',
        'n' to 'ⁿ',
        'i' to 'ⁱ',
        '(' to '⁽',
        ')' to '⁾'
    )

    private val SUBSCRIPT_MAP = mapOf(
        '0' to '₀',
        '1' to '₁',
        '2' to '₂',
        '3' to '₃',
        '4' to '₄',
        '5' to '₅',
        '6' to '₆',
        '7' to '₇',
        '8' to '₈',
        '9' to '₉'
    )

    fun cleanAiOutput(raw: String): String {
        if (raw.isEmpty()) return ""

        // 1. Normalize line endings
        var s = raw.replace("\r\n", "\n").replace('\r', '\n')

        // 2. Remove Markdown code fences and inline backticks
        s = CODE_FENCE_LINE.replace(s, "")
        s = INLINE_BACKTICK.replace(s) { it.groupValues[1] }

        // 3. Unwrap LaTeX math delimiters while preserving currency like $50 or $10-$20
        s = DISPLAY_DOLLAR.replace(s) { it.groupValues[1] }
        s = DISPLAY_BRACKET.replace(s) { it.groupValues[1] }
        s = INLINE_PAREN.replace(s) { it.groupValues[1] }
        s = INLINE_DOLLAR.replace(s) { it.groupValues[1] }

        // 4. Balanced-brace LaTeX commands (\frac, \sqrt, \text, \boxed, ...)
        for (pass in 0 until MAX_BALANCED_PASSES) {
            val next = rewriteLatexCommandsPass(s)
            if (next == s) break
            s = next
        }

        // 5. LaTeX environment tags, modifiers, symbols, exponents & subscripts
        s = ENV_TAG.replace(s, "")
        s = s.replace("\\left.", "").replace("\\right.", "")
        s = LEFT_RIGHT.replace(s, "")
        s = DEGREE_EXP.replace(s, "°")

        // Handle double-backslash line breaks before single-backslash escapes
        s = TRAILING_NEWLINE_SLASH.replace(s, "")
        s = REMAINING_DOUBLE_SLASH.replace(s, "\n")

        s = SPACE_MODIFIERS.replace(s, " ")
        s = THIN_NEGATIVE_SPACE.replace(s, "")
        s = s.replace("\\{", "{")
            .replace("\\}", "}")
            .replace("\\|", "|")
            .replace("\\%", "%")
            .replace("\\$", "$")
            .replace("\\_", "_")

        s = WORD_CMD.replace(s) { mr ->
            SYMBOL_MAP[mr.groupValues[1]] ?: mr.value
        }

        s = rewriteBracedExponents(s)
        s = BARE_POW_2.replace(s) { "${it.groupValues[1]}²" }
        s = BARE_POW_3.replace(s) { "${it.groupValues[1]}³" }
        s = rewriteBracedSubscripts(s)

        // 6. Markdown cleanup
        s = MD_HEADING.replace(s, "")
        s = MD_HRULE.replace(s, "")
        s = MD_BULLET.replace(s) { "${it.groupValues[1]}• " }
        s = MD_BOLD_ITALIC.replace(s) { it.groupValues[1] }
        s = MD_BOLD.replace(s) { it.groupValues[1] }
        s = MD_UNDER_BOLD.replace(s) { it.groupValues[1] }
        s = MD_ITALIC.replace(s) { it.groupValues[1] }
        s = MULTI_BULLET_SPACE.replace(s, "• ")
        s = TRAILING_LINE_SPACE.replace(s, "")
        s = EXCESS_NEWLINES.replace(s, "\n\n")

        return s.trim()
    }

    private fun rewriteLatexCommandsPass(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        val n = input.length

        while (i < n) {
            if (input[i] != '\\' || i + 1 >= n || !input[i + 1].isLetter()) {
                sb.append(input[i])
                i++
                continue
            }

            var cmdEnd = i + 1
            while (cmdEnd < n && input[cmdEnd].isLetter()) {
                cmdEnd++
            }
            val cmd = input.substring(i + 1, cmdEnd)

            when {
                cmd in FRAC_COMMANDS -> {
                    val pos1 = skipSpaces(input, cmdEnd)
                    val first = readBraced(input, pos1)
                    if (first != null) {
                        val pos2 = skipSpaces(input, first.endIndex)
                        val second = readBraced(input, pos2)
                        if (second != null) {
                            sb.append(formatFraction(first.content, second.content))
                            i = second.endIndex
                            continue
                        }
                    }
                }

                cmd == "sqrt" -> {
                    var pos = skipSpaces(input, cmdEnd)
                    var degree: String? = null
                    if (pos < n && input[pos] == '[') {
                        val closeBracket = input.indexOf(']', pos + 1)
                        if (closeBracket > pos) {
                            degree = input.substring(pos + 1, closeBracket).trim()
                            pos = skipSpaces(input, closeBracket + 1)
                        }
                    }
                    val rad = readBraced(input, pos)
                    if (rad != null) {
                        sb.append(formatSqrt(degree, rad.content))
                        i = rad.endIndex
                        continue
                    }
                }

                cmd in UNWRAP_COMMANDS -> {
                    val pos = skipSpaces(input, cmdEnd)
                    val arg = readBraced(input, pos)
                    if (arg != null) {
                        sb.append(arg.content)
                        i = arg.endIndex
                        continue
                    }
                }
            }

            sb.append(input, i, cmdEnd)
            i = cmdEnd
        }

        return sb.toString()
    }

    private fun formatFraction(numRaw: String, denRaw: String): String {
        val num = numRaw.trim()
        val den = denRaw.trim()
        if (SIMPLE_ATOM.matches(num) && SIMPLE_ATOM.matches(den)) {
            return "$num/$den"
        }
        return "${wrapAtomIfNeeded(num)} / ${wrapAtomIfNeeded(den)}"
    }

    private fun formatSqrt(degree: String?, radRaw: String): String {
        val rad = radRaw.trim()
        val body = if (SIMPLE_ATOM.matches(rad) || hasMatchingOuterParens(rad)) rad else "($rad)"
        return when {
            degree.isNullOrEmpty() -> "√$body"
            degree == "3" -> "∛$body"
            else -> {
                val base = wrapAtomIfNeeded(rad)
                val expDen = if (SIMPLE_ATOM.matches(degree)) degree else "($degree)"
                "$base^(1/$expDen)"
            }
        }
    }

    private fun rewriteBracedExponents(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        val n = input.length
        while (i < n) {
            if (input[i] == '^' && i + 1 < n && input[i + 1] == '{') {
                val braced = readBraced(input, i + 1)
                if (braced != null) {
                    val inner = braced.content.trim()
                    if (inner.length in 1..3 && inner.all { it in SUPERSCRIPT_MAP }) {
                        for (ch in inner) {
                            sb.append(SUPERSCRIPT_MAP[ch])
                        }
                    } else if (SIMPLE_ATOM.matches(inner) || hasMatchingOuterParens(inner)) {
                        sb.append('^').append(inner)
                    } else {
                        sb.append("^(").append(inner).append(')')
                    }
                    i = braced.endIndex
                    continue
                }
            }
            sb.append(input[i])
            i++
        }
        return sb.toString()
    }

    private fun rewriteBracedSubscripts(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        val n = input.length
        while (i < n) {
            if (input[i] == '_' && i + 1 < n && input[i + 1] == '{') {
                val braced = readBraced(input, i + 1)
                if (braced != null) {
                    val inner = braced.content.trim()
                    if (inner.length in 1..2 && inner.all { it in SUBSCRIPT_MAP }) {
                        for (ch in inner) {
                            sb.append(SUBSCRIPT_MAP[ch])
                        }
                    } else {
                        sb.append('_').append(inner)
                    }
                    i = braced.endIndex
                    continue
                }
            }
            sb.append(input[i])
            i++
        }
        return sb.toString()
    }

    private fun wrapAtomIfNeeded(expr: String): String =
        if (SIMPLE_ATOM.matches(expr) || hasMatchingOuterParens(expr)) expr else "($expr)"

    private fun hasMatchingOuterParens(s: String): Boolean {
        if (s.length < 2 || s.first() != '(' || s.last() != ')') return false
        var depth = 0
        for (idx in s.indices) {
            when (s[idx]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0 && idx < s.lastIndex) return false
                }
            }
        }
        return depth == 0
    }

    private fun skipSpaces(s: String, start: Int): Int {
        var i = start
        while (i < s.length && (s[i] == ' ' || s[i] == '\t')) {
            i++
        }
        return i
    }

    private data class BracedArg(val content: String, val endIndex: Int)

    private fun readBraced(s: String, openIndex: Int): BracedArg? {
        if (openIndex >= s.length || s[openIndex] != '{') return null
        var depth = 0
        var i = openIndex
        while (i < s.length) {
            when (s[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return BracedArg(s.substring(openIndex + 1, i), i + 1)
                    }
                }
            }
            i++
        }
        return null
    }
}
