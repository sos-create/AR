package com.soscreate.ar

enum class SpatialKeyAction { TEXT, SPACE, BACKSPACE, ENTER, SHIFT, LANGUAGE, SYMBOLS, CLOSE }

data class SpatialKey(
    val label: String,
    val value: String,
    val action: SpatialKeyAction,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= left + width && y >= top && y <= top + height
}

/** Independent layout for the in-space keyboard; no Android IME window is displayed on the phone. */
object SpatialKeyboardLayout {
    fun keys(language: String, symbols: Boolean, shifted: Boolean): List<SpatialKey> {
        val rows = if (symbols) {
            listOf(
                row("1234567890".map { key(it.toString(), it.toString()) }),
                row("!@#$%&-+=()".map { key(it.toString(), it.toString()) }),
                row(listOf(key("ABC", action = SpatialKeyAction.SYMBOLS, weight = 1.35f)) +
                    listOf(":", ";", "'", "\"", "/", "?", "⌫").map {
                        if (it == "⌫") key(it, action = SpatialKeyAction.BACKSPACE, weight = 1.25f)
                        else key(it, it)
                    }),
                bottomRow()
            )
        } else {
            val first = if (language == "ru") "йцукенгшщзх" else "qwertyuiop"
            val second = if (language == "ru") "фывапролджэ" else "asdfghjkl"
            val third = if (language == "ru") "ячсмитьбю" else "zxcvbnm"
            listOf(
                row(first.map { key(display(it, shifted), it.toString()) }),
                row(second.map { key(display(it, shifted), it.toString()) }, inset = 0.045f),
                row(
                    listOf(key("⇧", action = SpatialKeyAction.SHIFT, weight = 1.25f)) +
                        third.map { key(display(it, shifted), it.toString()) } +
                        listOf(key("⌫", action = SpatialKeyAction.BACKSPACE, weight = 1.25f)),
                    inset = 0.01f
                ),
                bottomRow()
            )
        }

        val headerBottom = 0.205f
        val rowHeight = 0.178f
        return rows.flatMapIndexed { rowIndex, row ->
            val rowKeys = row.keys
            val totalWeight = rowKeys.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.01f)
            val inset = row.inset
            val usableWidth = 1f - inset * 2f
            val gap = 0.008f
            val totalGap = gap * (rowKeys.size - 1).coerceAtLeast(0)
            var cursor = inset
            rowKeys.map { item ->
                val width = (usableWidth - totalGap) * item.weight / totalWeight
                SpatialKey(
                    label = item.label,
                    value = item.value,
                    action = item.action,
                    left = cursor,
                    top = headerBottom + rowIndex * rowHeight,
                    width = width,
                    height = rowHeight - 0.018f
                ).also { cursor += width + gap }
            }
        }
    }

    fun hit(keys: List<SpatialKey>, x: Float, y: Float): SpatialKey? =
        keys.firstOrNull { it.contains(x, y) }

    private data class KeySpec(
        val label: String,
        val value: String,
        val action: SpatialKeyAction,
        val weight: Float
    )

    private data class RowSpec(val keys: List<KeySpec>, val inset: Float)

    private fun row(keys: List<KeySpec>, inset: Float = 0.018f) = RowSpec(keys, inset)

    private fun key(
        label: String,
        value: String = "",
        action: SpatialKeyAction = SpatialKeyAction.TEXT,
        weight: Float = 1f
    ) = KeySpec(label, value, action, weight)

    private fun bottomRow() = row(
        listOf(
            key("?123", action = SpatialKeyAction.SYMBOLS, weight = 1.15f),
            key("RU/EN", action = SpatialKeyAction.LANGUAGE, weight = 1.25f),
            key(",", ",", weight = 0.75f),
            key("ПРОБЕЛ", action = SpatialKeyAction.SPACE, weight = 4.0f),
            key(".", ".", weight = 0.75f),
            key("↵", action = SpatialKeyAction.ENTER, weight = 1.25f),
            key("×", action = SpatialKeyAction.CLOSE, weight = 0.85f)
        ),
        inset = 0.012f
    )

    private fun display(value: Char, shifted: Boolean): String =
        if (shifted) value.uppercaseChar().toString() else value.toString()
}
