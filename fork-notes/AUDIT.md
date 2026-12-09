# Fork audit (stage 1)

Baseline: upstream `NuvioMedia/NuvioTV` `dev` at `9ba270d60` (versionName 1.2.0-beta.5, versionCode 1084), audited 2026-12-05.
Unofficial, independent fork. GPL-3.0, upstream attribution kept.

## Shape of the code
- One app module (`:app`) plus `:baselineprofile` and an optional `:ffmpeg-decoder-downmix`. 1,122 Kotlin files, ~310k lines.
- Kotlin 2.3, AGP 8.13, Gradle 8.13, JDK 17, compile/target SDK 36, min SDK 24. Compose + `androidx.tv.material3`, Hilt, Retrofit/Moshi + kotlinx.serialization, Coil 3, Media3 1.8 (ExoPlayer) plus libmpv as a second engine.
- Flavors: `full` (sideload: plugins, in-app updates) and `playstore`. Optional native Dolby Vision 7->8.1 bridge (`DOVI_NATIVE_ENABLED`, needs NDK 29 + CMake; off in our config).
- Storage: Jetpack DataStore everywhere (no Room). Per-profile stores via `ProfileDataStoreFactory`.
- Backend: Nuvio's own Supabase (`NUVIO_SUPABASE_URL`) for accounts, cloud sync of profiles/addons/library/progress, avatars. Optional.
- Upstream is very active: 933 commits in the last 30 days. Merging upstream into a deep redesign will conflict; plan accordingly.

Lines per area (largest first): player 76k, settings 31k, home 19k, detail 16k, repositories 14k, shared components 13k, local storage 10k, collections 10k, core/player 9k, Simkl 8k, local config web servers 7.6k, Plex/Jellyfin/Emby 7.4k, sync 6k, usenet 5k, MDBList 4.8k, addon UI 4.7k, stream picker 4.4k.

## What it does today
Home (3 layouts: Classic / Grid / Modern, 13 accent themes), Search, Discover, Library, Calendar, Collections/folders, Details, Cast, stream picker, player (ExoPlayer + mpv fallback, subtitles, audio tracks, skip intro via IntroDB/AniSkip, next-episode prompt, AFR, DV handling), addon manager, local JS "plugins" (scrapers), debrid (RealDebrid, Premiumize, TorBox), usenet, Plex/Jellyfin/Emby servers, Trakt / Simkl / MDBList, watch party, profiles (max 6, PIN lock), QR sign-in, many phone-side config web pages served from the TV.

## Addon compatibility contract (must not break)
Stremio addon protocol over HTTP GET, JSON:
- `manifest.json`: id, name, version, resources (string or object with `types`/`idPrefixes`), types, idPrefixes, catalogs (type, id, name, extra, extraSupported/Required, pageSize), behaviorHints (configurable, configurationRequired), addon signature config.
- `/catalog/{type}/{id}[/{extra}].json` -> `metas[]` (search, genre, skip paging via `extra`).
- `/meta/{type}/{id}.json` -> `meta` with `videos[]` for series (`id` = `tt..:season:episode`).
- `/stream/{type}/{id}.json` -> `streams[]`: url, infoHash+fileIdx, ytId, externalUrl, nzbUrl, behaviorHints (bingeGroup, proxyHeaders, notWebReady, filename, videoSize, videoHash), subtitles, plus Nuvio's `clientResolve` extension.
- `/subtitles/{type}/{id}.json`.
- Configured addons are just different base URLs; `configurable` addons open `/configure`.
Where it lives: `data/remote/api/AddonApi.kt`, `data/remote/dto/*`, `data/repository/{Addon,Catalog,Meta,Stream,Subtitle}RepositoryImpl.kt`.

Unified catalog today: streams are already merged across all addons by content id (`StreamRepositoryImpl.getStreamsFromAllAddons`), and meta is resolved by idPrefix priority (`MetaRepositoryImpl.prioritizedMetaCandidates`). What is missing is cross-addon dedupe of catalog items for Home/Search (only per-catalog `distinctBy { id }`), and a canonical identity for titles that arrive with different id schemes (tt / tmdb: / kitsu:). Match key: IMDb id first, then TMDB id + type; episodes by (show id, season, episode); never by title.

## Keep / rework / replace
Keep (as is): addon protocol layer and repositories, stream merge and ranking, debrid/torrent/usenet resolution, player engine plumbing (Media3 + mpv, DV, AFR, codec fallbacks, data sources), per-profile DataStores, Trakt/Simkl clients, TMDB enrichment, IntroDB skip markers, image pipeline (Coil 3).
Rework: profiles UI (model is fine), stream picker (data fine, presentation new), details, player controls/overlays (keep `PlayerRuntimeController*`, replace `PlayerScreen.kt` 4.8k-line UI), settings (31k lines; collapse into a much smaller "simple + advanced" structure), addon manager -> addon store, onboarding (today it is only a QR sign-in flag).
Replace: navigation shell (sidebar drawer with 15-attempt focus recovery in `MainActivity`, 436 hand-made FocusRequesters, 99 BackHandlers -> one focus/back model), the three Home layouts and 13 accent themes (-> one editorial Home + artwork-driven color), theme tokens.
Remove or hide (scope: movies + TV only): watch party, calendar as a top-level screen, media-server integrations and usenet stay in code but out of the default UI; decide per item during the spec.

New: local journal (diary, ratings for film/episode/season/show, watchlist, favorites, stats) per profile; rating prompts; Letterboxd/Serializd import; unified catalog dedupe; addon store.

## Kineo (earlier attempt, `Desktop/NuvioTV`, private repo `ammarahmeddevv/Kineo`) as reference
Reusable ideas: `SinkWriteQueue` (durable outbox, latest-write-wins per slot, backoff, auth circuit breaker), `DiaryService` + rating prompt host, `SourceMemory` (remembered source per release), 12 s start watchdog + codec failover, audio-language chooser, Home perf findings (avoid `saveLayer` alpha; scrim instead).
Not reusable: `LetterboxdWebClient` and `SerializdWebClient` sign in with the user's password and call the sites' private/website endpoints. That is ruled out.

## Letterboxd and Serializd: what is legitimately possible
Letterboxd
- Official API exists (OAuth2 authorization-code, write scopes) but access is by email request only, no guarantee, and they state they do not grant it for private/personal projects. A public, free app may apply; approval is out of our hands.
- Legit today: (1) import the official data export ZIP (diary.csv, ratings.csv, watched.csv, watchlist.csv, reviews.csv); (2) read the member's public RSS feed (`letterboxd.com/<user>/rss/`, latest 50 diary entries) to pick up new logs made elsewhere; (3) export our journal as a CSV in Letterboxd's import format for the user to upload at letterboxd.com/import.
- Not possible without approval: automatic push of ratings/watches.
Serializd
- No official API, no data export (as of Aug 2026). Only official way in: its Trakt importer (serializd.com/trakt) and TV Time importer.
- Legit route: journal -> Trakt (official API, already in the app) -> Serializd's Trakt importer, which the user re-runs; it only adds what is missing. Inbound from Serializd: not possible.
Rule in the app: every external status is shown as what it really is (Imported on <date>, Exported, Waiting for you to upload, Connected via Trakt), never "Synced" unless an API confirmed the write.

## Baseline verified (2026-12-05)
- `./gradlew :app:assembleFullDebug` on a clean checkout: BUILD SUCCESSFUL (8m 42s cold, 1,644 upstream compiler warnings). Needs only local config: `sdk.dir`, a signing keystore (`NUVIO_RELEASE_STORE_FILE`, a local dev key outside the repo), `TMDB_API_KEY`.
- Windows build notes: write `sdk.dir` with forward slashes; set `TMP`/`TEMP` to a short path (`C:\Android\tmp`) or Gradle fails with "Unable to establish loopback connection".
- Debug builds of upstream use app id `com.nuviodebug.com`, which collides with the Kineo install. The baseline was installed as `com.nuviodebug.baseline` via a temporary, reverted one-line change.
- Target device: TCL Smart TV Pro, Android 14, 32-bit ARM only (armeabi-v7a), 2.7 GB RAM (~1 GB available), 4K panel with a 1920x1080 UI. Performance budget must be set for this class of device.
- On the TV: first run = Nuvio account QR screen, then an "Essential / Advanced" choice, then Home (Cinemeta catalogs only: "Popular - Movie", "Popular - Series", "New - Movie"). Detail with no stream addon installed shows a dead "Playback unavailable" button with no explanation or path to fix. Back from Detail restores focus to the same poster. Screenshots in `.shots/baseline/` (untracked).

## Performance against spec 5.4 (2026-12-09, debug build, TCL TV)
- Cold start to the first frame (profile picker): 0.8–1.1 s (`am start -W` TotalTime, 3 runs). Warm start: 0.09–0.16 s.
- Profile picked to Home ready (`HomeGate RELEASE` in logcat): 0.58 s, first Home frame about 0.15 s later. Cold start to Home, not counting the user's choice, is about 2 s against a 3 s budget.
- 24 D-pad moves along two Home rows: no frame reported by JankStats (its threshold is about twice the frame time, so ~33 ms). The only slow frames were 104 ms and 77 ms during the switch from the profile picker to Home.
- A release build with the baseline profile should be faster than these debug numbers.
