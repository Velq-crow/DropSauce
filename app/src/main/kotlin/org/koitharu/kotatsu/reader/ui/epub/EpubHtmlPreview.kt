package org.koitharu.kotatsu.reader.ui.epub

import android.app.Dialog
import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * Experimental local EPUB renderer. Serve original archive entries at an isolated
 * HTTPS origin so Chromium resolves relative CSS, fonts and SVG references itself.
 * No extraction, remote networking, book scripts or JavaScript bridge.
 */
internal fun showEpubHtmlPreview(context: Context, archive: File, entries: List<String>, initial: Int) {
    if (entries.isEmpty()) return
    val dialog = Dialog(context)
    val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val bar = LinearLayout(context)
    val previous = Button(context).apply { text = "Previous" }
    val next = Button(context).apply { text = "Next" }
    val close = Button(context).apply { text = "Close" }
    val status = TextView(context)
    val web = WebView(context)
    var index = initial.coerceIn(entries.indices)
    val host = "epub-preview.invalid"
    fun permitted(uri: Uri): Boolean = uri.scheme == "https" && uri.host == host &&
        uri.port == -1 && uri.pathSegments.firstOrNull() == "book"
    fun blocked() = WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
        emptyMap(), ByteArrayInputStream(ByteArray(0)))
    fun mime(path: String): String = when (path.substringAfterLast('.').lowercase()) {
        "xhtml", "xht" -> "application/xhtml+xml"
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "svg" -> "image/svg+xml"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "avif" -> "image/avif"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "xml" -> "application/xml"
        else -> "application/octet-stream"
    }
    fun updateControls() {
        status.text = "${index + 1} / ${entries.size}"
        previous.isEnabled = index > 0
        next.isEnabled = index < entries.lastIndex
    }
    fun loadChapter(position: Int) {
        index = position.coerceIn(entries.indices)
        updateControls()
        val builder = Uri.Builder().scheme("https").authority(host).appendPath("book")
        entries[index].trimStart('/').split('/').forEach { builder.appendPath(it) }
        web.loadUrl(builder.build().toString())
    }
    web.settings.apply {
        javaScriptEnabled = false
        allowFileAccess = false
        allowContentAccess = false
        blockNetworkLoads = true
        builtInZoomControls = true
        displayZoomControls = false
        useWideViewPort = true
        loadWithOverviewMode = true
    }
    web.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            !permitted(request.url)

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val uri = request.url
            if (!permitted(uri) || request.method != "GET") return blocked()
            val parts = uri.pathSegments.drop(1)
            if (parts.isEmpty() || parts.any { it == "." || it == ".." || '/' in it || '\\' in it }) return blocked()
            val path = parts.joinToString("/")
            return try {
                // Open per request so a cancelled navigation cannot race archive teardown.
                val zip = ZipFile(archive)
                try {
                    val item = zip.getEntry(path) ?: zip.getEntry("/$path")
                    if (item == null || item.isDirectory) {
                        zip.close()
                        blocked()
                    } else {
                        val stream = object : java.io.FilterInputStream(zip.getInputStream(item)) {
                            override fun close() {
                                try { super.close() } finally { zip.close() }
                            }
                        }
                        WebResourceResponse(mime(path), null, 200, "OK", mapOf(
                            "Content-Security-Policy" to "default-src 'none'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; font-src 'self' data:; script-src 'none'; frame-src 'none'; base-uri 'none'; form-action 'none'",
                            "X-Content-Type-Options" to "nosniff"
                        ), stream)
                    }
                } catch (e: Exception) {
                    zip.close()
                    throw e
                }
            } catch (_: Exception) { blocked() }
        }

        override fun onPageFinished(view: WebView, url: String) {
            val uri = Uri.parse(url)
            if (permitted(uri)) {
                val found = entries.indexOfFirst { it.trimStart('/') == uri.pathSegments.drop(1).joinToString("/") }
                if (found >= 0) { index = found; updateControls() }
            }
        }
    }
    previous.setOnClickListener { loadChapter(index - 1) }
    next.setOnClickListener { loadChapter(index + 1) }
    close.setOnClickListener { dialog.dismiss() }
    bar.addView(previous)
    bar.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    bar.addView(next)
    bar.addView(close)
    column.addView(bar)
    column.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    dialog.setContentView(column)
    dialog.setOnDismissListener {
        web.stopLoading()
        column.removeView(web)
        web.destroy()
    }
    dialog.show()
    dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    loadChapter(index)
}
