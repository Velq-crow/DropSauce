package org.koitharu.kotatsu.reader.ui.epub

import kotlin.math.abs
import kotlin.math.roundToInt

/** Device-bounded launch velocity and overflow-safe relative scroll coordinates. */
internal object PublisherScrollMotion {
	fun velocity(raw: Float, minimum: Int, maximum: Int): Int {
		if (!raw.isFinite() || maximum <= 0) return 0
		val capped = raw.coerceIn(-maximum.toFloat(), maximum.toFloat()).roundToInt()
		return if (abs(capped.toLong()) >= minimum.coerceAtLeast(0)) capped else 0
	}

	// Use the current actual position, not the scroller's absolute origin.
	// Continuous iframe window insertion/removal can rebase the native offset.
	fun advance(current: Int, delta: Int, maximum: Int): Int =
		(current.toLong() + delta.toLong()).coerceIn(0L, maximum.coerceAtLeast(0).toLong()).toInt()
}
