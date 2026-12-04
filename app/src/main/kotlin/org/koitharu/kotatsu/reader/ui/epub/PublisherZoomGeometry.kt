package org.koitharu.kotatsu.reader.ui.epub

import kotlin.math.abs
import kotlin.math.roundToInt

/** Page geometry is captured at scale one, not inferred from a zoomed compositor. */
internal data class PublisherLogicalPages(val count: Int, val maxOffset: Int) {
	fun offset(page: Int): Int = PublisherPageGeometry.offset(page, count, maxOffset)
	fun index(offset: Int): Int = PublisherPageGeometry.index(offset.toDouble() / maxOffset.coerceAtLeast(1), count)

	companion object {
		// Use the original renderer's native column rounding once the scale-one
		// compositor has settled. Never sample this range during zoom.
		fun capture(nativeRange: Int, width: Int): PublisherLogicalPages =
			PublisherLogicalPages(PublisherPageGeometry.count(nativeRange,width),nativeRange.coerceAtLeast(0))

		fun fromLayout(columns: Int, nativeRange: Int, width: Int): PublisherLogicalPages {
			val measured = PublisherPageGeometry.count(nativeRange, width)
			val count = if (columns > 0) columns else measured
			// Preserve actual device-pixel rounding at scale one, but do not
			// accept a range that would imply a different number of columns.
			val extent = if (measured == count) nativeRange.coerceAtLeast(0)
				else ((count - 1).toLong() * width.coerceAtLeast(0)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
			return PublisherLogicalPages(count, extent)
		}
	}
}

internal object PublisherZoomGeometry {
	const val MIN = 1f
	const val MAX = 2.5f

	// visualViewport.scale is independent of devicePixelRatio. The reset
	// tolerance must be tiny: a 1% error adds two pages to a 176-page chapter.
	fun isUnit(scale: Double): Boolean = scale.isFinite() && abs(scale - 1.0) <= 0.0001

	fun reached(scale: Double, target: Float): Boolean =
		if (target <= MIN) isUnit(scale)
		else scale.isFinite() && abs(scale - target) <= 0.02

	fun rangeRestored(range: Int, baseline: Int): Boolean =
		abs(range.toLong() - baseline) <= 3L

	// Deliberately overshoot below the viewport's minimum so Chromium clamps
	// to exactly one instead of accumulating native-scale rounding error.
	fun requestFactor(scale: Double, target: Float): Float {
		if (target <= MIN) return 0.5f
		val actual = scale.takeIf { it.isFinite() && it > 0 } ?: 1.0
		return (target.coerceIn(MIN, MAX) / actual).toFloat().coerceIn(0.01f, 100f)
	}

	fun panOffset(base: Int, actualScale: Double, translation: Float, target: Float, maximum: Int): Int {
		val scale = actualScale.takeIf { it.isFinite() && it > 0 } ?: 1.0
		val value = base * scale - translation * scale / target.coerceAtLeast(MIN)
		return value.coerceIn(0.0, maximum.coerceAtLeast(0).toDouble()).roundToInt()
	}
}
