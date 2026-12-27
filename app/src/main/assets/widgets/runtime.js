// Runs one widget. Android and Windows share this file; docs/widgets.md describes the host that it needs.
// Called with the widget's source and { size, settings }.
(function (source, env) {
  var widget = null, pending = {}, sequence = 0;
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
      toggle: function (t, id, v) { return part('toggle', { text: String(t), id: id, value: !!v }); },
      progress: function (t, v) { return part('progress', { text: String(t), value: v }); },
      ring: function (v, t, more) { return part('ring', { value: v, text: String(t) }, more); },
      chart: function (t, v, more) { return part('chart', { text: String(t), values: v }, more); },
      list: function (items) { return part('list', { items: items }); },
      checklist: function (id, items) { return part('checklist', { id: id, items: items }); },
      row: function (items) { return part('row', { items: items }); },
      empty: function (t, more) { return part('empty', { text: String(t) }, more); }
    },
    widget: function (w) { widget = w; },
    storage: {
      get: function (k) { return BlankHost.read(String(k)); },
      set: function (k, v) { return BlankHost.write(String(k), String(v)); }
    },
    fetch: function (url) {
      return new Promise(function (ok, no) {
        var id = String(++sequence);
        pending[id] = { ok: ok, no: no };
        BlankHost.fetch(id, String(url));
      });
    }
  };
  window.blankFetched = function (id, ok, body) {
    var p = pending[id];
    delete pending[id];
    if (!p) return;
    if (!ok) return p.no(new Error(body));
    try { p.ok(JSON.parse(body)); } catch (e) { p.no(e); }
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
