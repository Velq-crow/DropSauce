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
