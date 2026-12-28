const sites = blank.lines('sites', 8);

const link = (line) => (/^https?:\/\//.test(line) ? line.replace(/^http:/, 'https:') : 'https://' + line);

function parse(text) {
  const document = new DOMParser().parseFromString(text, 'text/xml');
  return document.querySelector('rss, feed, RDF') ? document : null;
}

// Accepts the feed itself or a page that announces one.
async function feed(line) {
  const url = link(line);
  const text = await blank.fetch(url, { text: true });
  const direct = parse(text);
  if (direct) return direct;
  const page = new DOMParser().parseFromString(text, 'text/html');
  const announced = page.querySelector('link[type="application/rss+xml"], link[type="application/atom+xml"]');
  if (!announced) throw new Error('No hay noticias en ' + line);
  const found = parse(await blank.fetch(new URL(announced.getAttribute('href'), url).href.replace(/^http:/, 'https:'), { text: true }));
  if (!found) throw new Error('No hay noticias en ' + line);
  return found;
}

function stories(document) {
  const child = (node, name) => Array.from(node.children).find((c) => c.localName === name);
  const text = (node, name) => { const c = child(node, name); return c ? c.textContent.trim() : ''; };
  // Some feeds escape the title twice.
  const plain = (value) => new DOMParser().parseFromString(value, 'text/html').body.textContent.trim();
  const root = document.querySelector('channel') || document.documentElement;
  const source = plain(text(root, 'title')).split(/ [-|:–] /)[0];
  return Array.from(document.querySelectorAll('item, entry')).slice(0, 30).map((item) => {
    const atom = Array.from(item.children).find((c) => c.localName === 'link' && c.getAttribute('href') && (c.getAttribute('rel') || 'alternate') === 'alternate');
    const date = new Date(text(item, 'pubDate') || text(item, 'published') || text(item, 'updated') || text(item, 'date'));
    return {
      title: plain(text(item, 'title')),
      url: (atom ? atom.getAttribute('href') : text(item, 'link')).replace(/^http:/, 'https:'),
      source,
      date: isNaN(date) ? null : date
    };
  }).filter((story) => story.title && story.url.startsWith('https://'));
}

blank.widget({
  name: 'Noticias',
  interval: 900,
  settings: [{
    id: 'sites', label: 'Webs, una por línea', type: 'lines', placeholder: 'https://ejemplo.com/rss',
    suggestions: [
      { text: 'BBC Mundo', value: 'https://feeds.bbci.co.uk/mundo/rss.xml' },
      { text: 'Xataka', value: 'https://www.xataka.com/feedburner.xml' },
      { text: 'Cooperativa', value: 'https://www.cooperativa.cl/noticias/site/tax/port/all/rss____1.xml' }
    ]
  }],
  render: async () => {
    if (!sites.length) return { components: [blank.ui.empty('Tus webs, sin portadas', { detail: 'Solo los titulares de los sitios que elijas, por orden de llegada.', settings: true })] };
    const results = await Promise.all(sites.map((line) => feed(line).then((d) => ({ list: stories(d) }), (error) => ({ line, error }))));
    const failed = results.filter((r) => r.error);
    if (failed.length === results.length) throw failed[0].error;
    const limit = { small: 3, medium: 4, large: 10 }[blank.size];
    const newest = (a, b) => (b.date || 0) - (a.date || 0);
    const lists = results.filter((r) => r.list).map((r) => r.list.slice().sort(newest));
    // The latest of each site comes first, so that one that publishes all the time does not hide the others.
    const first = lists.flatMap((list) => list.slice(0, 1)).sort(newest);
    const rest = lists.flatMap((list) => list.slice(1)).sort(newest);
    const items = first.concat(rest).slice(0, limit)
      .sort(newest)
      .map((story) => ({ title: story.title, detail: (story.date ? blank.ago(story.date) + ' · ' : '') + story.source, url: story.url }));
    const components = [blank.ui.list(items)];
    if (failed.length) components.push(blank.ui.caption('Sin respuesta de ' + failed.map((r) => new URL(link(r.line)).hostname).join(', ')));
    return { components, retry: failed.length ? 120 : 0 };
  }
});
