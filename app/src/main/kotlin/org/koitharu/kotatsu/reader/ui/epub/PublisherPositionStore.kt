package org.koitharu.kotatsu.reader.ui.epub

import android.content.Context
import org.json.JSONObject
import org.koitharu.kotatsu.reader.ui.ReaderState

/**
 * Keep HTML-only geometry next to existing history without changing its schema.
 * Match the full history state, not just a chapter ID: a chapter-list jump,
 * bookmark, native reader or older imported history must not restore a stale
 * HTML location. One record per book; no chapter text is stored.
 */
internal class PublisherPositionStore(context: Context) {
	private val prefs = context.applicationContext.getSharedPreferences("epub_html_positions", Context.MODE_PRIVATE)

	fun read(bookId: Long, state: ReaderState): PublisherReadingPosition? =
		runCatching {
			val record = JSONObject(prefs.getString(bookId.toString(), null) ?: return null)
			if (record.optLong("chapter") != state.chapterId || record.optInt("page") != state.page ||
				record.optInt("scroll") != state.scroll) return null
			PublisherReadingPosition.parse(record.optJSONObject("position"))
		}.getOrNull()

	fun write(bookId: Long, state: ReaderState, position: PublisherReadingPosition) {
		val value = JSONObject().put("chapter", state.chapterId).put("page", state.page)
			.put("scroll", state.scroll).put("position", position.json()).toString()
		val key = bookId.toString()
		if (prefs.getString(key, null) != value) prefs.edit().putString(key, value).apply()
	}

	fun clear(bookId: Long) {
		val key = bookId.toString()
		if (prefs.contains(key)) prefs.edit().remove(key).apply()
	}
}
