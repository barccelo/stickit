package com.barccelo.stickit

import org.junit.Assert.*
import org.junit.Test

class InputTriggerMatcherTest {
    @Test fun quickInsertUsesConfiguredMarkersAndLongestFirst() {
        assertEquals(InputTriggerMatcher.QuickInsertSuffix("fade", "/"),
            InputTriggerMatcher.quickInsertSuffix("fade/", listOf("/", "@")))
        assertEquals(InputTriggerMatcher.QuickInsertSuffix("fade", "@"),
            InputTriggerMatcher.quickInsertSuffix("fade@", listOf("/", "@")))
        assertEquals(InputTriggerMatcher.QuickInsertSuffix("fade", "//"),
            InputTriggerMatcher.quickInsertSuffix("fade//", listOf("/", "//")))
        assertEquals(InputTriggerMatcher.QuickInsertSuffix("😢", "/"),
            InputTriggerMatcher.quickInsertSuffix("😢/", listOf("/")))
    }

    @Test fun quickInsertDoesNotAcceptUnconfiguredOrAmbiguousText() {
        assertNull(InputTriggerMatcher.quickInsertSuffix("fade/", listOf("@")))
        assertNull(InputTriggerMatcher.quickInsertSuffix("fade", listOf("@", "/")))
        assertNull(InputTriggerMatcher.quickInsertSuffix("/", listOf("/")))
        assertNull(InputTriggerMatcher.quickInsertSuffix("fade /", listOf("/")))
        assertNull(InputTriggerMatcher.quickInsertSuffix("fade@", listOf("a", "abc")))
        assertNull(InputTriggerMatcher.quickInsertSuffix("fade/", emptyList()))
        assertNull(InputTriggerMatcher.suffixAtCursor("fade/ después", 5, 5))
    }

    @Test fun quickInsertUsesFirstVisibleStickerInBarOrder() {
        data class Candidate(
            val id: Long, val favorite: Boolean, val lastUsed: Long,
            val uses: Int, val available: Boolean = true
        )
        val unavailable = Candidate(1L, true, 120L, 99, false)
        val recent = Candidate(2L, false, 100L, 1)
        val favorite = Candidate(3L, true, 20L, 2)
        val popular = Candidate(4L, true, 20L, 6)
        val tied = Candidate(5L, true, 20L, 6)
        fun rank(items: List<Candidate>) = InputTriggerMatcher.rankedSuggestions(
            items, Candidate::id, Candidate::favorite, Candidate::lastUsed,
            Candidate::uses, Candidate::available
        )
        val ordered = rank(listOf(recent, unavailable, favorite, popular, tied, popular))
        assertEquals(listOf(4L, 5L, 3L, 2L), ordered.map { it.id })
        assertEquals(popular, ordered.firstOrNull())
        assertEquals(recent, rank(listOf(unavailable, recent)).firstOrNull())
        assertNull(rank(listOf(unavailable)).firstOrNull())
        assertNull(rank(emptyList()).firstOrNull())
    }

    @Test fun quickInsertUsesVisiblePrefixNotOnlyFullLabel() {
        assertEquals("Guacha",
            InputTriggerMatcher.quickInsertTypedSuffix("Guacha", "Guacha"))
        assertEquals("salud",
            InputTriggerMatcher.quickInsertTypedSuffix("salud", "salud"))
        assertEquals("brazos_cruz",
            InputTriggerMatcher.quickInsertTypedSuffix("hola brazos_cruz", "brazos cruz"))
        assertNull(InputTriggerMatcher.quickInsertTypedSuffix("holafade", "fade"))
        assertNull(InputTriggerMatcher.quickInsertTypedSuffix("email@fade", "fade"))
        assertNull(InputTriggerMatcher.quickInsertTypedSuffix("fade", "no"))
        assertNull(InputTriggerMatcher.quickInsertTypedSuffix("", "fade"))
    }

    @Test fun cursorMustBeAfterClosingPunctuation() {
        val message = "¿Cómo estás?"
        assertNull(InputTriggerMatcher.suffixAtCursor(message, 1, 1))
        assertNull(InputTriggerMatcher.suffixAtCursor(message, 6, 6))
        assertNull(InputTriggerMatcher.suffixAtCursor(message, 0, 0))
        assertEquals(message, InputTriggerMatcher.suffixAtCursor(
            message, message.length, message.length
        ))
        assertNull(InputTriggerMatcher.suffixAtCursor(message, 1, message.length))
        assertNull(InputTriggerMatcher.suffixAtCursor(message, -1, -1))
        assertNull(InputTriggerMatcher.suffixAtCursor(message, message.length + 1,
            message.length + 1))
        assertEquals("Hola?", InputTriggerMatcher.suffixAtCursor("Hola?", 5, 5))
        assertNull(InputTriggerMatcher.suffixAtCursor("Hola? texto", 5, 5))
    }

    @Test fun cursorMustBeAfterFinalShortcutOrEmoji() {
        assertEquals("STK", InputTriggerMatcher.suffixAtCursor("STK", 3, 3))
        assertNull(InputTriggerMatcher.suffixAtCursor("STK?", 3, 3))
        assertEquals("Hola 😂", InputTriggerMatcher.suffixAtCursor("Hola 😂", 7, 7))
        assertNull(InputTriggerMatcher.suffixAtCursor("Hola 😂!", 7, 7))
    }

    @Test fun matchesMultipleShortcutsIgnoringCase() {
        val configured = listOf("STK", "/stickers", "peg")
        assertEquals("STK", InputTriggerMatcher.shortcut("Hola, stk", configured))
        assertEquals("/stickers", InputTriggerMatcher.shortcut("/stickers", configured))
        assertEquals("peg", InputTriggerMatcher.shortcut("vamos peg", configured))
    }

    @Test fun doesNotTriggerWhenEmbeddedInsideWords() {
        assertNull(InputTriggerMatcher.shortcut("rockstk", listOf("stk")))
        assertNull(InputTriggerMatcher.shortcut("estk", listOf("stk")))
        assertNull(InputTriggerMatcher.shortcut("stk después", listOf("stk")))
        assertEquals("stk", InputTriggerMatcher.shortcut("hola.stk", listOf("stk")))
    }

    @Test fun emojiLabelsAreOrdinaryTags() {
        assertTrue(InputTriggerMatcher.isEmojiTag("😂"))
        assertTrue(InputTriggerMatcher.isEmojiTag("❤️"))
        assertTrue(InputTriggerMatcher.isEmojiTag("👨‍👩‍👧"))
        assertTrue(InputTriggerMatcher.isEmojiTag("1️⃣"))
        assertFalse(InputTriggerMatcher.isEmojiTag("risa"))
        assertFalse(InputTriggerMatcher.isEmojiTag("?!"))
        val labels = listOf("risa", "😂", "❤️")
        assertEquals("😂", InputTriggerMatcher.emoji(
            "hola 😂", labels.filter(InputTriggerMatcher::isEmojiTag)))
    }

    @Test fun supportsMultiCodePointEmojiAndLongestMatch() {
        val entries = listOf("❤", "❤️", "👨‍👩‍👧", "😂")
        assertEquals("❤️", InputTriggerMatcher.emoji("hoy ❤️", entries))
        assertEquals("👨‍👩‍👧", InputTriggerMatcher.emoji("👨‍👩‍👧", entries))
        assertEquals("😂", InputTriggerMatcher.emoji("jeje😂", entries))
    }

    @Test fun wordFragmentsSuggestOnlyAfterThreeLetters() {
        assertNull(InputTriggerMatcher.trailingWord("Ho"))
        assertEquals("bravo", InputTriggerMatcher.trailingWord("qué bravo"))
        assertEquals("aleg", InputTriggerMatcher.trailingWord("¡aleg"))
        assertNull(InputTriggerMatcher.trailingWord("fin "))
    }

    @Test fun ignoresNonMatchingTokens() {
        assertNull(InputTriggerMatcher.emoji("abc", listOf("😂")))
        assertNull(InputTriggerMatcher.shortcut("hello", listOf("stk")))
        assertNull(InputTriggerMatcher.shortcut("x", listOf("x")))
    }

    @Test fun matchesMultiwordTagFromBeginningMiddleAndCompletePhrase() {
        val label = "brazos cruzados"
        assertTrue(InputTriggerMatcher.matchesLabel("brazos", label))
        assertTrue(InputTriggerMatcher.matchesLabel("cruzados", label))
        assertTrue(InputTriggerMatcher.matchesLabel("brazos cruzados", label))
        assertTrue(InputTriggerMatcher.matchesLabel("brazos cruz", label))
        assertEquals(listOf("brazos cruzados", "cruzados"),
            InputTriggerMatcher.trailingCandidates("mira brazos cruzados").drop(1).take(2))
    }

    @Test fun shortNameRequiresExactMatchAndAvoidsNoisyPrefixes() {
        assertTrue(InputTriggerMatcher.matchesLabel("Eu", "Eu"))
        assertTrue(InputTriggerMatcher.matchesLabel("e", "E"))
        assertFalse(InputTriggerMatcher.matchesLabel("Eu", "Euforia"))
        assertFalse(InputTriggerMatcher.matchesLabel("u", "Eu"))
        assertTrue(InputTriggerMatcher.trailingCandidates("hola Eu").contains("Eu"))
        assertTrue(InputTriggerMatcher.trailingCandidates("hola E").contains("E"))
        assertTrue(InputTriggerMatcher.trailingCandidates("hola ").isEmpty())
    }


    @Test fun symbolOnlyTagsMatchAsExactSuffixes() {
        assertEquals(listOf("?"), InputTriggerMatcher.trailingCandidates("hola?"))
        assertEquals(listOf("?!", "!"), InputTriggerMatcher.trailingCandidates("¿bien?!"))
        assertEquals(listOf("—"), InputTriggerMatcher.trailingCandidates("hola—"))
        assertEquals(listOf("¡"), InputTriggerMatcher.trailingCandidates("¡"))
        assertEquals(listOf("-"), InputTriggerMatcher.trailingCandidates("-"))
        assertEquals(listOf("\""), InputTriggerMatcher.trailingCandidates("dijo\""))
        assertTrue(InputTriggerMatcher.matchesLabel("?", "?"))
        assertTrue(InputTriggerMatcher.matchesLabel("?!", "?!"))
        assertTrue(InputTriggerMatcher.matchesLabel("—", "—"))
        assertTrue(InputTriggerMatcher.matchesLabel("\"", "\""))
        assertFalse(InputTriggerMatcher.matchesLabel("?", "??"))
        assertFalse(InputTriggerMatcher.matchesLabel("!", "increíble"))
        assertFalse(InputTriggerMatcher.matchesLabel("-", "cara-triste"))
    }

    @Test fun shortExactTagsDoNotTriggerOtherWordLabels() {
        assertTrue(InputTriggerMatcher.matchesLabel("Eu", "Eu"))
        assertTrue(InputTriggerMatcher.matchesLabel("e", "E"))
        assertFalse(InputTriggerMatcher.matchesLabel("e", "elefante"))
        assertTrue(InputTriggerMatcher.matchesLabel("bro", "bromista"))
        assertEquals(emptyList<String>(), InputTriggerMatcher.trailingCandidates("hola "))
    }
    @Test fun longerTagsMatchAnywhereOnlyAtWordBoundary() {
        assertTrue(InputTriggerMatcher.matchesLabel("cruzados", "manos y brazos cruzados"))
        assertFalse(InputTriggerMatcher.matchesLabel("ruzados", "brazos cruzados"))
        assertTrue(InputTriggerMatcher.matchesLabel("hola mun", "hola mundo"))
    }

    @Test fun exactMixedLabelsTakePriorityOverShorterSuffixes() {
        val tags = listOf(".", ".i.", "i.", ":v", "jaja!", "???", "-_-", "xD", "😂")
        for (tag in listOf(".i.", ":v", "jaja!", "???", "-_-", "xD", "😂")) {
            assertEquals(tag, InputTriggerMatcher.exactLabel(tag, tags))
            assertEquals(tag, InputTriggerMatcher.exactLabel("hola " + tag, tags))
        }
        assertEquals(".I.", InputTriggerMatcher.exactLabel(".I.", tags))
        assertEquals("😂", InputTriggerMatcher.exactLabel("jeje😂", tags))
        assertNull(InputTriggerMatcher.exactLabel("textoxD", tags))
        assertNull(InputTriggerMatcher.exactLabel(".i. ", tags))
        assertNull(InputTriggerMatcher.exactLabel("", tags))
    }
}
