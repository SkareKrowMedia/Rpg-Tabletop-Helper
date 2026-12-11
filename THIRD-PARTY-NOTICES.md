# Third-party notices

Table Companion is licensed under the GNU General Public License, version 3 (see `LICENSE`).
It uses the components below. Their licences apply to those parts only. The full licence text
comes with each project.

## Vendored JavaScript (offline dice tray)

These files are copied into `web/js/vendor/dice/` and ship inside the app, so the dice work with
no internet.

| Component | Version | Licence | Copyright |
|---|---|---|---|
| three.js | r73 (2015) | MIT | © 2010-2015 three.js authors |
| cannon.js | bundled with dice.js | MIT | © 2015 Stefan Hedman |
| dice.js | 1.1 (10 Aug 2023) | MIT | © 2022 dice authors |
| teal.js | bundled with dice.js | MIT | © 2022 dice authors |

- three.js: https://github.com/mrdoob/three.js
  - r73 dates from 2015. It is fine offline; the project copies it unchanged.
- cannon.js: https://github.com/schteppe/cannon.js
- dice.js: https://github.com/sarahRosannaBusch/dice
- The MIT text for the dice files is in `web/js/vendor/dice/LICENSE`.

## Kotlin and JVM libraries

| Component | Version | Licence | Copyright |
|---|---|---|---|
| Kotlin standard library | 2.2.20 | Apache 2.0 | © JetBrains s.r.o. |
| kotlinx-coroutines-core | 1.10.2 | Apache 2.0 | © JetBrains s.r.o. |
| kotlinx-serialization-json | 1.8.1 | Apache 2.0 | © JetBrains s.r.o. |
| Ktor (server, Netty engine) | 3.2.3 | Apache 2.0 | © JetBrains s.r.o. |
| Netty | via Ktor | Apache 2.0 | © The Netty Project |
| ZXing core | 3.5.3 | Apache 2.0 | © ZXing authors |
| SQLite JDBC | 3.46.1.3 | Apache 2.0 | © Xerial |
| SQLite | via SQLite JDBC | Public domain | © SQLite authors |
| Logback | 1.5.6 | EPL 1.0 or LGPL 2.1 | © QOS.ch |
| SLF4J | via Logback | MIT | © QOS.ch |

Licence texts:

- Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0
- Eclipse Public License 1.0: https://www.eclipse.org/legal/epl-v10.html
- GNU LGPL 2.1: https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html
- MIT: https://opensource.org/license/mit

## Android platform

The Android app uses the Android SDK and AndroidX libraries, under the Android Software
Development Kit terms and the Apache 2.0 licence. The platform versions are given in
`android/build.gradle.kts`.

## Sample game content

The sample CSVs under `data/sample/` mix public-domain scripture with original game content.
See `data/sample/README.md` for provenance and licensing.
