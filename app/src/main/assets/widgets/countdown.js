blank.widget({
  name: 'Cuenta atrás',
  interval: 60,
  settings: [
    { id: 'title', label: 'Qué esperas', type: 'text', value: '' },
    { id: 'date', label: 'Fecha', type: 'date', value: '' }
  ],
  render: () => {
    const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(blank.settings.date || '');
    if (!match) return { components: [blank.ui.empty('Elige una fecha', { detail: 'Un viaje, una entrega, un cumpleaños.', settings: true })] };
    const now = new Date();
    const target = new Date(match[1], match[2] - 1, match[3]);
    const days = Math.round((target - new Date(now.getFullYear(), now.getMonth(), now.getDate())) / 86400000);
    const date = target.toLocaleDateString('es', { day: 'numeric', month: 'long', year: 'numeric' });
    const title = blank.settings.title || date;
    if (days === 0) return { components: [blank.ui.value('Hoy'), blank.ui.caption(title)] };
    const unit = Math.abs(days) === 1 ? 'día' : 'días';
    return { components: [
      blank.ui.value(Math.abs(days), { unit: unit }),
      blank.ui.caption((days > 0 ? 'para ' : 'desde ') + title)
    ] };
  }
});
