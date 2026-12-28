# Changelog

Only the current version is kept here: each `vX.Y.Z` tag publishes the TV and Android APKs, and this section becomes the release notes.

## 2.36.0

### ✨ New
- **18+ content switch in Settings**: Your data → 18+ content hides adult history, channels, sites, sources, the 18+ tab and adult search results; showing it asks once. Hold OK on a channel card to mark or unmark it 18+, or remove it from Channels.
- **18+ sites list in Settings**: Your data → 18+ sites lists every channel already added; mark or unmark each site there (white focus ring on every row) or add a new site address. Marked sites hide while 18+ is off and return when it is shown.
- **Channel videos in You watched**: a video watched from a site channel is kept with its poster and time left, and the card reopens the channel straight on that video, resuming where it was left. Adult entries are hidden while 18+ is off.
- **The channel screen uses the app's own design**: the side rail and tabs, header with Reset and Open site, search box, Categories and one Filters row (filter choices, toggles and tags), a Catalogs row above a poster grid of videos, and the app's spinner, empty and error states.
- **Film series in the 18+ tab**: a row of its own under Movies, with more than 20 collections, from vintage classics to today's. Search finds them too while 18+ is shown.
- **More film series on Movies**: a Dark & Twisted section (Sin City, erotic thrillers, femme fatales, Dracula and more). American Pie moved to the 18+ tab.

### 🔧 Changed
- **Channel pages open as light phone pages**: sites that serve a separate TV or desktop layout (Pornhub's script-only shelves, sxyprn's heavy desktop wall) now give the channel the same linked mobile pages on the projector, so every card is a real link and pages load faster.
- **A site that moved to another address is followed** (`sex-studentki.gifts` → `x.sex-studentki.team`), and search boxes or labels drawn after the page finishes loading are picked up a few seconds later.
- **Movies and TV** open on the services at the top, so Studios and Film series are in view instead of scrolled away.

### 🐛 Fixed
- **Filters are first-class controls**: select menus, radio groups, checkboxes and link bars (Sort by / Show) become grouped filter controls with options, the active value and a group label; choice pills open the app's dialog and toggles (like Porn Wall's Vids Only) flip in place. Tags are quick-search chips in the same row, not a separate section.
- **Model, channel and uploader links inside video cards are catalogues**: card modules and model lists (with glued counters cleaned) join the Catalogs row, so Pornhub shows 35+ catalogues and sxyprn its model list; the catalog count matches the shelf.
- **Tag pages open and play**: the sxyprn result grid (`search_results`) is content, not page chrome, so tag links open their videos and a video played from a tag page reaches the player.
- **Advert cards are left out**: cards marked as ads or promoted, badge-labelled Sponsored/Ad, or from ad slots are excluded, and the channel cache version was raised so old cached ad rows are discarded.
- **Related videos work on Pornhub and sxyprn**: related blocks are found by id/class as well as heading, pages without a dedicated block fall back to other visible video cards, the current video is excluded even when its address carries the tag's query, and the player's related shelf opens and plays the chosen clip.
- **Continue watching from site channels shows up with 18+ shown**: watched channel videos with progress and time left appear on Home (and its More grid) while 18+ is shown, and stay hidden when it is off.
- **Downloads survive busy hosts and expired links**: when a host answers 429 or 503 (many video CDNs allow only two connections at once), a download now steps its connection count down and waits for a free place instead of failing after a few retries; other parts keep downloading, transient errors are retried with backoff (honouring Retry-After). If a signed link has expired (401/403/404/410), the video's page is read again in a hidden WebView and the fresh link is used, so paused, old failed or long downloads continue from where they stopped instead of stopping at 404. Video files under unknown extensions (such as sxyprn's `.vid`) are recognised from their content type instead of being read as a playlist, so the file name and extension are right from the start and the download starts sooner.
 - **Channel cards no longer show duplicate entries or tooltip junk**: a card's own title beats comma-list aria labels and bitrate/duration tooltips, long titles end where hashtags begin, and internal lines of one card are no longer mistaken for a grid.
- **Search result containers are not site chrome**: a class such as `search_results` no longer hides every card on tag and search pages.
- **Cards marked `hasActionMenu` keep their own links**: a card's kebab-menu class no longer makes its model or uploader links look like navigation chrome.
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
