# Changelog

All notable changes to this project. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

Versions before 0.1.8 were built before this changelog existed.

## [Unreleased]

## [0.1.9] - 2026-12-22

### Added

- **Journeys** tab: the GM posts a goal for the party, with parts (sub-quests), an optional reward line, and a checkbox per part that the GM ticks as the party finishes it. Players see the whole list and how far they have got, in read-only view with live updates. Journeys belong to the campaign and survive a session archive.
- `SECURITY.md`, `CONTRIBUTING.md`, `THIRD-PARTY-NOTICES.md` and this changelog.
- A licence section in the README, and a provenance note for the sample data.

### Changed

- GM dice rolls now stay on the GM console. Players only see player rolls.
- Service-worker shell cache moved to `tc-shell-v20`.
- Android version 0.1.9 (`versionCode` 10).

## [0.1.8] - 2026-12-10

### Added

- Player **Character** tab with a **New character** button. It asks for a name and race, then the
  GM approves it; the old character is retired.

### Changed

- Android version 0.1.8 (`versionCode` 9).
- Service-worker shell cache moved to `tc-shell-v16`.
