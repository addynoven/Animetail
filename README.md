<div align="center">

<a href="https://github.com/addynoven/Animetail/releases/latest">
    <picture>
        <source media="(prefers-color-scheme: dark)" srcset="./.github/assets/icon-dark.png" />
        <source media="(prefers-color-scheme: light)" srcset="./.github/assets/icon.png" />
        <img src="./.github/assets/icon.png" alt="Neon Manga logo" title="Neon Manga logo" width="140"/>
    </picture>
</a>

# Neon Manga

**Read manga and novels, watch anime and series, in one Android app.**
A fork of [Animetail](https://github.com/Animetailapp/Animetail) (itself built on Aniyomi and Mihon) with a simple mode, novel support and a lot of quality-of-life work.

[Download](https://github.com/addynoven/Animetail/releases/latest) · [Releases](https://github.com/addynoven/Animetail/releases) · [Report an issue](https://github.com/addynoven/Animetail/issues) · [License](./LICENSE)

</div>

## Download

1. Open the **[latest release](https://github.com/addynoven/Animetail/releases/latest)**.
2. Under *Assets*, download **`app-arm64-v8a-release.apk`**. It fits almost every phone made in the last several years.
3. Open it. Android asks once to allow installs from your browser.

Not sure which file? `app-universal-release.apk` works everywhere but is about three times bigger. `armeabi-v7a` is for old 32-bit phones, `x86` and `x86_64` are for emulators and Chromebooks. Requires Android 8.0 or higher.

Updates install over the top of the old version and keep your library, as long as you stay on the same release key (all releases from this repo are signed with it).

## What is different here

**Simple and Advanced mode.** A first-run setup asks what you want to read or watch, then shows only that.
- **Simple** is a small, Neko-style app for manga: Library, Feed and Browse, with Popular, Latest and Seasonal rows, and a clean title page.
- **Advanced** is the full app: manga, anime, novels and live TV, every setting, every source.
- Switch any time in Settings, then *Content and mode*. Hiding something never touches your library, history or downloads.

**Sources that set themselves up.** Simple mode installs a working set of extensions for you and keeps them healthy: MangaFire first, then Mangakakalot, then MangaDex, with automatic fallback when one is down. No repository hunting.

**Novels.** Read web and light novels through LNReader-style plugins, with a built-in runtime for them.

**Related titles.** Watch order and recommendations on a title page, from AniList first, then Jikan, Kitsu and MangaUpdates as fallbacks.

**Everything from the upstream apps** is still here, including:
- Anime and video playback (mpv-based player, torrent streaming, thumbnail preview, Cast)
- A configurable manga reader with several viewers and directions
- Tracking with MyAnimeList, AniList, Kitsu, MangaUpdates, Shikimori, Bangumi and Hikka
- Categories, advanced library search, local backups and cloud backup, downloads and local source
- Features from TachiyomiSY, TachiyomiJ2K, Komikku and Animiru (Data Saver, Edit Info, library grouping, double pages, page preload, Discord Rich Presence)
- Neon Manga extras: saved searches, drag-and-drop library sort, Library Update Errors screen, trust-all-extensions, E-Hentai settings, and opt-in power-user toggles

The app ships with no content. Extensions and sources come from third parties.

## Building from source

The release workflow does this for you (see below). To build locally you need JDK 21 and the Android SDK:

```
./gradlew :app:assembleDebug
```

Release builds need a `keystore.properties` file (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Design notes live in [`docs/`](./docs), for example the [mode design](./docs/onboarding-modes-design.md) and [novel plugin runtime](./docs/lnreader-plugin-runtime.md).

## Releasing (maintainers)

Two workflows, and nothing else builds a release:

1. **Weekly Safe Upstream Sync** (`sync-upstream.yml`) merges upstream into `custom`, compile-checks it, and fast-forwards `custom` if the merge is clean. It publishes nothing.
2. **Release** (`release.yml`) runs on pushes to `custom` and publishes a GitHub release only when `versionName` in `app/build.gradle.kts` changed. To ship: bump `versionName` and `versionCode`, push to `custom`. The release is tagged `v<versionName>-custom` and carries every APK. An existing tag is never rebuilt. It can also be run by hand from the Actions tab.

Signing uses four repository secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Contributing

Pull requests are welcome; open an issue first for big changes. See the [code of conduct](./CODE_OF_CONDUCT.md) and [contributing guide](./CONTRIBUTING.md). Upstream projects: [Animetail](https://github.com/Animetailapp/Animetail), [Aniyomi](https://github.com/aniyomiorg/aniyomi), [Mihon](https://github.com/mihonapp/mihon).

The Simple-mode screens are inspired by [Neko](https://github.com/nekomangaorg/Neko) (Apache-2.0); see [NOTICE](./NOTICE).

## Disclaimer

The developers of this application have no affiliation with any content provider, and the app hosts no content.

## License

<pre>
Copyright © 2015 Javier Tomás
Copyright © 2024 Mihon Open Source Project
Copyright © 2024 Aniyomi Open Source Project
Copyright © 2024 The Animetail Open Source Project

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
</pre>
