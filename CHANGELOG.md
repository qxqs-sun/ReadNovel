# Changelog

All notable changes to ReadNovel are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/), and the project adheres to [Semantic Versioning](https://semver.org/).

## [1.2.4] - 2027-01-02

Replaces the chapter buttons from 1.2.3 with real seamless cross-chapter scrolling: the reader stops exactly where the finger / inertia leaves it.

### Changed

- **Seamless continuous stream (scroll mode)**: the reader loads the current chapter together with its previous / next neighbours (preloaded asynchronously and trimmed to centre ± 1). All loaded chapters are stacked into one tall scroll surface with no gaps and no chapter buttons. Scrolling past the last page of a chapter continues straight into the next chapter's first page; pulling down past the top scrolls straight into the previous chapter's last page. Position never snaps to a page or chapter boundary — a slow drag stops pixel-for-pixel where it was released, and inertia decelerates naturally.
- **Window growth keeps the visual position**: when a neighbouring chapter finishes preloading (above or below), the scroll offset is shifted by the prepended height so the visible text does not move. Explicit jumps (TOC / search / slider / re-layout) still reposition to the requested chapter + page.
- **Inline “上一章 / 下一章” panels removed**: chapter changes are no longer gated behind buttons.
- **Fling / tap glide frame driver**: ReaderPageView now advances its `OverScroller` with its own `postOnAnimation` frame loop instead of relying on a parent ViewGroup to call `computeScroll()`, so inertia and tap-to-glide work reliably inside Compose's AndroidView. Recomposition (clock, battery, page callback) no longer cancels a running fling.
- **Auto scroll stays continuous across chapters**: the frame-driven auto scroll now flows through chapter boundaries without stopping or jumping, and only stops at the end of the whole book (“已读到全书末尾”). Progress, header/footer and bookmarks follow the top-of-viewport location as it moves between chapters.
- Paged mode and the paged cover animation are unchanged.
- Tests: 33 total. Scroll tests were rewritten around the continuous stream: pixel-exact stop with a slow drag, seamless page / chapter crossing, window prepend preserving position, pull-down returning into the previous chapter, and auto scroll running to the end of the book.

## [1.2.3] - 2026-12-30

Makes chapter changes in scroll mode strictly manual and turns scroll-mode auto-turn into a continuous downward auto scroll.

### Changed

- **Manual chapter crossing in scroll mode**: reaching the end of a chapter (drag, fling or upward pull) no longer jumps to the next chapter, and pulling down at the top no longer jumps to the previous chapter. Scrolling past the last page reveals an inline **“下一章”** button panel; pulling down at the top reveals an inline **“上一章”** button panel. Tapping the pill button (or the existing left / right tap zones at the boundary) changes the chapter, with the 320 ms continuous scroll transition still applied. Chapter 1 has no previous panel and the last chapter has no next panel.
- **Auto scroll in scroll mode**: the auto-turn action in scroll mode is now a continuous, frame-by-frame downward scroll (speed = one screen per configured interval, default 15 s) instead of a one-screen step every interval. The menu button reads “自动滚动 / 停止滚动”, the header shows “自动滚动中”, and the bottom accent bar stays lit while active. It pauses while a finger is down or during a chapter transition.
- **Auto scroll stops at the chapter end**: it never crosses into the next chapter automatically. When the end panel is reached it stops and shows “已到本章末尾，点“下一章”继续” (or “已读到全书末尾” on the final chapter), leaving the manual “下一章” button to the reader.
- Paged mode auto-turn, swipe-down bookmarking and the cover animation are unchanged.
- Tests: 33 total (was 32). Scroll tests were rewritten around manual panel buttons, auto scroll now has a flow test that verifies continuous progress plus stopping at the chapter end, and the scroll chapter-transition test uses panels.

## [1.2.2] - 2026-12-30

Makes chapter-to-chapter changes smooth in scroll mode and moves the scroll-mode bookmark gesture to a left swipe.

### Changed

- **Smooth cross-chapter scrolling (scroll mode)**: crossing a chapter boundary no longer snaps to the new chapter. The old chapter's last page keeps sliding up while the next chapter enters from below (forward), or the current chapter is pushed down while the previous chapter's last page enters from above (backward). The transition takes 320 ms with the same ease-out curve as page turns and is triggered by chapter-end pull / fling, chapter-top pull / fling, side tap zones, paged prev/next near boundaries and auto page turn.
- **Scroll-mode bookmark gesture is now swipe left**: a leftward horizontal swipe (about 40 dp) marks a bookmark for the page at the top of the viewport. Right swipes and vertical drags are ignored; only one bookmark per gesture. Paged mode keeps swipe-down bookmarking.
- Touching the screen during a chapter transition snaps it to the final position, and TOC / search / slider jumps and re-layouts still switch immediately without the slide.
- Reader menu hint in scroll mode reads “上下滚动阅读 · 左滑加书签 · 章首下拉回上一章”; the typography sheet note is updated accordingly.
- Tests: 32 total (was 30). Added `scrollModeChapterTransitionsAnimateAcrossChapterBoundaries` and `scrollModeSwipeLeftMarksBookmark`; extended the scroll gesture test with left/right swipe bookmark cases.

## [1.2.1] - 2026-12-29

Fixes the scroll-mode gesture conflict introduced in 1.2.0: pulling down at the top of a chapter added a bookmark, leaving no way to scroll back into the previous chapter.

### Fixed

- **Scroll mode**: pulling down at the top of a chapter no longer marks a bookmark. Pulling past ~56 dp, or flinging down, at the very top jumps to the end of the previous chapter; at the first chapter it shows “已经是第一章”. Only a gesture that starts at the very top may trigger it — dragging back to the top from the middle of a chapter never jumps away, so readers do not lose their place.
- Paged mode keeps swipe-down-to-bookmark unchanged; scroll mode never invokes the bookmark gesture.

### Changed

- Reader menu hint in scroll mode now reads “上下滚动阅读 · 章首下拉回上一章”; the typography sheet note mentions pulling down / fast downward fling to return to the previous chapter.
- Tests: 30 total (renamed / reworked scroll cases: `scrollModePullsDownToPreviousChapterAndPullsPastChapterEnd`, `scrollModePullDownAtTopGoesToPreviousChapterWithoutBookmark`).

## [1.2.0] - 2026-12-29

Turns reading into real continuous scrolling, makes the page-turn direction adjustable, and turns the vertical swipe into a bookmark gesture.

### Added

- **上下滚动阅读 (continuous scroll, new default)**: the chapter is laid out as one tall vertical column; drag to scroll with fling inertia, a slim scroll indicator on the right edge, fixed header (title / battery / clock) and footer (page index / percent). Scrolling past the end of a chapter (pull up or fast fling) loads the next chapter from its top; tapping the side zones glides one screen up/down; tapping the centre still opens the menu. User scrolling updates the reading position, progress saving and the auto-turn countdown exactly like paging did.
- **Cover direction setting**: “排版与主题 → 覆盖方向” switches paged animation between **旧页滑出** (new default: forward = current page slides out to the left revealing the next page; backward = previous page slides in from the left) and **新页覆盖** (forward = next page slides in from the right over the current page; backward = current page slides out to the right). Shadow side and dimming follow the moving layer; the shadow/dim fade out before the final frame so there is no brightness pop.
- **Swipe down marks a bookmark**: in paged mode, swiping down on any page adds a bookmark for the current page (repeating shows “本页已有书签” instead of duplicating or removing); in scroll mode, pulling down at the top of a chapter fires the same gesture. The menu button keeps its add/remove toggle.
- **Auto page turn in scroll mode**: `onNext()` now advances one screen by smooth-scrolling the column, so the existing auto-turn timer works in both modes (paged: one page per interval; scroll: one screen per interval) and still stops at the end of the book.
- **Tests**: 30 total (was 27). `ReaderFlowTest` gained swipe-down-bookmark / vertical-swipe-no-longer-turns-pages, scroll drag + pull-down bookmark, and scroll-mode auto-turn cases; `ReaderPageViewTest` now also drives both animation directions and paged / scroll touch handling with raw `MotionEvent`s.

### Changed

- `ReadingSettings` adds `readingMode` (`"scroll"` default / `"paged"`) and `pageTurnStyle` (`"slide"` default / `"cover"`); older saved settings without these keys pick up the new defaults automatically. Database and backup formats are unchanged.
- Vertical swipes in paged mode no longer turn pages: swipe up is ignored, swipe down marks a bookmark. Horizontal swipes and tap zones are unchanged.
- Reader menu hint is mode-aware (“上下滚动阅读 · 章首下拉加书签” / “点击/左右滑动翻页 · 下滑加书签”); typography sheet now groups 阅读方式 / 翻页动画 / 覆盖方向 / 自动翻页间隔 with an explanatory note.
- README, PHJ110 checklist, technical plan status note and the new `docs/v1.2-实现说明.md` document the behaviour.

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

[1.2.0]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.2.0
[1.2.1]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.2.1
[1.2.2]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.2.2
[1.2.3]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.2.3
[1.2.4]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.2.4
[1.1.1]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.1.1
[1.1.0]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.1.0
[1.0.0]: https://github.com/qxqs-sun/ReadNovel/releases/tag/v1.0.0
