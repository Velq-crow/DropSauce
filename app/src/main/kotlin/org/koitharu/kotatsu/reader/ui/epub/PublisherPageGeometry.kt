package org.koitharu.kotatsu.reader.ui.epub

import kotlin.math.roundToInt

/**
 * Align every page, including a partially filled final column, to a complete
 * viewport. The HTML end marker makes the horizontal extent a whole number
 * of pages; using the actual range distributes subpixel device-scale rounding.
 */
internal object PublisherPageGeometry {
	fun count(maxScroll: Int, width: Int): Int =
		if (width <= 0) 1 else (maxScroll.coerceAtLeast(0).toDouble() / width).roundToInt() + 1

	fun offset(page: Int, count: Int, maxScroll: Int): Int =
		if (count <= 1) 0 else
			(maxScroll.coerceAtLeast(0).toDouble() * page.coerceIn(0, count - 1) / (count - 1)).roundToInt()

	fun index(position: Double, count: Int): Int =
		(position.coerceIn(0.0, 1.0) * (count - 1).coerceAtLeast(0)).roundToInt()

	fun fraction(page: Int, count: Int): Double =
		if (count <= 1) 0.0 else page.coerceIn(0, count - 1).toDouble() / (count - 1)
}

/** Reserve the final right margin without adding a flow element or another column. */
internal const val PUBLISHER_PAGE_END_SCRIPT = """
(function(paged){
 const root=document.documentElement;
 document.getElementById('__dropsauce_page_end')?.remove();
 if(!paged){root.style.removeProperty('--dropsauce-page-height');return 0;}
 // Use Chromium's measured layout viewport, not a potentially stale vh value.
 const height=window.innerHeight||root.clientHeight;
 if(height>0)root.style.setProperty('--dropsauce-page-height',height+'px','important');
 const width=root.clientWidth;
 if(width<=0)return 0;
 const count=Math.max(1,Math.ceil((root.scrollWidth-1)/width));
 const marker=document.createElementNS('http://www.w3.org/1999/xhtml','div');
 marker.id='__dropsauce_page_end';
 marker.setAttribute('aria-hidden','true');
 marker.style.cssText='position:absolute!important;left:'+(count*width-1)+'px!important;top:0!important;width:1px!important;height:1px!important;min-width:0!important;min-height:0!important;margin:0!important;padding:0!important;border:0!important;pointer-events:none!important;visibility:hidden!important;';
 root.appendChild(marker);
 return count;
})
"""
