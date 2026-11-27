# Release update manifests

`lurg-notes-wear-update.json` is the canonical manifest that is published as
`https://notes.lurg.pro/wear/update.json`. It is validated against the client
model `ApkRelease` and `NativeUpdatePolicy` by
`:shared:testDebugUnitTest`.

Rules:

- `signing_certificate_sha256` must be the shared production certificate
  `053fe44fabe00e67309a277918606968f6225cf1c5a1eac31448f8c620b373c0`.
  Both `:mobile` and `:wear` pin this value.
- `apk_url` must match
  `https://notes.lurg.pro/download/lurg-notes-wear-<version_code>-<sha256>.apk`
  exactly.
- The referenced APK is an immutable release artifact and is not committed.
  Upload it to the URL before promoting the manifest.
- The manifest and APK must be published together; an APK from the previous
  Wear certificate cannot be installed as an update over the new one.
- Do not hand-edit a deployed manifest. Regenerate it from the signed APK and
  keep the checked-in copy as the source of truth.
