# Security and commercial readiness

**Distribution status:** private physical testing. Commercial clearance is outstanding.

The recovered signing key was checked against both previous production binaries. The project signing script refuses a different certificate or package and checks version code, alignment and the absence of debuggable/test-only flags. Only public certificate details belong in the testing report. Neither private signing files nor subscriber credentials are included in the downloads.

The retained signer identifies itself as NiteOwl Fresh Debug. It supports upgrades for the installed base. Historical custody and development-grade protection still require owner-controlled secure backup and a tested commercial signing/migration policy. Store policy review, ownership verification, recovery and protection of the release repository are open. Signing with an unrelated key would break existing upgrades. No rotation or commercial account system was introduced.

Existing encrypted credential storage, user-confirmed package updates and signer/version checks are retained. The new Local display directory lives in app-private persistent storage. It stores a hashed channel identifier, market, number and display name. It stores no stream URLs or provider passwords. Temporary cache cleanup does not delete it. Android backup remains disabled. Legacy user-entered HTTP provider URLs still present a privacy risk. Define customer-facing transport and privacy policies before sale.

| Area | Commercial decision |
|---|---|
| Weather | The current free hosted Open-Meteo plan is for non-commercial use. For Las Vegas, the US National Weather Service offers an open, free US forecast API. A migration needs a descriptive User-Agent, cached point-to-grid lookup, rate-limit handling and verification of the chosen forecast and observation products. Keep the existing service for private testing. [Open-Meteo plans](https://open-meteo.com/en/pricing) · [NWS API](https://www.weather.gov/documentation/services-web-api) |
| Schedules, live results, logos and photography | Public scoreboards and promoter sites demonstrate availability. Obtain written permission or a documented license for commercial access, territories, display and caching. Review each graphic separately. A customer-supplied playlist grants no blanket rights in sports assets. |
| Alternatives | Wikidata structured data is CC0 and can supply stable identifiers and selected event facts. Its community data has no live-score guarantee and external images carry their own licenses. OpenLigaDB is a candidate for limited competitions. Validate dataset obligations and hosted-service permission before integration. A contract with a league or licensed score supplier is another option subject to owner approval. [Wikidata licensing](https://www.wikidata.org/wiki/Wikidata:Licensing) · [OpenLigaDB](https://www.openligadb.de/) |
| Other retained services | Review YouTube embedded-player visibility and fallback behavior against current publisher rules. Obtain asset provenance, user consent disclosures and distribution-channel approval for the sideload updater. [YouTube requirements](https://developers.google.com/youtube/terms/required-minimum-functionality) |
| Dependencies | No new runtime dependency or manifest permission was needed for these corrections. The previous component inventory and advisory snapshot are included under tests/classic20. This release does not claim a new independent security assessment. |

Customer billing, license activation and Elite remain outside this update. Resolve commercial data, asset, privacy and signing issues before accepting payment.
