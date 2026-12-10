# Releasing

Two workflows, and nothing else builds a release:

1. **Weekly Safe Upstream Sync** (`sync-upstream.yml`) merges upstream into `custom`, compile-checks it, and fast-forwards `custom` if the merge is clean. It publishes nothing.
2. **Release** (`release.yml`) runs on pushes to `custom` and publishes a GitHub release only when `versionName` in `app/build.gradle.kts` changed. To ship: bump `versionName` and `versionCode`, push to `custom`. The release is tagged `v<versionName>-custom` and carries every APK. An existing tag is never rebuilt. It can also be run by hand from the Actions tab.

Signing uses four repository secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
