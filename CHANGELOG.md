# Changelog

Only the current version is kept here: each `vX.Y.Z` tag publishes the TV and Android APKs, and this section becomes the release notes.

## 2.36.0

### ✨ New
- **18+ content switch in Settings**: Your data → 18+ content hides adult history, channels, sites, sources, the 18+ tab and adult search results; showing it asks once. Hold OK on a channel card to mark or unmark it 18+, or remove it from Channels.
- **Channel videos in You watched**: a video watched from a site channel is kept with its poster and time left, and the card reopens the channel straight on that video, resuming where it was left. Adult entries are hidden while 18+ is off.
- **The channel screen uses the app's own design**: the side rail and tabs, header with Reset and Open site, search box, Categories/Filters/Tags chips, a Catalogs row above a poster grid of videos, and the app's spinner, empty and error states.
- **Film series in the 18+ tab**: a row of its own under Movies, with more than 20 collections, from vintage classics to today's. Search finds them too while 18+ is shown.
- **More film series on Movies**: a Dark & Twisted section (Sin City, erotic thrillers, femme fatales, Dracula and more). American Pie moved to the 18+ tab.

### 🔧 Changed
- **Channel pages open as light phone pages**: sites that serve a separate TV or desktop layout (Pornhub's script-only shelves, sxyprn's heavy desktop wall) now give the channel the same linked mobile pages on the projector, so every card is a real link and pages load faster.
- **A site that moved to another address is followed** (`sex-studentki.gifts` → `x.sex-studentki.team`), and search boxes or labels drawn after the page finishes loading are picked up a few seconds later.
- **Movies and TV** open on the services at the top, so Studios and Film series are in view instead of scrolled away.

### 🐛 Fixed
- **Channel cards no longer show duplicate entries or tooltip junk**: a card's own title beats comma-list aria labels and bitrate/duration tooltips, long titles end where hashtags begin, and internal lines of one card are no longer mistaken for a grid.
- **Hidden search fields on phones and TVs**: a search field behind an icon or modal is opened first, including fields revealed by scripts only after load.
- **Search froze for seconds after Enter**: sites, channels and film series are now looked up in the background, and the remote stays on the card you moved to while more results come in.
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
