# MediaServiceCore

Standalone JVM core library for YouTube and YouTube Music content browsing, account sessions, actions, playback resolution, and Cast/Lounge messaging. Originally forked from [yuliskov/MediaServiceCore](https://github.com/yuliskov/MediaServiceCore).

## Overview

- **Sessions & Accounts**: Cookie- and visitor-backed `AccountSession` with generation fencing, optimistic restoration, and delegated brand pages.
- **YouTube Content & Actions**: Home, Explore, Search, Channels, Playlists, Shorts, Posts, Comments, Live Chat, Subscriptions, Watch History, RSS feeds, SponsorBlock, DeArrow, and Return YouTube Dislike.
- **YouTube Music**: `MusicSession` reusing the host's `AccountSession`, `HttpClient`, and `PlaybackSession` for feeds, search, artists, albums, playlists, queues, radio, lyrics, and signed-in libraries.
- **Playback**: Multi-client player extraction, JS signature/throttle challenge resolution, PO token providers, captions, and muxed VOD floor fallback.

## Installation

Add JitPack to your Gradle repositories:

```kotlin
repositories {
    maven { url = uri("https://jitpack.io") }
}
```

Add the dependency in your module:

```kotlin
dependencies {
    implementation("com.github.HydeYYHH:MediaServiceCore:v1.0.1")
}
```

## Usage

### YouTube Browsing & Playback

```kotlin
val account = AccountSession()
val catalog = CatalogSession(account)
val home = catalog.home().value
val playback = PlaybackSession().load("videoId")
```

### YouTube Music

```kotlin
val music = MusicSession(existingYoutubeAccountSession, http)
val home = music.feed().value
val songs = music.search("Oasis Wonderwall", MusicSearchFilter.SONGS).value
val more = songs?.next?.let(music::next)
val library = music.library(MusicLibrarySection.SONGS)
val track = music.details("bx1Bh8ZvH84").value
val lyrics = track?.let(music::lyrics)
val stream = track?.let { music.playback(it, existingPlaybackSession) }
```

`AccountSession` manages account credentials, generation fences, and origin-bound headers via `WebSession.headers(origin)`. Changes to account or locale invalidate active `MusicCursor` and handle tokens.

## Build & Test

Requires **JDK 17** or newer:

```sh
./gradlew :common:check
```

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
