# Releasing ExpiryWatch

How release APKs are signed and published. For everyday debug builds, see
[Building](README.md#building) in the README.

## Signing

Release builds are minified with R8. To sign them with your own key, create `keystore.properties`
in the project root (it's git-ignored):

```properties
storeFile=path/to/release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Local builds without this file and ordinary CI builds use a debug key. Use these builds only
for testing. A published update must use the same signing certificate as the previous release.

The Release workflow uses these repository secrets under **Settings → Secrets and variables → Actions**.

| Secret | Value |
|--------|-------|
| `RELEASE_KEYSTORE_BASE64` | The keystore file, base64-encoded on a single line (`base64 -w 0 release.jks`) |
| `RELEASE_KEYSTORE_PASSWORD` | The keystore password |
| `RELEASE_KEY_ALIAS` | The key's alias |
| `RELEASE_KEY_PASSWORD` | Optional: the key's password, if it differs from the keystore's |

## Publishing a release

Run the [integration checklist](CONTRIBUTING.md#stabilization-checklist) before tagging.
Replace “Unreleased” in the [changelog](CHANGELOG.md) with the version and date. Link to
the previous tag for older notes so the working copy stays short.

The release workflow publishes a [GitHub release](https://github.com/abhi-k9/ExpiryWatch/releases)
with signed APKs of both flavors and their SHA-256 checksums. Choose one of these two methods.

- In the Actions tab, open **Release**, choose **Run workflow** and enter the version, such as
  `1.2.0`. The workflow tags the branch's latest commit as `v1.2.0`.
- Or push a tag: `git tag v1.2.0 && git push origin v1.2.0`.

The version sets the app's version name (`1.2.0`) and version code (`10200`), so each part must be
between 0 and 99. Local builds are version `1.0.0` unless you pass
`-Pexpirywatch.versionName=1.2.0`. The workflow refuses to publish without the signing secrets.

The release job decodes its key into a temporary file for the duration of the build. Passwords
come from the step environment. Keep the Gradle configuration cache disabled for this job.

## Verify an update

Download the two APKs and `SHA256SUMS.txt` from the published release into one folder.
Run `sha256sum -c SHA256SUMS.txt`. For each APK, use Android SDK Build Tools to check
`apksigner verify --print-certs FILE.apk` against the previous release’s certificate and
`aapt2 dump badging FILE.apk` against the intended application ID and version.
Keep both R8 mappings available for [local crash diagnosis](README.md#diagnostics).
