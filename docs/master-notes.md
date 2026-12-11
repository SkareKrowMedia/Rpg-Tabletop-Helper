# GM Companion App — Master Notes

*Working title: "Table Companion" (rename freely)*
*Status: Concept / planning. This file is the single source of truth; update it as decisions are made.*

---

## 1. Problem and Goal

**Problem:** Running the tabletop game involves a lot of loose paper: notes the GM hands out, rumors, shop prices, status effects, and session notes. Setup is slow, players lose scraps, and both GM and players get overloaded.

**Goal:** A local-network app where the GM hosts a session and players connect from phones/laptops to receive messages, notes, and reference data (Scriptora, bestiary, shops), and roll dice. No internet needed, no accounts, no pictures (for now).

**Non-goals (v1):** image sharing, internet play, cloud accounts, voice/video, combat automation, item/inventory tracking, message read receipts (the GM can see players at the table).

**Scope principle (decided):** this is a **convenience tool for a table of 4-6 friends, not mission-critical software.** Prefer simple solutions over clever ones; if something is hard, cut it or defer it. Security stays as designed because it is cheap, and it keeps strangers out.

---

## 2. Platforms

| Platform | Role | Notes |
|---|---|---|
| Desktop (laptop) | GM host + player client | Main GM tool |
| Android | Host or client | Same functionality as desktop |
| Phone/tablet browser (iOS and anyone who can't install) | Player client only | Same look and feel as the app |

### Key architectural insight
Because browser clients are required anyway, **build the player interface once as a web app** and serve it from the host. Then:

- Browser players: open `https://<host-ip>:<port>` and they are done.
- Desktop app: the host server plus a window showing the same web UI.
- Android app: a thin wrapper (WebView) showing the same web UI, plus an optional host mode.

This guarantees the interface is identical everywhere and means you maintain **one UI codebase**, not three.

---

## 3. Visual Layout (all platforms)

```
+----------------------------------------------------------------+
| [Messages] [Notes] [Scriptora] [Bestiary] [Shops] [Dice] [Setup]|  <- top tabs: current section
+--------------+-------------------------------------+-----------+
| Context menu |            Main content             | Server    |
| (buttons     |                                     | info      |
|  specific to |                                     | (host     |
|  the tab)    |                                     |  only)    |
+--------------+-------------------------------------+-----------+
```

- **Top tabs/buttons:** show which section you are in (highlight the active one).
- **Left context menu:** buttons change per tab (e.g., in Messages: "New message", "To all", "To player…"; in Scriptora: "Search", "Filter", "Add entry" for GM).
- **Right panel (host only):** server status, IP address, port, join code, list of connected players. Players do not see this panel.
- **Tablet-first for the GM (decided):** the GM may run the whole session from an **8" Android tablet** (the reference test device), with the laptop as the easier-access option. Design the GM screen for roughly 8" first, in both portrait and landscape, then scale up to laptop and down to phones.
  - Touch targets at least 48 dp; no hover-only controls; no tiny menus.
  - On an 8" screen the three regions are too cramped to all show at once: the left menu and right host panel are **collapsible** (icon rail or drawer) and the main area gets priority.
  - The GM must be able to send a message or approve a join in two taps.
- **Mobile/narrow screens:** top tabs become a scrollable row, the left menu becomes a slide-out drawer, the right panel moves to the GM's Setup tab.
- **Default tab after joining (players):** Messages.

---

## 4. Roles and Features

### 4.1 GM (host)

**Start / manage session**
- Start Host: starts the server, shows IP address, port, join code, and a **QR code** (players scan to connect, great for phones).
- Stop Host, kick player, regenerate join code.
- **Starting over (three buttons in Setup, all write a backup first):** *Archive & new chapter* keeps players, characters, journals, unlocks, towns and shops, and backs up then clears the chat log, GM notes and dice rolls, with a new join code; *Clear the table* erases everything the session produced, players included, and issues a new join code so the party joins again; *Purge kicked players* deletes only the players the GM already kicked, with their characters, journals, rolls and unlocks.
- Create/load/save a session (name, date, players).

**Messages**
- Send to **all players** or **one (or several) specific players**.
- Used for: "you hear footsteps," "you are poisoned," "you are being influenced," etc.
- Optional message type tag (Info, Sensory, Status effect, Secret) for filtering and color-coding.
- GM sees full message history per player.

**Game notes**
- Session notes: the main information players keep track of.
- Each note can be: **shared with all**, **shared with selected players**, or **GM-only**.
- Pin important notes to the top.

**Data preload from CSV**
- Import: Bestiary, Shop locations, Shop items and prices, Scriptora.
- Import preview screen (shows first rows and column mapping) before committing.
- GM chooses what is visible to players (e.g., hide bestiary, show shops).
- Re-import/update without wiping notes.

**Look and feel**
- Background color picker, font color picker, font choice from a short list of safe fonts (e.g., Arial, Georgia, Verdana, Times New Roman, Courier New), font size small/medium/large.
- Changes push live to all connected clients.
- Implementation: CSS variables (see section 9).

### 4.2 Player (client)

**Connect**
1. Enter the host IP (or pick from a discovered list in the native apps) and join code.
2. Choose the session and click **Join** (first time only; after approval the device reconnects automatically, see 4.3).
3. Enter: **character name**, **character race** (dropdown from the GM-edited race list; starts with 5 races and grows to 12), **player's real name**.
4. Lands on **Messages** (default).

**Tabs**
- **Messages:** one inbox with newest first and an unread indicator. Players can **send** messages (decided) to **the whole party**, **one or more specific players**, or **the GM**. GM messages are visually distinct (e.g., a GM badge) so players can tell what is from the GM versus another player. Conversations are grouped as Party, GM, and one thread per player.
  - **The GM can see all messages (decided)**, including private player-to-player ones. The player UI shows a small permanent notice ("The GM can see all messages") so nobody assumes private chats are hidden from the GM.
  - **Mute controls (decided): muting applies to the party chat only.** The GM has a **Mute party chat** toggle (nobody can post to the party thread, for tense scenes) and a **Mute player** toggle (that one player cannot post to the party thread). Muted players still **receive** everything and can still send **private messages** to the GM and to individual players. A visible "Party chat is paused by the GM" banner appears on the Party thread while muted. Because the GM sees all messages, private chats stay visible to the GM.
- **Notes:** shared session notes from the GM (read-only for players).
- **Scriptora:** shows **only entries the GM has unlocked for that player** (decided), with search over those entries. Locked entries are completely hidden, not greyed out, so players cannot see what exists.
- **Shops:** shows **only towns the party has visited or is currently in** (decided), with their shops and wares. The current town is highlighted. Undiscovered towns are hidden entirely.
- **My Character:** name, race, real name, and a **New Character** button for when a character dies (see 4.3).
- **Dice:** d4, d6, d8, d10, d20, d100 buttons; choose count (e.g., 2d6) and an optional modifier. The dice land on a **3D tray** (three.js), and the face colour is remembered per device. **Player rolls are visible to everyone at the table, including the GM; GM rolls stay on the GM console** (decided), shown in a shared roll log.
- **Offline reading (decided):** Scriptora, the bestiary and the shops are read once after sign-in and kept on the device, so a phone that loses Wi-Fi keeps reading them (the service worker serves its saved copy; the page keeps one as well). Changes stay disabled until the host is reachable again.
- **My Notes (decided: players can save their own notes):** private notes stored **on the host server**, tied to the player's identity token, with autosave. Optionally cached in the browser for drafts and offline viewing. Players can export their notes as a text file. **Decided: player notes are private to the player; the GM cannot read them.** (Messages are different: the GM sees all messages.) See 9.5 for the reasoning.

---

### 4.3 Characters, rejoining, and resuming (decided)

- **A player keeps the same character across sessions** until that character dies.
- **Resume without approval:** if a phone sleeps, loses Wi-Fi, or the player closes and reopens the app/tab, they silently reconnect as the same character with no join code and no GM approval. The device keeps its token and the server recognizes it.
- **New Character button:** when a character dies, the player (or the GM on their behalf) starts a new one by entering character name and race. The old character is **retired** (kept in history, marked deceased, notes archived), not deleted. **Decided:** every join request and every new-character request requires GM approval (Approve/Deny), same flow.
- **GM controls:** the GM can also mark a character dead, retire it, or kick/revoke a device.
- **Messages and notes** stay with the player (account-like identity), while the old character's private notes are archived with that character and stay readable by the player. **Knowledge carries over (decided):** Scriptora unlocks belong to the *player*, so a new character keeps everything the player had unlocked, and the town map is party-wide so it is unaffected. **Physical items do not carry over, and the app does not track items in v1 (decided).** If a player's new character loots the old character's corpse, the GM handles that in play. An inventory feature is parked in future ideas.
- **Token lifetime:** a device token stays valid between sessions until the GM revokes it or removes the player from the campaign. Trade-off: a lost or borrowed phone could stay connected, so the GM needs a clear "Connected devices" list with a revoke button. Tokens are still checked server-side on every request (section 8.2).

---

## 5. Program Flow

1. GM opens the app and clicks **Start Host**.
2. Host starts a local web server (HTTPS + WebSocket) on a chosen port.
3. Right panel shows IP address, port, join code, QR code.
4. Players on the **same Wi-Fi** connect by app or browser.
5. Player enters the join code and details; the GM sees a join request and taps **Approve**; only then does the server issue a **private token** (first time only; returning devices resume automatically).
6. Server pushes live updates (messages, notes, theme changes) to each client over WebSocket.
7. Everything saves on the host automatically. The GM can end the session and **save it to a file** (decided: that is enough for backup).

```
GM App (host)                          Player (app or browser)
  Start Host ──► web server up
  show IP/port/code/QR  ◄───────────── enter IP + join code
  validate code, create player ──────► receive token + player profile
  send message ──► WebSocket push ───► Messages tab updates live
  player rolls dice ◄──────────────── result sent, GM sees it
```

---

## 6. Recommended Architecture

### 6.1 Components
- **Host server:** serves the web UI and exposes a REST API + WebSocket for live updates.
- **Web client (the UI):** HTML/CSS/JavaScript, responsive.
- **Database:** SQLite (a single file per session or per campaign). Easy to back up and move.
- **Wrappers:** Kotlin desktop control window and Android app (foreground service plus WebView), both embedding the same server.

### 6.2 Technology options

| Option | Pros | Cons |
|---|---|---|
| **A. Node.js server + web UI; Electron (desktop) + Capacitor/WebView (Android)** | One language (JS) everywhere; huge ecosystem; fast to prototype | Android hosting needs extra work |
| **B. Python (FastAPI) server + web UI** | Easy to write; you may already know it from Docker/Linux work | Packaging for Android is harder; Python on Android is awkward |
| **C. Kotlin (Ktor/NanoHTTPD) for Android host + same web UI** | Native Android hosting | Two server codebases if desktop uses something else |

**Updated recommendation (you prefer Kotlin and JavaScript): Kotlin server + JavaScript web UI.**
- **Kotlin + Ktor** runs on the JVM on a laptop *and* on Android, so **one server codebase can host from either platform**. This resolves the "can Android host?" question without writing the server twice.
- **JavaScript (plain or a light framework)** for the single web UI that every device (app or browser) displays.
- **SQLite** for storage (works on both JVM and Android).
- **Desktop app:** a Kotlin/JVM app with a small control window (Start Host, IP, QR code, players) that also opens the GM UI in a window or the default browser.
- **Android app:** a Kotlin app with a **foreground service** running the same Ktor server (so Android keeps it alive during the session), plus a WebView for the UI. Client-only mode is just the WebView pointed at a host. **Host mode on a tablet is a first-class feature (decided), built alongside the desktop host.**
- Rough layout: a shared Kotlin module (`core`: server, auth, DB, CSV import) used by `desktop` and `android` modules, and a `web` folder for the UI.
- Caveats to plan for: on Android the host must keep the screen/Wi-Fi awake (wake lock and Wi-Fi lock), and a GM hosting from a phone uses battery. Because the GM may host from the tablet, plan for: keep the tablet plugged in, hold wake and Wi-Fi locks while hosting, warn the GM on low battery, and auto-save every change so an app crash or a sleeping tablet loses nothing.

Node.js (Option A) stays as a fallback if the Kotlin shared-server approach proves awkward.

### 6.3 Suggested folder structure
```
table-companion/
  core/                 # Kotlin (JVM + Android shared)
    src/.../Server.kt   # Ktor: HTTPS + WebSocket + REST
    src/.../Auth.kt     # tokens, join codes, approval, permission checks
    src/.../Db.kt       # SQLite access
    src/.../routes/     # messages, notes, reference, dice, theme
    src/.../import/     # CSV parsing, normalization, validation
  desktop/              # Kotlin/JVM control window (Compose Desktop)
  android/              # Android app: foreground service + WebView
  web/                  # the single UI used by all platforms
    index.html
    css/theme.css
    js/app.js
    js/tabs/{messages,notes,scriptora,bestiary,shops,dice,gm}.js
  data/
    sample/             # sample CSVs (your three files, cleaned)
  docs/
    master-notes.md     # this file
```

---

## 7. Networking Details

- **Same Wi-Fi required.** Note: some guest/public Wi-Fi networks enable "client isolation" which blocks device-to-device traffic. If players cannot reach the host, this is the first thing to check. A phone hotspot or a cheap travel router works as a fallback.
- **Host IP display:** the server enumerates its network interfaces and shows the LAN address (e.g., `192.168.1.25`). Show it as a full URL players can type.
- **Port:** pick a fixed default (e.g., 8443) and let the GM change it. Allow it through the host firewall (the app should prompt or document this).
- **Finding the host without typing an IP:**
  - **QR code** (works for browser and app users) — the easiest solution.
  - **mDNS/Bonjour** (e.g., `tablecompanion.local`) for convenience.
  - **Discovery by UDP broadcast** is possible in native apps but **not** in browsers, so browsers always use IP/QR.
- **Live updates:** WebSockets (with automatic reconnect and "catch up on missed messages" on reconnect).
- **iOS/browser support:** the plain web UI handles this. Optionally make it a PWA so players can "Add to Home Screen."

---

## 8. Security Design

Security is a priority, so this is spelled out in detail.

### 8.1 Encrypting traffic
- Use **HTTPS/WSS (TLS)** for all traffic. Plain HTTP over Wi-Fi can be sniffed.
- On a LAN there is no public domain, so the host generates a **self-signed certificate**. Players' browsers will show a **one-time warning** ("not trusted"); players accept it once. Document this clearly in the join instructions. **Decided:** the one-time warning is fine for v1 (small group of friends). The join code and GM approval are what keep strangers out. **Test early:** confirm that iOS Safari and Android Chrome both keep live updates (WSS) working after the warning is accepted.
- Better UX option (later): the host app offers a certificate-install page, or the native apps pin the host's certificate fingerprint (shown in the QR code) so there is no warning.
- Note: browsers only allow some security APIs (like WebCrypto) in secure contexts, so **HTTPS is also needed for technical reasons**, not just privacy.
- Optional extra layer (later): app-level end-to-end encryption of messages. Probably unnecessary because the GM server must read everything anyway; TLS covers the "players spying on each other" and "someone sniffing Wi-Fi" threats.

### 8.2 Preventing players from reading each other's data (the "URL token" problem)
The key rule: **never trust anything the client sends about who it is.**

- The server issues each player a **long random session token** (at least 32 bytes from a cryptographically secure generator) when they join.
- The token is stored **server-side**, mapped to exactly one player ID.
- On **every request and WebSocket message**, the server looks up the token and derives the player ID itself. API calls do **not** accept a `playerId` from the client for "my messages" or "my notes"; the server decides.
- Endpoint example: `GET /api/me/messages` (returns only the caller's messages), **not** `GET /api/players/3/messages`.
- Changing the token in the URL or storage just gives an invalid token (rejected) or someone else's token they would have no way to guess (random, infeasible).
- Store the token in an **HttpOnly, Secure, SameSite cookie** (browser) rather than in the URL, so it is not in history, screenshots, or shared links. Native apps use secure storage.
- Tokens stay valid between sessions (silent resume, see 4.3) until the GM revokes a device or removes the player; the GM can revoke a single player's token (kick) at any time.
- **GM-only endpoints** require a separate **GM token** created when the host starts; it is never sent to players.
- **Visibility checks on the server:** note, Scriptora-unlock, town, and message visibility are enforced in the database query, not in the UI. Player notes are only ever returned to the owning player.

### 8.3 Joining safeguards
- **Join code** (e.g., 6 characters) required to join; GM can regenerate.
- **GM approval (decided):** after a player enters the join code and their details, the GM sees a request ("Sam wants to join as Thorin, Dwarf") with **Approve** and **Deny** buttons. The player waits on a "Waiting for GM" screen and receives no token until approved.
- **Rate limiting** on join attempts (prevents guessing the code).
- Validate and sanitize all input (names, notes, messages) to prevent script injection. Render text safely (escape HTML), never insert user text as raw HTML.
- Limit message/note length and request size.

### 8.4 Host hygiene
- Bind to the LAN only, never port-forward on the router.
- Server stops when the GM clicks Stop Host or closes the app.
- Log joins/kicks locally for the GM.

---

## 9. Theming (GM customization)

Keep it simple and reliable.

**Settings:** background color, text color, accent/button color, font (from a safe list), font size (S/M/L).

**Implementation:** CSS variables on the root element, updated live:
```css
:root {
  --bg: #1b1b1b;
  --text: #f2f2f2;
  --accent: #c9a227;
  --font: Georgia, serif;
  --font-size: 16px;
}
body { background: var(--bg); color: var(--text); font-family: var(--font); font-size: var(--font-size); }
```
- GM picks colors with `<input type="color">`.
- Theme is saved in the session and **broadcast to clients**.
- **Contrast safeguard:** warn the GM if text/background contrast is too low (readability).
- Provide 3–4 preset themes (Parchment, Dark, High contrast) as a quick start.
- Players may optionally choose "use my own theme" (later).

---

### 9.5 Player notes: where to store them (decision and reasoning)

**Decision: server is the source of truth; the browser only caches drafts.** Identity comes from the existing join token, *not* from a "fingerprint."

| Approach | Verdict |
|---|---|
| **Browser fingerprint as auth** | Rejected. Fingerprints are not unique (identical phones look the same), change after updates, can be copied or faked, and could let one player read another's notes. |
| **Session storage** | Rejected for notes. It is wiped when the tab closes, so notes would vanish. |
| **Local storage / IndexedDB only** | Not enough on its own. Notes live in one browser on one device. They vanish if the player clears data, switches phones, or uses a private tab. **Safari on iOS can delete a site's stored data after about 7 days of not using it** (installed home-screen apps are exempt). |
| **Server-side, keyed by the token (chosen)** | Notes survive closing the browser, switching devices, and iOS cleanup. The server finds the owner from the token on every request (same rule as messages), so no one can read another player's notes. |

**How it works on phones with browser only:**
- The login token is a server-set **HttpOnly cookie**, which is not subject to the 7-day wipe that affects script-written storage (to be verified in testing on iOS).
- The note editor **autosaves** to the server a moment after typing stops, and keeps a draft copy in the browser so a dropped connection loses nothing.
- If two devices edit the same note, each note has a **revision number**; a stale save is rejected and the player is shown both versions instead of silently overwriting.
- **Export** button: download my notes as a plain text/Markdown file, as a backup the player owns.
- **If the token is lost** (cleared cookies, new phone), the GM re-approves the device and links it to the existing player so notes are restored. This is the "Connected devices" screen in 4.3.
- **Privacy:** player notes are private to the player. Should the GM be able to read them? (Open question M.)

---

## 10. Data Model (SQLite)

Now organized around a **campaign** that holds many sessions, because characters and unlocks persist across sessions.

```
campaigns(id, name, created_at, theme_json)
sessions(id, campaign_id, name, started_at, ended_at, join_code, party_chat_paused)
players(id, campaign_id, real_name, token_hash, approved, first_joined_at, last_seen_at, revoked, party_muted)
characters(id, campaign_id, player_id, name, race, status, created_at, retired_at, death_note)
   -- status: active | deceased | retired ; one active character per player
messages(id, session_id, sender_player_id NULL=GM, audience, body, created_at)
   -- audience: gm_to_all | gm_to_player | player_to_party | player_to_gm | player_to_players ; type tag (Info, Sensory, Status, Secret) for GM messages
message_recipients(message_id, player_id)   -- who may read it; checked server-side
message_reads(message_id, player_id, read_at)   -- for the player's own unread indicator only; the GM does not see read receipts
notes(id, campaign_id, session_id, title, body, visibility, pinned, created_at, updated_at)
note_visibility(note_id, player_id)          -- for "selected players" notes
player_notes(id, player_id, character_id NULL, title, body, revision, updated_at)
   -- private to the player; character_id NULL = general journal, otherwise tied to a character
races(id, campaign_id, name, sort_order, active)   -- GM-editable (5 at start, up to 12)
reference_items(id, campaign_id, category, name, data_json, visible_to_all)
   -- category: scriptora | bestiary | shop_item  (shops/towns see below)
scriptora_unlocks(player_id, reference_item_id, unlocked_at)   -- per-player unlock
towns(id, campaign_id, name, parent_town_id NULL, visited)
   -- visited is PARTY-WIDE (decided): once any player visits a town, everyone sees it
character_location(character_id, town_id)   -- where each character is now ; players may be in different towns
shops(id, town_id, name, keeper, category, hidden)
dice_rolls(id, session_id, player_id, character_id, dice_spec, results_json, total, created_at)
```
Store **hashed** tokens (like passwords) so a stolen database file does not reveal live tokens.

**Visibility rule enforced in SQL, not the UI:** a player's Scriptora list is a join on `scriptora_unlocks` for their own `player_id`; their shops list only includes towns marked `visited` (party-wide) and shops not hidden. Their *current* town comes from `character_location`.

---

## 11. CSV Import Specs

Based on the real files: `aleara_master_scriptora_list.csv`, `aleara_town_shops_and_wares.csv`, `Beastiary.csv`.

**General import rules**
- Auto-detect encoding. Two files are UTF-8 with a BOM (must be stripped); `Beastiary.csv` is **Windows-1252** (curly apostrophes), so assuming UTF-8 would garble it.
- Quoted fields with commas are common (long descriptions), so use a real CSV parser, never split on commas.
- Every import shows a **preview** (first rows, detected columns, warnings, skipped rows) before saving.
- Each import replaces only its own category, so re-importing never touches notes or messages.

### 11.1 Scriptora (clean, import as-is)
34 entries, 5 columns, no empty cells.

| Column | Becomes | Notes |
|---|---|---|
| `reference` | name / search key | Scripture reference, e.g. `John 3:19`. Some hold two verses (`Nehemiah 8:10 & Job 41:22`), so treat as text, not a unique key. |
| `body of text` | verse text | |
| `cost` | cost | Free text (`2 AP + 2 Endurance`, `1 AP + 1 End (Memorized) / 2 AP + 1 End (Text)`). **AP = Action Points (spent per turn); Endurance refills at the end of the day.** Display only for v1; later the importer can parse AP and END into numbers for a tracker. |
| `limits` | limits | Free text (range, line of sight, requirements). |
| `effect` | effect | Free text with dice (`2d8 + Spirit`). |

Player view: searchable list of **unlocked entries only** (search across reference, text, and effect) with tap-to-expand detail. All 34 entries start **locked** for every player. GM tools: unlock an entry for one player, several players, or everyone; revoke an unlock; bulk-unlock a set (e.g., a starting kit for a new character). A later idea is tappable dice in effect text.

### 11.2 Shops and wares (nearly clean)
27 items, 19 shops, 8 settlements. It is one flat table: settlement and shop details repeat on every row. The importer groups it into **Settlement, Shop, Item** for browsing.

| Column | Notes |
|---|---|
| `Settlement` | Includes sub-settlements, e.g. `Vale of Light (Dwarven Haven Settlement)`. |
| `Shop Name`, `Shopkeeper / Faction`, `Category` | 17 category names with overlaps (`Skill Books & Lore`, `Skill Books & Trade`...), so offer a text filter rather than a fixed category list. |
| `Item Name`, `Item Description / Stats` | |
| `Cost (GC/SC/CC)` | Text such as `3.5 GC (35 SC)`, `25 CC (2.5 SC)`, `8 SC`. |
| `Availability / Restock` | Free text such as `2 in stock (Restocks after mine delivery)`. |

**Currency rule (implied by your data):** 1 GC = 10 SC = 100 CC. Parse the first amount and unit into a hidden numeric `price_cc` for sorting, and always display the original text. If the parenthetical conflicts with the main value, show a warning in the preview.

GM controls (decided: towns are explored together):
- Towns start **hidden**. When **any** player visits a town it becomes **visited for the whole party** (the player "shares the knowledge").
- A player can be in a different town from the rest of the party, so **current location is tracked per character**. The GM taps "Move party to..." for everyone, or moves one character at a time.
- Each player sees all visited towns, with *their own* current town highlighted. Hide individual shops and edit stock live as before.

### 11.3 Bestiary (needs cleanup or a smart importer)
`Beastiary.csv` is a spreadsheet printout, not a flat data table:
- Rows 1-6 are a title and armor notes (not data); the real header is row 7.
- Section rows (`1. Indifference` ... `12. Deceit`) are group headers, not monsters.
- Monster names are sometimes blank on continuation rows (e.g., a second and third row under `Krommyon`).
- Tier labels vary (`Juv/Mat/Eld`, `Sapling/Mature tree/Elder Tree`, `child/adult/Elder`) and some tiers are blank.
- Many rows are stubs (name only, e.g. `Anemophos`, `Fire Skeet`, all the Dark Elf/Human/Dwarf rows).
- `Exp granted` is filled only for the Dark enemies. A few rows have blank HP/AC.
- The 12 trait columns (`Indifference` ... `Deceit`) contain `8` in every filled cell. **Confirmed meaning:** 8 is the midrange/default value. Each dark or good creature is *governed* by one trait (its highest value) and affects the others to a lesser extent.
- Small typos (`Elpahos`, `Beastiary`) so search should be forgiving.

**Recommended approach:** a two-step pipeline.
1. **Normalize** to a flat template (below), either by hand once or with a one-time conversion script.
2. **Import** only the flat template, keeping the importer simple and predictable.

**Flat bestiary template (`bestiary.csv`):**
`group, name, tier, exp, level, hp, ac, primary_attack, indifference, grief, impatience, wrath, harshness, malice, distrust, pride, indulgence, worldliness, immorality, deceit, notes`

- `group` = the section (e.g., `Wrath`, `Dark enemies`), filled on every row. For trait monsters this is the governing trait.
- Trait columns default to **8** when blank. The importer computes the **governing trait** as the highest value and warns if it disagrees with `group` (while everything is still 8, rely on `group`).
- Bestiary view: show the governing trait prominently and the other 11 values as a small bar/chart.
- Stub rows import as "incomplete" (shown to the GM with a badge, hidden from players by default).
- Player visibility defaults to **hidden** for the bestiary; the GM reveals individual monsters.

---

## 12. Dice

- Buttons: **d4, d6, d8, d10, d20, d100** (decided), with a dice count and optional +/- modifier.
- **Roll on the server** with a secure random generator (avoids client tampering). d100 returns 1-100.
- **Player rolls are shown to everyone at the table** in a shared roll log (who rolled, which dice, each result, total).
- **The GM can roll too, but a GM roll stays on the GM console.** It is not sent to players and is left out of the player read route (decided).
- The dice are thrown on a **3D tray**, so the animation agrees with the logged result.
- Keep the last N rolls (e.g., 50) per session; rolls are saved with the session file.

---

## 13. Development Phases (Programming Setup Guide)

### Phase 0 — Setup
1. Install Android Studio (includes the Kotlin tooling) and a JDK (17+), plus Git.
2. Create a Gradle multi-module project: `core`, `desktop`, `android`.
3. Add dependencies to `core`: Ktor server (with WebSockets), a SQLite driver, a CSV parser (e.g., kotlin-csv), a QR library (e.g., ZXing), and a logging library.
4. Create the `web/` folder with a blank `index.html`.

### Phase 1 — Host server skeleton
1. Ktor server with HTTPS using a generated self-signed certificate (a Java keystore).
2. Detect and print the LAN IP.
3. Serve the `web/` static files.
4. Add the WebSocket endpoint.
5. **Milestone:** a phone on the same Wi-Fi loads a "Hello" page over HTTPS.

### Phase 2 — Sessions, join, and auth
1. Create campaign and session, join code, GM token.
2. Join request endpoint, GM approval queue (Approve/Deny), then issue token (HttpOnly cookie); silent resume for returning devices.
3. Middleware that resolves token to player on every request.
4. **Milestone:** two phones join; each only ever sees its own identity. Test by trying to tamper with tokens and IDs (must fail).

### Phase 3 — UI shell
1. Top tabs, left context menu, right host panel, responsive layout.
2. Theme CSS variables.
3. **Milestone:** consistent shell in desktop browser and phone browser.

### Phase 4 — Messaging
1. GM compose (all / selected players), send over WebSocket.
2. Player compose (party / selected players / GM), server decides the sender from the token.
3. Player inbox with unread state; history sync on reconnect.
4. GM sees all messages; mute party chat and mute a single player (party thread only).
5. **Milestone:** a private message only reaches its recipients (and the GM).

### Phase 5 — Notes, reference data, CSV import
1. GM notes with visibility settings; private player notes with autosave and export.
2. CSV import with preview; Scriptora list + search with per-player unlocks.
3. Town visited/current tracking, shops view, and bestiary with GM reveal toggles.
4. Race list editor; New Character flow with GM approval.

### Phase 6 — Dice and theme editor
1. Server-side dice (d4-d100) with a shared roll log.
2. GM theme panel with live broadcast.

### Phase 7 — Packaging (desktop and Android host built together, sharing `core`)
1. **Desktop:** Kotlin/JVM control window (Start Host, IP, QR code, approval queue) that opens the GM UI.
2. **Android client:** WebView wrapper loading the host URL, with host entry screen and optional discovery.
3. **Android host (decided: built together with desktop):** the same Ktor server in a foreground service, tested on the 8" tablet.

### Phase 8 — Hardening and polish
1. Security review against section 8; try to break it with a second device.
2. Rate limiting, input limits, error handling, reconnect logic.
3. **Save session to a file** (and reload it later). Nice-to-have, not critical.
4. Playtest at a real session and collect feedback.

---

## 14. Testing Checklist

- [ ] Two+ devices join the same session; each sees only their own messages/private notes.
- [ ] Editing the token/cookie/URL does not expose other players' data.
- [ ] GM-only endpoints reject player tokens.
- [ ] Wrong join code is rejected and rate limited.
- [ ] Messages arrive instantly; reconnect restores missed ones.
- [ ] CSV import handles commas, quotes, bad rows, and re-import.
- [ ] Theme changes appear on all clients.
- [ ] Works on iOS Safari, Android Chrome, desktop browsers.
- [ ] Layout usable on a small phone screen.
- [ ] Text containing `<script>` shows as plain text (no injection).
- [ ] A player cannot read another player's notes, and the GM cannot read player notes.
- [ ] A player cannot see locked Scriptora entries or unvisited towns (check the raw API responses, not just the screen).
- [ ] A muted player cannot post to the party thread but can still receive messages and send private messages to the GM and individual players.
- [ ] A dropped phone resumes as the same character without approval.
- [ ] Dice rolls appear for all 4-6 players and the GM, including d100.

---

## 15. Future Ideas (parking lot)

- Image sharing (maps, handouts) with size limits.
- Initiative tracker, health/status tracker per character.
- Per-player character sheet.
- Inventory/loot tracker (items, money, looting a dead character's corpse).
- Permission setting so players can mark a town visited or move their own character (GM-only for now).
- AP/Endurance tracker: Endurance refills at end of day (GM "End Day" button), AP resets each turn; tap a Scriptora entry to spend its cost.
- Timed/scheduled messages.
- Sound cue/vibration on new GM message.
- Multi-campaign library on the GM side.

---

## 16. Open Questions and Decision Summary

### Still open
None. All planning questions are answered. New questions will be added here as they come up during design.

### Decided (quick reference)
| Topic | Decision |
|---|---|
| Platforms | Desktop and Android host built together; browsers for everyone else; 8" tablet is the reference GM device |
| Tech | Kotlin (Ktor) shared server + JavaScript web UI; SQLite |
| Group size | 4-6 players |
| Security | TLS with self-signed cert (one-time warning accepted), server-side tokens, join code + GM approval |
| Joining | Every join and every new-character request needs GM approval |
| Rejoining | Silent resume on dropped connections; same character until it dies |
| Messages | Players can message party, individuals, or GM; GM sees everything (players are told); GM can mute the party chat or one player's party posting (private messages stay open); no read receipts |
| Notes | GM session notes read-only for players; players keep private notes on the server that the GM cannot read |
| Scriptora | Player sees only what the GM unlocks; unlocks belong to the player and carry to new characters; no memorized/text flag (honor system, the player pays the in-game cost of looking it up) |
| Towns/shops | Towns hidden until visited; visited is party-wide; current town tracked per character; GM-only control for now (built as a permission) |
| Characters | Race list GM-editable (5 now, 12 later); knowledge carries over, physical items do not; no item tracking in v1 |
| Bestiary | Hidden from players until the GM reveals; flat template; trait value 8 = midrange; highest trait = governing trait |
| Dice | d4, d6, d8, d10, d20, d100; player rolls visible to everyone; GM rolls private to the GM console |
| Notifications | No background buzz in browsers for v1 |
| Backup | Save session to a file is enough |
| Pictures | None for now |

---

## 17. Decision Log

| Date | Decision |
|---|---|
| 2026-12-10 | GM dice rolls are private: only GM consoles receive the update, and the player read route leaves them out. Player rolls stay shared. |
| 2026-12-07 | The service worker's reference cache is scoped per person (X-TC-Scope header), so two players sharing one browser cannot read each other's cached Scriptora/bestiary/shops while offline. The cache name bumped to tc-data-v3 to drop older unscoped entries. |
| 2026-12-07 | Reference reading works offline: Scriptora, the bestiary and the shops are warmed after sign-in, cached by the service worker (and in the page's per-person copy), and served when the host is unreachable or slow. Only reads; changes stay disabled offline. |
| 2026-12-07 | Clearing the table and purging kicked players are two separate actions. Clearing ends the session (players, characters, messages, notes, journals, rolls, unlocks) and rotates the join code, keeping theme, races, the condition list and imported reference data; purging removes only revoked players and their material. Both back up the campaign file first. |
| 2026-12-01 | Mute applies to the party chat only; muted players still receive messages and can send private messages (GM sees all). |
| 2026-12-01 | Player notes private (GM cannot read). No memorized/text flag. No read receipts. d100 added; all rolls visible to everyone. 4-6 players. Save-to-file backup is enough. Scope principle: convenience tool, keep it simple. Consistency pass done on the whole file. |
| 2026-12-01 | GM sees all messages (with a visible notice to players); mute table chat and mute single player. No item tracking in v1; knowledge only carries over. GM-only town control, designed as a permission. |
| 2026-12-01 | New-character requests need GM approval. Players can message party/individuals/GM. Scriptora unlocks carry to new characters. Towns visited party-wide; current location per character. |
| 2026-12-01 | Certificate warning accepted. Race list GM-editable (5 now, 12 later). Players save private notes on the server (token identity, no fingerprinting), with autosave, draft cache, export. |
| 2026-12-01 | Scriptora is unlock-only per player. Shops: only visited/current towns. Characters persist until death (New Character button, old one retired). Silent resume on dropped connections. No background notification buzz in browsers for v1. Data model reorganized around campaigns. |
| 2026-12-01 | Desktop and Android host built together; GM may run from an 8" tablet, so GM UI is tablet-first with collapsible side panels. Planning phase only: no design or code yet. |
| 2026-12-01 | Kotlin (Ktor) shared server + JavaScript web UI. GM approves each join. Bestiary hidden from players by default. Bestiary trait value 8 = midrange; highest value = governing trait. AP is per turn, Endurance refills daily. |
| 2026-12-01 | Real CSVs received; section 11 rewritten. Bestiary to be normalized to a flat template before import. |
| 2026-12-01 | Project started. GM = host. Same Wi-Fi. Tabs on top, context menu left, server info right. No images in v1. Security (TLS + server-side tokens) required. |
