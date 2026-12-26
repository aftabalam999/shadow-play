# Shadow Play: plan for version 0.1

A pass-the-phone game for 1 to 8 people who know a little English. A short movie line plays,
each player says it the same way (shadowing), the phone gives points, and a scoreboard ends the game.

## Decisions and why

- **Clips stream from YouTube, so the game needs internet.** The owner chose this (24 Dec 2026) to get an
  almost unlimited choice of real movie scenes. It replaces our offline-first default. Nothing is downloaded or kept.
- **YouTube's own embedded player** (IFrame Player API in a WebView). We do not copy video out of YouTube.
- **No server and no shared sheet.** The owner does not want clips or anything else kept outside the phone
  (24 Dec 2026). Clips are a CSV in the app (`app/src/main/assets/clips.csv`); players' own clips and all
  scores stay on the phone. No sign-in, no tracking yet.
- **Android only for now**, plain Kotlin and Compose in one module. The rules (`Game.kt`, `Scoring.kt`,
  `Clips.kt`) have no Android in them, so they can move to a shared module later.
- **The scenes are official clips of well-known films on YouTube** (Movieclips, Disney, Marvel and similar
  channels), 484 scenes from 29 films and 10 series, 7 to 16 seconds each, 2 to 5 sentences. The owner asked for known films and longer lines
  (25 Dec 2026). The app holds only the video id and the start and end time. The films' words are not copied
  into the app; YouTube's own subtitles show them on the video.

## Updates

- Every push to `main` that changes the app is tested, built, signed and published as the newest GitHub
  release (`.github/workflows/release.yml`). The owner chose this over Play internal testing (25 Dec 2026)
  so it works at once, with no store listing.
- The app reads `version.txt` from the newest release when it opens. If it is newer, the home screen shows
  "Update now"; the download goes into an Android install session and Android installs it.
- The signing key is outside the repo (`~/keys/shadow-play/`), and CI reads it from GitHub secrets.

## Scoring

- Movie scenes (no words in the app): the player practises along with the clip, then the clip plays with
  no sound and the player is the voice. The other players give 1 to 5.
- A player's own clip with the words typed in: the phone's speech recogniser listens, and the score is the
  share of the words said in order. It checks words, not accent or pronunciation.

## Not done yet

- Nothing has been tried on a real phone, including speech scoring and the in-app update.
- Hearing your own recording next to the original.
- The Ella look and fonts, anonymous events, device tests, Play listing.

## Script under the video (26 Dec 2026)

- The owner asked for the scene's words as text to read aloud, not only as subtitles on the picture.
- The words are not stored in the app. While a scene is on screen, the phone asks YouTube for that video's English
  subtitles (typed ones first, auto-made otherwise), keeps the part between the scene's start and end in memory,
  and shows it in a box under the video. Nothing is saved on the phone.
- This uses the address YouTube's own Android app uses, which is not a published API. If YouTube changes it, the box
  stays hidden and the subtitles on the video still show. Movie scenes are still judged by the other players.

## The phone gives the points (26 Dec 2026)

- The owner asked that other players no longer rate a turn. The star rating is removed.
- In the silent step the phone listens for the whole scene with its own speech recogniser (started again at every
  pause, pieces joined) and compares what it heard with the scene's words, in order. Said words turn green, missed
  words red, and the share of words said is the points out of 100.
- When the phone cannot listen (no recogniser, microphone refused, or the scene's words did not load) the player can
  try again or go on with no points for that turn. Nobody else rates.
- The recogniser takes the sound channel, which pauses the video, so the silent scene is started again by the page.

