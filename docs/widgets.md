# Widgets

One design and one format for blank.home on Android and Windows. The shared files are in
`app/src/main/assets/widgets/`: `catalog.json`, one `<id>.js` per catalog widget and `runtime.js`.
Each app draws the components with its own native views.

## Look

- Card: neutral surface (`#EEEDE8`, dark `#2A2A27`), radius 20, padding 16, no border or shadow. Gap between cards 12.
- Header: name at 13, medium weight, muted, with a "…" button for options. The card's content sits below it.
- Orange (`#E45D32`) only marks progress, something new, the current point of a chart, a checked item and failures. Everything else is ink or muted.
- Numbers use semibold with tabular figures and tight tracking.
- Changes animate for 300 ms and only the part that changed moves. No animation if the system asks for reduced motion.

## Sizes

| Size | Place | Content |
| --- | --- | --- |
| `small` | Half the width, at least 168 high. Two share a row; one alone takes the full width | One idea: a value or a ring, and up to two buttons |
| `medium` | Full width, as tall as its content | A value plus a chart, or a short list |
| `large` | Full width, as tall as its content | Everything, such as a week of weather |

## Catalog

Widgets bring something from outside that the device does not already show. None needs an account or a key.

| Id | Shows | Source |
| --- | --- | --- |
| `youtube` | New videos of the channels that the person follows | YouTube's public feeds |
| `news` | Headlines of the chosen sites | Their RSS or Atom feeds |
| `watch` | A price or a page that changed | The page itself, read out of sight |
| `github` | Open pull requests and the latest run of each branch | GitHub's public API, 60 requests an hour |
| `gmail` | Unread mail, with sender and subject | Gmail's inbox feed, with the session open in the browser |
| `indicators` | US dollar, euro, UF and UTM in Chile | mindicador.cl |
| `notes` | A note | |

`clock`, `progress`, `counter` and `github-js` are `hidden`: they keep working where they are installed, but the catalog does not offer them.

"Añadir a blank.home" in the page menu runs `page.js` on the open page and offers a shortcut, the channel (`youtube`, `channels`), the feed (`news`, `sites`) or the page (`watch`, `pages`). It adds one line to that setting and installs the widget if needed, after asking for its network permission.

A wide window can fit more columns: `small` takes one, `medium` and `large` two. The script reads its size in `blank.size`.
`small` takes the full width when half of it is less than 120 at the text size of the system.

## States

- **Loading:** nothing for 400 ms, then two quiet placeholder bars. If there is an earlier result, it is shown at once instead.
- **Ready:** the components. Widgets with network access end with "Actualizado 18:42", which refreshes when tapped.
- **Error:** the last good result stays, and the footer says what failed with "Reintentar". Without an earlier result, the message takes its place.
- **Empty:** `blank.ui.empty(title, { detail, settings: true })`. With `settings` it offers "Configurar".
- **Paused:** restored from a backup or without its network permission. Nothing runs until the person allows it.

## Updating

- `interval` is in seconds, from 0 to 3600. With 0 the widget is only drawn when opened and after each event.
- Nothing runs while blank.home is not visible. Coming back draws again what is older than its interval.
- `{ components, retry: 120 }` asks for the next draw after that many seconds, at least 30, when part of the answer is missing. It replaces the interval once.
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
- `blank.storage` values are saved as `ext:<id>:<key>`: up to 32 keys of 100 characters with 8192 characters each. `ext:notes:text` allows 32,000.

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

`render` may return text, an array of list rows or `{ components: [...] }`, up to 20 of them. Setting types are `text`, `number`, `date` (`YYYY-MM-DD`), `choice` with `options` and `lines`, one entry per line, with optional `suggestions` of `{ text, value }`. All of them take a `placeholder` and up to 4000 characters. Values reach the script in `blank.settings`, and `blank.lines(id, limit)` splits a `lines` setting. `blank.ago(date)` says how long ago something was.

| Component | Fields | Event value |
| --- | --- | --- |
| `text` | `text` | |
| `value` | `text`, `unit`, `caption`. The main figure, at 40 | |
| `caption` | `text`. Muted, at 13 | |
| `icon` | `name`, `size: "large"` | |
| `button` | `text`, `id`, `primary`, `label` for screen readers | `true` |
| `input` | `text` as placeholder, `id` | the text, when sent |
| `note` | `text` as the content, `id`, `placeholder`. Several lines, saved while typing. A redraw never replaces the text while it has the focus | the text, 500 ms after the last key and when it loses the focus |
| `toggle` | `text`, `id`, `value` | `true` or `false` |
| `progress` | `text`, `value` 0–100 | |
| `ring` | `value` 0–100, `text`, `caption`, `detail`, optional `id` | `true` when tapped |
| `chart` | `text`, `values`, `style: "bar"` (0–100) or `"line"` (own scale), `labels`, `unit`, `current` for the marked index (the last one by default). Sliding across it reads each point | |
| `list` | `items` of `{ title, detail, status, icon, value, url, image, fresh }`, up to 10. `image` is a 16:9 picture from `https://i.ytimg.com/`, 104 wide, and stays neutral until it loads. `fresh` puts an orange dot before the detail. Titles take two lines, or one with a `status` | |
| `checklist` | `id`, `items` of `{ id, text, done }`, up to 30 | `{ id, value }` |
| `row` | `items`, up to 4 components side by side, without another `row` | |
| `empty` | `text`, `detail`, `settings` | |

Icon names come from Lucide: `sun`, `moon`, `cloud`, `cloud-sun`, `cloud-rain`, `cloud-snow`, `cloud-lightning`, `cloud-fog`, `clock`, `timer`, `check`, `star`, `activity`, `code`, `plus`, `globe`, `bookmark`, `circle-play`, `newspaper`, `eye`, `git-pull-request`, `trending-up`, `mail`. Unknown names draw nothing.

## Host

`runtime.js` is a function that takes the source and `{ size, settings }`. It runs in a web view of its own, without network, files or DOM storage, and needs a global `BlankHost`:

- `read(key)` and `write(key, value)`, both synchronous. `write` returns whether it was saved.
- `post(type, payload)` with `ready`, `render` (`{"value": …}`), `error` or `log`.
- `fetch(id, url)`, answered by calling `window.blankFetched(id, ok, body)`. At most two requests at a time, of up to 4 MB; `runtime.js` keeps the rest waiting. `blank.fetch(url, { text: true })` gives the text instead of JSON, decoded with the charset of the header or of the file.
- `page(id, url)`, only with the `*` permission, answered in the same way. It opens the page in a hidden browser view with the same ad blocking, one at a time, waits 1.5 s after it loads, runs `page.js` and answers its JSON. Without a price it looks again 2.5 s later, and after 15 s it uses what is there.

The host calls `window.blankRender()` to draw and `window.blankEvent(id, value)` after an event. Give a render 20 seconds, without counting `page`.

A widget reaches one service at most, over https, with GET, and only these addresses:

| `host` | Addresses |
| --- | --- |
| `api.github.com` | `/repos/{owner}/{repo}/actions/runs` and `/repos/{owner}/{repo}/pulls` |
| `www.youtube.com` | `/@{name}` and `/feeds/videos.xml` |
| `mindicador.cl` | `/api` and `/api/{code}` |
| `mail.google.com` | `/mail/u/{0-9}/feed/atom`, only for the catalog's `gmail`. See below |
| `*` | Any path of the sites written in the widget's settings. Up to 5 redirects, only to https and never to private addresses. Never `mail.google.com` |
| `api.open-meteo.com` | `/v1/forecast`, and `/v1/search` on `geocoding-api.open-meteo.com` |
| `en.wikipedia.org` | `/w/api.php` |

### Mail

The feed needs the person's session, so the host has more to protect:

- Only the catalog id `gmail`, running its bundled file, can use this permission. blank.studio does not offer it, and a restored copy cannot carry it.
- The host adds the browser's cookies for that exact address. The script never receives them, and redirects are not followed.
- The answer and the last result stay in memory. They are never written to disk, logs or backups.
- The host shows `consent` from `catalog.json` before installing it, instead of the usual permission text.
- Without a session the host answers `HTTP 401` or the redirect code, and the widget offers to open Gmail. blank. never asks for the password and does not work around a sign-in that Google refuses.
