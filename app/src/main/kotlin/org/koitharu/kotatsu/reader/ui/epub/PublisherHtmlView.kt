package org.koitharu.kotatsu.reader.ui.epub

import android.content.Context
import android.net.Uri
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import org.json.JSONArray
import org.koitharu.kotatsu.R
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** One local-only Chromium surface, reused for the lifetime of the reader. */
internal class PublisherHtmlView(
	context: Context,
	chapters: List<PublisherHtmlChapter>,
	customFont: File,
	private val onProgress: () -> Unit,
	hiddenChapterIndices: Set<Int> = emptySet(),
) : WebView(context) {
	private val epubResources = PublisherHtmlResources(chapters.map { it.archive }.distinct(), customFont)
	private val originalChapterCount = chapters.size
	private val originalIndices = PublisherTocPages.visibleIndices(chapters.size, hiddenChapterIndices)
	private val urls = originalIndices.map { index -> chapters[index].let { epubResources.urlFor(it.archive, it.entry) } }
	private val positions = urls.mapIndexed { index, uri -> key(uri) to index }.toMap()
	private val scrollUrl = chapters.firstOrNull()?.let { epubResources.urlFor(it.archive, PublisherHtmlResources.SCROLL_DOCUMENT_PATH) }
	private val singleArchive = chapters.map { it.archive }.distinct().size == 1
	private val scrollUrls = JSONArray(urls.map { it.toString() }).toString()
	private val chapterTitles = originalIndices.map { chapters[it].title }
	private val scrollTitles = JSONArray(chapterTitles).toString()
	private var scrollHostLoaded = false
	private var scrollHostOpening = false
	private var scrollHostInitializing = false
	private var continuousDisabled = false
	private var scrollFraction = 0.0
	private var snapshotQueued = false
	private var snapshotInFlight = false
	private var snapshotAgain = false
	private var scrollSeekPending = false
	private var scrollSeekGeneration = 0
	private var snapshotRetries = 0
	private val continuous get() = !paged && singleArchive && scrollUrl != null && !continuousDisabled
	private var visibleChapter: Int = -1
	val chapter: Int get() = originalIndices.getOrNull(visibleChapter) ?: -1
	private var ready = false
	private var documentReady = false
	private var disposed = false
	private var pending = 0.0
	private var revision = 0
	private var css = ""
	private var bionic = false
	private var paged = false
	private var rtl = false
	private var downX = 0f
	private var downY = 0f
	private var startFraction = 0.0
	private var swipe = false
	private var multiTouch = false

	init {
		setTag(R.id.tag_epub_selectable_text, true)
		settings.apply {
			// Only app-generated evaluateJavascript calls run; the resource provider's CSP
			// forbids all book scripts, frames, forms and network connections. No JS bridge.
			javaScriptEnabled = true
			allowFileAccess = false
			allowContentAccess = false
			domStorageEnabled = false
			mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
			setSupportMultipleWindows(false)
			setGeolocationEnabled(false)
			setSupportZoom(false)
			useWideViewPort = false
		}
		webViewClient = object : WebViewClient() {
			override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
				epubResources.response(request.url, request.method)

			override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
				if (!epubResources.isLocal(request.url)) return true
				if (continuous) return request.isForMainFrame || positions[key(request.url)] == null
				if (!request.isForMainFrame) return true
				val target = positions[key(request.url)] ?: return true
				if (target != visibleChapter) {
					visibleChapter = target
					pending = 0.0
					ready = false
					documentReady = false
					revision++
				}
				return false
			}

			override fun onPageFinished(view: WebView, url: String) {
				if (disposed) return
				if (continuous) {
					if (key(Uri.parse(url)) == scrollUrl?.let(::key) && !scrollHostLoaded) initializeScrollHost()
					return
				}
				if (positions[key(Uri.parse(url))] != visibleChapter || documentReady) return
				documentReady = true
				applyStyle(pending)
			}
		}
	}

	private fun key(uri: Uri) = uri.host.orEmpty() + uri.path.orEmpty()
	private fun extent() = if (paged) width else height
	private fun maxScroll() = if (paged) {
		(computeHorizontalScrollRange() - width).coerceAtLeast(0)
	} else {
		(computeVerticalScrollRange() - height).coerceAtLeast(0)
	}
	val fraction: Double get() = if (continuous) scrollFraction else if (!ready) pending else {
		val max = maxScroll()
		if (max == 0) 0.0 else ((if (paged) scrollX else scrollY).toDouble() / max).coerceIn(0.0, 1.0)
	}
	val pageCount: Int get() = if (paged && ready && width > 0) {
		((maxScroll().toDouble() / width).roundToInt() + 1).coerceAtLeast(1)
	} else 0
	val pageIndex: Int get() = if (pageCount > 0) (fraction * (pageCount - 1)).roundToInt() else 0

	fun open(index: Int, position: Double) {
		if (index < 0 || index > (originalChapterCount - 1)) return
		val target = PublisherTocPages.targetIndex(originalIndices, index, chapter)
		openVisible(target, if (originalIndices.getOrNull(target) == index) position else 0.0)
	}

	private fun openVisible(index: Int, position: Double) {
		if (disposed || index !in urls.indices) return
		val target = position.coerceIn(0.0, 1.0)
		if (continuous) {
			openContinuous(index, target)
			return
		}
		if (visibleChapter == index) {
			if (ready) seek(target) else pending = target
			return
		}
		revision++
		ready = false
		documentReady = false
		visibleChapter = index
		pending = target
		loadUrl(urls[index].toString())
	}

	fun configure(style: String, background: Int, paginated: Boolean, rightToLeft: Boolean, boldPrefixes: Boolean) {
		val old = fraction
		val oldContinuous = continuous
		val oldChapter = visibleChapter
		setBackgroundColor(background)
		scrollBackground = background
		val changed = css != style || paged != paginated || rtl != rightToLeft || bionic != boldPrefixes
		css = style
		paged = paginated
		rtl = rightToLeft
		bionic = boldPrefixes
		isHorizontalScrollBarEnabled = !paged
		isVerticalScrollBarEnabled = !paged
		if (oldChapter >= 0 && oldContinuous != continuous) {
			revision++
			ready = false
			documentReady = false
			scrollHostLoaded = false
			scrollHostOpening = false
			scrollHostInitializing = false
			visibleChapter = -1
			openVisible(oldChapter, old)
		} else if (changed && continuous && scrollHostLoaded) {
			val color = colorCss(background)
			evaluateJavascript("window.dsReader?.style(" + JSONObject.quote(css) + "," + JSONObject.quote(color) + "," + bionic + ")") { queueSnapshot() }
		} else if (changed && documentReady) applyStyle(old)
	}

	private fun colorCss(color: Int) = "#%06X".format(color and 0xFFFFFF)
	private var scrollBackground = android.graphics.Color.WHITE

	private fun openContinuous(index: Int, position: Double) {
		visibleChapter = index
		scrollFraction = position
		pending = position
		scrollSeekPending = true
		scrollSeekGeneration++
		snapshotRetries = 0
		ready = false
		if (scrollHostLoaded) {
			evaluateJavascript("window.dsReader?.seek($index,$position)") { queueSnapshot() }
		} else if (!scrollHostOpening) {
			scrollHostOpening = true
			revision++
			loadUrl(scrollUrl.toString())
			val ticket = revision
			postDelayed({
				if (!disposed && continuous && revision == ticket && !scrollHostLoaded) fallbackToSingleChapter()
			}, 10000L)
		}
	}

	private fun initializeScrollHost() {
		if (scrollHostInitializing) return
		scrollHostInitializing = true
		val ticket = revision
		val script = PUBLISHER_SCROLL_SCRIPT + "\nwindow.dsReader.init(" + scrollUrls + "," + scrollTitles + "," + visibleChapter + "," +
			scrollFraction + "," + JSONObject.quote(css) + "," + JSONObject.quote(colorCss(scrollBackground)) + "," + bionic + "); true;"
		evaluateJavascript(script) { result ->
			if (disposed || ticket != revision || !continuous) return@evaluateJavascript
			scrollHostInitializing = false
			if (result != "true") { fallbackToSingleChapter(); return@evaluateJavascript }
			scrollHostLoaded = true
			scrollHostOpening = false
			evaluateJavascript("window.dsReader.style(" + JSONObject.quote(css) + "," +
				JSONObject.quote(colorCss(scrollBackground)) + "," + bionic + ");window.dsReader.seek($visibleChapter,$scrollFraction);") {
				queueSnapshot()
			}
		}
	}

	private fun queueSnapshot() {
		if (disposed || !continuous || !scrollHostLoaded) return
		if (snapshotInFlight) {
			snapshotAgain = true
			return
		}
		if (snapshotQueued) return
		snapshotQueued = true
		postDelayed({
			snapshotQueued = false
			if (disposed || !continuous || !scrollHostLoaded) return@postDelayed
			snapshotInFlight = true
			val ticket = revision
			val seekTicket = scrollSeekGeneration
			evaluateJavascript("window.dsReader?.snapshot()") { json ->
				snapshotInFlight = false
				if (disposed || !continuous || ticket != revision) return@evaluateJavascript
				if (seekTicket != scrollSeekGeneration) { queueSnapshot(); return@evaluateJavascript }
				val result = runCatching { JSONObject(json) }.getOrNull()
				val index = result?.optInt("chapter", -1) ?: -1
				if (index in urls.indices && result != null && result.optBoolean("ready")) {
					if (!scrollSeekPending || index == visibleChapter) {
						visibleChapter = index
						scrollFraction = result.optDouble("fraction", 0.0).coerceIn(0.0, 1.0)
						scrollSeekPending = false
						snapshotRetries = 0
						ready = true
						onProgress()
					}
				}
				val repeat = snapshotAgain || scrollSeekPending || !ready || result?.optBoolean("ready") != true
				snapshotAgain = false
				if (repeat) {
					if (snapshotRetries++ < 120) queueSnapshot()
					else if (scrollSeekPending && !ready) fallbackToSingleChapter()
				}
			}
		}, 65L)
	}

	// A failed sandbox/renderer initialization must not leave a book blank. Older WebViews
	// retain the previous single-visibleChapter renderer for this reader session.
	private fun fallbackToSingleChapter() {
		if (!continuous || disposed || visibleChapter !in urls.indices) return
		val index = visibleChapter
		val position = scrollFraction
		continuousDisabled = true
		scrollHostLoaded = false
		scrollHostOpening = false
		scrollHostInitializing = false
		scrollSeekPending = false
		visibleChapter = -1
		openVisible(index, position)
	}

	private fun applyStyle(position: Double) {
		ready = false
		pending = position
		val ticket = ++revision
		val styleText = JSONObject.quote(css)
		val titleText = JSONObject.quote(chapterTitles.getOrNull(visibleChapter).orEmpty())
		val script = """
			(function(){
				const ns='http://www.w3.org/1999/xhtml';
				let s=document.getElementById('__dropsauce_style');
				if(!s){s=document.createElementNS(ns,'style');s.id='__dropsauce_style';
					(document.head||document.documentElement).appendChild(s);}
				s.textContent=$styleText;
				const body=document.body;
				if(!body)return;
				${PUBLISHER_COMMENT_FOOTER_SCRIPT}(body);
				${PUBLISHER_READING_ENHANCEMENTS_SCRIPT}(body,$titleText);
				const existing=body.querySelectorAll('b[data-dropsauce-bionic]');
				if(!$bionic){
					existing.forEach(e=>e.replaceWith(document.createTextNode(e.textContent)));
					body.normalize();
				}else if(existing.length===0){
					const walker=document.createTreeWalker(body,NodeFilter.SHOW_TEXT);
					const nodes=[];
					while(walker.nextNode()){
						const n=walker.currentNode,p=n.parentElement;
						if(p && !p.closest('svg,math,script,style,pre,code,ruby,rt,textarea,button,[data-dropsauce-chapter-heading],[data-dropsauce-scene-break]'))nodes.push(n);
					}
					for(const n of nodes){
						const re=/[A-Za-z]+/g,t=n.nodeValue,f=document.createDocumentFragment();
						let m,last=0,changed=false;
						while((m=re.exec(t))){
							const w=m[0],bounds=[0,4,12,17,24,29,35,42,48],i=bounds.findIndex(v=>w.length<=v);
							const k=Math.max(0,Math.min(w.length,w.length-(i<0?bounds.length:i)));
							if(!k)continue;
							f.append(document.createTextNode(t.slice(last,m.index)));
							const b=document.createElementNS(ns,'b');b.setAttribute('data-dropsauce-bionic','');
							b.textContent=w.slice(0,k);f.append(b,document.createTextNode(w.slice(k)));
							last=m.index+w.length;changed=true;
						}
						if(changed){f.append(document.createTextNode(t.slice(last)));n.replaceWith(f);}
					}
				}
			})()
		""".trimIndent()
		evaluateJavascript(script) {
			if (disposed || revision != ticket) return@evaluateJavascript
			postDelayed({
				if (!disposed && revision == ticket) {
					ready = true
					seek(pending)
					onProgress()
				}
			}, 100L)
		}
	}

	fun seek(position: Double) {
		pending = position.coerceIn(0.0, 1.0)
		if (continuous) { if (visibleChapter >= 0) openContinuous(visibleChapter, pending); return }
		if (!ready || disposed) return
		val max = maxScroll()
		val raw = (max * pending).roundToInt()
		val target = if (paged && width > 0 && pending < 1.0) {
			((raw.toDouble() / width).roundToInt() * width).coerceAtMost(max)
		} else raw
		if (paged) scrollTo(target, 0) else scrollTo(0, target)
		onProgress()
	}

	fun step(delta: Int) {
		if (!ready || delta == 0) return
		if (continuous) { scrollBy(0, (height * 0.9 * delta).roundToInt()); return }
		val current = if (paged) scrollX else scrollY
		val max = maxScroll()
		val step = (extent() * if (paged) 1.0 else 0.9).roundToInt().coerceAtLeast(1)
		when {
			delta > 0 && current >= max - 2 -> openVisible(visibleChapter + 1, 0.0)
			delta < 0 && current <= 2 -> openVisible(visibleChapter - 1, 1.0)
			paged -> seek((current.toDouble() + step * delta) / max.coerceAtLeast(1))
			else -> scrollTo(0, (current + step * delta).coerceIn(0, max))
		}
	}

	fun scrollPixels(delta: Int): Boolean {
		if (!ready || paged || delta == 0) return false
		if (continuous) {
			if (!canScrollVertically(if (delta > 0) 1 else -1)) { queueSnapshot(); return false }
			scrollBy(0, delta)
			return true
		}
		if (!canScrollVertically(if (delta > 0) 1 else -1)) {
			val target = visibleChapter + if (delta > 0) 1 else -1
			if (target !in urls.indices) return false
			openVisible(target, if (delta > 0) 0.0 else 1.0)
			return true
		}
		scrollBy(0, delta)
		return true
	}

	override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
		super.onScrollChanged(l, t, oldl, oldt)
		if (continuous) { snapshotRetries = 0; queueSnapshot() } else if (ready && !disposed) onProgress()
	}

	override fun onTouchEvent(event: MotionEvent): Boolean {
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				downX = event.x; downY = event.y
				startFraction = fraction; swipe = false; multiTouch = false
			}
			MotionEvent.ACTION_POINTER_DOWN -> multiTouch = true
			MotionEvent.ACTION_MOVE -> {
				val dx = event.x - downX
				val dy = event.y - downY
				if (ready && paged && !multiTouch && !swipe &&
					abs(dx) > 24 * resources.displayMetrics.density && abs(dx) > abs(dy) * 1.5f) {
					val cancel = MotionEvent.obtain(event)
					cancel.action = MotionEvent.ACTION_CANCEL
					super.onTouchEvent(cancel)
					cancel.recycle()
					swipe = true
				}
				if (swipe) return true
			}
			MotionEvent.ACTION_UP -> {
				if (swipe) {
					swipe = false
					val forward = event.x < downX
					step(if (forward != rtl) 1 else -1)
					return true
				}
				val result = super.onTouchEvent(event)
				val dy = event.y - downY
				if (ready && !continuous && !paged && !multiTouch && abs(dy) > 64 * resources.displayMetrics.density &&
					abs(dy) > abs(event.x - downX) * 1.5f) {
					if (dy < 0 && startFraction >= 0.99) openVisible(visibleChapter + 1, 0.0)
					if (dy > 0 && startFraction <= 0.01) openVisible(visibleChapter - 1, 1.0)
					if (dy < 0 && maxScroll() == 0) openVisible(visibleChapter + 1, 0.0)
				}
				return result
			}
			MotionEvent.ACTION_CANCEL -> swipe = false
		}
		return super.onTouchEvent(event)
	}

	fun dispose() {
		disposed = true
		ready = false
		revision++
		stopLoading()
		(parent as? android.view.ViewGroup)?.removeView(this)
		destroy()
		epubResources.close()
	}
}
