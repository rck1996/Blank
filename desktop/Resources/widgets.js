// The page that runs every widget on Windows. Each one lives in its own sandboxed frame, without network or access
// to the others, and only talks through messages. runtime.js, shared with Android, runs inside the frame.
(function (runtime) {
  var frames = new Map();

  // Becomes the BlankHost that runtime.js needs. Storage is copied in first, because reading it has to be immediate.
  function host(run) {
    var values = Object.create(null), longKey = '';
    function send(type, payload) { parent.postMessage({ type: type, payload: String(payload) }, '*'); }
    window.BlankHost = {
      read: function (key) { return key in values ? values[key] : ''; },
      write: function (key, value) {
        if (key.length > 100 || value.length > (key === longKey ? 32000 : 8192) || !(key in values) && Object.keys(values).length >= 32) return false;
        values[key] = value;
        send('write', JSON.stringify([key, value]));
        return true;
      },
      post: send,
      fetch: function (id, url) { send('fetch', JSON.stringify([id, url])); },
      page: function (id, url) { send('page', JSON.stringify([id, url])); }
    };
    addEventListener('message', function (event) {
      if (event.source !== parent) return;
      var message = event.data;
      if (message.source !== undefined) {
        Object.assign(values, message.storage);
        longKey = message.longKey;
        run(message.source, message.env);
      } else if (message.call && window[message.call]) window[message.call].apply(null, message.values);
    });
  }

  addEventListener('message', function (event) {
    frames.forEach(function (frame, id) {
      if (frame.contentWindow !== event.source) return;
      var payload = event.data.payload.length > 200000 ? null : event.data.payload;
      chrome.webview.postMessage(payload === null ? { id: id, type: 'error', payload: 'Resultado demasiado grande' }
        : { id: id, type: event.data.type, payload: payload });
    });
  });

  window.blankOpen = function (id, source, env, storage) {
    window.blankClose(id);
    var frame = document.createElement('iframe');
    frame.sandbox = 'allow-scripts';
    frame.srcdoc = '<script>(' + host + ')(' + runtime + ')<\/script>';
    frame.onload = function () { frame.contentWindow.postMessage({ source: source, env: env, storage: storage, longKey: id === 'notes' ? 'text' : '' }, '*'); };
    frames.set(id, frame);
    document.body.append(frame);
  };
  window.blankCall = function (id, call, values) {
    var frame = frames.get(id);
    if (frame) frame.contentWindow.postMessage({ call: call, values: values }, '*');
  };
  window.blankClose = function (id) {
    var frame = frames.get(id);
    if (frame) frame.remove();
    frames.delete(id);
  };
})
