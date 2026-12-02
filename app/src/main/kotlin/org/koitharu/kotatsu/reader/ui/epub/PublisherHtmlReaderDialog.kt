package org.koitharu.kotatsu.reader.ui.epub

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import org.koitharu.kotatsu.R
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

internal data class PublisherHtmlChapter(val archive: File, val entry: String, val title: String)

/**
 * Proof of concept: one WebView, one chapter at a time, original bytes from the EPUB.
 * The native reader remains available and keeps its own text-offset-based reading state.
 */
internal class PublisherHtmlReaderDialog(
	context: Context,
	private val chapters: List<PublisherHtmlChapter>,
	initialChapter: Int,
	onClosed: (Int) -> Unit,
) : Dialog(context, android.R.style.Theme_Material_Light_NoActionBar) {

	private val epubResources = PublisherHtmlResources(chapters.map { it.archive }.distinct())
	private val chapterUrls = chapters.map { epubResources.urlFor(it.archive, it.entry) }
	private val chapterPositions = chapterUrls.mapIndexed { index, uri -> key(uri) to index }.toMap()
	private var currentChapter = initialChapter.coerceIn(chapters.indices)
	private val webView = WebView(context)
	private val chapterButton = Button(context)
	private val previousButton = Button(context)
	private val nextButton = Button(context)
	private val closeButton = Button(context)

	init {
		val controls = LinearLayout(context).apply {
			orientation = LinearLayout.HORIZONTAL
			gravity = Gravity.CENTER_VERTICAL
		}
		previousButton.setText(R.string.epub_html_previous)
		nextButton.setText(R.string.epub_html_next)
		closeButton.setText(android.R.string.cancel)
		chapterButton.apply {
			isSingleLine = true
			ellipsize = TextUtils.TruncateAt.END
			setOnClickListener {
				AlertDialog.Builder(context)
					.setTitle(R.string.epub_html_chapters)
					.setItems(chapters.map { it.title }.toTypedArray()) { _, index -> openChapter(index) }
					.show()
			}
		}
		previousButton.setOnClickListener { openChapter(currentChapter - 1) }
		nextButton.setOnClickListener { openChapter(currentChapter + 1) }
		closeButton.setOnClickListener { dismiss() }
		controls.addView(previousButton)
		controls.addView(chapterButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
		controls.addView(nextButton)
		controls.addView(closeButton)
		val layout = LinearLayout(context).apply {
			orientation = LinearLayout.VERTICAL
			addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
			addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
		}
		webView.apply {
			setBackgroundColor(Color.WHITE)
			settings.apply {
				javaScriptEnabled = false
				allowFileAccess = false
				allowContentAccess = false
				domStorageEnabled = false
				mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
				setSupportMultipleWindows(false)
				setGeolocationEnabled(false)
				setSupportZoom(true)
				builtInZoomControls = true
				displayZoomControls = false
				useWideViewPort = false
			}
			webViewClient = object : WebViewClient() {
				override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
					epubResources.response(request.url, request.method)

				override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
					!request.isForMainFrame || chapterPositions[key(request.url)] == null ||
						!epubResources.isLocal(request.url)

				override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
					chapterPositions[key(Uri.parse(url))]?.let {
						currentChapter = it
						updateControls()
					}
				}
			}
		}
		setContentView(layout)
		setOnDismissListener {
			webView.stopLoading()
			layout.removeView(webView)
			webView.destroy()
			epubResources.close()
			onClosed(currentChapter)
		}
		openChapter(currentChapter)
	}

	override fun show() {
		super.show()
		window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
	}

	private fun openChapter(index: Int) {
		if (index !in chapters.indices) return
		currentChapter = index
		updateControls()
		webView.loadUrl(chapterUrls[index].toString())
	}

	private fun updateControls() {
		chapterButton.text = chapters[currentChapter].title
		previousButton.isEnabled = currentChapter > 0
		nextButton.isEnabled = currentChapter < chapters.lastIndex
	}

	private fun key(uri: Uri): String = uri.host.orEmpty() + uri.path.orEmpty()
}

/**
 * Each archive has its own synthetic HTTPS origin. Relative and root-relative links resolve as
 * usual, but no URL is ever fetched from the network or mapped onto the device filesystem.
 * Zip streams are opened on WebView's request thread and closed by WebView after consumption.
 */
internal class PublisherHtmlResources(private val archives: List<File>) : java.io.Closeable {
	private val lock = Any()
	private val opened = HashMap<Int, ZipFile>()
	private var closed = false

	fun urlFor(archive: File, entry: String): Uri {
		val index = archives.indexOf(archive)
		require(index >= 0)
		return Uri.Builder().scheme("https").authority(host(index)).apply {
			entry.trimStart('/').split('/').forEach { appendPath(it) }
		}.build()
	}

	fun isLocal(uri: Uri): Boolean = archiveIndex(uri) != null

	private fun archiveIndex(uri: Uri): Int? {
		if (uri.scheme != "https" || uri.port != -1 || uri.userInfo != null) return null
		return archives.indices.firstOrNull { uri.host == host(it) }
	}

	fun response(uri: Uri, method: String): WebResourceResponse {
		val index = archiveIndex(uri) ?: return error(403, "Forbidden")
		if (method != "GET") return error(403, "Forbidden")
		val entryName = safeEntry(uri.path) ?: return error(404, "Not Found")
		return synchronized(lock) {
			if (closed) return@synchronized error(404, "Not Found")
			runCatching {
				val zip = opened.getOrPut(index) { ZipFile(archives[index]) }
				val entry = zip.getEntry(entryName) ?: zip.getEntry("/" + entryName)
				if (entry == null || entry.isDirectory || entry.size > MAX_RESOURCE_BYTES) {
					return@synchronized error(404, "Not Found")
				}
				val mime = resourceMime(entryName)
				// Null encoding lets Chromium use the document's XML/HTML/CSS encoding declaration.
				WebResourceResponse(mime, null, 200, "OK", headers, zip.getInputStream(entry))
			}.getOrElse { error(404, "Not Found") }
		}
	}

	override fun close() {
		synchronized(lock) {
			closed = true
			opened.values.forEach { runCatching { it.close() } }
			opened.clear()
		}
	}

	private fun error(code: Int, reason: String): WebResourceResponse = WebResourceResponse(
		"text/plain", "UTF-8", code, reason, headers, ByteArrayInputStream(reason.toByteArray(Charsets.UTF_8)),
	)

	companion object {
		private const val MAX_RESOURCE_BYTES = 64L * 1024 * 1024
		private fun host(index: Int) = "epub-" + index + ".invalid"
		private val headers = mapOf(
			"Content-Security-Policy" to "default-src 'none'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; font-src 'self' data:; media-src 'self' data:; script-src 'none'; object-src 'none'; frame-src 'none'; connect-src 'none'; base-uri 'none'; form-action 'none'",
			"X-Content-Type-Options" to "nosniff",
			"Cache-Control" to "no-store",
		)

		// Uri.path is already percent-decoded. Never decode a second time or turn + into a space.
		internal fun safeEntry(path: String?): String? {
			val entry = path?.removePrefix("/") ?: return null
			if (entry.isBlank() || entry.contains('\\') || entry.contains('\u0000')) return null
			if (entry.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
			return entry
		}

		internal fun resourceMime(entry: String): String {
			val extension = entry.substringAfterLast('.', "").lowercase(Locale.ROOT)
			return when (extension) {
				"xhtml", "xht" -> "application/xhtml+xml"
				"html", "htm" -> "text/html"
				"css" -> "text/css"
				"svg", "svgz" -> "image/svg+xml"
				"woff" -> "font/woff"
				"woff2" -> "font/woff2"
				"ttf" -> "font/ttf"
				"otf" -> "font/otf"
				"png" -> "image/png"
				"jpg", "jpeg" -> "image/jpeg"
				"gif" -> "image/gif"
				"webp" -> "image/webp"
				else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
			}
		}
	}
}
