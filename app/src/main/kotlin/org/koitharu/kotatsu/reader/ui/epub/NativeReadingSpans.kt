package org.koitharu.kotatsu.reader.ui.epub

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.LineBackgroundSpan
import android.text.style.LineHeightSpan
import android.text.style.ReplacementSpan
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Reserve space on the first real line for a display-only heading.
 * The same spans are used by pagination and by TextView, so the chapter's
 * actual text, search offsets and selection/bookmark offsets never change.
 */
internal class NativeChapterHeadingSpan(
	title: String,
	bodyPaint: TextPaint,
	width: Int,
) : LineHeightSpan, LineBackgroundSpan {
	private val headingPaint = TextPaint(bodyPaint).apply {
		textSize *= 1.25f
		typeface = Typeface.create(typeface, Typeface.BOLD)
	}
	private val heading = StaticLayout.Builder.obtain(title, 0, title.length, headingPaint, width.coerceAtLeast(1))
		.setAlignment(Layout.Alignment.ALIGN_CENTER)
		.setIncludePad(false)
		.setMaxLines(4)
		.setEllipsize(TextUtils.TruncateAt.END)
		.build()
	private val above = ceil(bodyPaint.textSize * 1.1f).toInt()
	private val below = ceil(bodyPaint.textSize * 1.8f).toInt()
	private val reserved = above + heading.height + below

	override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, v: Int, fm: Paint.FontMetricsInt) {
		if (start != 0) return
		fm.ascent -= reserved
		fm.top -= reserved
	}

	override fun drawBackground(canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int,
		bottom: Int, text: CharSequence, start: Int, end: Int, lineNumber: Int) {
		if (start != 0) return
		headingPaint.color = paint.color
		val saved = canvas.save()
		try {
			canvas.translate(left + (right - left - heading.width) / 2f, (top + above).toFloat())
			heading.draw(canvas)
		} finally {
			canvas.restoreToCount(saved)
		}
	}
}

/** Suppress only the drawing of asterisks, not their characters or measured width. */
internal class NativeSceneMarkerSpan : ReplacementSpan() {
	override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
		ceil(paint.measureText(text, start, end)).toInt()

	override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float,
		top: Int, y: Int, bottom: Int, paint: Paint) = Unit
}

/** Match the HTML scene break: inset, lower contrast, independent of chapter boundaries. */
internal class NativeSceneLineSpan(private val density: Float) : LineBackgroundSpan {
	override fun drawBackground(canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int,
		bottom: Int, text: CharSequence, start: Int, end: Int, lineNumber: Int) {
		val linePaint = Paint(paint).apply {
			alpha = (paint.alpha * .7f).roundToInt()
			strokeWidth = density
			style = Paint.Style.STROKE
			isAntiAlias = true
		}
		val inset = (right - left) * .1f
		// Use the actual text baseline rather than the entire line box, which
		// can include the user's adjustable paragraph spacing.
		val y = baseline + (paint.ascent() + paint.descent()) / 2f
		canvas.drawLine(left + inset, y, right - inset, y, linePaint)
	}
}
