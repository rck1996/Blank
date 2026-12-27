const zones = { Local: undefined, Santiago: 'America/Santiago', 'Buenos Aires': 'America/Argentina/Buenos_Aires', 'Nueva York': 'America/New_York', Madrid: 'Europe/Madrid', Londres: 'Europe/London', Tokio: 'Asia/Tokyo' };

blank.widget({
  name: 'Reloj',
  interval: 1,
  settings: [{ id: 'zone', label: 'Ciudad', type: 'choice', options: Object.keys(zones), value: 'Local' }],
  render: () => {
    const now = new Date();
    const city = blank.settings.zone;
    const timeZone = zones[city];
    const time = now.toLocaleTimeString('es', { hour: '2-digit', minute: '2-digit', hour12: false, timeZone });
    const date = now.toLocaleDateString('es', { weekday: 'long', day: 'numeric', month: 'long', timeZone });
    return { components: [
      blank.ui.value(time),
      blank.ui.caption(timeZone ? city + ' · ' + date : date)
    ] };
  }
});
