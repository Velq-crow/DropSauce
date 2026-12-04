package org.koitharu.kotatsu.reader.ui.epub

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NativeHtmlBoxesTest {
	@Test
	fun inlineBoxKeepsTextAndMarksOnlyTheBox() {
		val doc = Jsoup.parse("<p>Before</p><div style='border: 1px solid black'><p>System message</p></div><p>After</p>")
		val text = doc.body().text()
		assertEquals(1, NativeHtmlBoxes.mark(doc))
		assertEquals(text, doc.body().text())
		assertNotNull(doc.selectFirst("div > dsboxstart"))
		assertNotNull(doc.selectFirst("div > dsboxend"))
		assertNull(doc.selectFirst("body > p > dsboxstart"))
	}

	@Test
	fun embeddedAndLinkedCssSelectorsAreRecognized() {
		val doc = Jsoup.parse("<head><style>.notice { background-color: blue }</style><link rel='stylesheet' href='book.css'></head><body><p class='notice'>A</p><p class='window'>B</p><p>C</p></body>")
		assertEquals(2, NativeHtmlBoxes.mark(doc) { if (it == "book.css") ".window { border: 1px solid }" else null })
		assertEquals(2, doc.select("dsboxstart").size)
	}

	@Test
	fun nestedBoxesAreNotDecoratedTwice() {
		val doc = Jsoup.parse("<div class='system-box'><p class='message-box'>Notice</p></div>")
		assertEquals(1, NativeHtmlBoxes.mark(doc))
		assertNull(doc.selectFirst("p > dsboxstart"))
	}

	@Test
	fun unstyledFieldsetIsANativeSystemBox() {
		// Mirrors the actual ORV EPUB structure, with synthetic content.
		val doc = Jsoup.parse("<section><p>Before</p><fieldset><h3 style='text-align:center;'>Notification</h3><p>Objective</p><p>Reward</p></fieldset><p>After</p></section>")
		val original = doc.body().text()
		assertEquals(1, NativeHtmlBoxes.mark(doc))
		assertEquals(original, doc.body().text())
		assertNotNull(doc.selectFirst("div > dsboxstart"))
		assertNotNull(doc.selectFirst("div > dsboxend"))
		assertNull(doc.selectFirst("fieldset"))
	}

	@Test
	fun ordinaryParagraphsAndInvisibleBordersStayUnmarked() {
		val doc = Jsoup.parse("<p>Normal</p><div style='border:none;background:transparent'>Still normal</div>")
		assertEquals(0, NativeHtmlBoxes.mark(doc))
		assertEquals(0, doc.select("dsboxstart").size)
	}
}
