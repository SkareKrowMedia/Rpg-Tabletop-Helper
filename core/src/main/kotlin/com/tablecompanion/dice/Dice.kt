package com.tablecompanion.dice

import java.security.SecureRandom

data class DiceSpec(val count: Int, val sides: Int, val modifier: Int) {
    val label: String
        get() = buildString {
            append(count).append('d').append(sides)
            if (modifier > 0) append('+').append(modifier)
            if (modifier < 0) append(modifier)
        }
}

object Dice {

    val ALLOWED_SIDES = setOf(4, 6, 8, 10, 20, 100)
    private val random = SecureRandom()
    private val PATTERN = Regex("""^\s*(\d+)\s*[dD]\s*(\d+)\s*([+-]\s*\d+)?\s*$""")

    fun parse(spec: String): DiceSpec? {
        val match = PATTERN.matchEntire(spec) ?: return null
        val count = match.groupValues[1].toIntOrNull() ?: return null
        val sides = match.groupValues[2].toIntOrNull() ?: return null
        val modifier = match.groupValues[3].replace(" ", "").toIntOrNull() ?: 0
        if (count !in 1..20) return null
        if (sides !in ALLOWED_SIDES) return null
        if (modifier !in -100..100) return null
        return DiceSpec(count, sides, modifier)
    }

    /** Rolls on the server so results cannot be tampered with (section 12). */
    fun roll(spec: DiceSpec): Pair<List<Int>, Int> {
        val results = (1..spec.count).map { random.nextInt(spec.sides) + 1 }
        return results to (results.sum() + spec.modifier)
    }
}
