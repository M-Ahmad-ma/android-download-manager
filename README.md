# PostSaver

PostSaver is an Android app built with Kotlin and Jetpack Compose for opening links from social media apps and websites, discovering downloadable images and videos in an in-app browser, previewing them, and saving them to the device.

The app originally started as a small Instagram image downloader and was expanded into a generic social-media/downloader browser with a modularized Kotlin codebase.

> **Important:** The latest modularization refactor has not been build-verified or device-tested because the requested workflow for that change was implementation only. Older pre-refactor versions were compiled and tested on a connected Android device during development.

---

## Table of Contents

- [Features](#features)
- [How the App Works](#how-the-app-works)
- [Development History / What We Built](#development-history--what-we-built)
- [Project Structure](#project-structure)
- [File-by-File Responsibilities](#file-by-file-responsibilities)
- [Download Locations and Permissions](#download-locations-and-permissions)
- [Share Sheet Behavior](#share-sheet-behavior)
- [Logging](#logging)
- [Known Flaws and Limitations](#known-flaws-and-limitations)
  - [MainActivity.kt](#mainactivitykt)
  - [SharedIntentHandler.kt](#sharedintenthandlerkt)
  - [UrlInspector.kt](#urlinspectorkt)
  - [MediaUrls.kt](#mediaurlskt)
  - [ExtractionScripts.kt](#extractionscriptskt)
  - [InAppBrowser.kt](#inappbrowserkt)
  - [MediaThumbnails.kt](#mediathumbnailskt)
  - [MediaPanel.kt](#mediapanelkt)
  - [MediaDownloader.kt](#mediadownloaderkt)
  - [ParseUrlScreen.kt](#parseurlscreenkt)
  - [DownloadScreen.kt](#downloadscreenkt)
  - [Build, Manifest, and Project-Level Flaws](#build-manifest-and-project-level-flaws)
  - [Functional / Product Limitations](#functional--product-limitations)
- [Legal and Ethical Notes](#legal-and-ethical-notes)

---

## Features

### Link Handling

- Paste a URL on the home screen and tap **Open Link**.
- Receive links shared from other Android apps via the Android share sheet (`ACTION_SEND` text).
- Automatically classifies a link as:
  - **HTML page** → open in the built-in browser.
  - **Direct file URL** → open the direct download screen.
- URL cleaning:
  - Trims whitespace and normalizes missing `https://`.
  - Removes stacked/concatenated duplicate URLs caused by a bad paste.
  - Strips trailing punctuation.
- Shows a loading/checking screen while probing the link.

### Built-In Browser

- Dedicated in-app browser rather than launching Chrome or another external app.
- Chrome-like mobile user agent, without WebView-specific `; wv`, `Version/4.0`, or `Build/...` tokens.
- Address bar with **Go** and clear (**✕**) button.
- Page title/home, Back, Forward, Reload, and Media controls.
- Loading progress bar.
- Login support via WebView cookies, DOM storage, third-party cookies, JavaScript dialogs, and popup/new-window routing into the main browser.
- Login/cookie persistence via `CookieManager.flush()`.
- Non-web navigation (`instagram://`, deep links, etc.) is blocked so navigation remains in the in-app browser where possible.
- `intent://` links with a `browser_fallback_url` are routed to that fallback URL in the in-app browser.
- Instagram login URL handling:
  - Adjusts `accounts/login/?next=/` so login returns to the current post instead of the home page.
  - Handles client-side/navigation-history login URL changes too.
- Login/empty page overlay: shows a **Loading login page…** overlay until React-rendered login/challenge content appears.
- WebView layout fix: explicit `MATCH_PARENT` `LayoutParams` avoids the Android WebView/Compose `WRAP_CONTENT` bug where CSS `vh`/`dvh` units resolve to `0px` and collapse `height: 100%` pages (notably the Instagram login page).
- Scroll-triggered media rescans plus delayed post-load rescans for lazy-loaded content.
- Mixed-content compatibility and media playback without requiring an explicit gesture to improve compatibility with more sites.

### Image Extraction and Filtering

- Extracts image URLs from:
  - `<img>` attributes (`currentSrc`, `src`, `srcset`, lazy `data-*` attributes).
  - `<picture><source srcset>`.
  - Inline/CSS `background-image`.
  - `<video poster>` on generic sites.
  - Meta tags (`og:image`, `twitter:image`, `image_src`, `itemprop=image`).
  - JSON-LD structured data.
  - Direct links to image files.
  - Embedded JSON/script state (regex scan for image URLs).
- Chooses the largest `srcset` candidate per image.
- Instagram-specific filtering:
  - Skips profile thumbnails (via `alt`/`aria-label` and profile links).
  - Skips header/nav/footer images.
  - Excludes profile-picture assets (`2885-19`, `profile_pic`).
  - Excludes small Instagram transform variants (under `400px` side, e.g. `s150x150`, `s320x320`).
  - Excludes static Instagram assets/scripts/CSS/favicons.
  - Skips Instagram `og:image` frames on video/reel pages because they are only video posters.
  - Reels/IGTV paths skip image extraction entirely and focus on video.
- Generic filtering:
  - Excludes scripts, styles, SVG, fonts, favicons, sprites, emoji, docs, video files, and obvious non-media paths.
  - Accepts extensionless CDN images when served through DOM/meta/JSON context.
  - Supports query-based image hints such as X/Twitter `?format=jpg` / `fm=webp`.
  - Generic pages fall back to whole-document scanning when `<article>`/`<main>` is too small.

### Video Extraction

- Extracts videos from:
  - `<video>` (`currentSrc`, `src`, `data-src`, `<source>`).
  - `og:video`, `og:video:secure_url`, `og:video:url`, `twitter:player:stream`.
  - Direct links ending in `.mp4`, `.m4v`, `.webm`, `.mov`, `.mkv`.
  - Embedded JSON/script state for common video keys (`playAddr`, `downloadAddr`, `video_url`, `playable_url`, `hd_src`, `sd_src`, etc.).
  - Intercepted network requests for direct video URLs.
  - Blob/MSE fallback: if the DOM has a video element but extraction only sees `blob:`, intercepted MP4 URLs are used.
- Recognizes extensionless video CDNs (TikTok, ByteDance, etc.) when encountered in trusted DOM/JSON context.
- Detects HLS/DASH streams (`.m3u8`, `.mpd`) and shows them as **Stream (not directly downloadable)** with their checkbox disabled.

### Media Panel UI

- Separate panel below the web page (not an overlay).
- **Images** and **Videos** tabs/chips with counts.
- **Scan** button to force a fresh extraction pass.
- **Hide** button.
- Images:
  - Displayed in a 2-column `LazyVerticalStaggeredGrid` using actual loaded image aspect ratios.
  - Each card has a thumbnail preview and checkbox overlay.
  - Tap card to toggle selection.
- Videos:
  - List view with checkbox, play tile (`▶`) or `HLS` tile for streams.
  - Direct videos are selectable/downloadable; HLS/DASH stream rows are disabled and flagged as not directly downloadable.
- Buttons:
  - **Download images (N)**.
  - **Download videos (N)**.
  - **Select all / Select none** for each media type.
- Inline download status messages (e.g., started, saved, failed, stream unsupported).

### Image Thumbnail Previews

- Custom in-memory thumbnail loader using `HttpURLConnection` and `BitmapFactory`.
- Sends `User-Agent`, page `Referer`, and cookies when available.
- Downsamples images to at most 256px.
- Uses `LruCache<String, Bitmap>(64)`.
- Shows spinner while loading and **No preview** if loading fails.
- Uses loaded bitmap aspect ratio for masonry/grid layout.

### Downloads

- Uses Android `DownloadManager`.
- Images saved to **Pictures**.
- Videos saved to **Movies**.
- Sends `User-Agent`, `Referer`, and `Cookie` headers when available.
- Shows a completion notification.
- Tracks enqueued download IDs and reports completion/failure via a broadcast receiver.
- Downloads triggered through the recording screen still show a status update after completion.
- HLS/DASH stream URLs are skipped with a status message rather than downloading an unplayable playlist.
- Runtime `WRITE_EXTERNAL_STORAGE` permission request on Android 9 and below when needed for browser downloads.
- Unique filenames with timestamp + index.
- File extension detection from URL path or `format`/`fm` query parameters, with fallback to `mp4` for videos and `jpg` for images.

### Direct Download Screen

- Non-HTML file URLs open a simple screen where the URL can be edited and downloaded.
- Uses the same media download pipeline.

### Share Sheet Support

- Text links from other apps open in the built-in browser.
- Shared images/videos (`ACTION_SEND`) and multiple shared images/videos (`ACTION_SEND_MULTIPLE`) are saved directly to Pictures/Movies using `MediaStore` on Android 10+ and public storage + `MediaScannerConnection` on older versions.
- Shared media handling runs on `Dispatchers.IO` and shows a Toast with the result.

### App Branding and Modularization

- App display name changed from **My Application** to **PostSaver**.
- Single monolithic `MainActivity.kt` (~2,500 lines) was split into focused packages/files.
- Function names were clarified (`rememberMediaDownloader`, `enqueueMediaDownload`).

---

## How the App Works

### 1. App Launch / Share Intent

`MainActivity` receives the launcher or share intent and delegates to `share/SharedIntentHandler.kt`:

- If the intent contains a shared image/video URI → save it directly.
- Otherwise extract a shared URL (or use pasted input) → update `incomingUrl` state.
- Compose renders `ParseUrl(initialUrl = incomingUrl)`.

### 2. Link Classification

`ui/ParseUrlScreen.kt` calls `util/UrlInspector.kt`:

- Clean and normalize the URL.
- Probe with `HEAD`.
- If HEAD is inconclusive/blocked, probe with ranged `GET` (`Range: bytes=0-2047`).
- Determine HTML via `Content-Type` and body sniffing.
- Route to `InAppBrowser` or `DownloadScreen`.

### 3. In-App Browser Loading

`browser/InAppBrowser.kt`:

- Creates a configured `WebView` with explicit `MATCH_PARENT` layout params.
- Loads the URL with a Chrome-like UA.
- Handles navigation, popups, login loaders, and cookies.
- On page start/finish/navigation history/scroll/timer, invokes `extractMedia`.

### 4. Media Extraction

`extractMedia` evaluates two JavaScript scripts from `media/ExtractionScripts.kt`:

- `IMAGE_EXTRACTION_JS` → JSON array of candidate image URLs.
- `VIDEO_EXTRACTION_JS` → JSON object `{ hasVideo, videos: [...] }`.

Results are parsed with `JSONTokener`/`JSONArray`/`JSONObject`, normalized with `media/MediaUrls.kt`, deduplicated by canonical host+path, and published to Compose state (`images`, `videos`).

Network requests are also observed through `shouldInterceptRequest`:

- Candidate image URLs are stored for fallback when DOM extraction finds nothing on non-Instagram hosts.
- Candidate video URLs are stored for blob/MSE fallback.

### 5. Preview and Selection

`browser/MediaPanel.kt` displays media tabs and selection UI:

- Images are shown in a staggered grid using `RemoteThumbnail`.
- Videos are shown in a list.
- Selections are stored as `Set<String>` in `InAppBrowser`.

### 6. Downloading

`download/MediaDownloader.kt`:

- `rememberMediaDownloader` returns a `(List<String>, Boolean) -> Unit` action.
- Requests legacy permission if necessary.
- Enqueues each non-stream URL with `DownloadManager`.
- Tracks enqueued IDs and listens for `ACTION_DOWNLOAD_COMPLETE`.

### 7. Thumbnail Loading

`browser/MediaThumbnails.kt`:

- Uses an `LruCache` for decoded bitmaps.
- Downloads image bytes on `Dispatchers.IO`, decodes a downsampled bitmap, and displays it via Compose `Image`.

---

## Development History / What We Built

The following major changes were made over the course of development:

1. **Initial app**
   - Compose screen with a URL field, WebView, image interception, and `DownloadManager`.
2. **Better HTML/link detection**
   - Fixed Instagram links being misclassified as direct files due to strict HEAD probing.
   - Added GET fallback, response body sniffing, proper response code/MIME checks, and detailed logs.
3. **Image extraction and filtering**
   - Added JS DOM extraction for images.
   - Removed duplicate uploads caused by Compose state written from background threads and reload loops.
   - Filtered Instagram ads, profile thumbnails, logos, static assets, and small variant thumbnails.
   - Scoped Instagram extraction to the main post container.
4. **Built-in browser improvements**
   - Tried and removed external Chrome Custom Tabs integration because external browsers cannot expose page media back to the app.
   - Restored the dedicated in-app browser with Chrome-like UA and login support.
   - Added popup/new-window routing into the main browser.
   - Added custom viewport/UA fixes, share-sheet text links, login redirects, and login loading overlay.
5. **Fixed broken login rendering**
   - Diagnosed via live device + Chrome DevTools that `100vh` resolved to `0px`.
   - Fixed by setting explicit `MATCH_PARENT` WebView layout params instead of Compose's default `WRAP_CONTENT`.
   - Fixed duplicated pasted URLs and added input cleaning.
6. **Video support**
   - Added video extraction, deduplication, direct MP4/WebM/etc. downloads, Movies destination, and HLS/DASH detection.
   - Excluded video posters on reel pages from being treated as downloadable images.
7. **Image preview grid**
   - Replaced URL text rows with thumbnails and then a 2-column staggered grid.
   - Added aspect-ratio-aware thumbnails and selection cards.
8. **Generic social-media support**
   - Generalized URL filters beyond image extensions (query hints, extensionless CDN URLs, known video hosts).
   - Expanded JS extraction with lazy attributes, CSS backgrounds, JSON-LD, embedded scripts, and common video JSON keys.
   - Added delayed rescans, scroll rescans, mixed-content/media settings, and share targets for images/videos.
9. **Modularization**
   - Split the single 2,500+ line `MainActivity.kt` into layered packages:
     `share`, `util`, `media`, `download`, `browser`, `ui`.
   - Extracted the media panel and thumbnail loader from the browser screen.
   - Renamed functions to match the broader media scope.

---

## Project Structure

```text
app/src/main/java/com/example/myapplication/
├── MainActivity.kt
├── share/
│   └── SharedIntentHandler.kt
├── util/
│   ├── Logging.kt
│   └── UrlInspector.kt
├── media/
│   ├── MediaUrls.kt
│   └── ExtractionScripts.kt
├── download/
│   └── MediaDownloader.kt
├── browser/
│   ├── InAppBrowser.kt
│   ├── MediaPanel.kt
│   └── MediaThumbnails.kt
├── ui/
│   ├── ParseUrlScreen.kt
│   ├── DownloadScreen.kt
│   └── theme/
│       ├── Color.kt
│       ├── Theme.kt
│       └── Type.kt
└── (AndroidManifest.xml under app/src/main)
```

---

## File-by-File Responsibilities

### `MainActivity.kt`

- Activity entry point.
- Enables edge-to-edge rendering.
- Enables WebView debugging only when the app is debuggable.
- Holds `incomingUrl` Compose state.
- Delegates share intent handling to `handleIncomingIntent`.
- Sets Compose content with the app theme and `ParseUrl(initialUrl = incomingUrl)`.

### `share/SharedIntentHandler.kt`

- Detects shared media URIs (`image/*`, `video/*`) for `ACTION_SEND` and `ACTION_SEND_MULTIPLE`.
- Extracts text links from shared text or intent data.
- Copies shared media streams into:
  - `MediaStore` Pictures/Movies on API 29+.
  - Public Pictures/Movies directory + media scan on older APIs.
- Shows a Toast with success/failure.

### `util/Logging.kt`

- Shared logging tag constant: `ImageDownloader` (legacy name retained for filter compatibility).

### `util/UrlInspector.kt`

- Chrome-like user agent builder.
- Instagram login/post URL helpers.
- URL cleaning and scheme normalization.
- HTML detection using HEAD then ranged GET with header/body checks.

### `media/MediaUrls.kt`

- Media URL classification and normalization:
  - Image URL heuristics.
  - Video URL heuristics.
  - Stream URL detection (`.m3u8`, `.mpd`).
  - Instagram-specific host and asset filters.
- Canonical media deduplication key (host + path).
- Filename generation with extension inference.

### `media/ExtractionScripts.kt`

- `PAGE_DIAGNOSTICS_JS`: logs page title, URL, body text, form/input counts, HTML length.
- `IMAGE_EXTRACTION_JS`: image discovery from DOM, CSS, metadata, JSON-LD, and embedded scripts.
- `VIDEO_EXTRACTION_JS`: video discovery from `<video>`, metadata, links, embedded JSON keys, and scripts.

### `download/MediaDownloader.kt`

- Builds `DownloadManager.Request` with headers/cookies.
- Chooses Pictures vs Movies and filename.
- Handles legacy storage permission request.
- Tracks IDs and reports completion/failure.
- Skips HLS/DASH streams with a status message.

### `browser/InAppBrowser.kt`

- Owns WebView lifecycle and browser UI.
- Configures cookies, JS, DOM storage, multiple windows, mixed content, and scroll listener.
- Handles popup windows, deep-link blocking, intent fallback URLs, and Instagram login redirects.
- Schedules/receives media extraction and deduplicates results.
- Shows login loading overlay and media panel/toolbar.

### `browser/MediaPanel.kt`

- `MediaTab` enum (`IMAGES`, `VIDEOS`).
- `MediaPanel` composable: tabs, status, selection buttons, image grid, video list.
- `ImageGridCard`: staggered-grid image preview card with checkbox overlay.
- `MediaTabChip`: selectable tab chip.

### `browser/MediaThumbnails.kt`

- In-memory bitmap cache.
- HTTP thumbnail downloader (`User-Agent`, `Referer`, `Cookie`).
- `RemoteThumbnail` composable with loading/error states and aspect-ratio sizing.

### `ui/ParseUrlScreen.kt`

- Link classification state machine (`LinkType.HTML` / `LinkType.FILE`).
- `ParseUrl`, `StartScreen`, and `CheckingScreen`.

### `ui/DownloadScreen.kt`

- Direct URL input and download screen for non-HTML resources.

---

## Download Locations and Permissions

- Images: `Environment.DIRECTORY_PICTURES` (public Pictures root currently; no app subfolder).
- Videos: `Environment.DIRECTORY_MOVIES` (public Movies root currently).
- Shared media:
  - API 29+: inserted into `MediaStore` with `RELATIVE_PATH` Pictures/Movies.
  - API < 29: written to public Pictures/Movies + `MediaScannerConnection`.
- Manifest permissions:
  - `INTERNET`
  - `WRITE_EXTERNAL_STORAGE` with `android:maxSdkVersion="28"`
- Share intents supported:
  - `ACTION_SEND` `text/plain`
  - `ACTION_SEND` `image/*`, `video/*`
  - `ACTION_SEND_MULTIPLE` `text/plain`
  - `ACTION_SEND_MULTIPLE` `image/*`, `video/*`

---

## Share Sheet Behavior

- **Text link shared to PostSaver**: extracted URL is loaded in the in-app browser.
- **Image/video file shared to PostSaver**: saved directly to Pictures/Movies; the app shows a Toast.
- **Multiple media files shared**: saved sequentially and report the total saved count.
- **Direct in-app media URLs** remain available through the Media panel and selection/download buttons.

---

## Logging

All logs use the tag `ImageDownloader` (kept from earlier development for continuity), including:

```bash
adb logcat -s ImageDownloader
```

Logged events include:

- URL cleaning/classification and probe responses.
- Page diagnostics before/after React hydration.
- JS extraction candidate counts.
- Intercepted image/video candidates and skipped Instagram assets.
- Login URL rewrite decisions.
- Download enqueue/start/completion/failure information.
- Thumbnail loading failures.
- Shared media save failures.

---

## Known Flaws and Limitations

### `MainActivity.kt`

- App/browser state is not persisted across process death or configuration changes; rotation/recreation resets the current URL, extracted media, selection, and WebView history.
- Only a single `incomingUrl` is tracked; sharing a second link while already open depends on Compose recomposition behavior and does not preserve browser tabs/history.
- `WebView.setWebContentsDebuggingEnabled(true)` runs for every debuggable build; that is intentional for development but should not be enabled in release-like debug variants distributed to untrusted users.
- No dependency injection or ViewModel layer; UI state still lives in composables/Activity.

### `SharedIntentHandler.kt`

- On Android 7–9 (`API 24–28`), shared media saving writes to public storage but does **not** request the runtime `WRITE_EXTERNAL_STORAGE` permission, so saving shared media may fail there.
- Only handles images and videos; audio, documents, and generic files are ignored.
- Text sharing extracts only the first `http(s)` URL; multiple links in one shared text are not all opened.
- Large shared videos are copied with a Toast only at the end, with no progress indicator or cancellation.
- `getParcelableExtra`/`getParcelableArrayListExtra` use deprecated APIs on older branches (suppressed), though guarded by API checks.
- Duplicate media handling relies on the content provider/MediaStore behavior; there is no explicit dedupe logic.

### `UrlInspector.kt`

- HTML classification is a network preflight; slow or blocked hosts can delay navigation by up to probe timeouts.
- If both probes fail, the URL is classified as non-HTML and sent to `DownloadScreen` with no retry/error message.
- HEAD fallback uses a ranged GET but still depends on servers honoring or tolerating range/HTML sniffing.
- `chromeLikeUserAgent` derives the Chrome version from the WebView UA; unusual WebView builds or missing `Chrome/` token fall back to a generic version.
- Instagram login/post URL helpers are hardcoded to Instagram host/path patterns.
- No caching of classification results.

### `MediaUrls.kt`

- Media detection is largely heuristic and URL/query based, not MIME verified; some extensionless or unusual CDN URLs can be rejected, while broad JS-trusted URLs can be accepted and later fail download/preview.
- Files ending in `.svg` are always excluded, even when SVG is the actual desired media.
- Query hint matching is simple substring matching and can produce false positives or negatives.
- Some generic profiles/avatars may still pass through unless excluded by the JS/URL heuristics.
- `buildImageFileName` falls back to `jpg`/`mp4` if the extension cannot be inferred; some servers return a different format, causing mismatched extensions.
- Canonical dedupe ignores query strings, which is good for signed variants but can collapse genuinely different resources that share host + path.
- Known video CDN rules are incomplete (e.g., some sites use unique non-extension CDN paths not listed).

### `ExtractionScripts.kt`

- Large JavaScript strings embedded in Kotlin are harder to maintain, lint, syntax-check, or reuse outside the app.
- Extraction is DOM/HTML/JSON heuristics, not per-site API adapters; site layout or JSON schema changes can break discovery.
- JSON/script regex scanning is capped by script size and match count, so very large or fragmented state objects can be missed.
- Script scanning may pick up unrelated/preloaded/recommended media URLs from embedded JSON.
- No support for:
  - Shadow DOM / closed shadow roots.
  - Cross-origin iframes / embedded players.
  - `<canvas>`/WebGL/poster frames without `<video poster>`.
  - CSS background images beyond the limited element scan (500 elements).
  - Audio-only media.
- `hasVideo` blob/MSE fallback can surface intercepted preloaded video URLs from other videos on the page.
- Image `srcset` selection always picks the largest candidate, which can fetch/display oversized images as thumbnails.
- Generic page root fallback may include sidebars/recommendations, increasing false positives.
- No automated JS unit tests.

### `InAppBrowser.kt`

- Still the largest file and mixes WebView configuration, authentication workarounds, extraction orchestration, scheduling, and UI; could be split further into state holder/controller classes.
- Popup handling routes popup URLs into the main WebView and destroys the popup; this may break login/OAuth flows that depend on `window.opener`, popup postMessage, or popup lifecycle.
- `setSupportMultipleWindows(true)` + popup handling is best-effort; some social sites block embedded WebViews entirely and cannot be scraped legitimately.
- Non-http(s) navigation is blocked; some sites rely on custom schemes for login/app handoff and may not function fully.
- `intent://` handling only uses `browser_fallback_url` when present; other intent links are blocked.
- Instagram-specific login rewrite, profile filtering, and reel path handling are hardcoded in the browser flow.
- Repeated delayed scans (initial + multiple delayed + scroll-triggered + panel open) can be CPU/network-heavy on low-end devices and large pages.
- Scroll rescan throttling uses wall-clock time and a mutable `longArrayOf`; not lifecycle-aware beyond the composable.
- Login overlay clears after a fixed number of checks even if the page is still blank, leaving a white page.
- `onReceivedHttpError` logs all resource HTTP errors and can be noisy.
- No tab/window model, download interception for `<a download>`, or media session persistence.
- WebView localStorage/DOM storage and cookies persist, but there is no UI to clear site data/log out.

### `MediaThumbnails.kt`

- Downloads full image bytes (up to 8 MB) just to decode a 256 px thumbnail; this can be slow on mobile data and expensive on large galleries.
- Network reads happen on `Dispatchers.IO` but `HttpURLConnection` reads are blocking and not cooperatively cancellable when a row scrolls away.
- Memory cache is not size-aware (64 bitmaps could consume significant memory).
- No disk cache, so thumbnails re-download after process/activity restart.
- Failed thumbnails show `No preview` permanently until recomposition/recreation; no retry action.
- Only `User-Agent`, `Referer`, and exact `CookieManager.getCookie(url)` are sent; some CDNs require additional headers or page-domain cookies.
- Generic `contentDescription = "Image preview"` is not descriptive/accessibility-friendly.

### `MediaPanel.kt`

- Image card filenames are commented out/not shown in the current UI, so selected/downloaded images are identified only by preview.
- Video rows also have filename/details commented out; stream rows are the only rows with extra explanatory text.
- Selection is not persisted across recompositions/process death beyond current composition.
- Checkbox unchecked color is transparent (user customization), which can make unchecked state hard to see on some backgrounds.
- Grid has no lazy-loading cancellation/retry control, no zoom/full-screen preview, and no multi-select drag.
- Panel height caps (260dp images, 230dp videos) are fixed and not adapted to screen size/landscape/tablets.
- Stream rows are visible but cannot be downloaded; no conversion action is offered.
- Download button labels do not distinguish “download all” vs “download selected” beyond count.

### `MediaDownloader.kt`

- `DownloadManager` only supports direct downloadable URLs; HLS/DASH streams are only skipped/reported, not converted/remuxed.
- Some signed CDN URLs expire quickly or require exact browser request headers (`Origin`, `Accept`, client hints, etc.) that are not forwarded.
- Cookie header uses `CookieManager.getCookie(mediaUrl)` for the media host; cookies tied to the page domain may not be included for cross-domain CDNs.
- Filename collisions are possible in the same millisecond with the same index across separate calls; no overwrite policy/confirmation.
- No progress UI, pause/resume, cancel, or retry controls.
- Completion message only reports success/failure by ID; multiple near-simultaneous downloads can overwrite the single status line.
- `DownloadManager` completion may fire after the composable leaves composition; receiver lifecycle is tied to the composable.
- On API < 29, legacy storage permission is handled for browser downloads but not shared-media direct saving.
- No MIME/Content-Type validation after download; a URL returning HTML/error can still save as a file with the inferred extension.
- Relies on timestamp filenames; no user-visible destination setting (always Pictures/Movies root).
- `imageUrl`/`pageUrl` names remain legacy in parts of the API/status text despite video support.

### `ParseUrlScreen.kt`

- Classification happens on every input change after a 300ms debounce; network probing happens repeatedly while typing/pasting and can cause delays.
- No explicit error/retry state if classification fails; failed probes fall through to `DownloadScreen`.
- No support for multiple pasted links at once.
- State is not saved across configuration/process recreation.
- Input flow assumes Enter/button; no direct clipboard detection.
- HTML pages that require JS to render an initial page are classified based on the raw response, which is fine for ordinary HTML, but unusual endpoints can be misclassified.
- `StartScreen` uses a simple text field; no history/recent links.

### `DownloadScreen.kt`

- Very minimal direct-URL screen with no URL validation beyond normalization.
- No download progress or file picker.
- `context` is captured but currently unused.
- Direct URL classification treats stream URLs as video and then reports they cannot be downloaded; there is no inline explanation before clicking.
- State resets on rotation/process recreation.

### Build, Manifest, and Project-Level Flaws

- Package/application ID remains `com.example.myapplication`; not renamed to match PostSaver.
- Gradle `rootProject.name` is still `"My Application"` while the app label is PostSaver.
- No unit tests, instrumentation tests, or UI tests for extraction, URL classification, dedupe, selection, or downloads.
- No CI setup.
- `allowBackup="true"` may back up app preferences/cookies depending on platform defaults.
- No network security config, no proxy/certificate-pinning support.
- No release signing config or production hardening.
- `androidx.webkit` dependency is currently present but not used by app code.
- `build.gradle.kts` has `optimization { enable = false }` in release build type, so release code shrinking/optimization is effectively disabled.
- App is a single module; layers are logical packages, not enforced Gradle modules, so dependency boundaries are not compiler-enforced.
- Logging includes full signed media URLs and query tokens; logs could leak access tokens in shared bug reports.
- Latest modularized files were not compiled/tested after the final split.

### Functional / Product Limitations

- **Cannot bypass login, age verification, private-account, DRM, or paywall restrictions.**
- **Cannot load Chrome's real profile/cookies/session into the app WebView**; Android sandboxes browser profiles. The app has its own persistent WebView session only.
- Many sites (YouTube, Google login, parts of TikTok/Facebook/Instagram) block or degrade embedded WebViews; share-to-app is the fallback for media files from those apps.
- HLS/DASH (`.m3u8`, `.mpd`) media is detected but not muxed/remuxed into a playable MP4.
- Live streams, encrypted streams, segmented media, and DRM-protected content cannot be downloaded with the current direct-download pipeline.
- Media behind banners/consent dialogs or lazy infinite feeds may require manual scrolling/login and tapping **Scan**.
- Carousels that only render the active slide/video may need the user to swipe and tap **Scan** for each item.
- Video extraction does not currently support audio-only files, GIF-as-video conversion, or image sequences.
- Thumbnails/selection are ephemeral and not persisted across app restarts.
- Success depends heavily on site markup; breakages are expected when social platforms change DOM/JSON formats.
- There is no per-site adapter registry yet (e.g. dedicated TikTok/X/Facebook/Reddit parsers); extraction relies on generic DOM/heuristic/script scanning plus a few known URL patterns.

---

## Legal and Ethical Notes

- Only download media you own or have permission to save.
- Respect each platform's Terms of Service and copyright rules.
- Do not use the app to bypass private-account, age, login, DRM, or other access restrictions enforced by a service.

---

## Build and Run (from project root)

```bash
./gradlew :app:assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Typical requirements: Android SDK configured in `local.properties`, JDK 11-compatible toolchain, Android minSdk 24 / targetSdk 36.
