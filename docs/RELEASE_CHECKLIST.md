# Vesper v0.1.0 release checklist

Prepared 8 December 2026. Assumes an initial GitHub Releases distribution of a signed Android APK. A Play Store or other store release needs additional channel-specific review.

## Version and repository

- [x] Application ID: `in.nishantapps.vesper`.
- [x] Current Gradle version: `0.1.0`, version code 1.
- [x] README, changelog, privacy policy, contribution guide, security policy and credits prepared.
- [x] Downloads and Sleep timer feature flags disabled.
- [ ] Confirm the public repository name, maintainer contact and release tag.
- [ ] Review repository history and tracked files for secrets, account data, personal diagnostics and signing material.
- [ ] Confirm the existing GPLv3 license applies to the project and review all dependency and asset licenses; provide corresponding source and required notices for distributed binaries.
- [ ] Review authorization and applicable terms for online music, account integration, artwork and lyrics before distribution. Remove or disable any integrations that cannot be distributed permissibly.
- [ ] Review the privacy policy, provide a contact, and publish at a stable URL.

## Build and sign

- [ ] Run `./gradlew :app:testDebugUnitTest :app:assembleRelease` from the final candidate commit.
- [ ] Configure the release environment and stable signing key according to [RELEASING.md](RELEASING.md). Do not commit the keystore, passwords or signing credentials.
- [ ] Confirm the tag-triggered workflow signs the release APK and verifies the pinned certificate; no debug or unsigned APK is published.
- [ ] Verify the signature using `apksigner verify --verbose --print-certs <signed-apk>`.
- [ ] Verify the application ID, version, manifest permissions and absence of debug behavior in the signed release artifact.
- [ ] Confirm the custom error reporter remains disabled in release; do not distribute the debug APK, which contacts a development endpoint.
- [ ] Compute a SHA-256 checksum of the final signed APK.
- [ ] Keep the signing key securely backed up for future updates.

## Test on Android devices

Latest observed debug verification: 209 unit tests passed, debug APK assembled. This is not evidence of a signed production build or device-level validation.

- [ ] Fresh install: onboarding targets, blur fallback, Next, Skip, Done and persistence after restart.
- [ ] Verify on an older supported Android device and Android 12/13+; include different screen sizes and a launcher widget.
- [ ] Local audio: import, playback, seek, queue, pause/resume and restart.
- [ ] Online catalog: loading, search, network loss, missing audio and retry; test only authorized content.
- [ ] Account: optional sign-in, failure handling, disconnect and private session cleanup.
- [ ] Player layouts, gestures, seek ring and mini-player transitions; verify touch controls and accessibility.
- [ ] Background playback, notification controls, Bluetooth, interruptions and audio settings.
- [ ] Lyrics availability, timing, text layout and widget updates.
- [ ] Playlists, export/import, history clearing and insights clearing.
- [ ] Confirm hidden features are absent and existing saved audio stays accessible.
- [ ] Check offline behavior, performance, crashes and application data removal.

## Publish

- [ ] Commit the reviewed source and documentation; create a matching `v0.1.0` tag.
- [ ] Push the matching tag after review. The workflow creates a GitHub release with the corresponding [changelog](../CHANGELOG.md) section.
- [ ] Attach the signed APK and its checksum, not the debug APK.
- [ ] Add actual screenshots from the release build and link privacy and license information.
- [ ] Verify installation from the published artifact on a clean device.
- [ ] If using an app store, separately verify its current target-SDK, signing, testing, privacy disclosure, account and content requirements.

## Known release limitations

The first candidate still requires device QA, signing, dependency-license review and provider-distribution review. True crossfade, full download management, service-based sleep timer and complete app backup remain out of scope.
