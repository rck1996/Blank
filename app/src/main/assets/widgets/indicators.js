const codes = { 'Dólar': 'dolar', 'Euro': 'euro', 'UF': 'uf', 'UTM': 'utm' };
const chosen = codes[blank.settings.main] ? blank.settings.main : 'Dólar';
const pesos = (value) => '$' + value.toLocaleString('es-CL', { maximumFractionDigits: 2, minimumFractionDigits: value % 1 ? 2 : 0 });
// Each value starts at midnight in Chile.
const day = (date) => new Date(date).toLocaleDateString('es', { day: 'numeric', month: 'short', timeZone: 'America/Santiago' });

blank.widget({
  name: 'Dólar, euro y UF',
  interval: 3600,
  settings: [{ id: 'main', label: 'En grande', type: 'choice', value: 'Dólar', options: Object.keys(codes) }],
  render: async () => {
    const code = codes[chosen];
    const { serie } = await blank.fetch('https://mindicador.cl/api/' + code);
    if (!serie || !serie.length) throw new Error('mindicador.cl no tiene datos ahora');
    const [last, before] = serie;
    const change = before ? (last.valor / before.valor - 1) * 100 : 0;
    const moved = !before ? '' : (change > 0 ? '+' : change < 0 ? '−' : '') + Math.abs(change).toLocaleString('es-CL', { maximumFractionDigits: 2 }) + ' % desde el ' + day(before.fecha);
    const main = blank.ui.value(pesos(last.valor), { caption: chosen + ' · ' + day(last.fecha) });
    if (blank.size === 'small') return { components: [main, blank.ui.caption(moved)] };
    const past = serie.slice(0, 30).reverse();
    const components = [main, blank.ui.chart(moved, past.map((p) => p.valor), { style: 'line', labels: past.map((p) => day(p.fecha)) })];
    const all = await blank.fetch('https://mindicador.cl/api');
    const others = Object.keys(codes).filter((name) => name !== chosen && all[codes[name]]);
    components.push(blank.ui.list(others.map((name) => ({ title: name, detail: day(all[codes[name]].fecha), value: pesos(all[codes[name]].valor) }))));
    return { components };
  }
});
