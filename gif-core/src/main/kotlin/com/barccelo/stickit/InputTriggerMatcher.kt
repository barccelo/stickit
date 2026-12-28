package com.barccelo.stickit

/**
 * Pure, locale-independent end-of-text matching. Nothing entered is stored.
 * The caller should invoke this only for explicitly allowed chat applications.
 */
object InputTriggerMatcher {
    /**
     * The accessibility API reports the entire editable message, not just the
     * insertion point. Never match a punctuation trigger while the user edits
     * inside a complete ¿question? or moves a selection into older text.
     *
     * A valid trigger requires a collapsed caret immediately AFTER the
     * message's final character. If Android does not expose a cursor index
     * (-1), do not guess: silently omit suggestions for that event.
     */
    fun suffixAtCursor(
        text: String, selectionStart: Int, selectionEnd: Int
    ): String? = text.takeIf {
        selectionStart >= 0 &&
            selectionStart == selectionEnd &&
            selectionEnd == text.length
    }

    data class QuickInsertSuffix(val messageBeforeMarker: String, val marker: String)

    /** One ranking for the suggestion bar and quick insertion. */
    fun <T> rankedSuggestions(
        candidates: List<T>,
        id: (T) -> Long,
        favorite: (T) -> Boolean,
        lastUsed: (T) -> Long,
        uses: (T) -> Int,
        available: (T) -> Boolean
    ): List<T> = candidates
        .sortedWith(compareByDescending<T>(favorite)
            .thenByDescending(lastUsed)
            .thenByDescending(uses))
        .distinctBy(id)
        .filter(available)

    /**
     * Recognize only explicitly configured punctuation endings, at the
     * collapsed end-of-message caret validated by suffixAtCursor().
     * Return the remaining text unchanged for the ordinary sticker matcher.
     */
    fun quickInsertSuffix(text: String, markers: Collection<String>): QuickInsertSuffix? =
        markers.asSequence()
            .map(String::trim)
            .filter { marker ->
                marker.length in 1..4 &&
                    marker.all { !it.isLetterOrDigit() && !it.isWhitespace() &&
                        !Character.isISOControl(it) }
            }
            .distinct()
            .sortedByDescending(String::length)
            .firstNotNullOfOrNull { marker ->
                if (!text.endsWith(marker) || text.length <= marker.length) null
                else {
                    val before = text.dropLast(marker.length)
                    if (before.isNotEmpty() && !before.last().isWhitespace())
                        QuickInsertSuffix(before, marker)
                    else null
                }
            }

    /**
     * Return the LITERAL text to remove when a user inserts the configured
     * punctuation after the live suggestions. Matches also include
     * partial prefixes and separators like "brazos_cruz" for
     * "brazos cruzados"; do not insist on exact saved labels.
     */
    fun quickInsertTypedSuffix(beforeMarker: String, matchedCandidate: String): String? {
        val query = matchedCandidate.trim()
        if (query.isEmpty() || beforeMarker.isEmpty()) return null
        val tail = beforeMarker.takeLast(120)
        for (start in tail.indices.reversed()) {
            val raw = tail.substring(start)
            if (raw.isEmpty() || raw.first().isWhitespace()) continue
            val originalStart = beforeMarker.length - tail.length + start
            if (originalStart > 0) {
                val previous = beforeMarker[originalStart - 1]
                if (previous.isLetterOrDigit() || previous in "/@:.") continue
            }
            if (raw.equals(query, ignoreCase = true) ||
                (query.none { it == '_' || it == '-' } &&
                    raw.split(Regex("[\\s_-]+")).filter { it.isNotBlank() }
                        .joinToString(" ").equals(query, ignoreCase = true))) {
                return raw
            }
        }
        return null
    }

    fun shortcut(text: String, shortcuts: Collection<String>): String? {
        if (text.isEmpty()) return null
        return shortcuts.asSequence()
            .map { it.trim() }
            .filter { it.length in 2..20 }
            .sortedByDescending { it.length }
            .firstOrNull { trigger ->
                text.endsWith(trigger, ignoreCase = true) &&
                    (text.length == trigger.length ||
                        !text[text.length - trigger.length - 1].isLetterOrDigit())
            }
    }

    /** Prefer the longest literal registered label at the end of the message. */
    fun exactLabel(text: String, labels: Collection<String>): String? {
        return labels.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= text.length }
            .distinct()
            .sortedByDescending { it.length }
            .firstOrNull { label ->
                val start = text.length - label.length
                text.endsWith(label, ignoreCase = true) &&
                    (!label.first().isLetterOrDigit() || start == 0 ||
                        !text[start - 1].isLetterOrDigit())
            }
            ?.let { text.takeLast(it.length) }
    }

    /** Word fragment for live name/tag suggestions, with a 3-letter minimum. */
    fun trailingWord(text: String): String? {
        val word = text.takeLast(40).takeLastWhile { it.isLetterOrDigit() }
        return word.takeIf { it.length in 3..30 }
    }


    /**
     * Candidate suffixes longest first. Multiword tags match even when typed
     * after other words. Short 1–2 character names/tags are exact-only.
     */
    fun trailingCandidates(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        // A symbol alone can be an exact tag: ?, !, -, quotes, or a sequence.
        if (!text.last().isLetterOrDigit()) {
            val signs = text.takeLast(32).takeLastWhile { ch ->
                when (Character.getType(ch)) {
                    Character.CONNECTOR_PUNCTUATION.toInt(),
                    Character.DASH_PUNCTUATION.toInt(),
                    Character.START_PUNCTUATION.toInt(),
                    Character.END_PUNCTUATION.toInt(),
                    Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
                    Character.FINAL_QUOTE_PUNCTUATION.toInt(),
                    Character.OTHER_PUNCTUATION.toInt(),
                    Character.MATH_SYMBOL.toInt(),
                    Character.CURRENCY_SYMBOL.toInt(),
                    Character.MODIFIER_SYMBOL.toInt() -> true
                    else -> false
                }
            }.takeLast(10)
            return (signs.length downTo 1).map { signs.takeLast(it) }
                .filter { it.isNotEmpty() }
        }
        val tail = text.takeLast(100)
            .takeLastWhile { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' }
            .trim()
        if (tail.isEmpty()) return emptyList()
        val words = tail.split(Regex("[\\s_-]+")).filter { it.isNotBlank() }
        return (minOf(words.size, 4) downTo 1).map { count ->
            words.takeLast(count).joinToString(" ")
        }.filter { it.length <= 60 }
    }

    fun matchesLabel(candidate: String, label: String): Boolean {
        val query = candidate.trim()
        if (query.isEmpty()) return false
        val normalized = label.trim()
        if (normalized.equals(query, ignoreCase = true)) return true
        // A two-letter label such as "Eu" should match only "Eu", never
        // every label starting with E or containing "eu".
        if (query.length < 3) return normalized.equals(query, ignoreCase = true)
        val words = normalized.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() }
        if (words.isEmpty()) return false
        val phrase = query.split(Regex("[\\s_-]+"))
            .filter { it.isNotBlank() }
        if (phrase.isEmpty()) return false
        if (phrase.size == 1) {
            return words.any { it.startsWith(phrase[0], ignoreCase = true) }
        }
        // Match complete phrases as well as prefixes of the last word,
        // e.g. "brazos cruz" -> "brazos cruzados".
        return (0..(words.size - phrase.size)).any { start ->
            phrase.indices.all { pos ->
                if (pos == phrase.lastIndex)
                    words[start + pos].startsWith(phrase[pos], ignoreCase = true)
                else words[start + pos].equals(phrase[pos], ignoreCase = true)
            }
        }
    }

    /** Emoji-containing tags share storage with all other labels. */
    fun isEmojiTag(label: String): Boolean {
        var index = 0
        while (index < label.length) {
            val point = Character.codePointAt(label, index)
            if (point in 0x1F000..0x1FAFF ||
                point in 0x2600..0x27BF ||
                point == 0x00A9 || point == 0x00AE ||
                point == 0x203C || point == 0x2049 ||
                point == 0x20E3 || point == 0xFE0F) return true
            index += Character.charCount(point)
        }
        return false
    }

    fun emoji(text: String, associated: Collection<String>): String? {
        if (text.isEmpty()) return null
        val tail = text.takeLast(32)
        return associated.asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length <= 24 }
            .distinct()
            .sortedByDescending { it.length }
            .firstOrNull(tail::endsWith)
    }
}
