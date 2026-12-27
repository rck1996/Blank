// Data by Open-Meteo.com, CC BY 4.0.
const kinds = [
  [0, 'Despejado', 'sun'], [2, 'Algo nublado', 'cloud-sun'], [3, 'Nublado', 'cloud'], [48, 'Niebla', 'cloud-fog'],
  [57, 'Llovizna', 'cloud-rain'], [67, 'Lluvia', 'cloud-rain'], [77, 'Nieve', 'cloud-snow'], [82, 'Chubascos', 'cloud-rain'],
  [86, 'Nieve', 'cloud-snow'], [99, 'Tormenta', 'cloud-lightning']
];
const kind = (code) => kinds.find((item) => code <= item[0]) || kinds[2];
const degrees = (value) => Math.round(value) + '°';

async function place(city) {
  try { const saved = JSON.parse(blank.storage.get('place')); if (saved.city === city) return saved; } catch (e) {}
  const found = await blank.fetch('https://geocoding-api.open-meteo.com/v1/search?count=1&language=es&format=json&name=' + encodeURIComponent(city));
  const first = found.results && found.results[0];
  if (!first) throw new Error('No se encontró "' + city + '"');
  const result = { city: city, name: first.name, lat: first.latitude, lon: first.longitude };
  blank.storage.set('place', JSON.stringify(result));
  return result;
}

blank.widget({
  name: 'Clima',
  interval: 900,
  settings: [{ id: 'city', label: 'Ciudad', type: 'text', value: '' }],
  render: async () => {
    const city = (blank.settings.city || '').trim();
    if (!city) return { components: [blank.ui.empty('Elige una ciudad', { detail: 'Se consulta en Open-Meteo.', settings: true })] };
    const where = await place(city);
    const data = await blank.fetch('https://api.open-meteo.com/v1/forecast?latitude=' + where.lat + '&longitude=' + where.lon +
      '&current=temperature_2m,weather_code,is_day&hourly=temperature_2m&daily=weather_code,temperature_2m_max,temperature_2m_min&forecast_days=5&timezone=auto');
    const now = kind(data.current.weather_code);
    const icon = data.current.is_day === 0 && data.current.weather_code === 0 ? 'moon' : now[2];
    const parts = [blank.ui.row([
      blank.ui.value(degrees(data.current.temperature_2m), { caption: where.name }),
      blank.ui.icon(icon, { size: 'large' })
    ])];
    parts.push(blank.ui.caption(now[1] + ' · máx. ' + degrees(data.daily.temperature_2m_max[0]) + ', mín. ' + degrees(data.daily.temperature_2m_min[0])));
    if (blank.size !== 'small') {
      const start = Math.max(0, data.hourly.time.findIndex((time) => time > data.current.time) - 1);
      const hours = data.hourly.time.slice(start, start + 13);
      parts.push(blank.ui.chart('Próximas 12 horas', data.hourly.temperature_2m.slice(start, start + 13), {
        style: 'line', labels: hours.map((time) => time.slice(11, 13) + ' h'), unit: '°'
      }));
    }
    if (blank.size === 'large') parts.push(blank.ui.list(data.daily.time.slice(1).map((day, i) => ({
      title: new Date(day + 'T12:00').toLocaleDateString('es', { weekday: 'long' }),
      detail: kind(data.daily.weather_code[i + 1])[1],
      icon: kind(data.daily.weather_code[i + 1])[2],
      value: degrees(data.daily.temperature_2m_max[i + 1]) + ' / ' + degrees(data.daily.temperature_2m_min[i + 1])
    }))));
    return { components: parts };
  }
});
