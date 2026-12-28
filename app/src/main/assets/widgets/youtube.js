const channels = blank.lines('channels', 10);

// '@name', a link to the channel or its id.
function address(line) {
  const id = line.match(/(?:^|\/channel\/)(UC[\w-]{22})/);
  if (id) return { id: id[1] };
  const handle = line.match(/@([^\s/?#]+)/) || line.match(/^([^\s/?#]+)$/);
  return handle ? { path: '@' + encodeURIComponent(handle[1]) } : null;
}

async function channelId(line) {
  const place = address(line);
  if (!place) throw new Error('No reconozco ' + line);
  if (place.id) return place.id;
  let known = {};
  try { known = JSON.parse(blank.storage.get('ids') || '{}'); } catch (e) {}
  if (known[place.path]) return known[place.path];
  const page = await blank.fetch('https://www.youtube.com/' + place.path, { text: true });
  const found = page.match(/"externalId":"(UC[\w-]{22})"/) || page.match(/\/channel\/(UC[\w-]{22})"/);
  if (!found) throw new Error('No encuentro ' + line);
  // Another channel may have been saved in the meantime.
  try { known = JSON.parse(blank.storage.get('ids') || '{}'); } catch (e) {}
  known[place.path] = found[1];
  blank.storage.set('ids', JSON.stringify(known));
  return found[1];
}

async function videos(line) {
  const feed = await blank.fetch('https://www.youtube.com/feeds/videos.xml?channel_id=' + await channelId(line), { text: true });
  const document = new DOMParser().parseFromString(feed, 'text/xml');
  return Array.from(document.getElementsByTagName('entry')).map((entry) => {
    const read = (name) => { const node = entry.getElementsByTagName(name)[0]; return node ? node.textContent : ''; };
    const link = entry.getElementsByTagName('link')[0];
    return {
      id: read('yt:videoId'),
      title: read('title'),
      channel: read('name'),
      date: new Date(read('published')),
      isShort: !!link && link.getAttribute('href').includes('/shorts/')
    };
  }).filter((video) => /^[\w-]{11}$/.test(video.id));
}

blank.widget({
  name: 'YouTube',
  interval: 900,
  settings: [
    { id: 'channels', label: 'Canales, uno por línea', type: 'lines', placeholder: '@canal' },
    { id: 'shorts', label: 'Shorts', type: 'choice', value: 'Ocultar', options: ['Ocultar', 'Mostrar'] }
  ],
  render: async () => {
    if (!channels.length) return { components: [blank.ui.empty('Sigue a tus canales', { detail: 'Sin cuenta ni recomendaciones. Escribe sus nombres, o ábrelos y elige «Añadir a blank.home» en el menú.', settings: true })] };
    const results = await Promise.all(channels.map((line) => videos(line).then((list) => ({ list }), (error) => ({ line, error }))));
    const failed = results.filter((r) => r.error);
    if (failed.length === results.length) throw failed[0].error;
    const items = results.flatMap((r) => r.list || [])
      .filter((video) => !video.isShort || blank.settings.shorts === 'Mostrar')
      .sort((a, b) => b.date - a.date)
      .slice(0, { small: 2, medium: 3, large: 8 }[blank.size])
      .map((video) => ({
        title: video.title,
        detail: blank.ago(video.date) + ' · ' + video.channel,
        image: 'https://i.ytimg.com/vi/' + video.id + '/mqdefault.jpg',
        fresh: Date.now() - video.date < 864e5,
        url: 'https://www.youtube.com/watch?v=' + video.id
      }));
    const components = [items.length ? blank.ui.list(items) : blank.ui.caption('Todavía no hay vídeos.')];
    if (failed.length) components.push(blank.ui.caption('Sin respuesta de ' + failed.map((r) => r.line).join(', ')));
    return { components, retry: failed.length ? 120 : 0 };
  }
});
