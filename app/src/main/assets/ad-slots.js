(() => {
  const id = 'blank-shield-ad-slots';
  if (document.getElementById(id)) return;
  const style = document.createElement('style');
  style.id = id;
  style.textContent = `
    ins.adsbygoogle, .google-auto-placed,
    iframe[id^="google_ads_iframe_"],
    iframe[src^="https://www.google.com/pagead/"] {
      display: none !important;
    }
  `;
  if (location.hostname === 'youtube.com' || location.hostname.endsWith('.youtube.com')) {
    style.textContent += `
      ytd-ad-slot-renderer, ytd-display-ad-renderer, ytd-promoted-sparkles-web-renderer,
      ytm-promoted-sparkles-web-renderer { display: none !important; }
    `;
  }
  (document.head || document.documentElement).append(style);
})();
