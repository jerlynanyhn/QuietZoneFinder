# QuietZoneFinder — Handoff for Kate (UI / theme)

Everything below is already working. **Please don't change the logic files** (`NoiseMeter.kt`,
`FirebaseRepository.kt`, `StudyLocation.kt`) — only styling/layout in `MainActivity.kt` and `ui/theme/`.

## What to restyle
- `MainActivity.kt` uses grayscale placeholder colors at the top (`WfCanvasBg`, `WfDarkFill`, …). Replace them with the final palette.
- `MainActivity` wraps the app in the default `MaterialTheme {}`. The real theme file (`ui/theme/Theme.kt`) exists but is **not used yet** and still has the Android Studio purple template colors. Edit `Color.kt`/`Theme.kt`, then switch `MainActivity` to `QuietZoneFinderTheme { }` and set `dynamicColor = false` so the phone's wallpaper colors don't override your palette.
- Screens (all in `MainActivity.kt`): `WireframeFrame1Home`, `WireframeFrame2Listening`, `WireframeFrame3SaveSheet`, `WireframeFrame5SavedCard`.

## Do NOT remove (the backend/logic depends on these)
| Where | What | Why |
|---|---|---|
| Home subtitle | `Live Sync` / `Offline Mode (Cached)` / `N pending upload` text | Proves offline caching + sync (R4, risk-mitigation "syncing icon") |
| Home title | long-press on "Quiet Zones" opens **Demo tools** | Hidden seed button promised in the proposal |
| Listening | text "No audio is recorded or stored" | Privacy statement |
| Save sheet | location starts as "Select location"; Save disabled until chosen | Prevents saving to the wrong zone |
| Saved card | "Saved on this phone • will upload when you're online" | Shown when the save happened offline |
| Colors for tiers | Quiet < 50 · Moderate 50–64 · Loud ≥ 65 dBA | Matches the documented tiers; consider tinting the pill per tier |

## Rules for editing without breaking things
1. Pull first, work on a branch (`git checkout -b ui-theme`), merge when it runs.
2. Run the app on a real phone after each screen — the mic only works on a device or an emulator with host-mic enabled.
3. Test portrait only (the app is locked to portrait).
4. Test on a phone with Android 15+ if you can (edge-to-edge); content must not sit under the status bar.
5. Keep text from the list above readable at small sizes — location names are long ("CICS Lounge – Central Silver Bench Section").
