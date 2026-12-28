(function(){
  var TOKEN = __TOKEN__;
  if (window.__vbPicker && window.__vbPicker.token === TOKEN) return;
  if (window.__vbPicker) { try { window.__vbPicker.stop(); } catch (e) {} }
  var st = { token: TOKEN, stack: [], idx: 0, preview: false, previewEls: [], prevStyles: [] };
  window.__vbPicker = st;

  function esc(v){
    v = String(v);
    var out = '';
    for (var i = 0; i < v.length; i++) {
      var c = v.charAt(i), code = v.charCodeAt(i);
      if (code === 0) { out += '\uFFFD'; }
      else if ((code >= 1 && code <= 31) || code === 127) { out += '\\' + code.toString(16) + ' '; }
      else if (i === 0 && c >= '0' && c <= '9') { out += '\\' + code.toString(16) + ' '; }
      else if (i === 1 && c >= '0' && c <= '9' && v.charAt(0) === '-') { out += '\\' + code.toString(16) + ' '; }
      else if (code >= 128 || c === '-' || c === '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) { out += c; }
      else { out += '\\' + c; }
    }
    if (v.length === 1 && v === '-') return '\\-';
    return out;
  }
  var unstableId = /^(?:[0-9]+|.*[0-9]{4,}.*|[0-9a-f]{8,}|:.*|.*:r[0-9a-z]+:.*|(?:ember|react|radix|headlessui|mui|ext-gen|yui)[-_]?.*|[0-9a-f]{8}-[0-9a-f]{4}-.*)$/i;
  var unstableClass = /^(?:.*[0-9]{4,}.*|[0-9a-f]{6,}|css-[a-z0-9]{4,}|sc-[a-zA-Z0-9]+|jsx-[0-9]+|(?:active|hover|focus|selected|open|opened|closed|show|shown|hide|hidden|visible|disabled|loading|loaded|collapsed|expanded|is-.*|has-.*))$/i;
  function stableId(id){ return !!id && id.length <= 64 && !/\s/.test(id) && !unstableId.test(id); }
  function stableClass(c){ return !!c && c.length <= 48 && !unstableClass.test(c); }
  function uniqueId(el){
    var id = el.getAttribute && el.getAttribute('id');
    if (!stableId(id)) return null;
    try {
      var root = el.getRootNode ? el.getRootNode() : document;
      var found = (root.querySelectorAll ? root : document).querySelectorAll('#' + (window.CSS && CSS.escape ? CSS.escape(id) : esc(id)));
      return found.length === 1 ? id : null;
    } catch (e) { return null; }
  }
  function tagOf(el){ return (el.tagName || '*').toLowerCase(); }
  function nthInfo(el){
    var n = 1, count = 0, p = el.parentNode;
    if (!p) return [1, 1];
    var kids = p.children || [];
    for (var i = 0; i < kids.length; i++) {
      if (tagOf(kids[i]) === tagOf(el)) { count++; if (kids[i] === el) n = count; }
    }
    return [n, count];
  }
  function segment(el){
    var tag = tagOf(el);
    var s = tag;
    var cls = [];
    var list = el.classList ? Array.prototype.slice.call(el.classList) : [];
    for (var i = 0; i < list.length && cls.length < 2; i++) if (stableClass(list[i])) cls.push(list[i]);
    for (var j = 0; j < cls.length; j++) s += '.' + esc(cls[j]);
    var info = nthInfo(el);
    if (cls.length === 0 && info[1] > 1) s += ':nth-of-type(' + info[0] + ')';
    return s;
  }
  function build(el){
    var uid = uniqueId(el);
    if (uid) return '#' + esc(uid);
    var parts = [], cur = el, depth = 0;
    while (cur && cur.nodeType === 1 && depth < 8) {
      var tag = tagOf(cur);
      if (depth > 0) {
        var u = uniqueId(cur);
        if (u) { parts.unshift('#' + esc(u)); break; }
        if (tag === 'body' || tag === 'html') { break; }
      }
      parts.unshift(segment(cur));
      cur = cur.parentElement;
      depth++;
    }
    var sel = parts.join(' > ');
    if (sel.length > 512) sel = parts.slice(-3).join(' > ');
    return sel;
  }
  st.build = build;

  var box = null;
  function outline(){
    var el = st.stack[st.idx];
    if (!el) return;
    if (!box) {
      box = document.createElement('div');
      box.setAttribute('data-vb-picker', '1');
      var s = box.style;
      s.position = 'fixed'; s.pointerEvents = 'none'; s.zIndex = '2147483646';
      s.border = '2px solid #00E5FF'; s.boxShadow = '0 0 8px 2px rgba(0,229,255,0.8), inset 0 0 6px rgba(255,43,214,0.5)';
      s.background = 'rgba(0,229,255,0.12)'; s.borderRadius = '2px';
      (document.body || document.documentElement).appendChild(box);
    }
    var r = el.getBoundingClientRect();
    box.style.left = r.left + 'px'; box.style.top = r.top + 'px';
    box.style.width = r.width + 'px'; box.style.height = r.height + 'px';
    box.style.display = 'block';
  }
  function clearPreview(){
    for (var i = 0; i < st.previewEls.length; i++) {
      try { st.previewEls[i].style.outline = st.prevStyles[i]; } catch (e) {}
    }
    st.previewEls = []; st.prevStyles = [];
  }
  function report(){
    var el = st.stack[st.idx];
    var sel = el ? build(el) : '';
    var msg = JSON.stringify({ t: TOKEN, s: sel, p: st.preview });
    st.pending = msg;
    try {
      if (window.vbElementPicker && window.vbElementPicker.postMessage) { window.vbElementPicker.postMessage(msg); st.pending = null; }
    } catch (e) {}
  }
  st.report = report;
  st.take = function(){ var m = st.pending || null; st.pending = null; return m ? JSON.stringify(m) : null; };

  function pick(el){
    if (!el || el.nodeType !== 1) return;
    if (el === box || (el.getAttribute && el.getAttribute('data-vb-picker'))) return;
    clearPreview(); st.preview = false;
    st.stack = [el]; st.idx = 0;
    outline(); report();
  }
  function onTap(ev){
    var t = ev.target;
    if (t && t.getAttribute && t.getAttribute('data-vb-picker')) return;
    ev.preventDefault(); ev.stopPropagation();
    if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
    if (ev.type === 'click') {
      var x = ev.clientX, y = ev.clientY;
      var el = (document.elementFromPoint && (x || y)) ? document.elementFromPoint(x, y) : t;
      pick(el || t);
    }
  }
  var opts = { capture: true, passive: false };
  document.addEventListener('click', onTap, opts);
  document.addEventListener('mousedown', function(e){ e.preventDefault(); e.stopPropagation(); }, opts);
  document.addEventListener('touchend', function(e){
    var t = e.changedTouches && e.changedTouches[0];
    e.preventDefault(); e.stopPropagation();
    if (e.stopImmediatePropagation) e.stopImmediatePropagation();
    var el = t ? document.elementFromPoint(t.clientX, t.clientY) : e.target;
    pick(el || e.target);
  }, opts);
  document.addEventListener('submit', function(e){ e.preventDefault(); e.stopPropagation(); }, opts);
  function reposition(){ if (st.stack.length) outline(); }
  window.addEventListener('scroll', reposition, true);
  window.addEventListener('resize', reposition, true);

  st.bigger = function(){
    var el = st.stack[st.idx];
    if (!el) return;
    clearPreview(); st.preview = false;
    if (st.idx < st.stack.length - 1) { st.idx++; }
    else {
      var p = el.parentElement;
      if (p && tagOf(p) !== 'html') { st.stack.push(p); st.idx++; }
    }
    outline(); report();
  };
  st.smaller = function(){
    if (!st.stack.length) return;
    clearPreview(); st.preview = false;
    if (st.idx > 0) { st.idx--; }
    else {
      var el = st.stack[0];
      var c = el.firstElementChild;
      if (c) { st.stack.unshift(c); }
    }
    outline(); report();
  };
  st.previewToggle = function(){
    if (!st.stack.length) return;
    if (st.preview) { clearPreview(); st.preview = false; if (box) box.style.display = 'block'; outline(); report(); return; }
    var sel = build(st.stack[st.idx]);
    var found;
    try { found = document.querySelectorAll(sel); } catch (e) { found = [st.stack[st.idx]]; }
    for (var i = 0; i < found.length && i < 200; i++) {
      st.previewEls.push(found[i]);
      st.prevStyles.push(found[i].style.outline || '');
      found[i].style.outline = '2px dashed #FF2BD6';
    }
    st.preview = true;
    report();
  };
  st.stop = function(){
    clearPreview();
    document.removeEventListener('click', onTap, opts);
    if (box && box.parentNode) box.parentNode.removeChild(box);
    box = null;
    window.removeEventListener('scroll', reposition, true);
    window.removeEventListener('resize', reposition, true);
    if (window.__vbPicker === st) { try { delete window.__vbPicker; } catch (e) { window.__vbPicker = null; } }
  };
})();