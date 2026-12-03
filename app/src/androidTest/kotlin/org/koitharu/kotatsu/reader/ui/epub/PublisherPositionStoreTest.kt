package org.koitharu.kotatsu.reader.ui.epub

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.reader.ui.ReaderState

@RunWith(AndroidJUnit4::class)
class PublisherPositionStoreTest {
	@Test
	fun retainsExactScrollCoordinateAndAnchor() {
		val position = PublisherReadingPosition(false, "layout-a", 1234.75, 987, -4.5, .42)
		assertEquals(position, PublisherReadingPosition.parse(JSONObject(position.json().toString())))
		assertNull(PublisherReadingPosition.parse(JSONObject().put("coordinate", -2)))
	}

	@Test
	fun onlyRestoresMatchingBookAndHistoryState() {
		val store = PublisherPositionStore(InstrumentationRegistry.getInstrumentation().targetContext)
		val book = Long.MIN_VALUE + 100
		val otherBook = book + 1
		val state = ReaderState(17, 4, ReaderState.encodeEpubOffset(345))
		val position = PublisherReadingPosition(true, "layout-b", 4.0, 290, 0.0, .4)
		try {
			store.clear(book)
			store.clear(otherBook)
			store.write(book, state, position)
			assertEquals(position, store.read(book, state))
			assertNull(store.read(otherBook, state))
			assertNull(store.read(book, state.copy(chapterId = 18)))
			assertNull(store.read(book, state.copy(page = 0)))
			assertNull(store.read(book, state.copy(scroll = 0)))
			store.clear(book)
			assertNull(store.read(book, state))
		} finally {
			store.clear(book)
			store.clear(otherBook)
		}
	}
}
