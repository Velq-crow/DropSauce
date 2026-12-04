package org.koitharu.kotatsu.reader.ui.epub

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Html
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.Layout
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import android.text.style.LineHeightSpan
import androidx.core.graphics.ColorUtils
import androidx.core.text.HtmlCompat
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.math.roundToInt

/**
 * A deliberately small HTML/CSS extension for the native novel reader.
 * Box decorations are spans, not images or replacement characters, so the chapter's text
 * remains available to Android selection, search, progress and TTS.
 */
internal object NativeHtmlBoxes {
	const val MAX_CSS_LENGTH = 256 * 1024
	private const val START = "dsboxstart"
	private const val END = "dsboxend"
	private val comments = Regex("""/\*[\s\S]*?\*/""")
	private val rules = Regex("""([^{}]+)\{([^{}]*)\}""")
	private val blocks = "div,p,section,aside,article,blockquote,pre,figure,header,footer,fieldset"
	private val boxClasses = setOf(
		"box", "system-box", "system-message", "system-notification",
		"notification-box", "message-box", "status-window", "system-window",
	)

	/**
	 * Match a limited set of CSS declarations using Jsoup selectors. No CSS scripts,
	 * network requests, nested at-rules, layout engine, or full cascade are implemented.
	 * Only outermost matching blocks are marked to avoid overlapping page decorations.
	 */
	fun mark(document: Document, stylesheet: (String) -> String? = { null }): Int {
		// Do not interpret source-provided marker elements.
		document.select("$START,$END").forEach { it.unwrap() }
		val candidates = document.body().select(blocks).filter { it.text().isNotBlank() }
		if (candidates.isEmpty()) return 0
		val styles = HashMap<Element, MutableMap<String, String>>()
		val candidateSet = candidates.toHashSet()
		var remaining = MAX_CSS_LENGTH
		for (element in document.select("style,link[rel=stylesheet][href]")) {
			if (remaining <= 0) break
			val css = if (element.normalName() == "style") {
				element.data()
			} else {
				runCatching { stylesheet(element.attr("href")) }.getOrNull().orEmpty()
			}
			val bounded = css.take(remaining)
			remaining -= bounded.length
			for (rule in rules.findAll(comments.replace(bounded, "")).take(512)) {
				val selector = rule.groupValues[1].trim()
				if (selector.startsWith("@") || selector.length > 512) continue
				val declarations = declarations(rule.groupValues[2])
				if (declarations.isEmpty()) continue
				val matches = runCatching { document.select(selector) }.getOrNull() ?: continue
				for (match in matches) {
					if (match in candidateSet) {
						styles.getOrPut(match) { HashMap() }.putAll(declarations)
					}
				}
			}
		}
		val selected = HashSet<Element>()
		for (element in candidates) {
			val properties = styles[element] ?: HashMap()
			properties.putAll(declarations(element.attr("style")))
			val hasBoxClass = element.classNames().any { it.lowercase() in boxClasses }
			// Fieldsets have a visible browser-default border even without author CSS.
			if (element.normalName() != "fieldset" && !hasBoxClass && !isBox(properties)) continue
			if (element.parents().any { it in selected }) continue
			selected.add(element)
			element.prependElement(START)
			element.appendElement(END)
			// Android ignores fieldset semantics; normalize to a supported block after matching CSS.
			if (element.normalName() == "fieldset") element.tagName("div")
		}
		return selected.size
	}

	private fun declarations(css: String): Map<String, String> = buildMap {
		for (part in css.split(';')) {
			val separator = part.indexOf(':')
			if (separator <= 0) continue
			val key = part.substring(0, separator).trim().lowercase()
			if (key == "background" || key == "background-color" || key.startsWith("border")) {
				put(key, part.substring(separator + 1).substringBefore("!important").trim().lowercase())
			}
		}
	}

	private fun isBox(properties: Map<String, String>): Boolean {
		val background = properties["background-color"] ?: properties["background"]
		if (!background.isNullOrBlank() && background !in setOf("transparent", "none", "inherit", "initial", "unset")) {
			return true
		}
		return properties.any { (name, value) ->
			// Border radius or color alone does not establish a visible border.
			name in setOf("border", "border-top", "border-right", "border-bottom", "border-left", "border-style",
				"border-top-style", "border-right-style", "border-bottom-style", "border-left-style") &&
				value.split(Regex("""\s+""")).any { it in setOf("solid", "dashed", "dotted", "double", "groove", "ridge", "inset", "outset") } &&
				!value.split(Regex("""\s+""")).any { it in setOf("0", "0px", "none", "hidden") }
		}
	}

	fun convert(html: String, count: Int, images: Html.ImageGetter, density: Float): Spanned {
		if (count == 0) return HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY, images, null)
		var start: Int? = null
		val ranges = ArrayList<Pair<Int, Int>>(count)
		val parsed = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY, images,
			Html.TagHandler { opening, tag, output, _ ->
				if (!opening) return@TagHandler
				when {
					tag.equals(START, ignoreCase = true) -> start = output.length
					tag.equals(END, ignoreCase = true) -> {
						start?.let { if (output.length > it) ranges.add(it to output.length) }
						start = null
					}
				}
			})
		val result = SpannableString(parsed)
		for ((from, to) in ranges) {
			var first = from.coerceIn(0, result.length)
			var last = to.coerceIn(first, result.length)
			while (first < last && result[first].isWhitespace()) first++
			while (last > first && result[last - 1].isWhitespace()) last--
			if (first < last) {
				result.setSpan(NativeBoxSpan(density), first, last, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
			}
		}
		return result
	}
}

/**
 * Paint a continuous, theme-adaptive block behind the native text. Page slices copy
 * spans, so each visible fragment gets its own top/bottom border. Padding participates
 * in StaticLayout measurement as well as actual TextView layout.
 */
private class NativeBoxSpan(density: Float) : LeadingMarginSpan, LineBackgroundSpan, LineHeightSpan {
	private val inset = (10 * density).roundToInt().coerceAtLeast(1)
	private val pad = (4 * density).roundToInt().coerceAtLeast(1)
	private val stroke = density.coerceAtLeast(1f)
	private val brush = Paint(Paint.ANTI_ALIAS_FLAG)

	override fun getLeadingMargin(first: Boolean): Int = inset

	override fun drawLeadingMargin(
		c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int,
		bottom: Int, text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout,
	) = Unit

	override fun chooseHeight(
		text: CharSequence, start: Int, end: Int, spanstartv: Int, v: Int, fm: Paint.FontMetricsInt,
	) {
		val spanned = text as? Spanned ?: return
		if (start <= spanned.getSpanStart(this)) {
			fm.ascent -= pad
			fm.top -= pad
		}
		if (end >= spanned.getSpanEnd(this)) {
			fm.descent += pad
			fm.bottom += pad
		}
	}

	override fun drawBackground(
		canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int,
		bottom: Int, text: CharSequence, start: Int, end: Int, lineNumber: Int,
	) {
		val spanned = text as? Spanned ?: return
		val from = spanned.getSpanStart(this)
		val to = spanned.getSpanEnd(this)
		if (from < 0 || start >= to || end <= from || right - left <= stroke * 2) return
		val l = left + stroke / 2
		val r = right - stroke / 2
		val t = top.toFloat()
		val b = bottom.toFloat()
		brush.style = Paint.Style.FILL
		brush.color = ColorUtils.setAlphaComponent(paint.color, 22)
		canvas.drawRect(RectF(l, t, r, b), brush)
		brush.color = ColorUtils.setAlphaComponent(paint.color, 120)
		brush.strokeWidth = stroke
		canvas.drawLine(l, t, l, b, brush)
		canvas.drawLine(r, t, r, b, brush)
		if (start <= from) canvas.drawLine(l, t + stroke / 2, r, t + stroke / 2, brush)
		if (end >= to) canvas.drawLine(l, b - stroke / 2, r, b - stroke / 2, brush)
	}
}
