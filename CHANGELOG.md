# Changelog

All notable changes to ReadNovel are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/), and the project adheres to [Semantic Versioning](https://semver.org/).

## [1.0.0] - 2026-12-28

First public release: a pure, offline, local-first reader for Android 8.0+ (primarily validated against the design for OPPO A58x / Android 13).

### Added

- **Import**: multi-file picker, folder import, share / open-with intents; magic-byte format detection; duplicate detection; atomic private-directory import with readable error messages.
- **Formats**: TXT (UTF-8 / UTF-16LE / UTF-16BE / GB18030 auto-detection, chapter regex, synthetic section fallback, long-line splitting) and reflowable EPUB 2/3 (OPF, spine, nav/NCX, cover, images, safe CSS subset, DRM rejection, zip-bomb and path-traversal guards).
- **Library**: grid and list views; extracted or generated covers; sort by recent / added / title / author; filter by all / reading / unread / finished; delete with cascade; placeholder books for backup-only entries.
- **Reader**: custom StaticLayout pagination; cover-page slide animation or no animation; tap zones and horizontal swipe; immersive full screen; header / footer with page, chapter and book progress; table of contents; progress slider; bookmarks; auto-saved reading position.
- **Typography**: font size, line height, paragraph spacing, first-line indent, side margins, five built-in themes, custom TTF/OTF font import, in-app brightness, warm overlay.
- **Search**: in-book full-text search (case-insensitive), jump to hit with in-page highlight.
- **Backup**: export / restore a documented ZIP + JSON bundle (books metadata, progress, bookmarks, reading settings); no book files included; untracked books become placeholders until re-imported.
- **Purity**: zero permissions in the release manifest and APK; no INTERNET permission; no ads, accounts, analytics, crash reporting, or GMS; system backup disabled; `verifyPureRelease` Gradle gate enforcing permissions, queries, exported components, dependencies, native libraries and size budget.
- **Tests**: 20 JVM / Robolectric tests, including end-to-end Compose flows for reading, TOC, page turns, search, bookmarks and typography persistence.

### Known limitations

- Not yet physically verified on an OPPO A58x (PHJ110); performance targets for that device remain to be measured (see `docs/PHJ110-验收清单.md`).
- Highlights / annotations / notes export, TTS listening, PDF, CBZ, vertical scrolling, custom shelves, custom theme colours, FTS index, MOBI / AZW3 / FB2 and sync are scheduled for v1.1 / v1.2.
- EPUB table layout is linearized, ruby annotations are omitted, in-body hyperlinks are inactive, and nested TOC levels are flattened in v1.0.
- TXT Big5 encoding and manual chapter-rule editing are not exposed in the v1.0 UI.

[1.0.0]: https://github.com/your-org/readnovel/releases/tag/v1.0.0
