let n = Number(blank.storage.get('n')) || 0;

blank.widget({
  name: 'Contador',
  settings: [
    { id: 'title', label: 'Qué cuentas', type: 'text', value: '' },
    { id: 'step', label: 'De cuánto en cuánto', type: 'number', value: 1 }
  ],
  render: () => ({ components: [
    blank.ui.value(n.toLocaleString('es'), { caption: blank.settings.title || '' }),
    blank.ui.row([blank.ui.button('−', 'minus', { label: 'Restar' }), blank.ui.button('+', 'plus', { label: 'Sumar', primary: true })])
  ] }),
  onEvent: (id) => {
    const step = Number(blank.settings.step) || 1;
    n += id === 'plus' ? step : -step;
    blank.storage.set('n', n);
  }
});
