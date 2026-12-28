# TV Guide ordering correction · Classic 2.0.2

The 2.0.1 default list could be correctly sorted underneath a restored provider category or numerical scroll position. The drawer itself enumerated provider insertion order. Word boundaries also missed provider labels that adjoin a marker to other text. These were independent ways a marathon could appear first.

Fresh entry opens All Channels at the first ranked row. An explicitly saved Local guide can use its fast local directory. Navigation within an open guide preserves the category and channel through guide or lineup refresh. An explicit 24/7 selection is supported. Its old saved row does not become the default at the next launch.

The guide adapter and provider drawer are populated from the same classification. Channels are partitioned into seven stable tiers. Normalized names, groups, guide names and available EPG channel identities identify 24/7 feeds. This rule precedes local ZIP priority. Ambiguous numeric strings embedded in larger numbers are ignored. All subscribed rows and provider categories remain accessible. Provider groups containing only marathon channels sort to the end, including groups with ordinary names. Regular provider order is retained within a channel tier. Favorites and Recent remain available as shortcuts.

The versioned local display directory records the marathon flag. The first visit after upgrading repopulates it from the existing local classification index. Later cached visits preserve the correction.

## Targeted verification

Six tests passed per production variant, including an actual Guide ListView and category dialog driven under Robolectric. The source ZIP contains case-level results. The fixture preloaded a Kids-first provider lineup, legacy saved Kids category and last-row position. The test checked all eight actual rendered channel labels, the seven priority tiers, membership and provider category order. It deliberately chose Kids, applied fresh EPG identities, replaced the lineup with reversed provider order, reopened the Guide in the same Activity and recreated the Activity with retained preferences. Another test reopened the on-disk Local index. Marker tests covered slash, hyphen, x, 247, Unicode punctuation, and markers attached to words and underscores.

The cached market/21,000-station regression, earlier default-order regression and held-Down/intentional-footer navigation tests ran on TV and mobile. Testing used controlled host fixtures. Provider downloads, live IPTV, an OS device reboot and physical Shield/phone navigation were not exercised.

## Upgrade and physical check

Install the appropriate 2.0.2 APK over 2.0.1. Both use com.niteowltv.player, version code 36, and the existing NiteOwl Fresh Debug signer. Signature and alignment were independently checked on each final artifact. No data reset is needed.

1. With your usual playlist and ZIP 89108, open TV Guide. In All Channels, the first available Las Vegas locals should lead, followed by national, entertainment, sports, news and other regular stations, then 24/7.
2. Open Categories. Inspect actual provider groups and select a Kids 24/7 group. Confirm its channels play. Refresh EPG and reload the lineup in that session. Confirm your deliberate choice is retained.
3. Force-stop and reopen. Confirm the default guide begins at the top again. Verify previously saved Favorites, Quick Switch and normal Back navigation on the device.


- NiteOwl-TV-2.0.2.apk SHA-256: `043fa404e233ef48330ac8a38fde067ecb49f50e782832ba2b78549980b325c2`
- NiteOwl-Mobile-2.0.2.apk SHA-256: `9d00a76a3c0073df73965d739f7e8aa504d46b40d7fb229677c672ccb167f2e0`
