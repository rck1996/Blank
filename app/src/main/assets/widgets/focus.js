// The end time is stored, so the timer is right even after closing the app.
const read = (key) => Number(blank.storage.get(key)) || 0;
let end = read('end'), left = read('left'), rest = blank.storage.get('rest') === 'true';

const total = () => (Number(rest ? blank.settings.rest : blank.settings.work) || (rest ? 5 : 25)) * 60000;
function save() { blank.storage.set('end', end); blank.storage.set('left', left); blank.storage.set('rest', rest); }

blank.widget({
  name: 'Enfoque',
  interval: 1,
  settings: [
    { id: 'work', label: 'Minutos de enfoque', type: 'number', value: 25 },
    { id: 'rest', label: 'Minutos de pausa', type: 'number', value: 5 }
  ],
  render: () => {
    if (end && Date.now() >= end) { end = 0; left = 0; rest = !rest; save(); }
    const ms = end ? end - Date.now() : left || total();
    const seconds = Math.ceil(ms / 1000);
    const text = Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0');
    const fresh = !end && !left;
    return { components: [
      blank.ui.ring(100 - ms / total() * 100, text, { caption: rest ? 'pausa' : 'enfoque' }),
      blank.ui.row([
        blank.ui.button(end ? 'Pausar' : fresh ? 'Empezar' : 'Seguir', 'toggle', { primary: !end })
      ].concat(fresh ? [] : [blank.ui.button('Reiniciar', 'reset')]))
    ] };
  },
  onEvent: (id) => {
    if (id === 'reset') { end = 0; left = 0; rest = false; }
    else if (end) { left = Math.max(1000, end - Date.now()); end = 0; }
    else { end = Date.now() + (left || total()); left = 0; }
    save();
  }
});
