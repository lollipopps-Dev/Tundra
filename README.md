# Tundra
<p align="center">
  <img src="LogoTundra.png" alt="Tundra logo" width="600">
</p>
An HTML game launcher for Android retro handhelds.

- **Download:** `tundra.apk` from Releases.
- **Exit a game:** Select + Start, or the Mode button.
- **Game settings:** hold a game, or hold A on it.
- **Menus:** D-pad moves, A selects, B goes back.

## A game won't load?
Hold it, turn on **Desktop site** and try again. If it still gets stuck, hold it and open **Problem report**, then include that text in an issue.

## Use it with a frontend
The setup guide opens the first time you start Tundra, and again when you tap the logo. In it, choose a games folder (for example `ROMs/html`). Tundra fills it with one `.tundra` file per game, plus `covers/` and `setup/`.

- **Cocoon and Daijishō:** import `setup/Tundra-platform.json` as a platform.
- **iiSU:** choose its `iiSULauncher` folder in the guide. Tundra registers itself (keeping a copy of your old list as `emuladores.before-tundra.json`) and adds light and dark console icons plus an outlined icon for every game.
- **Anything else:** `am start -n app.tundra/app.tundra.LaunchActivity -a android.intent.action.VIEW -d <file uri> --grant-read-uri-permission`

Single-file `.html` games work as well. Pull down on the Library to add new files from the games folder.

## Releasing
Raise `versionCode` and `versionName` in `app/build.gradle`, and list the changes in `WHATSNEW.md`. Pushing to the main branch builds and publishes the release. The `SIGNING_KEY` repository secret holds the base64 PKCS12 key.

## Community library
Upload a single-file `.html` game to the `games` folder, with an optional cover of the same name. For games hosted elsewhere, add an entry to `games.json`. Only share games you made or are allowed to share.

## Games Yet To Work
Due To **Tundra** Being in its Alpha stages, early development, the first ever to introduce **HTML Gaming** in the retro handheld scene, and its lead developer being a beginner there will be some games that won’t work, thus we, at **Tundra Team** are making this table to notify users of games tested that were found with glitches or were unplayable:
| Game Name | Where | Why |
| --- | --- | --- |
| 1v1.LOL | Loading Screen | Yet to be discovered |









