// Runs one widget. Android and Windows share this file; docs/widgets.md describes the host that it needs.
// Called with the widget's source and { size, settings }.
(function (source, env) {
  var widget = null, pending = {}, sequence = 0, waiting = [], active = 0;
  function show(x) {
    if (typeof x === 'string') return x;
    try { var s = JSON.stringify(x); return s === undefined ? String(x) : s; } catch (e) { return String(x); }
  }
  function log() { BlankHost.post('log', Array.prototype.map.call(arguments, show).join(' ')); }
  function fail(e) { BlankHost.post('error', e && e.message ? String(e.message) : String(e)); }
  function part(type, fields, more) { return Object.assign({ type: type }, fields, more); }
  var blank = {
    size: env.size || 'medium',
    settings: env.settings || {},
    ui: {
      text: function (t, more) { return part('text', { text: String(t) }, more); },
      value: function (t, more) { return part('value', { text: String(t) }, more); },
      caption: function (t, more) { return part('caption', { text: String(t) }, more); },
      icon: function (name, more) { return part('icon', { name: String(name) }, more); },
      button: function (t, id, more) { return part('button', { text: String(t), id: id }, more); },
      input: function (t, id, more) { return part('input', { text: String(t), id: id }, more); },
      note: function (t, id, more) { return part('note', { text: String(t), id: id }, more); },
      toggle: function (t, id, v) { return part('toggle', { text: String(t), id: id, value: !!v }); },
      progress: function (t, v) { return part('progress', { text: String(t), value: v }); },
      ring: function (v, t, more) { return part('ring', { value: v, text: String(t) }, more); },
      chart: function (t, v, more) { return part('chart', { text: String(t), values: v }, more); },
      list: function (items) { return part('list', { items: items }); },
      checklist: function (id, items) { return part('checklist', { id: id, items: items }); },
      row: function (items) { return part('row', { items: items }); },
      empty: function (t, more) { return part('empty', { text: String(t) }, more); }
    },
    widget: function (w) {
      widget = w;
      // What nobody has chosen yet keeps the value that the widget declares.
      (w && Array.isArray(w.settings) ? w.settings : []).forEach(function (f) {
        if (f && blank.settings[f.id] === undefined && f.value !== undefined) blank.settings[f.id] = f.value;
      });
    },
    storage: {
      get: function (k) { return BlankHost.read(String(k)); },
      set: function (k, v) { return BlankHost.write(String(k), String(v)); }
    },
    // JSON, or text with { text: true }. The host only takes two at a time, so the rest wait here.
    fetch: function (url, options) {
      return new Promise(function (ok, no) {
        waiting.push({ url: String(url), ok: ok, no: no, text: !!(options && options.text) });
        next();
      });
    },
    // Opens the page out of sight, as the browser would, and answers what page.js reads in it.
    page: function (url) {
      return new Promise(function (ok, no) {
        waiting.push({ url: String(url), ok: ok, no: no, page: true });
        next();
      });
    },
    // A setting with one entry per line.
    lines: function (id, limit) {
      var all = String(blank.settings[id] || '').split('\n').map(function (l) { return l.trim(); });
      return all.filter(function (l, i) { return l && all.indexOf(l) === i; }).slice(0, limit || 10);
    },
    ago: function (date) {
      var m = Math.max(0, Math.round((Date.now() - new Date(date)) / 60000));
      if (m < 1) return 'ahora';
      if (m < 60) return 'hace ' + m + ' min';
      if (m < 1440) return 'hace ' + Math.floor(m / 60) + ' h';
      var d = Math.floor(m / 1440);
      if (d < 30) return 'hace ' + d + (d === 1 ? ' día' : ' días');
      return new Date(date).toLocaleDateString('es', { day: 'numeric', month: 'short', year: 'numeric' });
    }
  };
  function next() {
    while (active < 2 && waiting.length) {
      var p = waiting.shift(), id = String(++sequence);
      pending[id] = p;
      active++;
      if (p.page) BlankHost.page(id, p.url); else BlankHost.fetch(id, p.url);
    }
  }
  window.blankFetched = function (id, ok, body) {
    var p = pending[id];
    if (!p) return;
    delete pending[id];
    active--;
    next();
    if (!ok) return p.no(new Error(body));
    try { p.ok(p.text ? body : JSON.parse(body)); } catch (e) { p.no(e); }
  };
  window.blankRender = function () {
    if (!widget || typeof widget.render !== 'function') return fail('blank.widget necesita una función render');
    return Promise.resolve().then(function () { return widget.render(); }).then(function (v) {
      BlankHost.post('render', JSON.stringify({ value: v === undefined || v === null ? '' : v }));
    }).catch(fail);
  };
  window.blankEvent = function (id, value) {
    return Promise.resolve().then(function () { if (widget && widget.onEvent) return widget.onEvent(id, value); }).then(window.blankRender, fail);
  };
  try {
    new Function('blank', 'console', source)(blank, { log: log, info: log, warn: log, error: log });
    BlankHost.post('ready', JSON.stringify({
      widget: !!widget,
      name: widget && widget.name ? String(widget.name) : '',
      interval: widget ? Number(widget.interval) || 0 : 0,
      settings: widget && Array.isArray(widget.settings) ? widget.settings : []
    }));
  } catch (e) { fail(e); }
})
