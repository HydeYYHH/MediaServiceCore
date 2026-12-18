# MediaServiceCore

Standalone JVM core library for YouTube and YouTube Music browsing, account sessions, actions, playback resolution, and Cast/Lounge messaging. Originally forked from [yuliskov/MediaServiceCore](https://github.com/yuliskov/MediaServiceCore).

## Overview

- **Sessions & Accounts**: Cookie- and visitor-backed `AccountSession` with generation fencing and delegated brand pages.
- **YouTube Content & Actions**: Home, Explore, Search, Channels, Playlists, Shorts, Posts, Comments, Live Chat, Subscriptions, Watch History, RSS feeds, SponsorBlock, DeArrow, and Return YouTube Dislike.
- **YouTube Music**: `MusicSession` reusing the host's `AccountSession`, `HttpClient`, and `PlaybackSession` for feeds, search, artists, albums, playlists, queues, radio, lyrics, and signed-in libraries.
- **Playback**: Multi-client player extraction, JS signature/throttle challenge resolution, PO token providers, and captions.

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
    implementation("com.github.HydeYYHH:MediaServiceCore:<version>")
}
```

## Build & Test

Requires **JDK 17** or newer:

```sh
./gradlew :common:check
```

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
