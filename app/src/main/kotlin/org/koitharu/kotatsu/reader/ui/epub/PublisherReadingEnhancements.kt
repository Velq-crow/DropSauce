package org.koitharu.kotatsu.reader.ui.epub

/**
 * Keep the original chapter content and character offsets intact. Mark standalone
 * asterisk paragraphs once, and insert a display-only heading when one is missing.
 * CSS switches the enhancements on/off, without having to reload the EPUB.
 */
internal const val PUBLISHER_READING_ENHANCEMENTS_SCRIPT = """
(function(root,title){
  if(root.hasAttribute('data-dropsauce-enhancements-scanned'))return;
  root.setAttribute('data-dropsauce-enhancements-scanned','true');
  const doc=root.ownerDocument, ns='http://www.w3.org/1999/xhtml';
  const text=e=>e.textContent.replace(/[\s\u200B\uFEFF]+/g,' ').trim();
  const normalize=s=>s.normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]+/gu,' ').trim();
  for(const block of root.querySelectorAll('p,div,center')){
    if(!/^\*(?:\s*\*){1,2}$/.test(text(block)))continue;
    if(block.closest('pre,code,svg,math,table,nav,blockquote,aside,figure,a'))continue;
    if(block.querySelector('p,div,center,br,hr,img,svg,math,video,a,button,input,table'))continue;
    block.setAttribute('data-dropsauce-scene-break','true');
  }
  title=(title||'').trim();
  if(!title||/^(?:cover|title page|copyright|table of contents|contents|toc|navigation)(?:\s*\(\d+\))?$/i.test(title))return;
  const wanted=normalize(title);
  if(!wanted)return;
  // Inspect only the beginning of a document. A title repeated later in the
  // story must not cause the real chapter heading to disappear.
  const beginning=Array.from(root.querySelectorAll('h1,h2,h3,h4,h5,h6,p,div,center'))
    .filter(e=>!e.querySelector('h1,h2,h3,h4,h5,h6,p,div,center')&&text(e).length>0)
    .slice(0,4);
  const number=s=>s.match(/^(?:chapter|ch)\s+(\d+)(?:\s|$)/)?.[1];
  if(beginning.some(e=>{
    const actual=normalize(text(e));
    return actual===wanted || (actual.length<180 && number(actual)!=null && number(actual)===number(wanted)
      && (/^h[1-6]$/.test(e.localName)||actual.split(' ').length<=16));
  }))return;
  // Do not add a heading to pure artwork/blank pages.
  if(!beginning.some(e=>/[\p{L}\p{N}]/u.test(text(e))))return;
  const heading=doc.createElementNS(ns,'h2');
  heading.setAttribute('data-dropsauce-chapter-heading','true');
  heading.textContent=title;
  root.insertBefore(heading,root.firstChild);
})
"""

internal const val PUBLISHER_CHAPTER_HEADING_HIDDEN_CSS =
	"body [data-dropsauce-chapter-heading=true]{display:none!important;}"

internal const val PUBLISHER_CHAPTER_HEADING_SHOWN_CSS =
	"body [data-dropsauce-chapter-heading=true]{display:block!important;position:static!important;" +
		"font-family:inherit!important;font-size:1.25em!important;font-weight:700!important;" +
		"text-align:center!important;text-indent:0!important;line-height:1.4!important;" +
		"margin:1.1em 0 1.8em!important;padding:0!important;break-after:avoid;break-inside:avoid;}"

internal const val PUBLISHER_SCENE_BREAK_CSS =
	"body [data-dropsauce-scene-break=true]{display:block!important;position:static!important;" +
		"font-size:0!important;line-height:0!important;text-indent:0!important;" +
		"height:auto!important;min-height:0!important;margin:1.3rem 0!important;padding:0!important;" +
		"border:0!important;background:none!important;break-inside:avoid;}" +
		"body [data-dropsauce-scene-break=true] *{display:none!important;}" +
		"body [data-dropsauce-scene-break=true]::before{content:none!important;}" +
		"body [data-dropsauce-scene-break=true]::after{content:''!important;display:block!important;" +
		"width:80%!important;max-width:80%!important;height:0!important;margin:0 auto!important;" +
		"padding:0!important;border:0!important;border-top:1px solid currentColor!important;opacity:.7;}"

/** Shared chapter preparation for single documents and sandboxed scroll frames.
 * Returns true only when text nodes changed, so CSS-only updates keep the text index.
 */
internal const val PUBLISHER_PREPARE_DOCUMENT_SCRIPT = """
(function(d,title,css,bionic){
 const body=d.body;
 if(!body)return false;
 const ns='http://www.w3.org/1999/xhtml';
 ${PUBLISHER_COMMENT_FOOTER_SCRIPT}(body);
 ${PUBLISHER_READING_ENHANCEMENTS_SCRIPT}(body,title);
 let style=d.getElementById('__dropsauce_style');
 if(!style){
   style=d.createElementNS(ns,'style');style.id='__dropsauce_style';
   (d.head||d.documentElement).appendChild(style);
 }
 if(style.textContent!==css)style.textContent=css;
 const mode=bionic?'on':'off';
 if(body.getAttribute('data-dropsauce-bionic-mode')===mode)return false;
 body.setAttribute('data-dropsauce-bionic-mode',mode);
 const existing=body.querySelectorAll('b[data-dropsauce-bionic]');
 if(!bionic){
   existing.forEach(e=>e.replaceWith(d.createTextNode(e.textContent)));
   if(existing.length)body.normalize();
   return !!existing.length;
 }
 if(existing.length)return false;
 const walker=d.createTreeWalker(body,NodeFilter.SHOW_TEXT),nodes=[];
 while(walker.nextNode()){
   const n=walker.currentNode,p=n.parentElement;
   if(p&&!p.closest('svg,math,script,style,pre,code,ruby,rt,textarea,button,[data-dropsauce-chapter-heading],[data-dropsauce-scene-break]'))nodes.push(n);
 }
 const bounds=[0,4,12,17,24,29,35,42,48];
 let modified=false;
 for(const n of nodes){
   const re=/[A-Za-z]+/g,t=n.nodeValue,out=d.createDocumentFragment();
   let m,last=0;
   while((m=re.exec(t))){
     const w=m[0],i=bounds.findIndex(v=>w.length<=v);
     const k=Math.max(0,Math.min(w.length,w.length-(i<0?bounds.length:i)));
     if(!k)continue;
     out.append(d.createTextNode(t.slice(last,m.index)));
     const bold=d.createElementNS(ns,'b');bold.setAttribute('data-dropsauce-bionic','');bold.textContent=w.slice(0,k);
     out.append(bold,d.createTextNode(w.slice(k)));last=m.index+w.length;
   }
   if(last){out.append(d.createTextNode(t.slice(last)));n.replaceWith(out);modified=true;}
 }
 return modified;
})
"""
