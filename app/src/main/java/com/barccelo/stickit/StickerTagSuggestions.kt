package com.barccelo.stickit

import java.text.Normalizer
import java.util.Locale

/**
 * Local tag associations. Build the immutable normalized index only once per
 * library snapshot; text input never queries the database or scans raw stickers.
 * The caller runs index construction and matching off the UI thread.
 */
internal data class SuggestedStickerTag(
    val label: String,
    val occurrences: Int
)

internal object StickerTagSuggestions {
    private val diacritics = Regex("\\p{M}+")

    private fun key(value: String): String =
        Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
            .replace(diacritics, "")
            .lowercase(Locale.ROOT)

    fun hasContext(selected: Collection<String>, draft: String): Boolean =
        selected.any { it.trim().isNotEmpty() } ||
            draft.split(",").any { it.trim().isNotEmpty() }

    private data class Candidate(
        var label: String, var score: Int = 0, var count: Int = 0
    )

    class Index internal constructor(
        private val rows: List<List<Pair<String, String>>>,
        private val popular: List<SuggestedStickerTag>
    ) {
        fun find(
            selected: Collection<String>,
            draft: String,
            maximum: Int = 12
        ): List<SuggestedStickerTag> {
            if (maximum <= 0 || rows.isEmpty()) return emptyList()
            val selectedKeys = selected.map(::key).filter(String::isNotBlank)
            val entered = draft.split(",").map(String::trim)
                .filter(String::isNotBlank).map(::key)
            val seeds = (selectedKeys + entered).distinct()
            val blocked = seeds.toSet()
            if (seeds.isEmpty()) return popular.take(maximum)

            val results = linkedMapOf<String, Candidate>()
            for (labels in rows) {
                val relevance = labels.maxOfOrNull { (tagKey, _) ->
                    seeds.maxOfOrNull { seed ->
                        when {
                            tagKey == seed -> 12
                            seed.length >= 2 && tagKey.startsWith(seed) -> 6
                            seed.length >= 3 && tagKey.contains(seed) -> 3
                            else -> 0
                        }
                    } ?: 0
                } ?: 0
                if (relevance <= 0) continue
                for ((tagKey, label) in labels) {
                    if (tagKey.isEmpty() || tagKey in blocked) continue
                    val candidate = results.getOrPut(tagKey) { Candidate(label) }
                    candidate.score += relevance
                    candidate.count++
                }
            }
            return results.values.sortedWith(
                compareByDescending<Candidate> { it.score }
                    .thenByDescending { it.count }
                    .thenBy { it.label.lowercase(Locale.ROOT) }
            ).take(maximum).map { SuggestedStickerTag(it.label, it.count) }
        }
    }

    fun buildIndex(library: List<Sticker>): Index {
        val rows = ArrayList<List<Pair<String, String>>>(library.size)
        val frequencies = linkedMapOf<String, Candidate>()
        for (sticker in library) {
            val tags = sticker.tagList().filter { it.length in 1..32 }
                .map { key(it) to it }
                .filter { it.first.isNotBlank() }
                .distinctBy { it.first }
            if (tags.isEmpty()) continue
            rows.add(tags)
            for ((tagKey, label) in tags) {
                val candidate = frequencies.getOrPut(tagKey) { Candidate(label) }
                candidate.count++
            }
        }
        val popular = frequencies.values.sortedWith(
            compareByDescending<Candidate> { it.count }
                .thenBy { it.label.lowercase(Locale.ROOT) }
        ).map { SuggestedStickerTag(it.label, it.count) }
        return Index(rows, popular)
    }

    /** Compatibility entry point for non-interactive one-off lookups. */
    fun find(library: List<Sticker>, selected: Collection<String>, draft: String,
        maximum: Int = 12): List<SuggestedStickerTag> =
        buildIndex(library).find(selected, draft, maximum)

    fun merge(existing: Collection<String>, additions: Collection<String>): List<String> =
        (existing + additions).map(String::trim).filter(String::isNotEmpty)
            .distinctBy(::key)
}
