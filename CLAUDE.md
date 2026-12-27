# Tundra: project guide for Claude

Tundra is an Android app that plays HTML games on retro handhelds, a bit like an emulator. It launches games on its own or from frontends (iiSU, Cocoon, Daijishō). It is in alpha. Latest version when this was written: **0.0.12** (`versionCode 13`).

## Working with the owner
- The owner is a beginner and usually works from an iPad. Explain in simple words, one step at a time, and say exactly where to tap.
- They test on a real handheld. You probably can't, so say plainly what you tested and what you didn't.
- When something breaks on the device, ask for a photo, a video or the game's **Problem report** (hold the game > Problem report).
- Give honest answers about limits. Don't promise a game will work before checking.

## Rules for every update
1. Number versions `0.0.x`. The next one is `0.0.13`. Change `versionName` in `app/build.gradle`.
2. Always raise `versionCode` by 1. The in-app updater compares this number, not the name.
3. Rewrite `WHATSNEW.md` with only this version's changes, in simple words. Every release needs a What's New section.
4. Releases must be marked **Latest**, never pre-release. `build.sh` already does this.
5. Don't change `README.md`, `games/` or `games.json` unless asked. The owner edits these.
6. Keep `RELEASE.md` as the owner's text. `{{VERSION}}`, `{{CODE}}` and `{{WHATS_NEW}}` are filled in by `build.sh`. Keep the hidden `versionCode:{{CODE}}` comment: the updater reads it.
7. Never commit a signing key. It lives in the `SIGNING_KEY` repository secret. A different key would make updates fail and force players to uninstall, losing their library.
8. Work on a branch and open a pull request. **Merging or pushing to `main` builds and publishes a release right away.**

## How it is built
Plain Java and one web page inside a WebView. No Kotlin, no UI framework, one dependency (`androidx.webkit`). `minSdk 24`, Java 8 language level. GitHub Actions runs `build.sh`, which builds `tundra.apk`, writes `community.json` and makes the release.

`app/src/main/java/app/tundra/`
| File | Job |
| --- | --- |
| `MainActivity` | Library screen, the `T` bridge to JavaScript, adding games, Community, updates |
| `GameActivity` | Runs a game: WebView, buttons, sticks, mouse, pause menu, problem report |
| `LaunchActivity` | The door for frontends. Own task, so leaving a game returns to the frontend |
| `Frontend` | Games folder sync and scan, `.tundra` files, iiSU setup and icons |
| `Store` | Library and settings (SharedPreferences, JSON), online/offline labels |
| `Art` | Covers: which one wins, sizes, files |
| `Sharp` | Redraws small covers 4 times larger with a small neural network. Slow; used when `sharp.js` cannot |
| `Zips` | Games made of many files, served from a private address |
| `Backup` | Backup and restore. Runs right after a restart, before any WebView opens |
| `Updater` | Finds and installs new releases |
| `Net`, `Keys` | Downloads with retries; keyboard key table |

`app/src/main/assets/`
| File | Job |
| --- | --- |
| `index.html` | Library, Community, game settings, app settings, intro, setup dialogue |
| `menu.html` | Pause menu inside games (`G` bridge) |
| `ui.js`, `ui.css` | Shared helpers, button editor, all styles |
| `mouse.js` | Injected into every game page: mouse events, pointer lock, online detection, old Unity phone warning |
| `boost.js` | Tundra Boost: injected before a boosted game, so it draws fewer pixels |
| `sharp.js`, `sharp.bin` | The same network on the graphics chip, and its weights (Real-ESRGAN, BSD license in `licenses.txt`, which must stay) |
| `controls.json` | Default buttons |
| `platform.json`, `iisu.json` | Setup files for Cocoon/Daijishō and iiSU |

To see the interface without Android, open `index.html` in a browser with a stand-in `window.T` object.

## Behavior the owner chose
- **Look:** like Daijishō and GameNative. Big banner, card grid, pill tabs, button hints. Dark navy (`#0b1622`), ice white (`#eaf6ff`), ice blue (`#7fd4ff`).
- **Font:** Tundra Peak (`TundraPeak.ttf`) for every word in the app. Lowercase letters are small capitals on purpose.
- **Logo:** a two-tone mountain over a horizon line. Nothing added to it.
- **Intro:** aurora, falling snow, mountain rises, name appears, about 3 seconds, any button skips it. A skier and pine trees were tried and rejected. No scroll bar may show during it.
- **Setup:** the mountain has a face and talks the player through it in a dialogue box, asking which frontend they use. The owner did not want a separate Frontends tab.
- **Selected or touched games** get an outline in the logo colors.
- **Hold a game** (finger or A) to open its settings.
- **Pull down, or Up at the very top,** scans the games folder.
- **Select + Start** opens the pause menu. The same again leaves the game.
- **Menu sounds:** on by default, a different one for each action, all made in `ui.js` (`SOUNDS`). Off switch in Settings.
- **Library view:** Grid by default, Shelf by choice. New features are added next to the old ones; never drop a feature from the app or a preview.
- **Tundra Boost:** per game, Off, Auto, Balanced or Fast. Auto measures the speed and changes the level at the next start.
- **Lobby music:** quiet, on by default, only in the library, never over the player's own music. Written in `ui.js` (`compose`). Off switch in Settings.
- **Internet labels:** Offline, Online or offline, Needs internet, Online play. `Store.kind` and `netOf` in `index.html` must agree. The player can set the label by hand.
- **Covers, in order:** one the player picked, then the Community image, then the automatic one. All covers are stored at 1080p or more, up to 4K, and frontends get the same.
- **iiSU only:** game icons get the blue outline with the mountain badge, plus light and dark console icons.
- **Community:** any `.html` or `.zip` in `games/`, with a same-named picture as its cover, plus links in `games.json`. It must still show the last list when offline.

## Easy to break
- `id.tundra.invalid` is each game's private address. Changing it would wipe players' save progress.
- Frontends start `app.tundra/app.tundra.LaunchActivity` by name. Don't rename it, and don't give it an intent filter: newer Android versions may block launches that don't match one.
- `Art.key` ends in a marker (`#ai`). Changing it downloads and redoes every Community cover.
- `setDefaultFocusHighlightEnabled(false)` on every WebView. Without it, button presses put a haze over the whole screen.
- Game ids and ZIP paths become file names. Keep the checks that stop them from leaving their folder.
- Deleting a game also deletes its file in the games folder, or the next scan would bring it back.
- `build.sh` finds the version with `sed`, so keep `versionCode` and `versionName` written the way they are.

## Not confirmed on a real handheld yet
Mouse controls, ZIP games, backup and restore, the haze fix, 4K covers, Community offline, and everything new in 0.0.12 (sharper covers, lobby music, internet labels, Auto Boost). The owner tested 0.0.11 and liked it, the sounds included. Launching from a frontend and returning works on the owner's AYN Thor. Ask the owner what they have tried.

## Already looked into
- **1v1.LOL:** its official servers closed in November 2025, so online matches can't work.
- **Turnip GPU drivers:** they can't be used, because games are drawn by Android's WebView, which doesn't let apps swap its driver.
- **Community games:** only share games whose license allows it, including art and music. Keep the credit and license text.

## Ideas for later
Portuguese and other languages, automatic backups, a lower-resolution Performance mode for heavy 3D games, and ready-made button layouts for Community games.
