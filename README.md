# Table Companion

A local-network companion for running a tabletop session. The GM hosts from a laptop or an Android
tablet, and players join from phones, laptops or tablets on the same Wi-Fi. No internet, no
accounts, no pictures.

---

## Status

- **Working now:** desktop host, HTTPS, join codes with GM approval, live messages, session notes,
  party journeys, private player notes, Scriptora unlocks, bestiary, towns and shops, server-side
  dice, GM theme.
- **Android host and player:** the same app hosts on the tablet and serves this same UI from
  inside the APK, and it joins another host as a player. The three sample CSVs are seeded on first
  launch, never duplicated on restart, and hosting keeps running while the screen is off.
- **Playtest:** a real-device playtest with two phones is in progress (checklist and how to
  capture failures: `docs/playtest.md`).

---

## Installing

- **Android:** download the latest `table-companion-<version>-release.apk` from the GitHub
  **Releases** page, then tap it to install. Allow install from your browser or file manager when
  Android asks. No account is needed.
- **Desktop:** see **Hosting a session** below. It needs Java 21.

---

## For players

### Joining

1. Connect to the same Wi-Fi as the GM.
2. Open the address the GM shows (for example `https://192.168.1.25:8443`) or scan the QR code.
3. Your browser warns that the connection is not private. That is expected: the host uses a
   self-signed certificate because there is no internet domain on a home network. The certificate
   is issued for the host's LAN address (a real IP address entry, not a name), so the warning is
   only about trust and never a name mismatch, and it stays valid for ten years. Accept it and
   carry on. Browsers forget the exception when they restart, so the same warning comes back in
   your next session even though the GM's address has not changed.
4. Enter the **join code**, your name, your character's name and a race.
5. Wait for the GM to approve. You get no access until they do.
6. You land on **Messages**.

### Coming back

The same device in the same browser reconnects as the same character with no join code and no
approval - even after the phone sleeps or the tab closes.

If you clear site data or switch devices, ask the GM to approve the new request **as your existing
player** rather than as a new one. That relinks the device to your identity and your private notes
and history come back. If you are approved as a new player instead, you start from scratch with an
empty journal.

The journal is a shelf of volumes, so a new campaign never overwrites an old one: it opens a new
volume on the same shelf, and the earlier volumes stay where they are. The shelf lives in the
host's database, which means it does not follow you to a different host by itself - use the backup
file described under **Your journal** below.

### What you can expect

- **Messages** - the party thread, a thread with the GM, and one with each other player. The GM can
  see every message, including private ones, and the app tells you so. The GM can pause the party
  chat or mute you in it; you still receive everything and can always whisper the GM or another
  player.
- **Notes** - session notes the GM shares, read-only.
- **Journeys** - the goals the GM has posted for the party. Each journey has a **goal**, an
  optional **reward** line (for example `200 XP and the silver key`), and a list of **parts**
  (sub-quests). The GM ticks a part when the party finishes it, so you can see where you are and
  what is left. A journey with every part ticked is marked **complete**. The reward is
  information only: the app does not add XP or items to your character.
- **My Notes** - your journal: a shelf of volumes, one per campaign, kept apart from the session
  notes the GM shares. The current campaign's volume sits on top, and earlier campaigns stay
  underneath, readable and editable. Autosaved to the host as you type, exportable as Markdown, and
  not readable by the GM through the app. (The database file lives on the host computer, so whoever
  owns that machine is the real limit.)
- **Scriptora** - only the entries the GM has unlocked for you. Locked entries are absent, not
  greyed out.
- **Books** - only the books the GM has unlocked for you. Each one has a study tracker for its
  volumes: mark a volume as read solo or with the group, and watch the book's skill point cap.
  See **Books and study** below.
- **Bestiary** - only the monsters the GM has revealed.
- **Shops** - only towns the party has visited; your own town is highlighted.
- **Dice** - every roll happens on the host. Player rolls are visible to the whole table; the GM's
  rolls stay on the GM console. The dice land on a 3D tray, and your face colour is remembered on
  your device.
- **Character** - your character's name and race, and a **New character** button for when your
  character dies. It asks for a name and a race, then the GM approves it; the old character is
  retired. Unlocked Scriptora and visited towns carry over between characters. There is no
  character sheet, and items are not tracked.
- **Alerts** - the **Alerts** button in the top bar asks the browser to notify you about new chat
  while the page is in the background; the button is outlined in the accent colour while it is on.
  The host's self-signed certificate does not block this - a page whose warning was clicked through
  still counts as secure and can be granted notifications. If the browser has been told to block
  them for this host, the button reads **Alerts blocked** and tapping it says where to allow them.
  In the Android app the page is a WebView, which cannot show the browser's own notifications, so
  the app posts them itself on the **Chat alerts** channel: a message pops up whenever the app is
  not sitting on **Messages** (alerts start on there, and the **Alerts** button turns them off).
  Tapping one opens the app on **Messages**. The GM console already buzzes through the host, so
  it posts only one notification there.
- **Connection** - the top bar always says **Connected** or **Offline**, and the app's own bar
  says the same thing, so a phone that has lost the host is obvious at a glance instead of only
  after a change is refused.
- **Offline** - if the host goes out of reach (walked down the garden, tablet off the Wi-Fi), the
  page you already opened keeps showing what that device last read: your notes, Scriptora, the
  bestiary, shops and the message history. A banner says you are offline and every change is
  refused instead of silently lost. In the app, a phone that has opened the table before reopens
  that same material even after the app was closed: the page itself comes from inside the APK,
  not from the host. It is only what that device has already read, so a phone that never opened
  the table has nothing to show. **Leave** in the top bar deletes that saved copy as well as the
  session, which is what you want on a shared tablet.

### Books and study

The **Books** tab lists only the books the GM has unlocked for you. Each card shows the skills the
book teaches, its volumes and its set bonus, plus a **Study progress** line with your skill points.

- **Volumes.** The volume list comes from the book's "Volume Breakdown", such as
  `7 Volumes (4 Beginner, 2 Intermediate, 1 Expert)`. Reading order follows that list: the first
  four volumes are Beginner, the next two Intermediate, the last one Expert.
- **Solo study.** You read alone. The volume earns the top value of its tier's study yield:
  Tier 1 (`+2-3 pts`) earns 3, Tier 2 (`+5 pts`) earns 5, Tier 3 (`+10 pts`) earns 10.
- **Group study.** You read with the table. Tap **Group** and the app declares it in the party
  chat for everyone, the GM included, to see, for example: `Thorin studies "Phillip's Wilderness
  Survival Tips", Volume 5 of 7 (Intermediate) with the group. Group rate: +2 skill points.`
  The volume then earns half the solo rate, rounded down, but never less than 1: 1, 2 or 5 for
  the same tiers. The declaration follows the party chat rules: if the GM has paused the party
  chat or muted you, the group read is refused with a message and nothing changes. Solo study
  still works.
- **The cap.** A book can add only so many skill points to your skills. The cap is the sum of
  every volume at the solo rate: 32 for that 7-volume book (4 x 3 + 2 x 5 + 1 x 10). The card
  shows `earned of cap`, such as `5 of 32`. Each volume counts once, so reading a volume again
  or changing how you read it can never pass the cap.
- **Changing or clearing a mark.** Tap the other button to change a solo read to group, or the
  reverse. Changing to group posts the declaration once. Tap a lit button again to clear the
  mark, for example after a mistake; clearing removes that volume's points.
- **Offline.** You can read the books while the host is away, but marking a volume needs the
  host. A mark made offline is refused with a message instead of being saved.
- **When a book is not trackable.** If the book's volume or yield text cannot be read, the card
  says study tracking is off for that book, and the GM sees a warning at import.
- **Pace.** The "(1 Night)" part of the yield stays on the card as a reference. The app does not
  track nights of study.

Your study record belongs to you, not to one character. It stays when your character dies and
when the GM starts a new chapter. It is removed when the GM clears the table or removes you from
the campaign. In the GM's **Books** tab each book shows every player's progress: volumes read and
skill points earned out of the cap.

### Your journal

**My Notes** is a bookshelf, not a pile of loose notes. Each campaign you play gets a volume, named
for the campaign and stamped with the character you were playing; the current volume is at the top
and the completed ones sit underneath, with their entries still there to read and edit.

Volumes are kept separate from the **Notes** the GM shares with the table. Those belong to the
campaign and change with it; the journal belongs to you and stays. The shelf belongs to your player
identity, not to the name you typed, so nobody else can reach it by joining under the same name. If
the GM approves you as a new player instead of relinking your device, you start a fresh shelf.

The shelf is stored on the host, so it does not travel to a different host on its own, and a
relinked character identity does not carry it either. Two buttons in the journal's side panel move
it deliberately:

- **Download backup** saves one `.json` file holding every volume and entry.
- **Restore backup** adds the volumes in that file to your shelf on the new host, skipping any it
already has, so importing the same file twice is harmless.

**Export Markdown** is the readable copy for a folder, a printout or a note-taking app.

---

## For the GM

### Hosting a session

```bash
./gradlew :desktop:run
```

The console prints the address players should open (`https://<your-lan-ip>:8443`), a six-character
join code, and a GM console link; it opens that console in your browser. Everyone accepts the
certificate warning when they first open that address; browsers show it again after they restart,
but it is the ordinary self-signed warning, not a sign that the address is wrong. Press Ctrl+C to
stop hosting.

- Data lives in `data/campaign.db`. There is no stored GM password: the console link works once,
  for a couple of minutes, and **g** + Enter in the host window prints a fresh one. **Setup →
  Sign out other browsers** cuts off a device that is still signed in.
- Windows will ask to let Java through the firewall the first time. Allow it on private networks,
  or players will not be able to connect.
- `TC_PORT=9443 ./gradlew :desktop:run` changes the port if 8443 is taken.

### Hosting from the tablet

Install the debug APK (`./gradlew :android:assembleDebug`) and tap **Start hosting**. The screen
shows the join URL, the join code and a GM console link.

On a real Fire tablet, another device on the same Wi-Fi opens that URL directly. While testing in
the emulator, forward the port to this computer instead:

```
adb forward tcp:8443 tcp:8443
```

then open `https://127.0.0.1:8443`. The address the app shows (`10.0.2.x`) belongs to the emulator's
own network, which is why the forwarded `127.0.0.1` is the one this computer can reach. The
certificate covers both the emulator's address and `127.0.0.1`, so the warning here is the
self-signed trust warning, not a name mismatch.

The campaign lives in the app's private storage: `files/host/campaign.db`
(`adb shell run-as com.tablecompanion.android ls files/host`). The GM console there is reached with
**Open the GM console** on the start screen; the address it uses is one-time.

On first launch the tablet seeds `scriptora.csv`, `shops.csv` and `bestiary.csv` from inside the
APK (the same files as `data/sample/`) and records the version it seeded. Restarting never
duplicates rows, and an app update never overwrites data the GM has imported; use Setup → Import
to replace it deliberately.

Hosting keeps running while the tablet's screen is off: a persistent **Hosting the table**
notification (with the join code and a **Stop hosting** action) and wake plus Wi-Fi locks. Three
places stop it without hunting through the app: that notification button, the GM console's
**Stop hosting** button in its top bar, and - where the launcher offers quick settings tiles - the
**Table host** tile. Fire OS keeps its own quick settings panel and never shows the app's tile,
which is why the console carries the button.
If a tablet still drops the session, tap **Keep hosting reliable** on the start screen to ask Android
to exempt the app from battery optimisation.

The host also posts alerts on the **Table alerts** channel - a player waiting to be let in, and a
player writing in the party chat or to you directly - so you hear about them with the tablet face
down. Tapping one opens the GM console already signed in; opening the app clears them. Private
messages between two players do not buzz you. Android asks for notification permission on first
launch: if that was declined, allow notifications for Table Companion in the system settings or
nothing will appear.

**Reload bundled data** re-imports the three CSVs on demand, after a confirmation. It is the
deliberate counterpart to the one-time seed: unlocks, reveals and visited towns are kept where the
names still match.

### Joining from the tablet

The same start screen also joins a session hosted somewhere else: type the address the GM shows
(for example `https://192.168.1.25:8443`) and tap **Join**. That is what lets anyone at the table
host next week without installing a second app. The joining device gets its own chat notifications
(the **Chat alerts** channel), so a phone in a pocket still buzzes when the table talks.

The tablet remembers the host's certificate the first time it connects: it shows the SHA-256
fingerprint and asks before accepting a self-signed one, then it connects silently afterwards. If
the host later presents a different certificate (a reinstall, or the host's LAN address changed,
which makes the host issue a new one), the app refuses to load and shows both fingerprints - accept
the new one only after checking with the GM.

When the address cannot be reached or the certificate cannot be read, the join screen says why
with the technical detail and offers **Try again**, instead of leaving a blank page.

**Leave session** clears the tablet's browser identity for that host, so the next player can join
as themselves on a shared tablet.

### Running the table

- **Right panel** - join address, join code, QR code, pending join requests and the table list.
  Approve or deny a player in one tap; mute a player's party posts; kick and revoke their devices.
  When a returning player's browser was cleared, use **Approve as** on their request to relink them
  to their existing player instead of creating a second identity (this is what restores their notes).
- **Blessings & curses** - tap a player in the table list to see what is on them and give or lift a
  blessing or curse in one tap. The badges on the player's row are the at-a-glance version, so you
  can see who is carrying something before you narrate. The list itself (Well rested, Blessed,
  Cursed, Poisoned and anything you add) is maintained in **Setup**, and it is deliberately
  mundane-friendly: a night at the inn counts.
- **Messages** - send to everyone or to chosen players, with an optional tag (Info, Sensory,
  Status effect, Secret). Pause the party chat from the same panel.
- **Notes** - visible to everyone, selected players, or you alone; pin the important ones.
- **Journeys** - add a journey with a title, a goal, an optional reward line and its parts
  (sub-quests). Tick a part's box when the party finishes it; tap it again to clear it. Players
  see the whole list, the ticked boxes and the reward. Journeys belong to the campaign: archiving
  a chapter keeps them, and clearing the table removes them.
- **Scriptora** - unlock an entry for one player or everyone. Unlocks belong to the player, so a new
  character keeps them.
- **Bestiary** - reveal monsters one at a time. Incomplete stubs stay hidden from players.
- **Shops** - mark a town visited (that shares it with the whole party), move the party or a single
  character, hide a shop, edit stock notes.
- **Dice** - your rolls stay on your console and are not shown to players; player rolls appear in
  your log.
- **Setup** - theme (with a contrast warning, pushed live to all devices), race list, the blessing
  and curse list, CSV import with preview, session backup, new join code, archive and new chapter.

### Session data

- Everything saves automatically to `data/campaign.db` on the host.
- **Setup -> Save a backup copy** writes a snapshot to `data/sessions/`.
- The campaign lives on the hosting machine. If someone else hosts next time, the data does not
  move on its own - copy the backup file across. Moving campaigns between hosts is not a feature yet.

---

## Sharing a tablet, and swapping GMs

The app is meant for a group where the GM changes and the tablet gets passed around.

- **Whoever hosts holds the campaign.** The GM console belongs to the device doing the hosting
  (token stored locally). On a shared tablet, anyone who opens the console while that campaign is
  hosted has GM access - which is what you want at the table, but do not leave the tablet unlocked
  with strangers around mid-session.
- **Playing from a shared device.** The Android app offers Host and Join on one start screen, shows
  who is currently signed in, and provides **Leave session** to clear that browser's identity on that
  host. Closing the app without leaving keeps the session, so the same player reconnects silently
  next time - that is the point, but it means the next person needs Leave. The web UI has the same
  **Leave** button in the top bar; it also drops the offline copy of that person's notes from the
  device.
- **New GM, new device.** They install the app, start hosting, and import the data they need.
  Nothing migrates automatically yet.

---

## CSV data and updates

Sample files live in `data/sample/` - `scriptora.csv`, `shops.csv`, `bestiary.csv` - converted from
the working exports (raw originals in `data/sample/raw/`). Import them in **Setup**; you always see a
preview before anything is committed.

Re-importing is how you update data later. It replaces only that one category and leaves notes,
messages and everything else alone:

- matching is by name, so existing Scriptora unlocks, bestiary reveals, visited towns and stock
  notes survive;
- new rows are added, and rows missing from the new file are removed;
- **renaming** an item, town or shop looks like "remove the old one, add a new one", so that row's
  stock note is lost.

Prices: the first amount and unit are read as gold/silver/copper (1 GC = 10 SC = 100 CC) and stored
for future sorting; the original text is always displayed, and a parenthetical value that disagrees
with the main one produces an import warning.

The bestiary file is a spreadsheet printout rather than a clean table, and the importer handles it:
numbered section rows become groups, blank monster names inherit the row above, missing trait values
default to 8, and stubs with no level or HP are flagged and hidden from players.

On Android the same three files ship inside the APK and are seeded once on first launch.
Later changes are imported by the GM - the app will not silently overwrite curated data on update.

---

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| "Your connection is not private" | Self-signed certificate; accept it. Browsers show it again after a restart even when the address is unchanged, and it is a trust warning, not a name mismatch - the certificate carries the host's LAN address as an IP address. |
| "Nothing is hosting at that address" | The GM has not tapped Start hosting, or the address points at another port. |
| "The address must start with https://" | The address was typed with `http://`; the host only answers over HTTPS. |
| "The certificate from ... could not be read" | The address answers on 8443 but is not the host (another device), or a typo. |
| Players cannot reach the host | Guest or venue Wi-Fi with client isolation, or the firewall blocked Java. Try a phone hotspot or travel router. |
| "Address already in use" | Something else on 8443, or a second host running. Stop it or set `TC_PORT`. |
| Everyone drops at once | The host machine slept, or the hosting app closed. Keep the host awake. |
| A phone cannot rejoin | It was approved before but site data was cleared. Ask the GM to approve the device again. |

---

## Development

- `core/` - Kotlin + Ktor server, SQLite, auth, import, dice. `desktop/` - Netty host launcher.
  `web/` - the single UI used by every device (plain ES modules, no build step).
  `docs/master-notes.md` - the design source of truth.
- `./gradlew :desktop:run` hosts; `./gradlew :desktop:installDist` produces a runnable folder.
- The release APK is signed with `keystore/release.jks` and `keystore.properties`. Both stay out
  of git; back them up, because a new key cannot update a copy that is already installed.
- `bash tools/smoke-test.sh` runs the end-to-end checks against a running host. It starts from
  a clean campaign, so point the host at a throwaway folder first:
  `TC_DATA=/tmp/scratch ./gradlew :desktop:run`.
- `python tools/pipe_tables_to_csv.py` regenerates `data/sample/*.csv` from `data/sample/raw/`.

---

## License

Table Companion is free software under the GNU General Public License, version 3. See
[`LICENSE`](LICENSE) for the full text.

Third-party components and their licences are listed in
[`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md). The sample data has its own provenance note in
[`data/sample/README.md`](data/sample/README.md).
