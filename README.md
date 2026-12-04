# Quartz Lore

An audiobook player in the Quartz family. Private by design: the app has no internet permission,
so nothing it knows about you or your books can leave the phone.

## What works now (phase 1)
- Choose a books folder; every folder of audio files becomes a book (Author / Series / Book layouts
  fill in missing details, and an Audiobookshelf `metadata.json` is read when present).
- M4B/M4A chapter marks (QuickTime chapter track or Nero `chpl`) and MP3 ID3 `CHAP` frames; otherwise
  one chapter per file.
- Main screen: Last Listened card (folds away as you scroll), Library / Up Next with sort and
  2-wide, 3-wide or list layouts, Now Playing bar you can swipe away.
- Player: flip the cover for details, chapter scrub bar, previous/next chapter, quick back/forward,
  speed, chapters list, bookmarks.
- Themes: colors pulled from the cover (or custom), drop shadow, background overlay with blur and
  opacity steps.
- Background playback with notification, lock screen, headphone and Bluetooth controls.
- Sleep timer (minutes or end of chapter) with a fade-out and shake to add 5 minutes.
- Share cards (vertical and square) drawn from the book and theme, handed to Android's share sheet.
- 56 achievements (see `docs/achievements.md`), worked out on the phone from a private listening
  log; an unlock banner that shares, and an Achievements tab with progress.

## Later phases
- Audiobookshelf server, stats sync (outside sources and Quartz Reader), casting.

## Building
Open in Android Studio and run. Release builds use `keystore.properties` beside the project when it
exists (never committed), otherwise the debug key.

Open Sans is included under the SIL Open Font License (see `app/src/main/assets/open-sans-license.txt`).
