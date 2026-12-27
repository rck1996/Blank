// Called by blank. with the selectors to hide and the addresses it blocked. Returns the classes and ids that
// have appeared in the page since the last call, so blank. can look up the rules that need them.
(function (selectors, blocked) {
  var key = '__blankHide';
  var state = document[key];
  if (!state) {
    state = { seen: new Set(), rules: new Set(), sheet: null };
    Object.defineProperty(document, key, { value: state });
  }

  function insert(selector) {
    if (state.rules.has(selector)) return;
    state.rules.add(selector);
    if (!state.sheet) {
      try {
        // Not subject to the page's style policy, unlike a <style> element.
        state.sheet = new CSSStyleSheet();
        document.adoptedStyleSheets = Array.from(document.adoptedStyleSheets).concat(state.sheet);
      } catch (e) {
        var style = document.createElement('style');
        (document.head || document.documentElement).appendChild(style);
        state.sheet = style.sheet;
      }
    }
    // One rule each: a selector this WebView does not understand must not disable the others.
    try { state.sheet.insertRule(selector + '{display:none!important}', state.sheet.cssRules.length); } catch (e) {}
  }
  selectors.forEach(insert);

  function hide(element) { element.style.setProperty('display', 'none', 'important'); }
  function hasContent(element) {
    if ((element.innerText || '').trim()) return true;
    return Array.prototype.some.call(element.querySelectorAll('img,picture,video,audio,iframe,canvas,svg,input,button,object,embed'), function (item) {
      return item.getClientRects().length > 0;
    });
  }
  if (blocked.length) {
    var addresses = new Set(blocked);
    document.querySelectorAll('iframe[src],img[src],embed[src]').forEach(function (element) {
      if (!addresses.has(element.src) || element.style.display === 'none') return;
      hide(element);
      if (element.tagName === 'IMG') return;
      // Take the reserved box away too, as long as nothing else lives in it.
      var parent = element.parentElement;
      for (var level = 0; level < 3 && parent && parent !== document.body && !/^(MAIN|ARTICLE|SECTION)$/.test(parent.tagName) && !hasContent(parent); level++) {
        hide(parent);
        parent = parent.parentElement;
      }
    });
  }

  var found = [];
  function see(token) { if (!state.seen.has(token) && found.length < 5000) { state.seen.add(token); found.push(token); } }
  document.querySelectorAll('[id],[class]').forEach(function (element) {
    if (element.id) see('#' + element.id);
    element.classList.forEach(function (name) { see('.' + name); });
  });
  return found;
})
