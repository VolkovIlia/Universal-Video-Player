# Changelog

Only the current version is kept here: each `vX.Y.Z` tag publishes the TV and Android APKs, and this section becomes the release notes.

## 2.24.0

### ✨ New
- **MyAnimeList and AniList.** *Settings, Player*: connect your account on its own sign-in page. An anime episode you watch to 80% in the player sets your progress there, and the last episode completes the show.
- **Subtitle addon.** *Settings, Player, Subtitle addon*: a Stremio subtitle addon to ask before OpenSubtitles, for a language OpenSubtitles lacks.
- **Sinhala subtitles** draw with a bundled Sinhala font on devices that have none, and a subtitle the addon is still making is asked for again. From dictationb1's pull request #34.
- **The loading cats are back, if you want them:** *Settings, Sites, Loading screen, Cats*. The spinner stays the default, and the cats stay off when the device's animations are off.

### 🐛 Fixed
- **A slow TV no longer drops a video back to the feed after a failed start.** The player keeps retrying the stream, then the channel asks the page for a fresh signed URL up to four times before showing an error. A stream that ends before its first frame is treated the same way.
- **Pornhub and similar pages keep every direct quality.** Their one-URL-per-quality lists are handed to the player, so Quality offers 1080p, 720p, 480p and 240p and switches in place without reopening the page.
- **Catalogues have their own shelf above the videos.** Model, category, genre, channel and search cards are labelled from generic URL semantics; a catalogue opened once teaches its route for the next visit. The video grid only contains videos.
- **Channel posters load more reliably and are chosen better.** Image requests go direct first and fall back to WARP, carry the page Referer/Origin/cookies, skip failed URLs for five minutes, and extraction understands video posters, picture sources, lazy attributes and CSS backgrounds while ignoring blank placeholders and logos.
- **A channel keeps its parsed structure while you browse inside it.** Search, catalog and pagination navigation reuse the same categories, filters, tags and search controls; only the poster grid is replaced. The DOM structure is validated once per channel, after a filter opens, or when a control no longer exists.
- **A category or model card opens its catalogue.** If a tapped card leads to a page with several videos and no player, the channel switches to that catalogue instead of searching for a video; Back returns to the previous catalogue.
- **All categories, tags and filters are listed.** The old 50/40-operation limits are gone; every option of a select filter is a separate choice with its real value, and the page marks the selected one.
- **Channel mode reads generic catalogs, not only familiar URL shapes.** Cards are found from repeated page structure, titles no longer absorb ratings and statistics, lazy `srcset` posters keep their largest image, JSON-LD lists merge with the visible catalog, and links on the site's own subdomain stay in the channel. Categories, tags and filters use page semantics instead of one site's class names.
- **A live FLV stream reaches the player as `video/x-flv`** instead of being announced as HLS.
- **Fire TV: you can type in Search again.** OK on the search box opens the keyboard instead of searching an empty box.
- An anime's page lists all your favorite sites, also the ones you typed in yourself.
