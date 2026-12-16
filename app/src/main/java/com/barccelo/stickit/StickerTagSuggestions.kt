package com.barccelo.stickit

import java.text.Normalizer
import java.util.Locale

/**
 * Local, deterministic suggestions learned from labels already saved in the
 * Stickit library. No network calls, image classification or new database.
 */
internal data class SuggestedStickerTag(
    val label: String,
    val occurrences: Int
)

internal object StickerTagSuggestions {
    private fun key(value: String): String =
        Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)

    fun hasContext(selected: Collection<String>, draft: String): Boolean =
        selected.any { it.trim().isNotEmpty() } ||
            draft.split(",").any { it.trim().isNotEmpty() }

    fun find(
        library: List<Sticker>,
        selected: Collection<String>,
        draft: String,
        maximum: Int = 12
    ): List<SuggestedStickerTag> {
        if (maximum <= 0 || library.isEmpty()) return emptyList()
        val selectedKeys = selected.mapTo(mutableSetOf(), ::key)
        val entered = draft.split(",").map(String::trim).filter(String::isNotEmpty)
        val seeds = (selected + entered).map(::key).filter(String::isNotBlank)
            .distinct()
        val blocked = selectedKeys + entered.map(::key)
        data class Candidate(var label: String, var score: Int, var count: Int)
        val accumulated = linkedMapOf<String, Candidate>()
        val hasSeeds = seeds.isNotEmpty()

        for (sticker in library) {
            // One sticker counts once per tag, even if a label was duplicated.
            val labels = sticker.tagList().filter { it.length in 1..32 }
                .distinctBy(::key)
            if (labels.isEmpty()) continue
            val relevance = if (!hasSeeds) 1 else labels.maxOf { label ->
                val k = key(label)
                seeds.maxOfOrNull { seed ->
                    when {
                        k == seed -> 12
                        seed.length >= 2 && k.startsWith(seed) -> 6
                        seed.length >= 3 && k.contains(seed) -> 3
                        else -> 0
                    }
                } ?: 0
            }
            if (relevance == 0) continue
            for (label in labels) {
                val id = key(label)
                if (id.isEmpty() || id in blocked) continue
                val candidate = accumulated.getOrPut(id) {
                    Candidate(label, 0, 0)
                }
                candidate.score += relevance
                candidate.count++
            }
        }
        return accumulated.values.sortedWith(
            compareByDescending<Candidate> { it.score }
                .thenByDescending { it.count }
                .thenBy { it.label.lowercase(Locale.ROOT) }
        ).take(maximum).map { SuggestedStickerTag(it.label, it.count) }
    }

    /** Merge suggestions while retaining original labels, emoji and order. */
    fun merge(existing: Collection<String>, additions: Collection<String>): List<String> =
        (existing + additions).map(String::trim).filter(String::isNotEmpty)
            .distinctBy(::key)
}
