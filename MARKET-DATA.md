# Local TV Market data
ZIP lookup runs offline. ZIP codes are joined to counties and then to television markets. County assignments approximate market boundaries, especially for split counties and ZIPs spanning county lines. Missing ZIPs leave the previous preference intact. Available channels come exclusively from the active subscription.

- US ZIP and county coordinates from https://github.com/midwire/free_zipcode_data
- County market assignments from https://github.com/alex-patton/US-TVDMA-BY-COUNTY
- Coordinate time zones from https://github.com/darkskyapp/tz-lookup
- Station feed and city identifiers from https://github.com/iptv-org/database
- Additional station assignments adapted from Wikipedia contributors' lists of ABC, CBS, NBC, Fox and The CW affiliates by US state and list of PBS member stations, under Creative Commons Attribution-ShareAlike. Station membership and affiliations can change.

The v1.9.4 snapshot includes 42,158 ZIP codes, 210 market labels and 2,143 unambiguous station call signs. The app interprets the XMLTV channel ID and display names alongside the subscription's channel name, guide name and provider category. An identified market ranks above unresolved local entries. The time zone comes from ZIP coordinates, allowing two ZIPs in the same market to use different local clocks.
