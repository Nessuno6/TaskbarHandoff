# Taskbar Handoff

Live **Android 17 Task Handoff** shortcut for the **Samsung One UI Taskbar** (plus a built-in Android 17 Handoff Test Pad).

One UI Home's Taskbar currently only surfaces Samsung Continuity (*Continue apps on other devices*), not Android 17's cross-device `task_continuity` (`ITaskContinuityManager`) API. **Taskbar Handoff** bridges that gap by pinning a single dynamic shortcut to your tablet's Taskbar whose icon and label update live to match whichever Handoff-enabled app is active on your phoneâ€”and tapping it hands the task right across.

## Features

- **Shizuku or Root (no root required!)**: Uses Shizuku (`UserService` running as UID 2000 `com.android.shell`, which holds `READ_REMOTE_TASKS`, `REQUEST_TASK_HANDOFF`, and `REMOVE_TASKS` on stock Android 17) with automatic fallback to Root (`su`).
- **Samsung Continue Apps interception**: Optionally intercepts Samsung Continuity (*Continue apps on other devices*, e.g. Samsung Notes & Samsung Internet) via `content://com.samsung.android.mcfds.HandoffProvider` (`getVisualCueInfo`) into the same unified Taskbar slot.
- **GitHub Releases auto-updater**: Automatically checks `Nessuno6/TaskbarHandoff` releases on launch (plus a manual **Check Updates** button) and downloads/installs newer APKs in-app.
- **No persistent notification**: Runs cleanly without an ongoing foreground notification.
- **Full-bleed app icon + customizable badge**: Automatically renders the remote app's real icon in the One UI Taskbar with selectable badge styles (**None**, **Phone badge**, or **Green dot**) and a transparent app-attribution icon so the default shortcut corner badge disappears.
- **Foreground-only**: Reverts to idle as soon as you leave or close the app on your phone.
- **Built-in Android 17 workarounds**:
  - Clears any existing recent task for the target package before calling `requestHandoff()` to avoid Android 17's `HandoffActivityStarter` `START_TASK_TO_FRONT` retry deadlock in `system_server`.
  - Filters spurious empty broadcasts from Samsung Secure Folder / Dual Messenger (`user 150`) arriving milliseconds after `user 0`'s real broadcast.
- **Built-in Handoff Test Pad**: Advertises `setHandoffEnabled(true)` and transfers a note + counter + optional fallback URL via `onHandoffActivityDataRequested()` so you can test Handoff end-to-end between two Android 17 devices.

## Requirements

- Two **Android 17 (API 37)** devices signed into the same Google account with Cross-device services / Handoff enabled.
- On the receiving tablet: **Shizuku** (via Wireless Debugging, no root needed) **or** Root (`su` / KernelSU / Magisk).

## Quick Start

1. Install the APK on both your phone and tablet.
2. On the tablet, open **Taskbar Handoff**, tap **Grant Shizuku** (or grant Root), tap **Start Listener**, and tap **Pin to Taskbar**.
3. Drag the pinned shortcut onto your One UI Taskbar (dock).
4. Open a Handoff-enabled app (such as **Taskbar Handoff** or **Gemini Math Lab**) on your phoneâ€”your tablet's Taskbar icon swaps to that app's icon and hands off on tap.

## Building

```bash
./gradlew :app:assembleDebug
```

## License

This project is licensed under the **MIT License** â€” see [LICENSE](LICENSE) for details. You are free to use, modify, and redistribute it.

### Third-party notices

- **One UI Icons** ([thatjoshguy67/oneui-icons](https://github.com/thatjoshguy67/oneui-icons)) â€” MIT License
- **Shizuku API** ([RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)) â€” MIT License
- **Haze** ([chrisbanes/haze](https://github.com/chrisbanes/haze)) â€” Apache License 2.0

## Contributors

- **IlDea** ([@Nessuno6](https://github.com/Nessuno6))
- **Antigravity** (AI coding assistant)