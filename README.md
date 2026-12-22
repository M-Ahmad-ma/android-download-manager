# PostSaver

PostSaver is an Android app built with Kotlin and Jetpack Compose for opening links from social media apps and websites, resolving the target post's media directly when possible (YouTube, Pinterest, Facebook), and falling back to an in-app browser with media discovery for other sites.

The app originally started as a small Instagram image downloader and was expanded into a universal social-media downloader with site-specific resolvers, yt-dlp/ffmpeg video extraction, a verified media downloader, and a modularized Kotlin codebase.

> **Important:** The latest implementation has been built and device-tested. YouTube resolution and download were verified on a connected Android device using the bundled yt-dlp runtime, including format selection, video+audio merging via ffmpeg, metadata/audio validation, and saving to `Movies`. The bundled `youtubedl-android` runtime adds Python/ffmpeg native libraries, so the debug APK is large (about 100 MB with `arm64-v8a` and `armeabi-v7a` ABIs).

---

## Table of Contents

- [Features](#features)
- [Latest Implemented Changes](#latest-implemented-changes)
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
- **Auto-fill from clipboard**: when the home screen starts or resumes, clipboard text is checked for a URL (plain link, `www.` link, bare domain, or text containing a URL) and the input field is auto-filled. Manually typed text is never overwritten, and the clipboard URL is logged under `[Clipboard]`.
- Receive links shared from other Android apps via the Android share sheet (`ACTION_SEND` text).
- Re-sharing the same link while the app is open re-triggers the flow via a request ID.
- Automatically routes a link:
  - **YouTube, Pinterest, Facebook** → site-specific resolver; resolved media opens in the `ResolvedMediaScreen`.
  - **Other HTML pages** → open in the built-in browser with media panel.
  - **Direct file URL** → open the direct download screen.
- If a supported site needs login or resolution fails, the app falls back to the in-app browser in targeted mode, where it retries the resolver after login instead of scraping unrelated page media.
- URL cleaning:
  - Trims whitespace and normalizes missing `https://`.
  - Removes stacked/concatenated duplicate URLs caused by a bad paste.
  - Strips trailing punctuation.
- Shows a loading/checking screen while resolving or probing the link.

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

- Uses the verified `MediaFileDownloader` pipeline (direct HTTP or bundled yt-dlp + ffmpeg).
- Images saved to **Pictures**; videos saved to **Movies**.
- Only publishes files after HTTP/signature validation and image/video playability checks; HTML error/login pages and corrupt/audio-less videos are rejected.
- Sends `User-Agent`, `Referer`, Cookies, and resolver headers when available.
- Shows progress/status updates in the resolved/media screen.
- Unique filenames derived from title/URL + timestamp with extension chosen from verified media type.
- HLS/DASH direct stream URLs are skipped with a status message (video pins/videos that can be handled by yt-dlp use the yt-dlp path).
- Runtime `WRITE_EXTERNAL_STORAGE` permission request on Android 9 and below when needed.
- **yt-dlp path** downloads/merges best video+audio into MP4 using ffmpeg, validates the result, and publishes through MediaStore.

### Direct Download Screen

- Non-HTML file URLs open a simple screen where the URL can be edited and downloaded.
- Uses the same media download pipeline.

### Share Sheet Support

- Text links from other apps are routed through site resolvers first (YouTube/Pinterest/Facebook), then the in-app browser for generic sites.
- Shared images/videos (`ACTION_SEND`) and multiple shared images/videos (`ACTION_SEND_MULTIPLE`) are saved directly to Pictures/Movies using `MediaStore` on Android 10+ and public storage + `MediaScannerConnection` on older versions.
- Shared media handling runs on `Dispatchers.IO` and shows a Toast with the result.

### Clipboard Auto-Fill

- Home screen reads clipboard text on start/resume and pre-fills a detected URL (plain URL, `www.` URL, bare domain, or URL inside text).
- Does not overwrite manually typed input; logs under `[Clipboard]`.

### App Branding and Modularization

- App display name changed from **My Application** to **PostSaver**.
- Single monolithic `MainActivity.kt` (~2,500 lines) was split into focused packages/files, later extended with resolver/yt-dlp/verified-downloader packages.
- Function names were clarified (`rememberMediaDownloader`, `downloadItemAndSaveMedia`).

---

## Latest Implemented Changes

These changes are implemented in the current codebase (commits `cfff196` and `249597c`):

### Site-Specific Link Resolution

Links from supported sites are resolved **before** opening the WebView:

- **Routing** (`resolver/SiteResolverRegistry.kt`, `resolver/ResolvedMedia.kt`):
  - `SiteDetector` classifies YouTube, Pinterest, and Facebook links.
  - Resolvers run on `Dispatchers.IO` and return `ResolveResult.Success`, `NeedsLogin`, or `Failed`.
  - Success opens `ui/ResolvedMediaScreen.kt` with preview, title, format/resolution options, file size where known, and direct **Download** button.
  - `NeedsLogin`/`Failed` falls back to `InAppBrowser` in targeted mode with a dismissible notice. On page finish/Scan it retries the resolver using fresh WebView cookies instead of running generic whole-page scraping.
- **YouTube** (`resolver/YouTubeResolver.kt`, `resolver/YtDlpVideoResolver.kt`):
  - Parses `youtube.com/watch`, `youtu.be`, Shorts, Live, Embed, and Music links.
  - Resolves video metadata and formats through the bundled **yt-dlp** runtime.
  - Offers selectable resolution options from available video heights (e.g. 2160p, 1440p, 1080p, 720p, 480p, 360p, 240p, 144p).
  - Downloads use `bestvideo[height<=H][ext=mp4]+bestaudio[ext=m4a]` with fallbacks and `--merge-output-format mp4`; ffmpeg muxes video+audio into a playable MP4.
  - WebView cookies for the shared site are exported to a Netscape-format cookie file and passed to yt-dlp.
  - If extraction/download fails, the yt-dlp binary is updated from the nightly channel (throttled to once per 10 minutes) and retried once.
- **Pinterest** (`resolver/PinterestResolver.kt`):
  - Resolves `pin.it` short links/redirects and pin IDs from `/pin/<id>/` or slug URLs.
  - Reads pin data from embedded page JSON (`__PWS_INITIAL_PROPS__`, `__PWS_DATA__`, `__INITIAL_STATE__`, JSON-LD), then `PinResource/get`, then `og:image`/`og:video` fallback.
  - Only targets the requested pin; related pins, recommendations, profile images, and small thumbnails are ignored.
  - Selects the largest/original image and upgrades `i.pinimg.com` size paths to `/originals/` when valid.
  - Direct MP4 pin videos are preferred; HLS/DASH-only or extraction failures fall back to yt-dlp for that pin.
- **Facebook** (`resolver/FacebookResolver.kt`):
  - Handles `facebook.com`, `m.facebook.com`, `mbasic.facebook.com`, `fb.watch`, `fb.com`, and `l.facebook.com/l.php` redirect wrappers.
  - Video/reel URLs use yt-dlp first, with manual page parsing as fallback.
  - Photo posts target the post's own image via `og:image`/embedded media keys; embed/player pages, manifests, and unrelated media are rejected.
  - Detects login/checkpoint walls and falls back to the browser for login.

### yt-dlp and ffmpeg Integration

- Dependencies added in `app/build.gradle.kts`:
  - `io.github.junkfood02.youtubedl-android:library:0.18.1`
  - `io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1`
- ABI filters limited to `arm64-v8a` and `armeabi-v7a`; `packaging.jniLibs.useLegacyPackaging = true` and `android:extractNativeLibs="true"` are set so the bundled Python/ffmpeg payloads are extracted correctly.
- `resolver/YtDlpManager.kt` initializes Python + yt-dlp + ffmpeg once on a background thread and exposes throttled nightly binary updates.
- `resolver/YtDlpCookies.kt` exports existing app WebView cookies in Netscape cookie-file format (including the required `# Netscape HTTP Cookie File` header).
- `resolver/YtDlpOptions.kt` configures YouTube extraction with the `visionos` client. This avoids:
  - Missing GVS PO Token errors from the `android_vr` client's HTTPS formats (`Requested format is not available`).
  - Extremely slow web-client JS challenge solving on lower-end/32-bit devices.
- `download/MediaFileDownloader.kt` runs yt-dlp to a temporary app-cache directory, locates the merged output file, validates it, and publishes it through MediaStore.
- **Fixed YouTube bug (commit `249597c`)**:
  - Cookie files previously lacked the Netscape header, causing yt-dlp to fail with `does not look like a Netscape format cookies file`; the error was misclassified as a login requirement, so the app fell back to WebView.
  - The `android_vr` client was replaced with `visionos` because its high-resolution HTTPS formats required a GVS PO Token that was unavailable.
  - Device verification: resolution returned quality options and a 144p test download merged video+audio to a valid MP4 with an audio track and saved to `Movies`.

### Verified Media Downloader

- `download/MediaFileDownloader.kt` replaces the earlier `DownloadManager` flow for resolved and browser media.
- Downloads to an app-cache temp file with manual redirect handling and headers (`User-Agent`, `Referer`, cookies, custom resolver headers).
- Validates:
  - HTTP status and Content-Type (rejects HTML/text/JSON responses).
  - File signature via `media/MediaSniffer.kt` (JPEG, PNG, WebP, GIF, BMP, HEIC, AVIF, MP4/MOV, WebM/MKV).
  - Expected media kind (image vs video).
  - Images via `BitmapFactory` bounds; videos via `MediaMetadataRetriever` duration/video track, plus audio-track requirement for YouTube/yt-dlp items.
- Chooses extension/MIME from detected content rather than URL guessing.
- Publishes to MediaStore `Pictures`/`Movies` on Android 10+ (pending item cleanup on failure) and public storage + media scan on older Android versions.
- Reports in-app status/progress and keeps legacy storage permission handling for Android 9 and below.

### Image Resolution / Size Display

- `resolver/MediaProbe.kt` reads up to 128 KB for image probes and decodes original image dimensions from headers (`width`, `height`) and total size from `Content-Range`/`Content-Length`.
- `ResolvedMediaScreen` shows:
  - Resolution overlay on the preview image.
  - Resolution and file size on each image/video option row.
  - Fallback dimensions from the loaded thumbnail if metadata lacked them.
- `browser/MediaThumbnails.kt` caches original image dimensions alongside bitmaps and reports them to callers.
- `browser/MediaPanel.kt` image grid cards display a `width × height` badge on each image.

### Clipboard Auto-Fill

- `ui/ParseUrlScreen.kt` reads clipboard text when `StartScreen` starts or resumes (posting the read slightly after `ON_RESUME` so Android 10+ clipboard focus rules are satisfied).
- `util/UrlInspector.kt` provides `extractUrlFromText` for plain URLs, `www.` links, bare domains, and text containing a URL.
- Auto-filled URLs are populated into the input field; manually typed text is preserved and not overwritten.
- Clipboard auto-fill is logged under `[Clipboard]`.

### Logging, Tests, and Files Added

- `util/Logging.kt` adds structured `AppLog` methods (`v/d/i/w/e`) and URL/header redaction helpers (`redactUrlForLog`, `redactHeadersForLog`) that mask signed query tokens and cookies.
- `resolver/HttpFetcher.kt`, `MediaProbe.kt`, and resolvers log redirect chains, HTTP status, content type, candidate URLs, rejection reasons, and selected formats.
- Unit tests added:
  - `app/src/test/java/com/example/myapplication/MediaSnifferTest.kt`
  - `app/src/test/java/com/example/myapplication/ResolverParsingTest.kt`
- New source files:
  - `resolver/` (`ResolvedMedia.kt`, `HttpFetcher.kt`, `ParsingUtils.kt`, `MediaProbe.kt`, `SiteResolverRegistry.kt`, `YouTubeResolver.kt`, `PinterestResolver.kt`, `FacebookResolver.kt`, `YtDlpManager.kt`, `YtDlpVideoResolver.kt`, `YtDlpCookies.kt`, `YtDlpOptions.kt`)
  - `media/MediaSniffer.kt`
  - `download/MediaFileDownloader.kt`
  - `ui/ResolvedMediaScreen.kt`
- **License note:** `youtubedl-android` is GPL-3.0 licensed; redistributing the app is subject to GPL-3.0 obligations.

---

## How the App Works

### 1. App Launch / Share Intent

`MainActivity` receives the launcher or share intent and delegates to `share/SharedIntentHandler.kt`:

- If the intent contains a shared image/video URI → save it directly.
- Otherwise extract a shared URL (or use pasted input) → update `incomingUrl` + `incomingRequestId` state.
- Compose renders `ParseUrl(initialUrl = incomingUrl, initialRequestId = incomingRequestId)`.

### 2. Clipboard Auto-Fill and Link Routing

`ui/ParseUrlScreen.kt` + `util/UrlInspector.kt`:

- `StartScreen` reads clipboard text on start/resume (with a small post-resume delay for Android 10+ focus rules) and auto-fills a detected URL without overwriting manual input.
- Clean and normalize the URL.
- If the host matches YouTube, Pinterest, or Facebook → run `SiteResolverRegistry.resolve` on IO:
  - Success → `ResolvedMediaScreen`.
  - `NeedsLogin`/`Failed` → `InAppBrowser` targeted mode (retries resolver on page finish/Scan) with a notice.
- Otherwise probe with `HEAD` then ranged `GET` (`Range: bytes=0-2047`) to determine HTML via `Content-Type` and body sniffing, then route to `InAppBrowser` or `DownloadScreen`.

### 3. In-App Browser Loading

`browser/InAppBrowser.kt`:

- Creates a configured `WebView` with explicit `MATCH_PARENT` layout params.
- Loads the URL with a Chrome-like UA.
- Handles navigation, popups, login loaders, cookies, and optional `targetSite`/notice fallback mode.
- Generic mode scans DOM/network media on page lifecycle/scroll/delayed triggers; targeted mode retries the site resolver with fresh WebView cookies instead of scraping whole-page media.

### 4. Media Extraction

`extractMedia` evaluates two JavaScript scripts from `media/ExtractionScripts.kt`:

- `IMAGE_EXTRACTION_JS` → JSON array of candidate image URLs.
- `VIDEO_EXTRACTION_JS` → JSON object `{ hasVideo, videos: [...] }`.

Results are parsed with `JSONTokener`/`JSONArray`/`JSONObject`, normalized with `media/MediaUrls.kt`, deduplicated by canonical host+path, and published to Compose state (`images`, `videos`).

Network requests are also observed through `shouldInterceptRequest`:

- Candidate image URLs are stored for fallback when DOM extraction finds nothing on non-Instagram hosts.
- Candidate video URLs are stored for blob/MSE fallback.

### 5. Preview and Selection

- For supported sites, `ui/ResolvedMediaScreen.kt` shows the resolved post preview, title/metadata, selectable video quality options, image choices with resolution/size details, and a direct Download button.
- For generic pages, `browser/MediaPanel.kt` displays media tabs and selection UI:
  - Images are shown in a staggered grid using `RemoteThumbnail`, with a `width × height` badge overlay.
  - Videos are shown in a list.

### 6. Downloading

`download/MediaDownloader.kt` + `download/MediaFileDownloader.kt`:

- `rememberMediaDownloader` returns a `(List<ResolvedMediaItem>) -> Unit` action.
- Requests legacy permission if necessary.
- Direct HTTP items → streaming downloader with redirects/headers, signature/MIME sniffing, image/video validation, MediaStore save.
- yt-dlp items → `YoutubeDL.execute` with format selector, cookies, ffmpeg merge, update+retry on failure, output validation, MediaStore save.
- Progress/status strings are shown in the UI; HLS/DASH direct streams are skipped.

### 7. Thumbnail Loading

`browser/MediaThumbnails.kt`:

- Uses an `LruCache` for decoded bitmaps and a parallel cache for original image dimensions.
- Downloads image bytes on `Dispatchers.IO`, decodes a downsampled bitmap, reports original size via `onImageSize`, and displays it via Compose `Image`.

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
10. **Universal video/capture pipeline (commits `cfff196`, `249597c`)**
   - Added site-specific resolvers for YouTube/Pinterest/Facebook with targeted post extraction.
   - Added bundled yt-dlp + ffmpeg, WebView cookie export, `visionos` YouTube client selection, nightly update retry, and fixed Netscape cookie-file format.
   - Added verified streaming downloader with magic-byte sniffing, image dimensions, video/audio track validation, and MediaStore publishing.
   - Added image resolution/size display and clipboard URL auto-fill.
   - Added structured redacted logging (`[Route]`, `[YtDlp]`, `[HTTP]`, `[Download]`, `[Browser]`, `[Clipboard]`, etc.) and parser/sniffer unit tests.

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
│   ├── MediaSniffer.kt
│   ├── MediaUrls.kt
│   └── ExtractionScripts.kt
├── resolver/
│   ├── ResolvedMedia.kt
│   ├── HttpFetcher.kt
│   ├── ParsingUtils.kt
│   ├── MediaProbe.kt
│   ├── SiteResolverRegistry.kt
│   ├── YouTubeResolver.kt
│   ├── PinterestResolver.kt
│   ├── FacebookResolver.kt
│   ├── YtDlpManager.kt
│   ├── YtDlpVideoResolver.kt
│   ├── YtDlpCookies.kt
│   └── YtDlpOptions.kt
├── download/
│   ├── MediaFileDownloader.kt
│   └── MediaDownloader.kt
├── browser/
│   ├── InAppBrowser.kt
│   ├── MediaPanel.kt
│   └── MediaThumbnails.kt
├── ui/
│   ├── ParseUrlScreen.kt
│   ├── ResolvedMediaScreen.kt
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
- Holds `incomingUrl` + `incomingRequestId` Compose state so re-sharing the same link re-triggers flow.
- Prewarms the bundled yt-dlp runtime (`YtDlpManager.ensureInitialized`) on a background thread.
- Delegates share intent handling to `handleIncomingIntent`.
- Sets Compose content with the app theme and `ParseUrl(initialUrl = incomingUrl, initialRequestId = incomingRequestId)`.

### `share/SharedIntentHandler.kt`

- Detects shared media URIs (`image/*`, `video/*`) for `ACTION_SEND` and `ACTION_SEND_MULTIPLE`.
- Extracts text links from shared text or intent data.
- Copies shared media streams into:
  - `MediaStore` Pictures/Movies on API 29+.
  - Public Pictures/Movies directory + media scan on older APIs.
- Shows a Toast with success/failure.

### `util/Logging.kt`

- Shared logging tag constant: `ImageDownloader` (legacy name retained for filter compatibility).
- `AppLog` structured logger with area prefixes (`[Route]`, `[Resolve:YouTube]`, `[Resolve:Pinterest]`, `[Resolve:Facebook]`, `[HTTP]`, `[Clipboard]`, `[Browser]`, `[Download]`, `[YtDlp]`, etc.).
- URL/header redaction helpers that mask signed query values and cookies in logs.

### `util/UrlInspector.kt`

- Chrome-like user agent builder.
- Instagram login/post URL helpers.
- URL cleaning and scheme normalization.
- `extractUrlFromText` for clipboard/share text URL detection (plain URL, `www.`, bare domain, or embedded URL).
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

- Compose wrapper `rememberMediaDownloader(pageUrl, onStatus)` returning `(List<ResolvedMediaItem>) -> Unit`.
- Dispatches to `downloadItemAndSaveMedia` (yt-dlp or direct HTTP).
- Handles legacy storage permission request and in-app progress/status updates.
- Skips HLS/DASH direct streams.

### `download/MediaFileDownloader.kt`

- Verified streaming downloader for direct HTTP media (headers, redirects, HTML/non-media rejection).
- File-signature sniffing via `MediaSniffer`, image bounds validation, video/audio validation via `MediaMetadataRetriever`.
- yt-dlp execution path with temp work directory, ffmpeg merging, update+retry, cookie export, output locating, validation, and MediaStore publishing.

### `media/MediaSniffer.kt`

- Magic-byte detection for JPEG/PNG/WebP/GIF/BMP/HEIC/AVIF/MP4/MOV/WebM/MKV.
- HTML/text/JSON rejection helper and log byte-preview helper.

### `resolver/`

- `ResolvedMedia.kt`: `SupportedSite`, `MediaKind`, `YtDlpSpec`, `ResolvedMediaItem`, `ResolvedPost`, `ResolveResult`, `SiteDetector`.
- `HttpFetcher.kt`: manual redirect handling, cookie store integration, GET/POST/probe helpers with structured logging.
- `ParsingUtils.kt`: URL/query parsing, HTML entity/JS escape decoding, meta tag extraction, balanced JSON extraction, JSON traversal.
- `MediaProbe.kt`: ranged probe + signature/dimension/size validation for candidate media URLs.
- `SiteResolverRegistry.kt`: dispatches YouTube/Pinterest/Facebook resolution on IO.
- `YouTubeResolver.kt`: YouTube URL parsing and yt-dlp resolution dispatch.
- `YtDlpVideoResolver.kt`: yt-dlp `getInfo`, metadata mapping, quality-choice building, cookie file use, update retry, error classification.
- `YtDlpManager.kt`: one-time Python/yt-dlp/ffmpeg initialization and throttled nightly update.
- `YtDlpCookies.kt`: Netscape-format cookie file export from app WebView cookies.
- `YtDlpOptions.kt`: shared yt-dlp options and YouTube `visionos` client selection.
- `PinterestResolver.kt`: pin ID/short-link resolution, embedded JSON/PinResource/meta parsing, original-image upgrade, targeted video resolution.
- `FacebookResolver.kt`: URL/redirect handling, yt-dlp video path, meta/JSON photo/video extraction, login-wall detection.

### `browser/InAppBrowser.kt`

- Owns WebView lifecycle and browser UI.
- Configures cookies, JS, DOM storage, multiple windows, mixed content, and scroll listener.
- Handles popup windows, deep-link blocking, intent fallback URLs, and Instagram login redirects.
- Schedules/receives media extraction and deduplicates results.
- Shows login loading overlay and media panel/toolbar.

### `browser/MediaPanel.kt`

- `MediaTab` enum (`IMAGES`, `VIDEOS`).
- `MediaPanel` composable: tabs, status, selection buttons, image grid, video list.
- `ImageGridCard`: staggered-grid image preview card with checkbox overlay and `width × height` resolution badge.
- `MediaTabChip`: selectable tab chip.

### `browser/MediaThumbnails.kt`

- In-memory bitmap + original-dimension cache.
- HTTP thumbnail downloader (`User-Agent`, `Referer`, `Cookie`).
- `RemoteThumbnail` composable with loading/error states, aspect-ratio sizing, and `onImageSize` callback.

### `ui/ParseUrlScreen.kt`

- Link routing state machine (`Start`, `Checking`, `Resolved`, `Browser`, `File`).
- Site resolver dispatch before WebView, initial request ID handling, and `ResolvedMediaScreen` navigation.
- `StartScreen` performs clipboard URL auto-fill on resume/start.
- `CheckingScreen` for resolver/probe progress.

### `ui/ResolvedMediaScreen.kt`

- Preview, title/author/description, video format radio selection, image selection, resolution/size/details display, Download button, and "Open page in browser" fallback.

### `ui/DownloadScreen.kt`

- Direct URL input and verified download screen for non-HTML resources.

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

All logs use the tag `ImageDownloader` (kept from earlier development for continuity):

```bash
adb logcat -s ImageDownloader
```

Log lines are prefixed with a pipeline area, for example:

- `[Route]` — link routing, resolver chosen, fallback decisions.
- `[Clipboard]` — clipboard URL auto-fill / skipped overwrite decisions.
- `[Resolve:YouTube]`, `[Resolve:Pinterest]`, `[Resolve:Facebook]`, `[Resolve]` — resolver lifecycle, success/failure timing, selected media.
- `[HTTP]` / resolver-specific HTTP logs — redirects, status codes, content type, body size, final URL.
- `[YtDlp]` — runtime initialization/version, cookie export, getInfo timing, quality choices, download progress, ffmpeg merge result, update/retry.
- `[Browser]` — WebView lifecycle/errors, targeted resolver retries, intercepted media, delayed rescans.
- `[Download]` — HTTP validation, sniffed signature/type, image dimensions, video metadata (duration/video/audio tracks), MediaStore/public storage result, failures.
- `[LiveTest]`/diagnostic logs (from temporary instrumentation tests only).

Signed query parameters, cookies, and authorization headers are redacted in logs via `redactUrlForLog`/`redactHeadersForLog`; parameter names and safe format/id fields remain visible for debugging.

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

### Debug

```bash
./gradlew :app:assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Release

Release signing is configured from `keystore.properties` in the project root (ignored by Git):

```properties
storeFile=postsaver-release.jks
storePassword=...
keyAlias=postsaver
keyPassword=...
```

The local `postsaver-release.jks` keystore is also ignored by Git — back it up securely and keep the passwords safe; losing it prevents updating an already-published app.

Build the signed release APK with:

```bash
./gradlew :app:assembleRelease
```

APK output:

```text
app/build/outputs/apk/release/app-release.apk
```

Release builds enable R8 code/resource optimization (`optimization { enable = true }`) with custom keep rules in `app/src/main/keepRules/rules.keep`. To recreate the keystore on another machine:

```bash
keytool -genkeypair -v -keystore postsaver-release.jks -storetype PKCS12 \
  -alias postsaver -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=PostSaver, OU=Mobile, O=PostSaver, L=Unknown, ST=Unknown, C=US"
```

Then create `keystore.properties` with matching values.

Typical requirements: Android SDK configured in `local.properties`, JDK 11-compatible toolchain, Android minSdk 24 / targetSdk 36.
