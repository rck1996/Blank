const pages = blank.lines('pages', 8);
const link = (line) => (/^https?:\/\//.test(line) ? line.replace(/^http:/, 'https:') : 'https://' + line);

function money(value, currency) {
  if (currency) try { return new Intl.NumberFormat('es-CL', { style: 'currency', currency, maximumFractionDigits: value % 1 ? 2 : 0 }).format(value); } catch (e) {}
  return '$' + value.toLocaleString('es-CL');
}

async function check(line, saved) {
  const page = await blank.page(link(line));
  if (!page.price && !page.print) throw new Error('No se pudo leer');
  const now = Date.now();
  // A shop that hides its price for a moment should not lose what is known.
  if (saved && saved.price && !page.price) throw new Error('Ahora no muestra el precio');
  // A page that starts to have a price is followed from here.
  const state = saved && !!saved.price === !!page.price ? saved : { since: now, history: [] };
  state.title = page.title;
  if (page.price) {
    if (state.price && state.price !== page.price) { state.before = state.price; state.at = now; }
    if (state.price !== page.price) state.history = state.history.concat([[now, page.price]]).slice(-20);
    state.price = page.price;
    state.currency = page.currency;
  } else {
    if (state.print && state.print !== page.print) state.at = now;
    state.print = page.print;
  }
  return state;
}

function detail(state) {
  if (!state.at) return 'Sin cambios desde ' + (Date.now() - state.since < 864e5 ? 'que lo sigues' : blank.ago(state.since));
  if (!state.price) return 'Cambió ' + blank.ago(state.at);
  return (state.price < state.before ? 'Bajó de ' : 'Subió de ') + money(state.before, state.currency) + ' ' + blank.ago(state.at);
}

blank.widget({
  name: 'Seguimiento',
  interval: 1800,
  settings: [{ id: 'pages', label: 'Páginas, una por línea', type: 'lines', placeholder: 'https://tienda.com/producto' }],
  render: async () => {
    if (!pages.length) return { components: [blank.ui.empty('Entérate si algo cambia', { detail: 'El precio de un producto o el texto de una página. Ábrela y elige «Añadir a blank.home» en el menú.', settings: true })] };
    let saved = {};
    try { saved = JSON.parse(blank.storage.get('pages') || '{}'); } catch (e) {}
    const next = {};
    const rows = await Promise.all(pages.map(async (line) => {
      try { next[line] = await check(line, saved[line]); } catch (error) {
        if (saved[line]) next[line] = saved[line];
        return { title: saved[line] ? saved[line].title : line.replace(/^https?:\/\//, ''), detail: error.message, value: saved[line] && saved[line].price ? money(saved[line].price, saved[line].currency) : '', url: link(line) };
      }
      const state = next[line];
      // Half the width has no room for a price at the side.
      if (blank.size === 'small' && state.price) return { title: money(state.price, state.currency), detail: state.title, fresh: !!state.at && Date.now() - state.at < 864e5, url: link(line) };
      return { title: state.title, detail: detail(state), value: state.price ? money(state.price, state.currency) : '', fresh: !!state.at && Date.now() - state.at < 864e5, url: link(line) };
    }));
    blank.storage.set('pages', JSON.stringify(next));
    const only = pages.length === 1 && next[pages[0]];
    if (only && only.price && only.history.length > 1 && blank.size !== 'small') {
      const day = (t) => new Date(t).toLocaleDateString('es', { day: 'numeric', month: 'short' });
      return { components: [blank.ui.list(rows), blank.ui.chart('Precio', only.history.map((h) => h[1]), { style: 'line', labels: only.history.map((h) => day(h[0])) })] };
    }
    return { components: [blank.ui.list(rows)] };
  }
});
