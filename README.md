<p align="center"><img src="branding/blank.svg" alt="blank." width="220"></p>

# blank.

**Your browser. Your rules.**

A lightweight, minimal, programmable browser for Android, with Windows planned. Browse with less noise and build your own tools using JavaScript.

## Design

Functional minimalism, lowercase typography, neutral surfaces and a single orange accent.

| Color | Hex |
| --- | --- |
| Cream | `#F8F7F4` |
| Surface | `#EEEDE8` |
| Ink | `#252522` |
| Orange | `#E45D32` |

## Alpha 0.15

- Native Kotlin browser powered by Android WebView.
- Tab management, bookmarks, history, session restoration and configurable search.
- Basic domain-based ad blocking and light/dark themes.
- Custom home widgets and a local extension catalog.
- **blank.studio:** JavaScript editor, console, script import/export and widget installation.
- Native widget text, buttons, checkboxes, progress bars and bar charts.
- Per-extension storage, opt-in site scripts and restricted network access.
- GitHub Actions monitor with encrypted repository credentials and artifact links.

## Extensions

Example interactive widget for the installed widget runtime:

```javascript
let count = 0;

blank.widget({
  name: "Counter",
  interval: 5,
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

The runtime also exposes `blank.storage.get/set` and restricted `blank.fetch`. Network access is currently limited to approved GitHub Actions endpoints. Studio preview does not yet support the entire installed-widget API.

## Download

[Android APK builds — GitHub Actions](https://github.com/rck1996/Blank/actions)

Select a successful Android APK workflow and download the `blank-android-alpha` artifact. Extract the ZIP and install the APK on Android 10 or newer.

## Development

- Kotlin 2.1.10, Android Gradle Plugin 8.7.3, JDK 17.
- Android SDK 35; minimum SDK 29.
- Main development branch: `main`.

Build with Android Studio or run `gradle :app:assembleDebug` using a compatible Gradle installation.

## Roadmap

- Complete extension permissions, async Studio preview and catalog management.
- Expand graphical components and widget layouts.
- Add background notifications and native artifact downloads.
- Validate security, performance and Android functionality.
- Develop the Windows version with a compatible extension API.

## Status

Experimental alpha. Features may be incomplete or change without notice. Ad blocking is basic, not a guarantee of ad-free browsing. Compilation does not establish functional or security validation.
