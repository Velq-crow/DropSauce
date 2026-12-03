package org.koitharu.kotatsu.reader.ui.epub

import kotlin.math.roundToInt

/** Convert a freshly measured CSS coordinate to a bounded native scroll target. */
internal object PublisherScrollRestore {
	fun target(nativeRange: Int, scale: Double, anchorY: Double, fraction: Double): Int {
		val max = nativeRange.coerceAtLeast(0)
		val position = if (anchorY.isFinite() && scale.isFinite() && scale > 0) {
			anchorY * scale
		} else {
			max * fraction.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0).let { it ?: 0.0 }
		}
		return position.coerceIn(0.0, max.toDouble()).roundToInt()
	}
}
