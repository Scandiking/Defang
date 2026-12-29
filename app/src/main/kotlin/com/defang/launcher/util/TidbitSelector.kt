package com.defang.launcher.util

import android.content.Context
import com.defang.launcher.R
import com.defang.launcher.domain.model.ContentTrack
import com.defang.launcher.domain.model.PersonalUsage
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Selects awareness tidbits pseudo-randomly with same-day no-repeat.
 *
 * Rules:
 * - Never show the same tidbit twice in the same calendar day.
 * - Never show the same tidbit twice in a row (across days).
 * - Rotate across the full track library before repeating.
 */
@Singleton
class TidbitSelector @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    // State held in memory — survives process death infrequently; acceptable.
    private val shownToday: MutableMap<ContentTrack, MutableSet<Int>> = mutableMapOf()
    private var lastDate: LocalDate? = null
    private var lastIndex: Map<ContentTrack, Int> = emptyMap()

    fun next(track: ContentTrack): String {
        val today = LocalDate.now()
        if (today != lastDate) {
            shownToday.clear()
            lastDate = today
        }
        val library = libraryFor(track)
        val shown = shownToday.getOrPut(track) { mutableSetOf() }
        val last = lastIndex[track] ?: -1

        // Candidates: not shown today, not last used; if all exhausted, reset daily set
        val candidates = library.indices.filter { it !in shown && it != last }
        val finalCandidates = candidates.ifEmpty {
            shown.clear()
            library.indices.filter { it != last }
        }
        val chosen = finalCandidates.random()
        shown.add(chosen)
        lastIndex = lastIndex + (track to chosen)
        return library[chosen]
    }

    /**
     * The tidbit of the day: deterministic from the calendar date, so it is
     * stable across process restarts and rolls over at midnight. Read-only —
     * does not consume from the gate's same-day no-repeat rotation above.
     */
    fun daily(track: ContentTrack): String {
        val library = libraryFor(track)
        val index = kotlin.random.Random(LocalDate.now().toEpochDay())
            .nextInt(library.size)
        return library[index]
    }

    /**
     * A gate warning for the given addiction [level] on this [track]. Each level
     * has several interchangeable variants; one is picked at random per call so
     * repeated gates at the same level don't always show the same line. [level]
     * is clamped to the available range.
     */
    fun lineForLevel(track: ContentTrack, level: Int): String {
        val arrays = levelArraysFor(track)
        val variants = context.withAppLanguage().resources.getStringArray(arrays[level.coerceIn(0, arrays.lastIndex)])
        return if (variants.isEmpty()) "" else variants.random()
    }

    /**
     * Sometimes (1 in [PERSONAL_ODDS]) a personal line built from the user's
     * own numbers for [appLabel], instead of a library tidbit — often enough to
     * land, rare enough not to become wallpaper. Null when the roll misses or
     * the numbers don't back any line up; callers fall back to their usual text.
     */
    fun personal(
        appLabel: String,
        usage: PersonalUsage,
        random: Random = Random.Default,
    ): String? {
        if (random.nextInt(PERSONAL_ODDS) != 0) return null
        val line = PersonalTidbits.candidates(usage).randomOrNull(random) ?: return null
        val resId = when (line.kind) {
            PersonalLine.Kind.DAILY_AVERAGE -> R.string.personal_daily_average
            PersonalLine.Kind.TODAY -> R.string.personal_today
            PersonalLine.Kind.OPENS_TODAY -> R.string.personal_opens_today
            PersonalLine.Kind.WEEK -> R.string.personal_week
            PersonalLine.Kind.YEAR -> R.string.personal_year
        }
        return context.withAppLanguage().getString(resId, appLabel, line.value)
    }

    private fun libraryFor(track: ContentTrack): Array<String> {
        val resId = when (track) {
            ContentTrack.GENERAL -> R.array.tidbits_general
            ContentTrack.SOCIAL  -> R.array.tidbits_social
            ContentTrack.ADULT   -> R.array.tidbits_adult
        }
        return context.withAppLanguage().resources.getStringArray(resId)
    }

    /** Per-level variant arrays, indexed by addiction level (0 = mildest). */
    private fun levelArraysFor(track: ContentTrack): IntArray = when (track) {
        ContentTrack.GENERAL -> GENERAL_LEVELS
        ContentTrack.SOCIAL  -> SOCIAL_LEVELS
        ContentTrack.ADULT   -> ADULT_LEVELS
    }

    private companion object {
        const val PERSONAL_ODDS = 3

        val GENERAL_LEVELS = intArrayOf(
            R.array.tidbits_general_lvl0, R.array.tidbits_general_lvl1,
            R.array.tidbits_general_lvl2, R.array.tidbits_general_lvl3,
            R.array.tidbits_general_lvl4, R.array.tidbits_general_lvl5,
            R.array.tidbits_general_lvl6, R.array.tidbits_general_lvl7,
            R.array.tidbits_general_lvl8, R.array.tidbits_general_lvl9,
            R.array.tidbits_general_lvl10, R.array.tidbits_general_lvl11,
        )
        val SOCIAL_LEVELS = intArrayOf(
            R.array.tidbits_social_lvl0, R.array.tidbits_social_lvl1,
            R.array.tidbits_social_lvl2, R.array.tidbits_social_lvl3,
            R.array.tidbits_social_lvl4, R.array.tidbits_social_lvl5,
            R.array.tidbits_social_lvl6, R.array.tidbits_social_lvl7,
            R.array.tidbits_social_lvl8, R.array.tidbits_social_lvl9,
            R.array.tidbits_social_lvl10, R.array.tidbits_social_lvl11,
        )
        val ADULT_LEVELS = intArrayOf(
            R.array.tidbits_adult_lvl0, R.array.tidbits_adult_lvl1,
            R.array.tidbits_adult_lvl2, R.array.tidbits_adult_lvl3,
            R.array.tidbits_adult_lvl4, R.array.tidbits_adult_lvl5,
            R.array.tidbits_adult_lvl6, R.array.tidbits_adult_lvl7,
            R.array.tidbits_adult_lvl8, R.array.tidbits_adult_lvl9,
            R.array.tidbits_adult_lvl10, R.array.tidbits_adult_lvl11,
        )
    }
}
