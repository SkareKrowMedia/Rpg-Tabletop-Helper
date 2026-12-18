package com.tablecompanion.books

import com.tablecompanion.csv.BookItem
import com.tablecompanion.model.BookVolumeDto

/** One volume of a book and the skill points it awards when it is read. */
data class StudyVolume(
    /** Position in the book, 1-based, in reading order. */
    val index: Int,
    /** The tier's name from the volume breakdown, such as "Beginner". */
    val label: String,
    /** The tier number the study yield gives, such as 1 for "Tier 1". */
    val tier: Int,
    /** Full rate: the top of the tier's yield range, such as 3 for "+2-3 pts". */
    val soloPoints: Int,
    /** Group rate: half the solo rate, rounded down, at least 1. */
    val groupPoints: Int,
)

/**
 * What a book's own text says about studying it: its volumes in reading order, and therefore
 * the most skill points the whole set can add. It is built from the "Volume Breakdown" and
 * "Study Yield & Pacing" columns on every read, so a re-imported CSV changes the plan without
 * a database change. When either column cannot be read, [of] returns null and study tracking
 * is off for that book instead of guessing.
 */
data class StudyPlan(val volumes: List<StudyVolume>) {

    /** The most skill points this book can add to one player's skills: every volume read solo. */
    val cap: Int = volumes.sumOf { it.soloPoints }

    /** The points one volume awards in [mode], or null when the volume or mode is unknown. */
    fun pointsFor(index: Int, mode: String): Int? {
        val volume = volumes.firstOrNull { it.index == index } ?: return null
        return when (mode) {
            MODE_SOLO -> volume.soloPoints
            MODE_GROUP -> volume.groupPoints
            else -> null
        }
    }

    /**
     * Skill points earned from a set of marks (volume index to mode). A volume the plan no
     * longer has is ignored, and each volume counts once, so the total can never pass [cap].
     */
    fun awardedBy(marks: Map<Int, String>): Int =
        volumes.sumOf { volume -> marks[volume.index]?.let { pointsFor(volume.index, it) } ?: 0 }

    companion object {
        const val MODE_SOLO = "solo"
        const val MODE_GROUP = "group"
        val MODES = setOf(MODE_SOLO, MODE_GROUP)

        private val VOLUME_COUNT = Regex("""(\d+)\s+volumes?""", RegexOption.IGNORE_CASE)
        private val VOLUME_PART = Regex("""(\d+)\s*[x×]?\s*([A-Za-z][A-Za-z /&'-]*)""")
        private val TIER_YIELD = Regex("""tier\s*(\d+)\s*:\s*\+?\s*(\d+)(?:\s*[-–—]\s*(\d+))?""", RegexOption.IGNORE_CASE)

        fun of(item: BookItem): StudyPlan? {
            val volumes = parseVolumes(item.volumes) ?: return null
            val yields = parseYields(item.studyYield)
            if (yields.isEmpty()) return null
            val parsed = volumes.mapIndexed { position, (tier, label) ->
                val top = yields[tier] ?: return null
                if (top <= 0) return null
                StudyVolume(
                    index = position + 1,
                    label = label,
                    tier = tier,
                    soloPoints = top,
                    groupPoints = maxOf(1, top / 2),
                )
            }
            return StudyPlan(parsed)
        }

        /** "7 Volumes (4 Beginner, 2 Intermediate, 1 Expert)" -> one (tier, label) per volume. */
        private fun parseVolumes(text: String): List<Pair<Int, String>>? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            val head = VOLUME_COUNT.find(trimmed) ?: return null
            val open = trimmed.indexOf('(')
            val closed = trimmed.lastIndexOf(')')
            val inner = if (open >= 0 && closed > open) {
                trimmed.substring(open + 1, closed)
            } else {
                trimmed.substring(head.range.last + 1)
            }
            val parts = inner.split(',', ';', '+').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null
            val volumes = mutableListOf<Pair<Int, String>>()
            parts.forEachIndexed { position, part ->
                val match = VOLUME_PART.matchEntire(part) ?: return null
                val count = match.groupValues[1].toIntOrNull() ?: return null
                val label = match.groupValues[2].trim()
                if (count <= 0 || label.isEmpty()) return null
                repeat(count) { volumes += (position + 1) to label }
            }
            return volumes.takeIf { it.isNotEmpty() }
        }

        /** "Tier 1: +2-3 pts (1 Night) | Tier 2: +5 pts..." -> tier number to its top yield. */
        private fun parseYields(text: String): Map<Int, Int> {
            val yields = mutableMapOf<Int, Int>()
            for (segment in text.split('|', ';', '\n')) {
                val match = TIER_YIELD.find(segment) ?: continue
                val tier = match.groupValues[1].toIntOrNull() ?: continue
                val low = match.groupValues[2].toIntOrNull() ?: continue
                val high = match.groupValues[3].toIntOrNull() ?: low
                yields[tier] = maxOf(low, high)
            }
            return yields
        }
    }
}

/** The plan as the client sees it: one entry per volume, in reading order. */
fun StudyPlan.toDtos(): List<BookVolumeDto> =
    volumes.map { BookVolumeDto(it.index, it.label, it.tier, it.soloPoints, it.groupPoints) }
