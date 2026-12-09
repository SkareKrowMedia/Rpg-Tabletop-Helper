# Vendored: 3D dice roller

The throw animation in the Dice section comes from this library. It is copied in whole
rather than fetched at run time, so it works on a table with no internet and from the
APK's own assets.

- Upstream: https://github.com/sarahRosannaBusch/dice — `dice.js` v1.1, 10 Aug 2023
- Licence: MIT, see `LICENSE`
- Files: `dice.js`, `teal.js`, `three.min.js` (three.js r73), `cannon.min.js` (cannon.js)

## Local changes

The sound effect is gone. `playSound` in `dice.js` is an empty function and the clip the
original plays (`assets/nc93322.mp3`) is not shipped, so the table stays quiet.

Colours are settable. `DICE.set_colors(dice, label)` stores the two colours and drops the
cached face materials, so the next throw paints its faces with them. Nothing else in these
files is edited; update by copying the upstream files again and reapplying these changes.

The scripts are classic (not modules) and build on three globals, so they are loaded by
`web/js/dice3d.js` only when the Dice section opens. That file is the only code that talks
to them.
