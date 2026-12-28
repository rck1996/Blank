<p align="center"><img src="branding/wordmark.svg" alt="blank." width="280"></p>

# blank.

**Your browser. Your rules.**

A light, minimal and programmable browser for Android and Windows. It blocks ads and trackers, keeps your data on your device, and lets you build the home screen you want with widgets, some of them your own.

Alpha: Android 0.19 and Windows 0.4. The interface is in Spanish.

**[Download the installers for Android and Windows](https://github.com/rck1996/Blank/releases/latest)**

<p align="center"><img src="docs/images/windows-inicio.png" alt="blank. on Windows: home screen with shortcuts and widgets" width="840"></p>

<p align="center">
  <img src="docs/images/android-inicio.png" alt="blank. on Android: home screen" width="200">
  <img src="docs/images/android-widgets-oscuro.png" alt="blank. on Android: widgets in the dark theme" width="200">
  <img src="docs/images/android-catalogo.png" alt="blank. on Android: widget catalog" width="200">
  <img src="docs/images/android-studio.png" alt="blank. on Android: blank.studio" width="200">
</p>

<p align="center"><sub>Windows with public channels and pages, and Android with sample data.</sub></p>

| | Android | Windows |
| --- | --- | --- |
| Tabs that come back when you open the app | ✓ | ✓ |
| **blank.home** with shortcuts and widgets | ✓ | ✓ |
| **blank.privacy**, with exceptions by site | ✓ | ✓ |
| Private browsing | ✓ | ✓ |
| Light and dark theme, choice of search engine | ✓ | ✓ |
| Your own **blank.search** server | ✓ | ✓ |
| **blank.studio** and per-site scripts | ✓ | |
| Reading view, find in page menu, desktop mode | ✓ | |
| Backup to a file | ✓ | |
| Downloads list with progress | | ✓ |

## Download

| | File | Requires |
| --- | --- | --- |
| **Android** | [blank-android.apk](https://github.com/rck1996/Blank/releases/latest/download/blank-android.apk) | Android 10 or newer |
| **Windows** | [blank-windows-setup.exe](https://github.com/rck1996/Blank/releases/latest/download/blank-windows-setup.exe) | Windows 10 or 11, 64-bit |

- **Android:** open the APK and allow the installation if your phone asks.
- **Windows:** the installer needs no administrator rights. It has no paid certificate yet, so Windows may say that it protected your PC: choose **Más información** and **Ejecutar de todas formas**. The app uses the Microsoft Edge WebView2 Runtime, which Windows 11 includes.

Installing a newer version keeps your data. Builds of every change are in [GitHub Actions](https://github.com/rck1996/Blank/actions).

## Widgets

Widgets bring in something that your device does not already show. None of them needs a key, and only Gmail needs an account.

| Widget | Shows |
| --- | --- |
| YouTube | New videos of the channels you follow |
| Noticias | Headlines of the sites you choose, from their RSS or Atom feeds |
| Seguimiento | Whether a price dropped or a page changed |
| GitHub | Open pull requests and the latest run of each branch in public repositories |
| Gmail | Unread mail, with sender and subject, from the session that is open in blank. |
| Dólar y UF | Today's values in Chile and the last month, from mindicador.cl |
| Notas | A note, saved as you type |

The home screen holds up to eight. Drag them into place, and choose among three sizes in their menu. **Añadir a blank.home**, in the menu of any page, adds a shortcut or follows that channel, site, price or page.

Widgets update while the home screen is in sight. Their scripts have no network of their own: the app makes each request, and only to the service or the sites that the widget was given. No other widget or script can reach Gmail, and what it shows is never written to disk.

### Write your own

On Android, **blank.studio** has a JavaScript editor with a console and a live preview:

```javascript
let count = 0;

blank.widget({
  name: "Counter",
  render: () => ({
    components: [
      blank.ui.value(count),
      blank.ui.button("Add", "add", { primary: true })
    ]
  }),
  onEvent: (id) => {
    if (id === "add") count++;
  }
});
```

Widgets are drawn again after each event, and every `interval` seconds if they set one. [docs/widgets.md](docs/widgets.md) describes the components, sizes, settings, storage and permissions that Android and Windows share. Studio previews use temporary storage and have no network.

## blank.privacy

- **Ads and trackers.** Requests are blocked by domain and address with a bundled list and the [HaGeZi Multi Light](https://github.com/hagezi/dns-blocklists) list, refreshed every three days.
- **Empty ad slots.** Hidden with the element rules of [EasyList](https://easylist.to), by The EasyList authors, used under [CC BY-SA 3.0 or later](https://creativecommons.org/licenses/by-sa/3.0/). Each app downloads the list every four days and keeps only the hiding rules.
- **YouTube ad breaks.** Removed from the description of each video before it plays. This depends on how YouTube works today and may stop working when it changes. With a Premium account, the Windows app leaves YouTube untouched.
- **Third-party cookies.** Blocked.
- **https.** Android only opens https. Windows tries https first, and falls back to http if the site does not offer it.
- **Permissions.** Camera, microphone and location are asked by site.

If a list cannot be downloaded, the last copy and the bundled rules stay in use. You can turn protection off for one site from the shield, or everywhere in **blank.privacy**. Favorites and history stay on the device.

Private browsing keeps history, cookies and site data out of your profile. Websites and networks can still see your traffic.

## Android

| Section | What it does |
| --- | --- |
| **blank.** | Tabs with previews, address suggestions, find in page, desktop mode, downloads, uploads, full screen video, link menus, reading view, text size, and saving links shared from other apps |
| **blank.home** | Shortcuts and widgets |
| **blank.studio** | JavaScript editor with the same runtime as installed widgets |
| **blank.extensions** | Local catalog, permissions and per-site scripts |
| **blank.search** | Wikipedia and saved links, plus the results of your own https server if you set one in **Ajustes → Buscador** |

- **Navegación privada** runs in a separate process with disposable storage, removed when you close it. If Android interrupts that, the next private launch clears it first. Private screens stay out of recents and screenshots.
- **Ajustes → Copia de seguridad** exports a JSON file with favorites, shortcuts, widgets, Studio scripts and selected settings. Cookies, history, credentials and site permissions stay out of it, and restored code runs only after you activate it.
- The site menu can revoke remembered camera, microphone and location permissions.

## Windows

<p align="center">
  <img src="docs/images/windows-pagina.png" alt="blank. on Windows: a page and three tabs" width="410">
  <img src="docs/images/windows-catalogo.png" alt="blank. on Windows: widget catalog in the dark theme" width="410">
</p>

- **Tabs.** The strip appears with two or more. The next start brings them back and loads only the one in front, and tabs left alone for five minutes, or two if you prefer, go to sleep. Links from other programs open in the window that is already there.
- **Home.** Search field with suggestions from favorites and history, up to 12 shortcuts, widgets in up to six columns, and the protection summary.
- **Descargas.** Files go to your Downloads folder, with progress in the toolbar and a list. Ajustes can ask where to save each one.
- **Biblioteca.** Favorites, and up to 250 recent pages.
- **Ajustes.** Theme, page size, what to open at the start, and search engine, including a blank.search server on this computer, such as `http://127.0.0.1:8000`. **Navegador predeterminado** adds blank. to the list in Windows settings, where you make the choice. The toolbar and menus follow the text size of Windows.

| Keys | Action |
| --- | --- |
| Ctrl+T, Ctrl+W, Ctrl+Shift+T | New tab, close it, reopen it |
| Ctrl+Tab, Ctrl+1 to 9 | Change tab |
| Ctrl+L, Ctrl+D | Address, favorite |
| Ctrl+H, Ctrl+J | History, downloads |
| Alt+Left, Alt+Right, Alt+Home | Back, forward, home |
| Ctrl+Shift+N, F11 | Private window, full screen |

The profile stays in `%LOCALAPPDATA%\Blank`. Set `BLANK_PROFILE` to another folder to try the app without touching it.

## Development

The main branch is `main`. Every push builds the Android app, and the Windows app too when its files or the shared ones change.

| Folder | Contents |
| --- | --- |
| `app/` | Android app: Kotlin 2.1.10, JDK 17, Android SDK 35, minimum 29 |
| `app/src/main/assets/` | Block lists, page scripts and widgets, used by both apps |
| `desktop/` | Windows app: C#, .NET 10, WPF and WebView2 |
| `docs/widgets.md` | Design and format of the widgets |
| `branding/`, `licenses/` | Logo, and licenses of the type and icons |

**Android:** use Android Studio, or run `gradle testDebugUnitTest assembleRelease` with a compatible Gradle installation. An APK that you build yourself cannot be installed over one from GitHub Actions.

**Windows:** with the .NET 10 SDK, run `dotnet run --project desktop`. The workflow uses the published app on Windows with real pages, at two text sizes, through [desktop/tests/smoke.py](desktop/tests/smoke.py). It also builds the installer from [desktop/installer.iss](desktop/installer.iss), and tries to install, update and uninstall with it.

**Releases:** the *Release* workflow publishes the installers of two runs that passed on `main`.

### Design

Functional minimalism, lowercase typography, generous space, neutral surfaces and a single orange accent.

| Color | Hex | Use |
| --- | --- | --- |
| Cream | `#F8F7F4` | Background |
| Surface | `#EEEDE8` | Cards and fields |
| Ink | `#252522` | Text, icons and main buttons |
| Orange | `#E45D32` | The dot, progress and whatever is selected |

- Type: [Figtree](https://github.com/erikdkennedy/figtree). Icons: [Lucide](https://lucide.dev), 1.75 stroke.
- The dark theme uses the same neutrals inverted. Orange never changes.
- `Ui.kt` on Android, and `Theme.cs` and `Ui.cs` on Windows, hold the palette and the shared components. Screens should not define their own colors.

## Next

- blank.studio, per-site scripts and importing the Android backup on Windows.
- More public services and components for widgets.
- Background notifications.

## Status

Experimental alpha. Features may be incomplete or change without notice, and some ads can still get through.
