# HTML5 reader performance and regression testing

Branch: feature/html5-reader-default. Test against the original reader on main with the same book, font, margins, reading mode and animation setting. Do not change the stable PR while testing.

## Automated checks

- Run the Android project unit tests (`./gradlew :app:testGithubDebugUnitTest`, or the equivalent task for your build variant).
- Run `python scripts/test_html5_reader_browser.py` with Python Playwright and Chromium installed. The harness reads the actual JavaScript embedded in the Kotlin sources. Desktop Chromium does not reproduce Android floating selection handles or the Android compositor.
- Build the preview APK (`./gradlew :app:assembleGithubDebug` for the GitHub debug variant).

## Device scenarios (verbose logging enabled)

| Area | Steps | Expected result | Log markers |
| --- | --- | --- | --- |
| Typography | Drag font, line-height and paragraph spacing rapidly; return to original value; repeat in paged and scroll modes, then close/reopen | Final setting applied once per settled burst, no unexpected position jump; publisher-style mode does not rebuild unnecessarily | style commit, layout result, paged ready |
| Pagination | Short slow drag; fast flick; reverse direction; repeated swipes during animation; RTL; animation disabled | One complete page per committed gesture, cancellation settles correctly, no partial page | page down, page swipe, page settle, page settled |
| Chapter boundary | Traverse previous/next local, downloaded and online chapters; repeat with cold then warm illustration cache | Accurate page boundaries, less waiting for assets, no extra network access for imported books | open, paged prefetch, layout result, paged ready, chapter reveal |
| Selection | Select several lines, move handles sideways into both empty margins and above/below text; reverse selection; return inside text | No unexpected whole-page expansion or selection leaking into adjacent pages | selection geometry (edgeRejects, geometry, pointerSamples, corrections) |
| Zoom | Capture matching text at 1x, 2x and 2.5x with the same font and page; test pinch, double tap and buttons | Log baseline viewport vs external transform; preserve page and pan position. Sharpness still requires a higher-resolution rendering experiment | zoom geometry |
| Restore | Close and reopen immediately after changing typography, selecting text, crossing chapters and rapidly turning pages | Original position retained, no history overwritten by a partial layout | existing restore/capture/history logs |
| Mixed content | Scroll from downloaded to online and back; jump via slider during a fling | Existing continuous behaviour preserved | slider jump, slider continuation, snapshot |
| Tools | TTS and saved highlights, dictionary, search, bookmarks, chapter titles; toggle book formatting | No regression in functional parity | page settle, layout result |

Repeat on a long illustrated EPUB and short online chapters. Compare cold and warm runs separately. Use at least five transitions each direction; compare median and worst times, not only the fastest. Save screenshots at identical zoom and typography. The new diagnostics are numeric only and should be disabled when ordinary reading resumes.

## Interpretation and limitations

- `layout result` separates JS structural work, pagination and anchor calculation; `paged ready` includes native/compositor callback time. `chapter reveal` measures the request to reveal the animation, not its end.
- `paged prefetch` reports assets loaded and cache bytes; this is resource warming, not a second live pre-rendered chapter. The byte cache is bounded at 24 MiB. Local imported archives never trigger remote prefetch.
- `selection geometry` reports whether DOM pointer samples arrived. Zero samples with edge rejections indicates Android popup-driven selection, where the reader can guard an invalid jump but cannot reliably see the finger position.
- `zoom geometry` reports external scale, visual viewport scale and DPR. These are not direct measurements of physical glyph rasterisation. Do not infer increased resolution from an external scale value alone.
- Typography commits are debounced by 180ms; this first pass deliberately does not preview a partially repaginated document during dragging. Full-page anchor calculation is still synchronous in WebView; moving it to a lazy calculation requires careful restore testing.
- A fully prepared adjacent live renderer and Chromium-aware high-resolution zoom are follow-up engineering tasks, not claims of this checkpoint.


## Second performance checkpoint

The next implementation adds live formatting previews (latest value, 32 ms scheduling, 180 ms final commit), a two-neighbour live paginated renderer pool, precise TTS offsets and a bounded three-utterance queue, line-local margin selection and a guarded native Chromium zoom prototype in paged mode.

| Test | What to measure |
| --- | --- |
| Rapidly drag vertical margin, font size, line height and paragraph spacing | style preview timings while dragging; one style commit after release; compare current text anchor before/after and reopen |
| Warm forward/back chapter turns | warm chapter start, paged ready standby=true, warm chapter hit/miss, warm chapter settled. Compare against chapter bitmap capture and chapter reveal for cold fallback. Test a large illustrated local EPUB and downloaded/online sources. |
| Repeated turns, fast reversal, zoom during transitions | Exactly one active renderer and correct page after interruption; no history saves from standby. Check memory with Android Studio profiler/adb and test after rotating or leaving the reader. |
| Natural TTS crossing a page mid-sentence | tts page follow anchor/from/to/lookupMs; check spoken word and visible page, not just sentence start |
| Rapid TTS skips and speed changes | No obsolete utterance callbacks, no main-thread queue of all remaining sentences, correct final spoken position; test pause, resume, sleep timer and chapter end |
| Natural TTS chapter handoff | tts chapter handoff textReadyMs and warm chapter hit; distinguish audio transition from visual preparation |
| Margin drag | selection geometry stats: pointerSamples, geometry, edgeRejects; use both handles at ordinary paragraph boundaries, not only first/last line |
| Paged zoom | native zoom requested/actual and zoom geometry: verify visual scale changes, glyph sharpness, pan bounds and return to the identical page; test navigation and formatting while zoomed |

Known limitations: native zoom is experimental in paged mode; if Chromium rejects the scale it falls back to external scaling. Continuous zoom still uses the original external transform. Selection and normal progress publication are suspended during native zoom to avoid treating magnified coordinates as a different page. Range callbacks are engine dependent; sentence-start following remains the fallback. The new warm pool needs actual Android memory and compositor testing; cold or incompatible pages use the prior loader. Cosmetic selection handles are deliberately unchanged. Desktop browser tests cannot establish Android popup or compositor behaviour.

Run the expanded browser suite with Playwright and the Kotlin unit tests (including SpokenTextTest). Record real Android timings before declaring parity with main.


## Third performance checkpoint: continuous momentum and navigation

Continuous scrolling uses Android's platform spline `OverScroller` and `ViewConfiguration` minimum/maximum fling velocity. The reader consumes vertical drags after touch slop and cancels the browser touch stream before releasing a capped native fling. Fling frames apply relative deltas so iframe-window rebasing does not restore an obsolete absolute offset. In-chapter slider jumps retain ordinary momentum; opening the chapter/bookmark sheet, explicitly changing chapter, changing layout, starting selection, leaving the reader or losing window focus stops it. The single-document fallback still uses its previous touch behaviour.

### Device regression matrix

| Scenario | Expected result / diagnostics |
| --- | --- |
| One ordinary fling, then repeated maximum-speed flings (both directions) | `continuous fling start`: raw velocity, capped velocity, platform minimum/maximum and friction, projected distance; `continuous fling stop`: actual relative travel and elapsed time. Compare against the original reader on the same phone, using the same book and settings. |
| Fast fling, open chapter list, wait before choosing another chapter | Stop log reason chapter sheet (or window focus lost); no continuing manual-fling frames or chapter advancement after cancellation. |
| Fast fling, open chapter list and choose Move progress / Peek, including distant chapters and quickly choosing again | `continuous seek start` and `continuous seek settled` use the same generation; obsolete snapshots are discarded. Check elapsed time, retries, chapter, history and reopen position. |
| Tap an in-chapter progress slider during an uninterrupted fling | Jump once, then continue relative movement; no repeated restoration pinning. |
| Selection margin drag | Check `moves`, `bothMoved`, `equivalent`, `classified`, `inferred`, `unclassified`, `freshMoves`, `noPointer`, `noCaret`, `geometry` and `edgeRejects` in the selection log. Test ordinary and reversed drags, crossing handles, multi-paragraph selection, mixed formatting, and selection with/without pointer samples. |
| Local imported EPUB chapter advancement | No unsupported-local exception from progress-based online chapter tracking. Downloaded online titles must still update their remote tracks. |
| Repeatedly show/hide bars and rotate, then turn forward/backward | `warm chapter resize retained`, completed paged layouts, warm hits/misses. No reuse of stale page geometry; reuse attached neighbours for inset changes rather than repeatedly constructing WebViews. |

Standalone arithmetic tests cover fling cap, threshold, direction, invalid velocity, relative deltas and coordinate bounds. Desktop browser tests cover equivalent DOM endpoints and two-endpoint changes; Android popup delivery and spline feel remain device-specific. Native zoom and cosmetic handle redesign are not changed by this checkpoint.


## Fourth checkpoint: managed selection and scroll feel

The original reader uses Android TextView's editor, opaque themed 14 dp circular handles and custom line background spans. HTML now uses a managed DOM range and an independent CSS Custom Highlight plus Android-drawn 14 dp circles in the reader overlay. The 48 dp touch targets, offset compensation, adaptive placement around selected glyph fragments and native floating toolbar are an app implementation inspired by that behaviour, not a byte-for-byte port of Android's private editor.

| Scenario | Expected behaviour |
| --- | --- |
| Long-press ordinary text in paged and continuous mode | Select a complete word, including a word split across inline formatting; the native floating action toolbar shows Copy, Share, Select all and available dictionary/highlight actions. |
| Grab the area around either handle, not just the visible circle | Handle moves with the finger without a vertical jump; the stationary text endpoint stays fixed. |
| Drag sideways into blank margins, across paragraphs, and cross the stationary handle | Snap to the nearest glyph insertion point on the intended line; keep selection within the displayed page or continuous chapter. Circles should avoid selected glyphs when space permits. |
| Hold a handle near the top/bottom edge in continuous mode | Scroll gradually within the selected chapter; release stops scrolling and restores the toolbar. |
| Copy/share a multi-paragraph selection, add/remove persistent highlights, use dictionary | Selected text and meaningful anchor range remain consistent; paragraph boundaries retained on copy. |
| Tap outside, Back, change chapter, resize, change formatting, pinch | No stale overlay or selection survives navigation/reflow; selection must not accidentally trigger a page turn or zoom. |
| Compare ordinary and repeated fast flicks against main | Same platform OverScroller friction and device velocity cap. New 1.12 launch gain below the cap is a provisional calibration based on observed slower feel; repeated flicks skip redundant touch slop. Bounded continuous window prefetches ahead and behind. |

Log markers: `managed selection start`, `managed selection drag` (queries/coalesced), and `continuous fling start` (raw, capped velocity, gain, projected distance) / `continuous fling stop` (actual duration/distance).

Managed selection is used on normal-scale ordinary text with CSS Custom Highlight support. Link/image/editable-field context actions and unsupported/zoomed cases retain the prior native path where available. Selection is intentionally confined to one paginated page or continuous chapter; the existing 32,768-character selection limit remains. Desktop DOM tests are not a substitute for Android overlay, input and floating-toolbar tests. Exact scroll-speed parity requires a same-device comparison; no measured result is assumed.


## Fifth checkpoint: native paged zoom and logical page geometry

Capture the normal-scale compositor's page count, extent and offsets once per completed layout. Paged navigation and history use those logical values, never the magnified horizontal scroll range. During native zoom, the browser's visualViewport.scale determines the physical pan and scale correction. Returning to normal scale deliberately requests a factor below the viewport minimum and verifies two unit-scale samples (tolerance 0.0001) plus the restored native extent (within 3 px). Ordinary zoom targets tolerate small compositor rounding; a reset does not. Attempts are bounded. Recovery reloads at the saved page/text anchor and permits later native zoom attempts; if an initial zoom is rejected at verified normal scale, external scaling is allowed only for that gesture.

| Test | Expected result |
| --- | --- |
| Reproduce the 176-page Tensura chapter, zoom at page 123 (zero-based) to 2.5x and back | Logical count 176 throughout; same page and exact anchor after reset. Check browser scale, logical and physical ranges. |
| Repeat double-tap zoom and pinch 10 times; pan to every corner | No cumulative scale drift or changing page count. Native magnification remains available on later gestures. |
| Interrupt zoom-out with pinch/zoom-in and vice versa | No obsolete animation resets the newer gesture. |
| Navigate via chapter list, progress slider, or TTS while zoomed | Verify normal scale before applying deferred navigation; no history save using magnified coordinates. |
| Rotate or change typography while zoomed | Recover the text anchor if the actual layout changes; no stale page count. |
| Exercise recovery and reopen the book | Verify correct position after reload; no permanent native-zoom rejection following a single failure. |

Diagnostics: `native zoom requested` (actual browser scale, requested factor, accepted, attempt, physical and baseline ranges), `native zoom reset`, `native zoom recovery`, `native zoom recovered`, `native zoom recovery retry`, `native zoom recovery failed`, and `zoom geometry` (logical page count/range and physical range).

PublisherZoomGeometryTest covers the residual scale values from the pre-fix device log (1.010919 and 1.014518), frozen page geometry, device-pixel rounding, pan bounds and clamped reset requests. Continuous zoom remains unchanged. Android compilation and device validation are required before calling native zoom fixed.


## Sixth checkpoint: native pinch and discrete zoom transition refinements

The device log showed the first continuous pinch starting at 20:04:19.633, a top-inset change at 20:04:19.682, then a forced return from 2.5x to 1x after release. Paged CSS still prohibited touch gestures. Both are corrected at the source: enable WebView pinch support before DOWN, permit pinch/pan in the page and host CSS, retain custom normal-scale page turns, preserve the original touch stream when possible, defer inset/resize effects until scale one, and cancel pending remote prefetch. Existing in-flight standby WebView rendering may still finish; do not tear it down mid-pinch. Double-tap now waits for the second UP and is superseded by a second finger or drag. Discrete zoom animates for 220 ms using display-clock scale requests (no per-frame JavaScript queries), with actual visual scale verified afterwards. Real pinch still belongs to Chromium. This animation is provisional until measured on the Android device.

| Test | Expected result |
| --- | --- |
| Cold-open a chapter; pinch immediately, especially while system bars settle | No forced zoom reset from top-inset changes; no abrupt jump. |
| Pinch gradually from 1x to 2.5x and back, in both paged and continuous mode | Browser magnification follows fingers; logical page count and reading anchor stay stable. |
| Double tap to zoom, then immediately pinch inward/outward | Smooth discrete animation; touch interrupts it; pinch can change scale or return to normal. |
| Start a second tap, then place a second finger before release | Treat the stream as pinch, not double tap. |
| Pan while magnified, then return to 1x and swipe pages | Native pan at zoom; original custom page gesture at normal scale. |
| Change orientation, formatting, or chapter while magnified | Preserve normal-scale text anchor and apply deferred geometry/navigation safely. |
| Manga/manhwa/PDF/native novel reader | No changes to their existing touch/zoom paths. |

Log markers: `browser zoom animation`, `browser zoom gesture end`, `browser pinch settled`, `zoom ui frame clock` (gesture number, callback count, maximum interval, gaps over 25 ms), `zoom viewport resize deferred`, and `native zoom reset`. Frame-clock gaps are UI-thread scheduling indicators, not GPU/compositor frame presentation measurements. First-time Chromium tile rasterisation may still contribute to visible stutter. Continuous zoom remains confined to the loaded chapter window and restores the pre-zoom anchor. Android build and gesture validation remain necessary.


### Paged zoom pan containment

The 20:30 device log showed zoom beginning on zero-based page 2 of 17, then panning to physical x=34450 at 2x (normal width 1080, logical range 17280, magnified range 35640). At reset it returned to page 2. Keep the original logical page and constrain the magnified horizontal viewport to its boundaries, using the live physical scroll extent to calculate scale. At 2x the allowable range for this page is x=4320..5400; at 2.5x it is x=5400..7020. Enforce on native scroll updates and coalesced scale callbacks, not through extra JavaScript polling or programmatic magnification. Vertical pan is untouched. Width changes during zoom continue to use the existing deferred-layout recovery path; the bound check is skipped until the normal-scale layout is restored.

Regression: zoom in on page 3 of a multi-page chapter and drag/fling toward both adjacent pages; verify no neighbouring page can be read, in-page movement remains smooth, and zoom-out returns to page 3. Repeat at first and last pages, at intermediate scales, with double-tap and pinch, and in RTL mode. Verify continuous mode still uses its existing zoom behaviour. The `browser zoom gesture end` diagnostic now reports `pagePanClamps` for troubleshooting. The pure Kotlin bound tests are separate from Android compositor/device validation.
