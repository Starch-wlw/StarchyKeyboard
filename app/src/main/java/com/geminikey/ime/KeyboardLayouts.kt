package com.geminikey.ime

enum class KeyboardPage {
    LETTERS,
    NUMBERS,
    SYMBOLS
}

enum class ShiftState {
    OFF,
    ONCE,
    CAPS_LOCK
}

sealed class KeySpec(val weight: Float) {
    class CharKey(
        val label: String,
        val shiftLabel: String = label.uppercase(),
        weight: Float = 1f
    ) : KeySpec(weight)

    class ShiftKey(weight: Float = 1.45f) : KeySpec(weight)
    class BackspaceKey(weight: Float = 1.45f) : KeySpec(weight)
    class ModeKey(val label: String, val target: KeyboardPage, weight: Float = 1.35f) : KeySpec(weight)
    class GlobeKey(weight: Float = 1.05f) : KeySpec(weight)
    class SpaceKey(weight: Float = 4.1f) : KeySpec(weight)
    class EnterKey(weight: Float = 1.7f) : KeySpec(weight)
}

object KeyboardLayouts {

    fun rowsFor(page: KeyboardPage): List<List<KeySpec>> = when (page) {
        KeyboardPage.LETTERS -> letterRows
        KeyboardPage.NUMBERS -> numberRows
        KeyboardPage.SYMBOLS -> symbolRows
    }

    private fun chars(vararg labels: String): List<KeySpec> =
        labels.map { KeySpec.CharKey(it) }

    private val letterRows: List<List<KeySpec>> = listOf(
        chars("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        chars("a", "s", "d", "f", "g", "h", "j", "k", "l"),
        buildList {
            add(KeySpec.ShiftKey())
            addAll(chars("z", "x", "c", "v", "b", "n", "m"))
            add(KeySpec.BackspaceKey())
        },
        listOf(
            KeySpec.ModeKey("?123", KeyboardPage.NUMBERS),
            KeySpec.GlobeKey(),
            KeySpec.CharKey(",", ",", weight = 0.9f),
            KeySpec.SpaceKey(),
            KeySpec.CharKey(".", ".", weight = 0.9f),
            KeySpec.EnterKey()
        )
    )

    private val numberRows: List<List<KeySpec>> = listOf(
        chars("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        chars("@", "#", "$", "_", "&", "-", "+", "(", ")", "/"),
        buildList {
            add(KeySpec.ModeKey("=\\<", KeyboardPage.SYMBOLS, weight = 1.45f))
            addAll(chars("*", "\"", "'", ":", ";", "!", "?"))
            add(KeySpec.BackspaceKey())
        },
        listOf(
            KeySpec.ModeKey("ABC", KeyboardPage.LETTERS),
            KeySpec.GlobeKey(),
            KeySpec.CharKey(",", ",", weight = 0.9f),
            KeySpec.SpaceKey(),
            KeySpec.CharKey(".", ".", weight = 0.9f),
            KeySpec.EnterKey()
        )
    )

    private val symbolRows: List<List<KeySpec>> = listOf(
        chars("~", "`", "|", "^", "%", "=", "{", "}", "[", "]"),
        chars("€", "£", "¥", "°", "\\", "<", ">", "…", "•", "©"),
        buildList {
            add(KeySpec.ModeKey("123", KeyboardPage.NUMBERS, weight = 1.45f))
            addAll(chars("¡", "¿", "§", "±", "÷", "×", "≈"))
            add(KeySpec.BackspaceKey())
        },
        listOf(
            KeySpec.ModeKey("ABC", KeyboardPage.LETTERS),
            KeySpec.GlobeKey(),
            KeySpec.CharKey(",", ",", weight = 0.9f),
            KeySpec.SpaceKey(),
            KeySpec.CharKey(".", ".", weight = 0.9f),
            KeySpec.EnterKey()
        )
    )
}
