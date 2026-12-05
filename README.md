# Quartz Lore

An audiobook player in the Quartz family, for phones, folding phones and tablets. Private by design:
the app has no internet permission, so nothing it knows about you or your books can leave the phone.

## Your library

- Choose a books folder, and every folder of audio files becomes a book. Author / Series / Book folders
  fill in missing details, and an Audiobookshelf `metadata.json` is read when there is one.
- M4B and M4A chapter marks and MP3 chapter frames; otherwise one chapter per file.
- Last Listened at the top, then your Library and Up Next, sorted your way, in two or three columns or
  a list. The Now Playing bar can be swiped away.

## Listening

- Flip the cover for the book's details. A chapter scrub bar, previous and next chapter, quick back and
  forward, speed, a chapters list and bookmarks.
- Plays in the background, with the notification, lock screen, headphone and Bluetooth controls.
- A sleep timer, in minutes or to the end of the chapter, that fades out. Shake the phone to add five
  minutes without looking.

## Make it yours

- Each book's colors come from its cover, or set them yourself.
- Drop shadows, and a background picture with blur and opacity steps.
- Share cards, tall or square, drawn from the book and its colors.

## Achievements

56 achievements, worked out on the phone from a private listening log, with a banner when one unlocks
and an Achievements tab that shows your progress. See [docs/achievements.md](docs/achievements.md).

## Read along with Quartz Reader

- Quartz Lore and Quartz Reader find the same book in each other and keep your place in step. When the
  ebook is further along, Lore offers to go there.
- In Quartz Reader, Read-Along plays the audiobook from the page you're on, with Lore's player beside the
  page, and pages that turn with the narration. With a map from [Quartz Calibrator](https://quartz.timcordova.com/calibrator/)
  (a free desktop app), each sentence is highlighted as it's read.
- Everything goes between the two apps on your phone. Only apps signed with the same key can ask Lore
  for anything.

## Privacy

No ads, no analytics, no accounts, and no internet permission at all. Your books, places, bookmarks and
listening history stay on your phone.

## Coming later

- Audiobookshelf servers.
- Listening stats shared with Quartz Reader.

## Building

Open in Android Studio and run. Release builds use `keystore.properties` beside the project when it
exists (never committed), otherwise the debug key. Sign Quartz Lore and Quartz Reader with the same key,
so the two can read along together.

Open Sans is included under the SIL Open Font License (see `app/src/main/assets/open-sans-license.txt`).
