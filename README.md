<p align="center"><img src="branding/wordmark.svg" alt="blank." width="280"></p>

# blank.

**Your browser. Your rules.**

A lightweight, minimal, programmable browser for Android, with an early desktop version for Windows. Browse with less noise and build your own tools using JavaScript.

## Design

Functional minimalism, lowercase typography, generous space, neutral surfaces and a single orange accent.

| Color | Hex | Use |
| --- | --- | --- |
| Cream | `#F8F7F4` | Background |
| Surface | `#EEEDE8` | Cards and fields |
| Ink | `#252522` | Text, icons and main buttons |
| Orange | `#E45D32` | The dot, progress and whatever is selected |

- Type: [Figtree](https://github.com/erikdkennedy/figtree). Icons: [Lucide](https://lucide.dev), 1.75 stroke. Licenses are in `licenses/`.
- The dark theme uses the same neutrals inverted. Orange never changes.
- `Ui.kt` holds the palette, type and shared components. Screens should not define their own colors.

## Alpha 0.18

| Section | What it does |
| --- | --- |
| **blank.** | Tabs with previews, address suggestions, find in page, desktop mode, downloads, uploads, fullscreen video, link menus, reading view, text size, saving links shared from other apps |
| **blank.home** | Editable shortcuts and widgets that can be dragged into place: YouTube channels, news, prices and pages that change, GitHub, the Chilean peso and notes |
| **blank.studio** | JavaScript editor with the same runtime as installed widgets, console and live preview |
| **blank.extensions** | Local catalog, permissions and per-site scripts |
| **blank.privacy** | Ad and tracker blocking by domain and endpoint, per-site exceptions, EasyList element hiding, YouTube ad break removal, optional quick start on YouTube, https only, data clearing |

Bookmarks and history stay on the device. The search engine and theme can be changed in settings.
**blank.search** is built into the Android browser. Open it from the home screen or main menu for Wikipedia and saved links. Configure a reachable HTTPS instance under **Ajustes → Buscador** to show Blank.search results inside the app. With no instance configured, web searches use Blank's selected search engine in the browser.

## Extensions

Example interactive widget:

```javascript
let count = 0;

blank.widget({
  name: "Counter",
  render: () => ({
    components: [
      blank.ui.text(String(count)),
      blank.ui.button("Add", "add"),
      blank.ui.progress("Progress", count)
    ]
  }),
  onEvent: (id) => {
    if (id === "add") count++;
  }
});
```

`interval` is optional and in seconds. Widgets are drawn again after every event.

`blank.ui.list(items)` draws compact rows of `{ title, detail, status, url }`. Statuses such as `success`, `failure` and `in_progress` become icons, and rows with an https `url` open it. Returning an array of those objects does the same.

The runtime also exposes `blank.ui.toggle`, `blank.ui.chart`, `blank.ui.list`, `blank.storage.get/set` and restricted `blank.fetch`. Installed widgets can be granted read-only access to one service. In Studio, storage is temporary and there is no network. [docs/widgets.md](docs/widgets.md) has the whole format, which Android and Windows share.

## Download

[Android APK builds — GitHub Actions](https://github.com/rck1996/Blank/actions)

Select a successful Android APK workflow and download the `blank-android-alpha` artifact. Extract the ZIP and install the APK on Android 10 or newer. `blank-android-debug` is the same app with WebView debugging.

## Development

- Kotlin 2.1.10, Android Gradle Plugin 8.7.3, JDK 17.
- Android SDK 35; minimum SDK 29.
- Main development branch: `main`.

Build with Android Studio or run `gradle testDebugUnitTest assembleRelease` using a compatible Gradle installation.

GitHub Actions signs APKs with the key in the `BLANK_KEYSTORE` repository secret (a base64 keystore). Without it, builds still work but cannot be installed over a previous version.

## Windows desktop

The first Windows version uses WinForms and Microsoft Edge WebView2. Its start screen includes a search field, the active search engine and editable shortcuts. Use **Añadir** to save a site, or right-click a shortcut to edit, reorder or remove it. The navigation bar provides an address field, back and forward navigation, reload and a return to the start screen. It runs in a single window with one page at a time and stores its browser profile in `%LOCALAPPDATA%\Blank\WebView2`.

Open **Biblioteca** to filter, open or remove pages in **Favoritos** and **Historial**. Save a loaded page with the star in the address bar. Blank stores favorites and up to 250 distinct recent pages in the local Windows profile.

Android and Windows use the same bundled ad and tracker rules. Windows hides selected ad slots; Android uses EasyList for that. On Windows, **Protección** shows the current page's blocked request count and lets you change protection for that site or the browser. Android offers per-site controls in the shield menu and a global switch in **blank.privacy**.

Both browsers refresh the [HaGeZi Multi Light domain list](https://github.com/hagezi/dns-blocklists) every three days when launched with a stale cache. An unavailable feed leaves the validated cache and bundled rules in place. The YouTube rules cover selected ad slots and endpoints; video ads that share the video stream can still appear.

On Android, element hiding rules come from [EasyList](https://easylist.to) by The EasyList authors, used under [CC BY-SA 3.0 or later](https://creativecommons.org/licenses/by-sa/3.0/). The phone downloads the list from easylist.to every four days and keeps only the hiding rules; `cosmetics.txt` covers the time before the first download. `Cosmetics.kt` parses them, `PageCleaner.kt` applies them, and `youtube.js` removes ad breaks from YouTube's player data. The last one depends on how YouTube works today and may stop working when it changes.

Use **Privada** on Windows to open an isolated InPrivate window. Camera, microphone and approximate location requests in the regular Windows browser are prompted per HTTPS origin for one request. The download workflow asks where to save the file.

## Android privacy and portability

- **Navegación privada** uses a separate WebView process and disposable storage. Closing it removes its profile. If Android interrupts cleanup, the next private launch clears the old directory before using WebView. Private screens are excluded from recents and screenshot capture. This protects local browsing data; websites and networks still receive traffic.
- **Ajustes → Copia de seguridad** exports a portable JSON file with bookmarks, shortcuts, widget definitions, Studio scripts and selected settings. Cookies, history, credentials and site permissions stay out of the file. Restored code requires activation.
- The home screen supports up to eight widgets. Their menus can reorder them and grant a supported public HTTPS API to each widget. Studio previews stay offline.
- The site menu can revoke remembered camera, microphone and approximate-location grants. Generated `blob:` downloads up to 16 MB and `data:` URLs up to 250,000 characters can be saved through Android's file picker.

With the .NET 10 SDK and the Microsoft Edge WebView2 Runtime installed, run from the repository root:

```powershell
dotnet run --project desktop
```

Open **Buscador** and enter `http://127.0.0.1:8000` to use a locally running Blank.search instance. HTTPS endpoints are also supported. An empty setting selects DuckDuckGo. Use **Ctrl+L** to focus the address bar and **F5** to reload.

## Roadmap

- Expand the supported public APIs for extensions.
- Expand graphical components and widget layouts.
- Add background notifications and native artifact downloads.
- Validate security, performance and Android functionality.
- Add tabs and a compatible extension API to the Windows version.

## Status

Experimental alpha. Features may be incomplete or change without notice. Ad blocking covers entries in the bundled rules and selected page elements.
