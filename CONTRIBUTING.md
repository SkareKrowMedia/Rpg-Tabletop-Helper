# Contributing

Thanks for your interest. This is a small project; keep changes small and focused.

## Licence

Table Companion is licensed under GPLv3 (see `LICENSE`). By sending a pull request you agree that
your contribution is released under the same licence.

## Before you start

- Open an issue first for a large change, so we can agree on the approach.
- Keep the app offline-first: no new calls to the internet.
- Keep the UI in `web/`; it is the single UI for every device.

## Build and run

```bash
export JAVA_HOME=/path/to/jdk-21
./gradlew :desktop:host          # desktop host
./gradlew :android:assembleDebug
bash tools/smoke-test.sh         # end-to-end checks against a running host
```

- `core/` - Kotlin + Ktor server, SQLite, auth, import, dice.
- `desktop/` - desktop host launcher.
- `android/` - Android host and player app.
- `web/` - the UI (plain ES modules, no build step).

## Style

- Kotlin: follow the existing files; keep functions small.
- JavaScript: plain ES modules, no framework. Match the surrounding style.
- Commit messages: one short imperative line, then a short reason if needed.

## Tests

There is no full automated test suite yet. Run the smoke test against a fresh data folder:

```bash
TC_DATA=/tmp/scratch ./gradlew :desktop:host
bash tools/smoke-test.sh
```

If your change touches auth, unlocks, towns, muting, CSV import or migrations, say how you checked
it in the pull request.
