<p align="center"><img src="branding/wordmark.svg" alt="blank." width="280"></p>

# blank.

**Your browser. Your rules.**

A lightweight, minimal, programmable browser for Android, with Windows planned. Browse with less noise and build your own tools using JavaScript.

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

## Alpha 0.16

| Section | What it does |
| --- | --- |
| **blank.** | Tabs with previews, address suggestions, find in page, desktop mode, downloads, uploads, fullscreen video, link menus |
| **blank.home** | Editable shortcuts, widgets and notes |
| **blank.studio** | JavaScript editor with the same runtime as installed widgets, console and live preview |
| **blank.extensions** | Local catalog, permissions and per-site scripts |
| **blank.privacy** | Ad and tracker blocking by domain, per-site exceptions, https only, data clearing |

Bookmarks and history stay on the device. The search engine and theme can be changed in settings.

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

The runtime also exposes `blank.ui.toggle`, `blank.ui.chart`, `blank.ui.list`, `blank.storage.get/set` and restricted `blank.fetch`. Network access is limited to approved GitHub Actions endpoints and is only available to catalog widgets that ask for it. In Studio, storage is temporary and there is no network.

## Download

[Android APK builds — GitHub Actions](https://github.com/rck1996/Blank/actions)

Select a successful Android APK workflow and download the `blank-android-alpha` artifact. Extract the ZIP and install the APK on Android 10 or newer.

## Development

- Kotlin 2.1.10, Android Gradle Plugin 8.7.3, JDK 17.
- Android SDK 35; minimum SDK 29.
- Main development branch: `main`.

Build with Android Studio or run `gradle testDebugUnitTest assembleDebug` using a compatible Gradle installation.

GitHub Actions signs APKs with the key in the `BLANK_KEYSTORE` repository secret (a base64 keystore). Without it, builds still work but cannot be installed over a previous version.

## Roadmap

- Let users grant extensions access to other hosts.
- Expand graphical components and widget layouts.
- Add background notifications and native artifact downloads.
- Validate security, performance and Android functionality.
- Develop the Windows version with a compatible extension API.

## Status

Experimental alpha. Features may be incomplete or change without notice. Ad blocking is basic, not a guarantee of ad-free browsing. Compilation does not establish functional or security validation.
