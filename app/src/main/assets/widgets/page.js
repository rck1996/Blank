// Reads the open page for "Añadir a blank.home" and for blank.page(). Android and Windows share this file.
(function () {
  function amount(value) {
    var text = String(value).replace(/[^\d.,]/g, '');
    // 12.990 and 1.299.000 are thousands; 12.99 is not.
    if (/^\d{1,3}([.,]\d{3})+$/.test(text)) text = text.replace(/[.,]/g, '');
    else if (/,\d{1,2}$/.test(text)) text = text.replace(/\./g, '').replace(',', '.');
    else text = text.replace(/,/g, '');
    return parseFloat(text) || 0;
  }
  function attribute(selector, name) {
    var node = document.querySelector(selector);
    return node ? (node.getAttribute(name) || '').trim() : '';
  }
  // What a shop declares for search engines does not depend on how the page looks.
  function declared() {
    var found = null;
    function visit(node, depth) {
      if (found || !node || typeof node !== 'object' || depth > 6) return;
      if (Array.isArray(node)) return node.forEach(function (child) { visit(child, depth + 1); });
      [].concat(node.offers || []).forEach(function (offer) {
        if (found || !offer || typeof offer !== 'object') return;
        var inner = [].concat(offer.offers || offer.priceSpecification || [])[0] || {};
        var value = amount(offer.price || offer.lowPrice || inner.price || '');
        if (value) found = { price: value, currency: String(offer.priceCurrency || inner.priceCurrency || '') };
      });
      Object.keys(node).forEach(function (key) { visit(node[key], depth + 1); });
    }
    document.querySelectorAll('script[type="application/ld+json"]').forEach(function (script) {
      try { visit(JSON.parse(script.textContent), 0); } catch (e) {}
    });
    if (found) return found;
    var value = amount(attribute('meta[property="product:price:amount"], meta[property="og:price:amount"], [itemprop="price"][content]', 'content'));
    return value ? { price: value, currency: attribute('meta[property="product:price:currency"], meta[property="og:price:currency"], [itemprop="priceCurrency"][content]', 'content') } : null;
  }
  // Otherwise, the largest price in sight that is not crossed out. Only next to something to buy.
  function visible() {
    if (!/a[ñn]adir al carr|agregar al carr|comprar|add to cart|buy now/i.test(document.body.innerText.slice(0, 60000))) return null;
    var best = null, walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT), node, seen = 0;
    while ((node = walker.nextNode()) && seen++ < 20000) {
      var match = node.nodeValue.trim().match(/^(?:CLP|USD|US|EUR)?\s?([$€£])\s?(\d[\d.,]*)$|^(\d[\d.,]*)\s?([€£])$/);
      if (!match) continue;
      var style = getComputedStyle(node.parentElement), box = node.parentElement.getBoundingClientRect();
      if (!box.width || !box.height || style.visibility === 'hidden' || node.parentElement.closest('s, del, strike') || style.textDecorationLine.indexOf('line-through') >= 0) continue;
      var size = parseFloat(style.fontSize), sign = match[1] || match[4];
      if (!best || size > best.size) best = { size: size, price: amount(match[2] || match[3]), currency: { '€': 'EUR', '£': 'GBP' }[sign] || '' };
    }
    return best && best.price ? best : null;
  }
  // A short print of what the page says, without menus or dates that move.
  function print() {
    var root = document.querySelector('article') || document.querySelector('main') || document.body, hash = 5381, length = 0;
    root.querySelectorAll('h1, h2, h3, p, li, td').forEach(function (node) {
      if (node.closest('nav, header, footer, aside, form, time')) return;
      var text = node.textContent.replace(/\s+/g, ' ').trim();
      length += text.length;
      for (var i = 0; i < text.length; i++) hash = (hash * 33 ^ text.charCodeAt(i)) >>> 0;
    });
    return length < 40 ? '' : hash.toString(36);
  }
  function channel() {
    if (!/(^|\.)youtube\.com$/.test(location.hostname)) return '';
    var own = location.pathname.match(/^\/(@[^\/]+|channel\/UC[\w-]{22})/);
    if (own) return decodeURIComponent(own[1]);
    var owner = document.querySelector('ytm-slim-owner-renderer a[href*="/@"], ytd-video-owner-renderer a[href*="/@"]');
    return owner ? decodeURIComponent(owner.getAttribute('href').match(/@[^\/?]+/)[0]) : '';
  }
  function feed() {
    var node = document.querySelector('link[type="application/rss+xml"], link[type="application/atom+xml"]');
    return node && /^https?:/.test(node.href) ? node.href.replace(/^http:/, 'https:') : '';
  }
  var price = declared() || visible() || { price: 0, currency: '' };
  return {
    title: (attribute('meta[property="og:title"]', 'content') || document.title || location.hostname).slice(0, 80),
    price: price.price, currency: price.currency.slice(0, 3).toUpperCase(),
    print: print(), channel: channel(), feed: feed()
  };
})()
