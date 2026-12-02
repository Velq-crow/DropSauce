package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PublisherHtmlResourcesTest {
	@Test
	fun resourceNamesPreserveDecodedSpacesPlusAndPercent() {
		assertEquals("OPS/art/a+b %20.png", PublisherHtmlResources.safeEntry("/OPS/art/a+b %20.png"))
	}

	@Test
	fun invalidPathsAreRejected() {
		listOf(null, "", "/", "/../secret", "/OPS/./chapter.xhtml", "/OPS//chapter.xhtml", "/OPS\\book", "/a\u0000b").forEach {
			assertNull(PublisherHtmlResources.safeEntry(it))
		}
	}

	@Test
	fun publisherContentHasCorrectMimeTypes() {
		mapOf(
			"chapter.xhtml" to "application/xhtml+xml",
			"style.CSS" to "text/css",
			"cover.svg" to "image/svg+xml",
			"font.woff2" to "font/woff2",
			"art.jpg" to "image/jpeg",
		).forEach { (path, mime) ->
			assertEquals(mime, PublisherHtmlResources.resourceMime(path))
		}
	}
}
