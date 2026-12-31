# NovelReader: agreed design

- Native Android, dark mode only, for reading novels (EPUB). No highlights, notes, search, TTS or OPDS.
- App name Nocturne; icon is the cat peeking over a book (`mockups/nocturne-icon.png`).
- Theme: lavender on near-black indigo, with subtle cat details. Colors are in `Theme.kt`.
- Library: two-column cover grid with "Add book".
- Book page: cover header, description (from the EPUB, or typed by the reader), 100 chapters per page with a right-aligned pager that sticks to the top, Resume / Start reading.
- Reading: scroll down within a chapter. Pulling past the end (130 dp, starting at the end) opens the next chapter; pulling down at the top opens the previous one at its end. Sideways swipes do nothing. Long-press a line to hide it.
- Numbered chapter headings are redrawn when a page loads; the EPUB file is not changed.
- Bottom bar shows progress within the chapter. Tap the middle of the page: title, Previous / Next chapter (the page slides sideways), Chapters (back to the book page), text size.
- Reopens at the last position.
- Mockups: `mockups/theme-cat3.png`, `book-page-v2.png`, `reader-panel.png`, `chapter-head.png` (A chosen), `swipe-page.gif` (slide first).

## Implementation

Kotlin, Jetpack Compose, Readium 3.4.0. The library is a JSON file in app storage.

Build: `JAVA_HOME` = JDK 17, then `./gradlew assembleRelease`.
APK (what Hatch serves): `app/build/outputs/apk/release/app-release.apk`.

`books/` holds local test EPUBs and is ignored by git.

## 1.2

- Bottom bar (cat-ear icons): Home, History, Settings. History lists recently read books; Settings has text size and the version.
- Library: long-press to select, then Move to top, Edit (one book) or Delete. Sort by recently read, title, date added or my order.
- Opening or sharing an EPUB from another app adds it.
- Hidden lines are stored per book and applied while loading; the EPUB is not changed.

## 1.3

- Home: continue reading, category tabs, search, grid or list view.
- Book page: chapters are marked read near their end or when you move on; long-press to mark; go to chapter; newest or oldest first.
- Reader: font, line spacing, margins, text size, keep screen on; tap a picture to zoom.
- History: time per chapter (idle time over 2 minutes isn't counted), 7-day totals.
- Backup and restore: a zip, with or without the book files. Restoring only adds.
- Merge: writes a new EPUB with each part under `pN/`; the parts are hidden until split.

## 1.4

- Short movements (about 220 ms, preview in `mockups/anim-*.gif`): tab cross-fade, screens sliding, list items gliding, selection bar and tick, reader menus sliding, press shrink, chapter pages sliding sideways. Scrolling and text are left alone.

## 1.5

- Line icons (`Icons.kt`) replace symbol characters. Menus and the category dialog mark the choice with a paw; selected books and chapters use a tick (`mockups/icons.png`, option B).

## 1.6

- No progress bar while reading; it is in the reader panel only.
- Any number of books can be merged, including existing series (flattened into their original books).
- Readium's own page turns are off in scroll mode (`disablePageTurnsWhileScrolling`): a short scroll drifting sideways turned back a chapter.

## 1.7

- Sign in with Google (Settings, Account). Permission is `drive.file` only; files live in a `Nocturne` folder in the reader's Drive.
- Per book: `<id>.epub`, `<id>.json` (title, chapter titles, hidden lines, series parts), `<id>.png`. Plus `progress.json` (place and read marks per book, and books taken off Drive).
- Books upload automatically by default. Cloud-only books are mixed into Home under All; tap to download, long-press to remove from Drive.
- The later reading wins for the place. Read marks are a three-way merge against what was last agreed.
- A merged series replaces its parts in Drive, and can't be split on a device that downloaded it.
- Reading history does not sync.
- Google Cloud needs: Drive API on, and an Android OAuth client for `com.novelreader.app` with the debug key's SHA-1.

## PC upload page

- `pc/server.py` (localhost:8766 only) and `pc/page.html`; desktop shortcut "Nocturne upload". Closes itself 10 minutes after the page is closed.
- Writes the same three Drive files as the app. Merging is the app's `Series.kt`, built with `gradlew :pc:lib`.
- Desktop OAuth client file and token are in `%LOCALAPPDATA%\NocturnePC`, outside the project.

## 1.8

- The PC page has a Library tab: edit title, author, description and cover of any book in Drive, or remove it.
- Edits sync both ways. `details.json` on the phone records what both sides last had; if both changed, Drive wins. The PC writes `edited` into a book's json.
- Download percentage: Drive is asked for uncompressed replies, so the size is known.
- The Add books list shows each file's cover and a collapsible description; a merge shows its first file's.

## 1.8.2

- A download shows "Starting…" with a sliding bar, then the percentage, then "Finishing…". Measured: Drive sends the first byte 4–6 s after being asked, and 10 MB then arrives in under half a second.

## 1.9

- The PC page matches each dropped book with one in Drive by similar title (threshold 0.86), then compares chapter numbers. "Not this book" unmatches.
- New chapters are appended (`pc/src/Append.kt`) without renaming anything already there, under the same id; `json` gets `content`, `updated`.
- The phone refetches a book whose file was updated, keeping place and read marks. A phone-made series keeps its parts; splitting it drops the added chapters from the originals (Drive still has them).
- A file can be added to a Drive book picked by hand. A heading far out of order that doesn't start a new count is ignored.

## 1.10

- A dim 3 dp line with the cat and the chapter percentage sits above the text (`ChapterBar`, `mockups/top-bar-bc.png`, `scrub.png`); tap or drag it to move through the chapter. This replaces the 1.6 rule of no bar while reading.
- The cat on the progress bars is rounder, with a nose (`mockups/cat-icons.png`, option 1).
- One vibration tick when a pull passes the point where letting go changes chapter.
- "Chapters" in the reader opens the list as a sheet over the page (`mockups/chapter-sheet.png`).
- Home has messages for an empty library and a search with no results (`mockups/empty-states.png`).

## 1.11

- "Arrange books…" in the sort menu opens a panel to drag books into order, with category tabs and search (`mockups/reorder-filter.png`). Moving a book switches Home to My order. No undo.
- Launcher icon: lavender moon, softer indigo, rounded ears and a nose (`mockups/icon-refresh.png`, B).
