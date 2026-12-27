// Runs before YouTube's own code. Removes the ad breaks from the description of each video, and skips any that
// still starts. YouTube changes often, so every step fails quietly and leaves the page as it was.
// Called with the sites where protection is off, and whether to ask for videos without ads.
(function (exceptions, fast) {
  if (window.top !== window && !/^\/embed\//.test(location.pathname)) return;
  var parents = location.ancestorOrigins;
  var site = parents && parents.length ? new URL(parents[parents.length - 1]).hostname : location.hostname;
  if (exceptions.indexOf(site) >= 0) return;
  var ads = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];

  function clean(data) {
    if (!data || typeof data !== 'object') return data;
    [data, data.playerResponse].concat(Array.isArray(data) ? data.map(function (item) { return item && item.playerResponse; }) : []).forEach(function (response) {
      if (response && typeof response === 'object') ads.forEach(function (name) { if (name in response) delete response[name]; });
    });
    return data;
  }

  var parse = JSON.parse;
  JSON.parse = function () { return clean(parse.apply(this, arguments)); };
  var json = Response.prototype.json;
  Response.prototype.json = function () { return json.apply(this, arguments).then(clean); };
  if (fast) {
    // YouTube makes the video wait for an ad that it has already chosen, even if the ad is never shown.
    var stringify = JSON.stringify;
    JSON.stringify = function (value) {
      try {
        [value, value && value.playerRequest].forEach(function (request) {
          var context = request && request.playbackContext && request.playbackContext.contentPlaybackContext;
          if (context) context.isInlinePlaybackNoAd = true;
        });
      } catch (e) {}
      return stringify.apply(this, arguments);
    };
  }
  try {
    var initial;
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      get: function () { return initial; },
      set: function (value) { initial = clean(value); }
    });
  } catch (e) {}

  setInterval(function () {
    var player = document.querySelector('.html5-video-player.ad-showing');
    if (!player) return;
    var skip = player.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button');
    if (skip) return skip.click();
    var video = player.querySelector('video');
    if (video && isFinite(video.duration) && video.duration > 0 && video.currentTime < video.duration - 0.2) video.currentTime = video.duration - 0.1;
  }, 400);
})
