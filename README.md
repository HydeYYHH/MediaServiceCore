## Unofficial Java API for YouTube

### YouTube Music

`MusicSession` uses the host's existing YouTube `AccountSession`, HTTP transport
and playback pipeline. The host owns sign-in, credential storage and playback.

```kotlin
val music = MusicSession(existingYoutubeAccountSession, http)
val home = music.feed().value!!
val songs = music.search("Oasis Wonderwall", MusicSearchFilter.SONGS).value!!
val more = songs.next?.let(music::next)
val library = music.library(MusicLibrarySection.SONGS)
val track = music.details("bx1Bh8ZvH84").value!!
val lyrics = music.lyrics(track)
val playback = music.playback(track, existingPlaybackSession)
```

Supported reads include feeds, search and suggestions, artists, albums, playlists,
queues, radio, lyrics, related content and the signed-in library. Playback selects
audio through the existing YouTube `PlaybackSession`.

`ARTISTS` lists artists in saved music; `SUBSCRIPTIONS` lists subscribed artists.
Preserve returned browse IDs, including library-specific `MPLA` targets.

Account or locale changes invalidate Music handles and cursors; cookie renewal for
the same identity uses the latest shared credentials. Cursors retain their client,
route and account generation. `WebSession.headers(origin)` signs requests for the
exact supported origin. Low-level `loadMusic*` functions accept `RequestContext`.

Run `.\gradlew.bat :common:check` to check the library and standalone Java API.
Optional response tests accept a local corpus via `MSC_MUSIC_REFERENCE_DIR`
(subdirectories: `music_search`, `music_playlist`, `music_artist`, `music_new`,
`music_genres`, `music_charts`, `music_userdata`) and public captures via
`MSC_MUSIC_CAPTURE_DIR` (`home.json`, `search.json`, `songs.json`).
