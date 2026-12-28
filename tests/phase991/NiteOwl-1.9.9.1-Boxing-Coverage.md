# Fight Night sources and photography · 1.9.9.1

## Haney–Paro

As checked on December 6, 2026, Chase Center and Top Rank both announce Devin Haney vs. Liam Paro for December 19 in San Francisco. They put the DAZN PPV broadcast start at 5 p.m. Pacific. A venue entry or door time can be earlier. The announced time is not a guaranteed ring-walk time. Brian Norman Jr. vs. Abel Ramos is announced as the co-feature. Top Rank subsequently announced additional undercard bouts. See [venue announcement](https://www.chasecenter.com/news/haney-vs-paro-announcement-20261219/) and [promoter announcement](https://toprank.com/news/tickets-on-sale-now-for-devin-haney-liam-paro-welterweight-unification-showdown-at-chase-center-in-san-francisco).

The approved general boxing calendar did not contain Haney or Paro in the downloaded snapshot. The original promoter integrations cover particular stables, and the MMA scoreboards do not fill that gap. New calendar subscriptions supply independent event records. No production rule names either fighter. A channel becomes available only through the existing subscription and corroborating program/event evidence.

## Runtime discovery

| Source | What the app consumes | Refresh behavior |
|---|---|---|
| The Company Chronicle | Published boxing calendar, including internationally promoted cards, named headliners, time, location and available title descriptions. The selected event's linked structured page can supply additional listed bouts and broadcaster. | Calendar cached for six hours. Detail refreshed on demand against the normal event-detail cache. [Calendar](https://thecompanychronicle.com/feed/fights.ics) |
| Combat Calendar | Publisher-provided iCalendar export. Looks for actual boxing events with a matchup, a published event date and identifiable boxing coverage. Extracts a broadcaster when explicitly named. Concerts, interviews and other sports are excluded. | One-hour calendar cache. Advances through published calendar windows toward 91 days ahead, overlapping boundary days. Missing, inaccessible or truncated exports can reduce coverage. [Export](https://www.combatcalendar.com/events/?ical=1) |
| World Boxing Association | Factual upcoming sanctioned bouts in the official world and regional schedule. Includes opponents, title or eliminator and announced location. A date without a time displays Time TBA. Does not copy WBA portraits. | Standard official schedule cache, 15 minutes. [WBA schedule](https://www.wbaboxing.com/wba-fights-schedule) |
| Matchroom and Queensberry | Existing event and card sources including event art and named fighter images when supplied. Matchroom's published event search can locate an older fight card to resolve an exact-name portrait. An archived page used for photography cannot create a scheduled fight. | Existing schedule cache preserved. Successful secondary portrait lookups cached for 30 days. |
| Boxing Schedule | Existing device-side calendar subscription. | Existing cache and newly supplemented coverage. [Calendar](https://www.boxingschedule.info/calendar/boxing.ics) |
| UFC, PFL, RIZIN, ONE, BKFC, GLORY, WWE and AEW | Existing sources, status logic and card detail paths continue. Fight Night's artwork loader serves all of these views. | Existing event-specific refresh intervals apply. |

## Other sources evaluated

- Top Rank and official venue announcements were used for independent verification. Top Rank restricts automated extraction and reuse. The app does not import Top Rank's pages or photographs. [Terms](https://toprank.com/terms-of-use)
- DAZN is a broadcaster when confirmed by event metadata. Its subscriber and non-subscriber terms restrict automated extraction. A DAZN mention neither authorizes a stream nor identifies a matching IPTV channel. [Terms](https://www.dazn.com/en-JO/help/articles/16518248940957-terms-and-conditions-of-use-non-subscribers)
- No Limit’s official event page provided a cross-check for the Tszyu–Lara card. Its terms require permission for reuse and restrict automated retrieval. The Ring likewise requires consent for automated extraction. [No Limit terms](https://nolimitboxing.com.au/terms-conditions) · [The Ring terms](https://www.ringmagazine.com/terms)
- PBC’s schedule returned a restricted response during the check. Golden Boy had a public upcoming event page, but a grant to reuse its photography was not established. Neither source is a direct automated importer. Their events can appear through the integrated calendars.
- WBC, WBO and IBF publish upcoming fights or bouts. This build uses their title designations when supplied by an integrated source. A purse bid, sanctioning order or proposed opponent alone is not a scheduled bout. Direct licensed feeds were not established for this build. [WBC](https://wbcboxing.com/en/events/) · [WBO](https://wboboxing.com/) · [IBF](https://www.ibf-usba-boxing.com/)
- FightNights, BoxRec and BoxingScene retain the restrictions documented in the baseline. No new permissions, paid services, account credentials or bypasses were introduced.

## Artwork coverage and limits

Named sides in the same official bout supply primary artwork. In the absence of a usable boxing portrait, the app checks up to two Matchroom event search results and requires the exact full fighter name in the same competitor element as the portrait. On other sports, and when that lookup fails, the licensed fallback checks the exact person page, combat occupation, named free lead image, Commons file data, author and accepted license. It does not run a general image search. Credits for secondary images appear under Event Info. The player does not infer identity from nationality, surname alone, a network logo or another similar-looking athlete.

Fetched artwork stays on the device. A bounded image fetcher decodes proportionately, keeps valid local images on refresh failure and uses a short retry budget. Cached metadata and artwork can be evicted by Android. A portrait host may block a request, withdraw an image, return a placeholder, change its schema or have no reusable headshot. Some smaller promotions provide only an event poster or a subset of undercard images. The branded matchup layout supplies names and event information until an appropriate image is available.

Only confirmed upcoming listings and provider-confirmed live status are shown. Calendars do not establish live status. Third-party listings may be incomplete or revised before an official update reaches the feeds. The app cannot promise every fight, every undercard or an authorized broadcast for every subscriber.

The portrait acceptance sample resolved Haney and Paro through separate exact-name entries on official Matchroom cards. The checked PNGs were 199 × 350 and 333 × 500, respectively. Diaz–Chaves illustrated the undercard limit particularly well: its official page listed ten bouts but only two distinct named fighter-photo positions with uploaded portraits. Theme silhouettes trigger secondary lookup. The testing report lists the additional card samples.
