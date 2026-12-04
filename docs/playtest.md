# Phase F: real-device playtest

The last unchecked phase in the plan: the tablet hosts on the real Fire HD 8, two phones join over
the table's Wi-Fi, and one full session is played - messages, notes, dice, a screen-off stretch -
then the tablet leaves and joins as a player.

Written for Windows Git Bash on this machine: `adb` lives in
`$HOME/AppData/Local/Android/Sdk/platform-tools`, and native Windows tools need
`export MSYS2_ARG_CONV_EXCL='*'` before any argument that holds an Android path
(`/sdcard/...`). Never set that for the smoke test or `curl`.

**Status:** not run yet. Record the outcome in [Results](#results).

## Kit

- Fire HD 8 (the host).
- Two phones (the players). The same APK on both, or the second player in a plain browser.
- One Wi-Fi network shared by all three devices, with the laptop on it for `adb`.
- Charging cables: a whole session with the screen off still burns battery.

## Before play

1. Plug in the tablet and both phones, allow USB debugging on each, and list them:

   ```bash
   adb devices -l
   ```

   Write the serials down; every command below uses `-s <serial>`.

2. Build the APK once and install it on each device:

   ```bash
   ./gradlew :android:assembleDebug
   adb -s <tablet-serial> install -r android/build/outputs/apk/debug/android-debug.apk
   adb -s <phone-a-serial> install -r android/build/outputs/apk/debug/android-debug.apk
   adb -s <phone-b-serial> install -r android/build/outputs/apk/debug/android-debug.apk
   ```

3. Start a clean campaign on the tablet (this deletes the old campaign and its GM token):

   ```bash
   adb -s <tablet-serial> shell pm clear com.tablecompanion.android
   ```

4. Start capturing logs, one file per device, and leave them running for the whole session:

   ```bash
   adb -s <tablet-serial> logcat -c
   adb -s <tablet-serial> logcat -v threadtime > tablet.log &
   adb -s <phone-a-serial> logcat -c
   adb -s <phone-a-serial> logcat -v threadtime > phone-a.log &
   adb -s <phone-b-serial> logcat -c
   adb -s <phone-b-serial> logcat -v threadtime > phone-b.log &
   ```

   A phone that joins from a browser has no logcat output of its own: screenshot it instead (see
   below) and keep the tablet's log.

## The playtest, in order

Tick each step. When something fails, capture it with [Capturing a failure](#capturing-a-failure)
and write it down in **Results**.

- [ ] **1. Start hosting.** On the tablet, **Start hosting**. The status shows the join URL, a
      six-character join code and the GM console link, and the notification appears.
- [ ] **2. Phone A joins.** Enter the address, accept the certificate dialog once, then enter the
      code, name, character and race. The join code is case-sensitive.
- [ ] **3. Approve.** The tablet's right panel lists the pending request; approve it. Phone A lands
      on **Messages**.
- [ ] **4. Phone B joins** the same way and is approved.
- [ ] **5. Messages.** Phone A posts to the party, the GM answers from the console, phone B
      whispers. Each device sees exactly what the README promises.
- [ ] **6. Notes.** The GM posts session notes for everyone and a private note to phone A; phone A
      writes in **My Notes** and exports the Markdown file.
- [ ] **7. Dice.** The GM and both phones roll; every roll shows in the shared log on all three.
- [ ] **8. Screen off.** Turn the tablet's screen off and leave it for 10 minutes, sending a
      message and a dice roll from phone A meanwhile. The tablet must still answer when the screen
      comes back on, the notification still there.
- [ ] **9. Lock and Wi-Fi.** Lock and unlock the tablet, then toggle Wi-Fi off and on on phone A.
      Both devices should recover without a re-approval.
- [ ] **10. Leave session.** On phone A, **Leave session**, then join again under a new player
      name. The join code is asked again and the GM approves the new player; the first player's
      notes and history are gone from that phone.
- [ ] **11. Silent rejoin.** Close phone B's app and open it again: it reconnects as the same
      character with no join code and no approval.
- [ ] **12. The tablet as a player.** Stop hosting on the tablet, host on phone A instead, and
      join from the tablet. The GM console and the pinning behave the same from the tablet.

## Failure drills

Run these after the happy path. Each one must produce a clear message on the join screen - with
the technical detail and a **Try again** button - never a blank page. Capture the message and the
log line for each.

- [ ] **Host not started.** Stop hosting on the tablet, then on phone A enter its address. Expect
      *"Nothing is hosting at that address. Has your GM tapped Start hosting?"* with
      `Detail: net::ERR_CONNECTION_REFUSED`.
- [ ] **Wrong address.** Enter an address nothing answers on, for example
      `https://10.255.255.1:8443`. Expect *"That address did not answer..."* and **Try again**,
      which starts over once the address is corrected.
- [ ] **`http://` typed.** Enter `http://<tablet-ip>:8443`. Expect *"The address must start with
      https://, not http://."* (Android blocks cleartext, so the page never loads).
- [ ] **Certificate cannot be read.** Join an address that answers on 8443 but is not the host, for
      example another device's `https` server. Expect *"The certificate from ... could not be
      read..."* and a stopped page.
- [ ] **Changed certificate.** Clear the tablet's data to force a new certificate
      (`adb -s <tablet-serial> shell pm clear com.tablecompanion.android`), start hosting on the
      same address, and join from phone A. Expect the **"The certificate changed"** dialog with
      both fingerprints, and the page blocked until **Trust the new certificate** is tapped. This
      resets the campaign, so run it last.

## Capturing a failure

```bash
# What the app logged: host errors and every join failure use the TableCompanion tag.
grep -n 'TableCompanion' tablet.log phone-a.log phone-b.log

# WebView page errors and console messages.
grep -nE 'chromium|INFO:CONSOLE' phone-a.log

# A crash, with the stack.
grep -nA 40 'FATAL EXCEPTION' tablet.log phone-a.log phone-b.log

# What is on the screen right now.
adb -s <serial> exec-out screencap -p > failure.png
```

Save the campaign database and GM token while the failure is fresh (`run-as` reads the app's
private folder without root):

```bash
adb -s <tablet-serial> shell run-as com.tablecompanion.android ls -l files/host
adb -s <tablet-serial> exec-out run-as com.tablecompanion.android cat files/host/campaign.db > tablet-campaign.db
adb -s <tablet-serial> exec-out run-as com.tablecompanion.android cat files/host/gm-token.txt > tablet-gm-token.txt
```

Check the `.db` size afterwards (`ls -l tablet-campaign.db`). If it looks truncated, take a backup
from the GM console instead (**Setup -> Save a backup copy**) and copy that file across.

## Results

| Step | Pass/fail | What happened | Files |
|---|---|---|---|
| 1-4 host and both joins | | | |
| 5 messages | | | |
| 6 notes | | | |
| 7 dice | | | |
| 8 screen off, 10 minutes | | | |
| 9 lock and Wi-Fi toggle | | | |
| 10 leave and rejoin as a new player | | | |
| 11 silent rejoin | | | |
| 12 tablet joins another host | | | |
| Host not started | | | |
| Wrong address | | | |
| `http://` typed | | | |
| Certificate cannot be read | | | |
| Changed certificate | | | |
