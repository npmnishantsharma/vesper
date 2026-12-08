# Contributing to Vesper

Bug reports, reproducible tests, accessibility improvements and focused pull requests are welcome.

## Development setup

Use JDK 21, Android SDK 37 and build tools 36.0.0. Open the project in Android Studio or use the Gradle wrapper.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
git diff --check
```

See [development notes](docs/DEVELOPMENT.md) for the project structure and debug-only diagnostics. Configure a private development endpoint before using diagnostics; never expose the unauthenticated receiver publicly.

## Design and engineering guidelines

- Keep the native Compose UI consistent with Vesper's glass components and artwork themes.
- Prefer existing models, components and Media3 playback infrastructure.
- Keep gestures accessible and independent of sliders, scrolling and playback buttons.
- Use real provider lyric timing; do not invent timestamps.
- Keep unfinished features behind feature flags rather than advertising them.
- Respect provider access restrictions and user privacy. Do not include credentials, session cookies, signed URLs or private test media in commits.
- Add tests for state transitions, parsers and playback logic. Test UI changes on a real device when possible.

## Pull requests

Describe the issue, changes, tests run, device/Android version used and any limitations. Screenshots should use non-sensitive content. Keep changes focused and avoid unrelated formatting.

Contributions to Vesper's original code are offered under GPL-3.0-only. Include required third-party notices and confirm you have the right to contribute any included code or assets.

## Sharing improvements upstream

If you improve Vesper in a fork, please consider submitting your fixes and features to the original project as a pull request. This helps the community benefit from your work. When distributing modified builds, follow the source-code, change-notice and licensing obligations in [GPLv3](LICENSE). Upstream contribution is a community request, not an additional legal restriction.

For security vulnerabilities, follow [SECURITY.md](SECURITY.md) instead of opening a public issue.
