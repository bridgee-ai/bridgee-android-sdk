# Host manifest security regression

This synthetic app merges the actual unsigned release AAR into two host apps.
`inherited` leaves network/storage policy at Android defaults. `strict` explicitly
disables cleartext traffic and legacy external storage, without `tools:replace`.
Neither fixture needs customer credentials, an emulator, installation or signing.

From the SDK root, build the release AAR, then run:

```
gradle -p tests/manifest-consumer processInheritedDebugMainManifest processStrictDebugMainManifest
python3 tests/test_consumer_manifest.py
```

The old SDK manifest injected both application policies into the default host
and conflicted with the strict host. The SDK should request its two network
permissions while preserving the host's application policy. Apps needing local
HTTP development endpoints must configure their own debug/domain-scoped policy;
the library must not enable cleartext for every consuming application.

This checks manifest merging, not TLS transport or a device attribution journey.
