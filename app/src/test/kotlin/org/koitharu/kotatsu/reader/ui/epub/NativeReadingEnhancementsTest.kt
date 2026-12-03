package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeReadingEnhancementsTest {
	@Test
	fun sceneBreaksUseOriginalOffsetsAndDoNotMatchInlineAsterisks() {
		val text = "A sentence with *** inside.\n\n**\n * * * \n****\n\u00a0**\u00a0\nEnd."
		val matches = NativeReadingEnhancements.sceneBreaks(text).map { text.substring(it) }
		assertEquals(listOf("**", " * * * ", "****", "\u00a0**\u00a0"), matches)
		assertEquals(2, NativeReadingEnhancements.sceneBreaks("**\r\n***\r\n").size)
	}

	@Test
	fun sceneBreaksAcceptCommonStandaloneSeparators() {
		val markers = listOf("**", "***", "*****", "* * *", "-----", "=====", "_____", "━━━━━", "-*-*-", " \t= _ ━ * -\u200b")
		val text = markers.joinToString("\r\n")
		assertEquals(markers, NativeReadingEnhancements.sceneBreaks(text).map { text.substring(it) })
	}

	@Test
	fun sceneBreaksDoNotConsumeProseSingleSymbolsWhitespaceOrImages() {
		val text = "A * sentence\n**bold**\n- item\n1. ----\n*\n-\n=\n_\n━\n \t\u00a0\n**\ufffc**\n*\n*\nEnd."
		assertEquals(emptyList<IntRange>(), NativeReadingEnhancements.sceneBreaks(text))
	}

	@Test
	fun titleIsAddedOnlyWhenMissingFromNarrativeContent() {
		val title = "Chapter 1 Nightmare Begins"
		assertEquals(title, NativeReadingEnhancements.missingTitle(title, "Story prose.", false))
		assertNull(NativeReadingEnhancements.missingTitle(title, "Chapter 1: Nightmare Begins\nStory prose.", false))
		assertNull(NativeReadingEnhancements.missingTitle(title, "Ch 1\nStory prose.", false))
		assertNull(NativeReadingEnhancements.missingTitle("Contents", "Chapter links", false))
		assertNull(NativeReadingEnhancements.missingTitle(title, "***", false))
		assertNull(NativeReadingEnhancements.missingTitle(title, "Chapter links", true))
	}
}
