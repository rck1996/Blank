# Widgets

One design and one format for blank.home on Android and Windows. The shared files are in
`app/src/main/assets/widgets/`: `catalog.json`, one `<id>.js` per catalog widget and `runtime.js`.
Each app draws the components with its own native views.

## Look

- Card: neutral surface (`#EEEDE8`, dark `#2A2A27`), radius 20, padding 16, no border or shadow. Gap between cards 12.
- Header: name at 13, medium weight, muted, with a "…" button for options. The card's content sits below it.
- Orange (`#E45D32`) only marks progress, the current point of a chart, a checked item and failures. Everything else is ink or muted.
- Numbers use semibold with tabular figures and tight tracking.
- Changes animate for 300 ms and only the part that changed moves. No animation if the system asks for reduced motion.

## Sizes

| Size | Place | Content |
| --- | --- | --- |
| `small` | Half the width, at least 168 high. Two share a row; one alone takes the full width | One idea: a value or a ring, and up to two buttons |
| `medium` | Full width, as tall as its content | A value plus a chart, or a short list |
| `large` | Full width, as tall as its content | Everything, such as a week of weather |

A wide window can fit more columns: `small` takes one, `medium` and `large` two. The script reads its size in `blank.size`.
If the text size of the system leaves less than 150 per column, `small` takes the full width.

## States

- **Loading:** nothing for 400 ms, then two quiet placeholder bars. If there is an earlier result, it is shown at once instead.
- **Ready:** the components. Widgets with network access end with "Actualizado 18:42", which refreshes when tapped.
- **Error:** the last good result stays, and the footer says what failed with "Reintentar". Without an earlier result, the message takes its place.
- **Empty:** `blank.ui.empty(title, { detail, settings: true })`. With `settings` it offers "Configurar".
- **Paused:** restored from a backup or without its network permission. Nothing runs until the person allows it.

## Updating

- `interval` is in seconds, from 0 to 3600. With 0 the widget is only drawn when opened and after each event.
- Nothing runs while blank.home is not visible. Coming back draws every widget again.
- Components keep their view while the types and ids stay the same, so typing and animations are not interrupted.

## Order

`widgets_order` lists the ids. Hold a card and drag it to move it. The options menu has "Mover antes" and "Mover después" for everyone who does not drag.

## Saved format

`widgets_v2` is an object by id. Every field but `name` is optional, and unknown fields must be kept.

```json
{
  "weather": {
    "name": "Clima",
    "source": "…",
    "interval": 900,
    "host": "api.open-meteo.com",
    "size": "medium",
    "settings": { "city": "Santiago" }
  }
}
```

- Catalog ids always run the current file, not the saved `source`. Studio ids end in `.js`.
- Without `size`, use the size in `catalog.json`, or `medium`.
- `repo` marks the native GitHub monitor, `networkRevoked` a withdrawn permission and `restoredPaused` a widget waiting for approval after a restore.
- `blank.storage` values are saved as `ext:<id>:<key>`: up to 32 keys of 100 characters with 8192 characters each.

## Script

```javascript
blank.widget({
  name: 'Agua',
  interval: 0,
  settings: [{ id: 'goal', label: 'Meta de vasos', type: 'number', value: 8 }],
  render: () => ({ components: [ blank.ui.ring(50, '4', { caption: 'de ' + blank.settings.goal }) ] }),
  onEvent: (id, value) => {}
});
```

`render` may return text, an array of list rows or `{ components: [...] }`, up to 20 of them. Setting types are `text`, `number`, `date` (`YYYY-MM-DD`) and `choice` with `options`. Values reach the script in `blank.settings`.

| Component | Fields | Event value |
| --- | --- | --- |
| `text` | `text` | |
| `value` | `text`, `unit`, `caption`. The main figure, at 40 | |
| `caption` | `text`. Muted, at 13 | |
| `icon` | `name`, `size: "large"` | |
| `button` | `text`, `id`, `primary`, `label` for screen readers | `true` |
| `input` | `text` as placeholder, `id` | the text, when sent |
| `toggle` | `text`, `id`, `value` | `true` or `false` |
| `progress` | `text`, `value` 0–100 | |
| `ring` | `value` 0–100, `text`, `caption`, `detail`, optional `id` | `true` when tapped |
| `chart` | `text`, `values`, `style: "bar"` (0–100) or `"line"` (own scale), `labels`, `unit` | |
| `list` | `items` of `{ title, detail, status, icon, value, url }`, up to 10 | |
| `checklist` | `id`, `items` of `{ id, text, done }`, up to 30 | `{ id, value }` |
| `row` | `items`, up to 4 components side by side, without another `row` | |
| `empty` | `text`, `detail`, `settings` | |

Icon names come from Lucide: `sun`, `moon`, `cloud`, `cloud-sun`, `cloud-rain`, `cloud-snow`, `cloud-lightning`, `cloud-fog`, `clock`, `timer`, `check`, `star`, `activity`, `code`, `plus`, `globe`, `bookmark`. Unknown names draw nothing.

## Host

`runtime.js` is a function that takes the source and `{ size, settings }`. It runs in a web view of its own, without network, files or DOM storage, and needs a global `BlankHost`:

- `read(key)` and `write(key, value)`, both synchronous. `write` returns whether it was saved.
- `post(type, payload)` with `ready`, `render` (`{"value": …}`), `error` or `log`.
- `fetch(id, url)`, answered by calling `window.blankFetched(id, ok, body)`.

The host calls `window.blankRender()` to draw and `window.blankEvent(id, value)` after an event. Give a render 20 seconds.

A widget reaches one service at most, over https, with GET, and only these addresses:

| `host` | Addresses |
| --- | --- |
| `api.github.com` | `/repos/{owner}/{repo}/actions/runs` |
| `api.open-meteo.com` | `/v1/forecast`, and `/v1/search` on `geocoding-api.open-meteo.com` |
| `en.wikipedia.org` | `/w/api.php` |
