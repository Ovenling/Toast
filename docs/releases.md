# Toast APK releases

The **Toast APK and release** workflow uses the checked-in Gradle wrapper and the
Android SDK and Build Tools provided by GitHub’s Ubuntu 24.04 runner. It runs the
debug unit tests and release lint, then assembles the optimized release APK.
Pushing a version tag starts the workflow.

## Configure the repository

Before pushing the first tag, enable **Immutable releases** and restrict
creation, updates and deletion of `v*` tags to release maintainers. GitHub
returns the immutable status after publication, so a failed status check
may still leave a published release.

Build and signing jobs have read-only repository access. Only the publish
job requests `contents: write` and `attestations: read` with the built-in
`GITHUB_TOKEN`. The two signing secrets are available only to the signing
step.

In **Settings → Secrets and variables → Actions**, add these repository secrets.

| Secret | Value |
| --- | --- |
| `TOAST_KEYSTORE_BASE64` | Base64 encoding of the single-key PKCS#12 release keystore |
| `TOAST_KEYSTORE_PASSWORD` | Password for that keystore and its key |

Use the dedicated Toast release keystore (`release.p12`, alias `toast`) for
this and future releases. The signing key differs from the development
builds 0.2.21–0.2.23. Version 0.1.1 uses Android version code 2. Back up
any important data before removing a development build for a fresh install.

The workflow checks the signed APK against this release certificate SHA-256
fingerprint, computed from the DER-encoded public certificate.

`8514f4ec95dc90b2a33cb9f6d842dc73608f4dda1dbb489782e586ebb2d39d98`

Keep the keystore and its password out of Git. With GitHub CLI on Linux, set
the secrets like this. Enter the password at the second command's prompt.

```sh
base64 -w0 /path/to/toast-signing.p12 | gh secret set TOAST_KEYSTORE_BASE64 --repo ovenling/toast
gh secret set TOAST_KEYSTORE_PASSWORD --repo ovenling/toast
```

## Saved data in development builds

This build accepts Room database version 4 and JSON schema 2. Earlier database and editor files stay in place when Toast rejects them. A matching Android signing key allows the APK update but does not upgrade saved data. Use a fresh test profile to check the current build and keep any older installation with important content intact.

## Publish a version

Increase `versionCode` for each new Android update and set `versionName` in
`app/build.gradle.kts`. Push the exact matching numeric tag, such as
`v0.1.1`. The workflow checks the tag and commit against the push event
and uses that commit for both signing and publication.

The signing job verifies the unsigned APK’s SHA-256 before the signing
step runs. It checks the application ID, version, signature and alignment,
then records the SHA-256 of the resulting `SHA256SUMS` file. The publish
job verifies that digest and the APK bytes before contacting GitHub.
The only release assets are `toast-VERSION.apk` and `SHA256SUMS`.

The publisher retries draft lookup and attestation verification if GitHub
needs time to show them. Each check allows up to two minutes of backoff.
It never retries release creation, uploads or publication automatically.

A retry can resume a matching draft. It uploads only missing files and
stops on an unexpected file, a conflicting digest or a changed tag. It
checks the draft again before publishing, then verifies the immutable
release, published asset digests and attestation. If the release was
already published, verify the existing release before deciding whether
a new version is needed.

Download the APK from GitHub Releases. With GitHub CLI, verify the download
using `gh release verify-asset TAG FILE -R Ovenling/Toast`.
