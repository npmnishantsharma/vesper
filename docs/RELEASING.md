# Publishing signed Vesper releases

The workflow at [release.yml](../.github/workflows/release.yml) runs when a version tag such as `v0.1.0` is pushed. It builds a release APK, runs unit tests, signs the APK, checks the expected signing certificate and app version, and publishes the APK and SHA-256 checksum with notes extracted from the matching section of CHANGELOG.md. No unsigned or debug APK is published by the workflow.

## One-time setup

Create a permanent Android release key on your own trusted computer, or reuse the existing release key if one exists. For a first release, Android Studio's Generate Signed Bundle / APK wizard can generate a keystore. Keep an offline encrypted backup and never commit it. Use the same key for every release; replacing it breaks normal Android updates.

In GitHub repository Settings → Environments, create an environment named `release`. Restrict deployments to approved release tags and configure required reviewers if available. Under environment secrets add:

| Name | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64 encoding of the binary keystore (not encryption) |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Release key alias |
| `ANDROID_KEY_PASSWORD` | Key password |

On Linux, encode the keystore locally with `base64 -w 0 /path/to/vesper-release.jks`. On macOS use `base64 -i /path/to/vesper-release.jks | tr -d '\n'`. Paste directly into the GitHub secret field, not a file, chat or commit.

Add an environment variable (not a secret) named `ANDROID_CERT_SHA256` containing the SHA-256 certificate fingerprint of the same release key. Inspect it locally with:

```sh
keytool -list -v -keystore /path/to/vesper-release.jks -alias vesper
```

Replace the example alias with your actual alias. Copy the SHA256 fingerprint (not SHA1). Colons are accepted. The workflow refuses to publish if the signing certificate differs. Protect release tags and restrict access to the environment and repository. The private key is temporarily decoded only in the signing step and removed afterward.

## Publish a version

1. Complete the [release checklist](RELEASE_CHECKLIST.md).
2. Set `versionName` in `app/build.gradle.kts` to the version being released, and increment `versionCode` for every subsequent release.
3. Add a unique, nonempty section such as `## [0.1.1] — Bug fixes` to [CHANGELOG.md](../CHANGELOG.md). Use level-three headings for Added, Changed or Fixed. Only this version's body is used for release notes.
4. Commit and push the reviewed source and workflow. Create and push the matching tag; for example, for the first release:

```sh
git tag -a v0.1.0 -m "Vesper v0.1.0"
git push origin v0.1.0
```

The workflow automatically publishes the matching release after all checks pass. Tags with a suffix, such as `v0.2.0-beta.1`, are marked as prereleases. These must also match versionName and the changelog. Review Actions for failures; fix the issue before publishing another version. Existing releases are not overwritten automatically.

## Release assets

- `Vesper-v<version>.apk`: signed, verified release APK.
- `Vesper-v<version>.apk.sha256`: checksum for the signed APK.
- GitHub's tagged source archives and version-specific changelog notes.

The workflow signs APKs, not Git commits or Git tags. No keystore is generated automatically and no debug-key fallback is allowed. It does not perform the outstanding device, legal or privacy review for you.
