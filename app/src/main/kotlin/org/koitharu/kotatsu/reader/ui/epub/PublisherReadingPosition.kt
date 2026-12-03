package org.koitharu.kotatsu.reader.ui.epub

import org.json.JSONObject

/** A local chapter coordinate and text anchor. Native history remains backwards compatible. */
internal data class PublisherReadingPosition(
	val paged: Boolean,
	val layout: String,
	val coordinate: Double,
	val anchor: Int = -1,
	val inset: Double = 0.0,
	val fraction: Double = 0.0,
) {
	fun json(): JSONObject = JSONObject()
		.put("paged", paged).put("layout", layout).put("coordinate", coordinate)
		.put("anchor", anchor).put("inset", inset).put("fraction", fraction)

	companion object {
		fun parse(value: JSONObject?): PublisherReadingPosition? {
			if (value == null) return null
			val coordinate = value.optDouble("coordinate", -1.0)
			if (!coordinate.isFinite() || coordinate < 0 || coordinate > 100_000_000) return null
			val fraction = value.optDouble("fraction", 0.0).takeIf { it.isFinite() } ?: 0.0
			val inset = value.optDouble("inset", 0.0).takeIf { it.isFinite() } ?: 0.0
			return PublisherReadingPosition(value.optBoolean("paged"), value.optString("layout"),
				coordinate, value.optInt("anchor", -1).coerceAtLeast(-1), inset, fraction.coerceIn(0.0, 1.0))
		}
	}
}

/**
 * A text offset in DOM order survives wrapping, font changes and bionic spans.
 * Ignore injected headings, scripts and styles. Geometry remains the primary
 * restore mechanism when the layout has not changed (including image-only pages).
 */
internal const val PUBLISHER_TEXT_POSITION_SCRIPT = """
(function(){
 function nodes(d){
   const out=[],walker=d.createTreeWalker(d.body,NodeFilter.SHOW_TEXT);
   let offset=0;
   while(walker.nextNode()){
     const n=walker.currentNode,p=n.parentElement;
     if(!p||p.closest('script,style,svg,math,[data-dropsauce-chapter-heading]'))continue;
     out.push({node:n,start:offset});offset+=n.length;
   }
   return out;
 }
 function capture(d,x,y,w,h,paged){
   if(!d.body||!d.caretRangeFromPoint)return {anchor:-1,inset:0};
   const list=nodes(d),byNode=new Map(list.map(e=>[e.node,e.start]));
   // Sample the upper part of the visible column/scroll viewport, not the middle.
   const limit=Math.min(h,180);
   for(let dy=2;dy<limit;dy+=10){
     for(const dx of [Math.min(24,w/3),w*.2,w*.5,w*.8]){
       const r=d.caretRangeFromPoint(x+dx,y+dy);
       if(!r||!byNode.has(r.startContainer))continue;
       const n=r.startContainer,k=Math.min(r.startOffset,Math.max(0,n.length-1));
       if(!n.length)continue;
       r.setStart(n,k);r.setEnd(n,k+1);
       const b=r.getBoundingClientRect();
       if(!b.height||b.bottom<y-2||b.top>y+limit||b.right<x||b.left>x+w)continue;
       return {anchor:byNode.get(n)+k,inset:b.top-y};
     }
   }
   return {anchor:-1,inset:0};
 }
 function locate(d,anchor){
   if(!Number.isInteger(anchor)||anchor<0||!d.body)return null;
   for(const e of nodes(d)){
     if(anchor<e.start+e.node.length){
       const i=anchor-e.start,r=d.createRange();
       r.setStart(e.node,i);r.setEnd(e.node,i+1);
       const b=r.getBoundingClientRect();
       return b.height?{x:b.left,y:b.top}:null;
     }
   }
   return null;
 }
 return {capture,locate};
})()
"""
