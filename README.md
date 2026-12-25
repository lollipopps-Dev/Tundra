# Tundra
An HTML game launcher for Android retro handhelds.

- **Download:** `tundra.apk` from Releases.
- **Exit a game:** Select + Start, or the Mode button.
- **Menus:** D-pad moves, A selects, B goes back.

## Use it with a frontend
The setup guide opens the first time you start Tundra, and again when you tap the logo. In it, choose a games folder (for example `ROMs/html`). Tundra fills it with one `.tundra` file per game, plus `covers/` and `setup/`.

- **Cocoon and Daijishō:** import `setup/Tundra-platform.json` as a platform.
- **iiSU:** let the guide prepare the file, then import `setup/emuladores.json` in iiSU's Updates settings.
- **Anything else:** `am start -n app.tundra/app.tundra.LaunchActivity -a android.intent.action.VIEW -d <file uri> --grant-read-uri-permission`

Single-file `.html` games work as well.

## Releasing
Raise `versionCode` and `versionName` in `app/build.gradle`. Pushing to the main branch builds and publishes the release. The `SIGNING_KEY` repository secret holds the base64 PKCS12 key.

## Community library
Add an entry to `games.json` by pull request. Only share games you made or are allowed to share.

    [{"title": "My Game", "url": "https://example.com/game/", "image": "https://example.com/cover.png"}]
