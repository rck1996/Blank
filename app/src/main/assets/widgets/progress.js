const modes = ['día', 'semana', 'mes', 'año'];
let mode = Number(blank.storage.get('mode')) || 0;

function range(now) {
  const y = now.getFullYear(), m = now.getMonth(), d = now.getDate();
  if (mode === 0) return [new Date(y, m, d), new Date(y, m, d + 1)];
  if (mode === 1) { const monday = d - (now.getDay() + 6) % 7; return [new Date(y, m, monday), new Date(y, m, monday + 7)]; }
  if (mode === 2) return [new Date(y, m, 1), new Date(y, m + 1, 1)];
  return [new Date(y, 0, 1), new Date(y + 1, 0, 1)];
}

function left(ms) {
  const minutes = Math.max(1, Math.ceil(ms / 60000));
  if (minutes < 60) return 'Quedan ' + minutes + ' min';
  if (minutes < 2880) return 'Quedan ' + Math.floor(minutes / 60) + ' h';
  return 'Quedan ' + Math.floor(minutes / 1440) + ' días';
}

blank.widget({
  name: 'Progreso',
  interval: 60,
  render: () => {
    const now = new Date();
    const [start, end] = range(now);
    const done = (now - start) / (end - start) * 100;
    return { components: [blank.ui.ring(done, Math.floor(done) + ' %', { caption: (mode === 1 ? 'de la ' : 'del ') + modes[mode], detail: left(end - now), id: 'mode' })] };
  },
  onEvent: () => {
    mode = (mode + 1) % modes.length;
    blank.storage.set('mode', mode);
  }
});
