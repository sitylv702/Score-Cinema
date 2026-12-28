# NITEOWL TV Classic 2.2.1 signing verification

Package `com.niteowltv.player`. Both production APKs have version 2.2.1 and code 49. The approved 2.2.0 APKs use code 47. Code 48 identifies the canceled Elite 2.2.1 candidate.

The Android SDK checked APK signatures (v2 and v3), zip alignment, package identity, version, and the absence of the debuggable and testOnly manifest flags. Each variant's certificate SHA-256 matches its 2.2.0 predecessor. The original certificate subject is CN=NiteOwl Fresh Debug. Public verification transcripts are included in the development source under tests/classic221.

Certificate SHA-256: `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`

Binary SHA-256 values:

```
aa693954d08f173eccc141690e756b95a8e7278464dc3ccd9b996d9bcde57239  NiteOwl-TV-2.2.1.apk
efa6846e80d739de7477495af06391ab55a81e3578c771fc8f1421daae2a69e6  NiteOwl-Mobile-2.2.1.apk
```

Use the APK matching your installed device variant. The private signing key is excluded from the archives.
