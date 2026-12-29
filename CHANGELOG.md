# Changelog

All notable changes to ReadNovel are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/), and the project adheres to [Semantic Versioning](https://semver.org/).

## [1.1.1] - 2026-12-29

Polish release for reading ergonomics: smoother page turns, a battery readout in the immersive reader, vertical swipe paging and opening on 书桌.

### Added

- **Battery readout in the reader header**: while reading, the header right side now shows a battery glyph + percentage next to the clock (lightning bolt and accent colour while charging, red at ≤ 15%). Backed by the sticky `ACTION_BATTERY_CHANGED` broadcast (dynamic receiver only — still zero permissions) with a `BatteryManager` fallback; TalkBack announces “电量 N%”.
- **Vertical swipe page turn**: swipe up for the next page, swipe down for the previous page; horizontal swipes keep working. The reader menu hint now reads “点击或滑动翻页 · 中间菜单”.
- **Render regression test**: `ReaderPageViewTest` drives header / battery / auto-turn / cover-animation branches (forward, backward, start / mid / end frames, light & dark palettes).

### Changed

- **Default start page is now 书桌**: the bottom bar order is 书桌 / 书房 / 书柜 and the app opens on 书桌. From an empty desk the guided button jumps to 书房 for importing; back from any other tab returns to 书桌.
- The reader header now measures the clock / battery block first and ellipsises the chapter title into the remaining width, so a long title never overlaps the status text.
- Docs, README and the PHJ110 acceptance checklist updated for v1.1.1.

### Fixed

- **Stiff page-turn animation**: `drawPage` previously filled the whole canvas with the page background via `drawColor` even for the translated (moving) page, so the old page was erased on the first frame and the animation degraded into a page sliding over blank paper. Background filling is now limited to the page's own rectangle, and the cover animation uses a 280 ms ease-out curve (`PathInterpolator(0.22, 0.61, 0.36, 1)`), a soft gradient shadow cast by the moving page edge, and a gradual 14% dim on the page underneath.

### Tests

- 27 tests total (was 25): `ReaderFlowTest` gained `verticalSwipeTurnsPagesForwardAndBack` and now navigates to 书房 first (since the app starts on 书桌); `AppSmokeTest` asserts the 书桌 start page; new `ReaderPageViewTest`.

## [1.1.0] - 2026-12-29

Adds browsing and classification for larger libraries (书桌 / 书柜), renames the library tab to 书房, and brings hands-free reading.

### Added

- **Three-tab navigation**: bottom bar with **书房** (all books, the former library page), **书桌** (recently opened books) and **书柜** (custom shelves). The bar is hidden in the reader, settings and shelf detail pages.
- **书桌 (Desk)**: keeps the last 12 opened books ordered by most recent `lastOpenedAt`; a “继续阅读” card with excerpt, progress and chapter count for the latest book, plus a “最近翻过” grid for the rest; empty states guide the user to 书房.
- **书柜 (Shelves)**: create / rename / delete custom shelves (1–20 characters, case-insensitive unique names); many-to-many book ↔ shelf membership; shelf detail with a “管理《…》” checkbox dialog for adding/removing books; “加入书柜” in every book's `⋮` menu with multi-select and inline shelf creation; a virtual **未分类** view for books not on any shelf; deleting a shelf or a book cascades only memberships, never the other side.
- **自动翻页 (Auto page turn)**: start from the reader menu; header shows “自动翻页 Ns” and a thin countdown bar runs along the bottom edge; interval 3–120 s per page (default 15 s) stored in `ReadingSettings.autoTurnIntervalSec`. The countdown restarts after manual turns / jumps / re-layout, pauses while a chapter is being laid out, and stops on opening the menu, TOC, typography sheet, search, leaving the app, layout errors, or reaching the end of the book.
- **Backup v2**: backups now include `shelves.json` (shelves + member book ids) and set `schemaVersion = 2`; v1 backups still restore. `RestoreReport` reports restored shelves and memberships.
- **Room schema v2**: `shelves(id, name, createdAt)` and `book_shelves(bookId, shelfId)` with cascading foreign keys, plus `MIGRATION_1_2` so upgrades from v1.0.0 keep all data.
- **Tests**: 25 tests total (was 20). New: `MigrationTest`, `ShelfRepositoryTest` (CRUD, validation, cascades, backup round-trip), `ShelfFlowTest` (Compose end-to-end for 书桌 / 书柜), auto-turn case in `ReaderFlowTest`, extended `AppSmokeTest` for tab navigation.

### Changed

- The default start page and top bar are now titled **书房**; empty-state wording updated (“不申请任何权限 · 只读取你主动选择或分享的文件”).
- Reader menu bottom actions reorganised: `搜索本书`, `排版与主题`, `自动翻页`; page info and “全书 %” share one row; typography sheet gained “自动翻页间隔”.
- Settings backup descriptions mention shelves; permission row reads “不声明任何权限”; version row reads `ReadNovel 1.1.0`.
- README, PHJ110 acceptance checklist and implementation notes updated for v1.1.0.

### Fixed

- Worked around a Compose infinite-measure hang when an `OutlinedTextField` with `fillMaxWidth()` is placed inside an `AlertDialog`; dialog text fields now use a fixed width.

### Known limitations

- Still not physically verified on an OPPO A58x (PHJ110); real-device pacing of auto page turn and the new pages need the acceptance checklist run.
- Highlights / annotations / notes export, TTS listening, PDF / CBZ, vertical scrolling, custom theme colours, FTS index, statistics, MOBI / AZW3 / FB2 and sync remain future work.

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

[1.1.1]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.1.1
[1.1.0]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.1.0
[1.0.0]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.0.0
