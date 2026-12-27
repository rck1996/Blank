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

## Alpha 0.16.2

| Section | What it does |
| --- | --- |
| **blank.** | Tabs with previews, address suggestions, find in page, desktop mode, downloads, uploads, fullscreen video, link menus |
| **blank.home** | Editable shortcuts, widgets and notes |
| **blank.studio** | JavaScript editor with the same runtime as installed widgets, console and live preview |
| **blank.extensions** | Local catalog, permissions and per-site scripts |
| **blank.privacy** | Ad and tracker blocking by domain and endpoint, per-site exceptions, https only, data clearing |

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

The runtime also exposes `blank.ui.toggle`, `blank.ui.chart`, `blank.ui.list`, `blank.storage.get/set` and restricted `blank.fetch`. Installed widgets can be granted one supported read-only API: GitHub Actions, Open-Meteo forecasts or English Wikipedia. In Studio, storage is temporary and there is no network.

## Download

[Android APK builds — GitHub Actions](https://github.com/rck1996/Blank/actions)

Select a successful Android APK workflow and download the `blank-android-alpha` artifact. Extract the ZIP and install the APK on Android 10 or newer.

## Development

- Kotlin 2.1.10, Android Gradle Plugin 8.7.3, JDK 17.
- Android SDK 35; minimum SDK 29.
- Main development branch: `main`.

Build with Android Studio or run `gradle testDebugUnitTest assembleDebug` using a compatible Gradle installation.

GitHub Actions signs APKs with the key in the `BLANK_KEYSTORE` repository secret (a base64 keystore). Without it, builds still work but cannot be installed over a previous version.

## Windows desktop

The Windows app is written in C# with WPF and Microsoft Edge WebView2, and shares the look, icons and type of the Android app, with a light and a dark theme.

- **Tabs.** The strip only appears with two or more. Links that ask for a new window open in a tab next to the current one, and tabs left alone for five minutes go to sleep. The next start brings the tabs back, and only loads the one in front.
- **Home.** Search field with suggestions from favorites and history, up to 12 shortcuts (right-click to edit, move or remove) and the protection summary. Going back from the first page of a tab returns here.
- **Widgets.** YouTube channels, news, prices and pages to follow, GitHub, Chilean indicators and notes, with the design and format in [docs/widgets.md](docs/widgets.md) and the same scripts as Android. Drag a card to move it. "Añadir a blank.home" in the menu follows the open page. Scripts run apart from the pages you visit, and only reach the service or the sites that each widget was given.
- **Descargas.** Files go to your Downloads folder, with progress in the toolbar and a list (Ctrl+J). Ajustes can ask where to save each one.
- **Biblioteca.** Favorites, and up to 250 recent pages.
- **blank.privacy.** Requests blocked so far, protection by site or for everything, and clearing of history, cookies and cache. Embedded sites get no cookies, and http addresses open over https when the site offers it.
- **Ajustes.** Theme, page size and search engine, including your own blank.search server. The toolbar and menus follow the text size of Windows. "Navegador predeterminado" adds blank. to the list in Windows settings, where you make the choice.
- **Ventana privada.** A separate InPrivate session that keeps nothing.

Android and Windows use the same bundled ad and tracker rules. Windows refreshes the [HaGeZi Multi Light domain list](https://github.com/hagezi/dns-blocklists) every three days and the hiding rules of [EasyList](https://easylist.to) (CC BY-SA 3.0) every four. An unavailable list leaves the cache and the bundled rules in place. On YouTube, ad breaks are removed from the description of each video before it plays; YouTube changes often, so some can still get through.

Camera, microphone and location requests are asked per HTTPS site, for one request. Opening a link from another program uses the window that is already there. The profile stays in `%LOCALAPPDATA%\Blank`; set `BLANK_PROFILE` to another folder to try the app without touching it.

| Keys | Action |
| --- | --- |
| Ctrl+T, Ctrl+W, Ctrl+Shift+T | New tab, close it, reopen it |
| Ctrl+Tab, Ctrl+1 to 9 | Change tab |
| Ctrl+L, Ctrl+D, Ctrl+H, Ctrl+J | Address, favorite, history, downloads |
| Alt+Left, Alt+Right, Alt+Home | Back, forward, home |
| Ctrl+Shift+N, F11 | Private window, full screen |

Every push that changes the app runs [Windows desktop](https://github.com/rck1996/Blank/actions/workflows/desktop.yml), which uses it on Windows with real pages and leaves the build as the `blank-windows-alpha` artifact. It needs no .NET installation: extract the ZIP and open `Blank.Desktop.exe`. To run it from the source, with the .NET 10 SDK:

```powershell
dotnet run --project desktop
```

## Android privacy and portability

- **Navegación privada** uses a separate WebView process and disposable storage. Closing it removes its profile. If Android interrupts cleanup, the next private launch clears the old directory before using WebView. Private screens are excluded from recents and screenshot capture. This protects local browsing data; websites and networks still receive traffic.
- **Ajustes → Copia de seguridad** exports a portable JSON file with bookmarks, shortcuts, widget definitions, Studio scripts and selected settings. Cookies, history, credentials and site permissions stay out of the file. Restored code requires activation.
- The home screen supports up to eight widgets. Their menus can reorder them and grant a supported public HTTPS API to each widget. Studio previews stay offline.
- The site menu can revoke remembered camera, microphone and approximate-location grants. Generated `blob:` downloads up to 16 MB and `data:` URLs up to 250,000 characters can be saved through Android's file picker.

## Roadmap

- Expand the supported public APIs for extensions.
- Expand graphical components and widget layouts.
- Add background notifications and native artifact downloads.
- Validate security, performance and Android functionality.
- Bring widgets, blank.studio and blank.extensions to Windows.

## Status

Experimental alpha. Features may be incomplete or change without notice. Ad blocking covers entries in the bundled rules and selected page elements.
