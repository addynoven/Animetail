<div align="center">

<a href="https://github.com/addynoven/Animetail/releases/latest">
    <picture>
        <source media="(prefers-color-scheme: dark)" srcset="./.github/assets/icon-dark.png" />
        <source media="(prefers-color-scheme: light)" srcset="./.github/assets/icon.png" />
        <img src="./.github/assets/icon.png" alt="Neon Manga logo" title="Neon Manga logo" width="140"/>
    </picture>
</a>

# Neon Manga

### Custom Animetail fork with TachiyomiSY / Komikku features.
Discover, read, and watch manga, anime, and series on Android — combining Animetail with SY, Komikku, and J2K power-user tools.

[Releases](https://github.com/addynoven/Animetail/releases) · [Release builds](https://github.com/addynoven/Animetail/actions/workflows/release.yml) · [Upstream sync](https://github.com/addynoven/Animetail/actions/workflows/sync-upstream.yml) · [Apache-2.0 License](/LICENSE)

## Download

**[Download Latest APK (`v0.22.0.0-custom`)](https://github.com/addynoven/Animetail/releases/latest)** · [Upstream Releases](https://github.com/Animetailapp/Animetail/releases)

*Requires Android 8.0 or higher.*

**Which file?** Open the [latest release](https://github.com/addynoven/Animetail/releases/latest) and download an APK from *Assets*: `app-arm64-v8a-release.apk` for almost every modern phone, `app-universal-release.apk` if unsure, `armeabi-v7a` for old 32-bit phones, `x86`/`x86_64` for emulators and Chromebooks. Android will ask you to allow installs from your browser the first time.

## Releasing (maintainers)

Two workflows, nothing else builds a release:

1. **Weekly Safe Upstream Sync** (`sync-upstream.yml`): merges upstream into `custom`, compile-checks it, and fast-forwards `custom` if clean. No release.
2. **Release** (`release.yml`): runs on push to `custom`, and publishes a GitHub release only when `versionName` in `app/build.gradle.kts` changed. To ship: bump `versionName` (and `versionCode`), push to `custom`. The release is tagged `v<versionName>-custom` and carries all APKs. An existing tag is never rebuilt.

Signing needs four repository secrets (Settings, Secrets and variables, Actions): `KEYSTORE_BASE64` (`base64 -w0 your.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Use the same key as earlier releases so updates install over each other.

## Features

<div align="left">

Features include:
* Animetail:
    * Multimedia Home Feed with Movies, Series, Anime, and Manga recommendations
    * Hero Media Carousel with auto-scrolling (4s), indicator dots, and TMDB/AniList trends integration
    * Direct launch from "Continue watching & reading" cards with exact progress formatting
    * Real tracking scores (MAL/AniList/TMDB) and rating badges on media items
    * Support for Cast functionality
    * Support themes monet
    * Android tv compatibility (only banner)
    * Optimized Discord Rich Presence for Manga and Anime, no external API.

* Kuukiyomi:
    * Torrent support(Needs right extensions) (@Diegopyl1209)
    * Custom Theme support
    * resmush.it(Data Saver Provider)
    * Group by tags in library
    * Discord Rich Presence for Manga
* Aniyomi:
    * Watching videos
    * View images
    * Torrent streaming support
    * Support for thumbnail preview when seeking in player
    * Embedded HTTP server for extensions
    * Local reading/watching of downloaded content
    * A configurable reader with multiple viewers, reading directions and other settings.
    * A configurable player built on mpv-android with multiple options and settings
    * Tracker support: [MyAnimeList](https://myanimelist.net/), [AniList](https://anilist.co/), [Kitsu](https://kitsu.app/), [MangaUpdates](https://mangaupdates.com), [Shikimori](https://shikimori.one), [Bangumi](https://bgm.tv/), and [Hikka](https://hikka.io/)
    * Categories to organize your library
    * Light and dark themes
    * Create backups locally to read/watch offline or to your desired cloud service
* Mihon:
    * Advanced library search supporting logical/comparison operators, field-specific prefixes, and nested expressions
    * Vertical chapter navigator for long strip mode with customizable height and reader settings
    * Resumable image downloads
    * Split extension lists support with `index.pb` format
* Other fork features:
    * TachiyomiSY:
        * Data Saver
        * Edit Info
        * Library Grouping
        * Double Pages
    * Animiru:
        * Discord Rich Presence
    * TachiyomiJ2K:
        * Page Preload
    * Komikku:
        * Repository visibility toggle, icon support, and name display
* Neon Manga:
    * Saved searches inside the Filter modal (with Update / Add to feed / Delete)
    * Manga sources in Browse Feed & bulk selection in Browse
    * Clean Title button in Edit Info, Merge Entries, and AniList Recommendations
    * Custom drag-and-drop library sort & Library Update Errors screen
    * Batch "Trust all untrusted extensions" & default anime/manga extension stores
    * Built-in E-Hentai & ExHentai sources + **Settings → E-Hentai**
    * Opt-in **Settings → Power-user** toggles (collapsible categories, launcher shortcuts, Recents tab, Browse fast scroller)

</div>

## Contributing

[Code of conduct](./CODE_OF_CONDUCT.md) · [Contributing guide](./CONTRIBUTING.md)

Pull requests are welcome. For major changes, please open an issue first to discuss what you would like to change.

Before reporting a new issue, take a look at the [FAQ](https://aniyomi.org/docs/faq/general), the [changelog](https://aniyomi.org/changelogs/) and the already opened [issues](https://github.com/Animetailapp/animetail/issues); if you got any questions, join our [Discord server](https://discord.gg/F32UjdJZrR).

### Repositories

[![aniyomiorg/aniyomi-website - GitHub](https://github-readme-stats.vercel.app/api/pin/?username=aniyomiorg&repo=aniyomi-website&bg_color=161B22&text_color=c9d1d9&title_color=818cf8&icon_color=818cf8&border_radius=8&hide_border=true&description_lines_count=2)](https://github.com/aniyomiorg/aniyomi-website/)
[![aniyomiorg/aniyomi-mpv-lib - GitHub](https://github-readme-stats.vercel.app/api/pin/?username=aniyomiorg&repo=aniyomi-mpv-lib&bg_color=161B22&text_color=c9d1d9&title_color=818cf8&icon_color=818cf8&border_radius=8&hide_border=true&description_lines_count=2)](https://github.com/aniyomiorg/aniyomi-mpv-lib/)

### Credits

Thank you to all the people who have contributed!

<a href="https://github.com/Animetailapp/Animetail/graphs/contributors">
    <img src="https://contrib.rocks/image?repo=Animetailapp/Animetail" alt="Animetail app contributors" title="Animetail app contributors" width="800"/>
</a>

### Disclaimer

The developer(s) of this application does not have any affiliation with the content providers available, and this application hosts zero content.

### License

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

</div>
