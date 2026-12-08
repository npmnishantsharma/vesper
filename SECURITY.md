# Security policy

Vesper is preparing its first public release. The current candidate is v0.1.0. No ongoing support or response-time guarantee has been established.

## Reporting a vulnerability

Please do not publicly post credentials, cookies, private media, signed URLs, exploit details or personal information.

Use GitHub's private vulnerability reporting feature if it is enabled for this repository. Otherwise, ask the maintainer for a private reporting channel without revealing the vulnerability in a public issue.

Include the affected app version, Android version, a concise impact description, and reproducible steps using an account and content you are authorized to test. Redact any secrets and avoid accessing other users' data.

## Scope

Relevant issues include account-session handling, unintended network disclosure, file handling, playback intents, unsafe exports, dependency vulnerabilities and exposure of debug diagnostics.

Use a release build when evaluating public-release privacy. Debug builds intentionally enable a development error reporter and should not be distributed publicly.

## Maintainer notes

Enable private vulnerability reporting before publishing, review dependency advisories, remove secrets and personal data from release artifacts and repository history, and protect release signing keys. See the [release checklist](docs/RELEASE_CHECKLIST.md).
