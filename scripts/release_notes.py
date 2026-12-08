#!/usr/bin/env python3
"""Validate a release tag and extract its exact changelog section."""
import argparse
import re
from pathlib import Path


def release_notes(tag: str, changelog: str, gradle: str) -> tuple[str, int, str]:
    if not re.fullmatch(r"v(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?", tag):
        raise ValueError("Use a version tag such as v0.1.0 or v0.2.0-beta.1.")
    version = tag[1:]
    names = re.findall(r'^\s*versionName\s*=\s*"([^"]+)"\s*$', gradle, re.M)
    codes = re.findall(r'^\s*versionCode\s*=\s*(\d+)\s*$', gradle, re.M)
    if names != [version] or len(codes) != 1 or int(codes[0]) <= 0:
        raise ValueError("Tag must match app/build.gradle.kts versionName and a positive versionCode.")
    headings = list(re.finditer(r"^##\s+(.+?)\s*$", changelog, re.M))
    matching = [(i, h) for i, h in enumerate(headings)
                if re.match(r"^\[" + re.escape(version) + r"\](?:\s|$)", h.group(1))]
    if len(matching) != 1:
        raise ValueError(f"CHANGELOG.md must contain exactly one ## [{version}] section.")
    i, heading = matching[0]
    end = headings[i + 1].start() if i + 1 < len(headings) else len(changelog)
    notes = changelog[heading.end():end].strip()
    if not notes:
        raise ValueError("Release notes cannot be empty.")
    return version, int(codes[0]), notes + "\n"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--tag", required=True)
    parser.add_argument("--notes", type=Path, required=True)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        version, code, notes = release_notes(args.tag, Path("CHANGELOG.md").read_text(),
                                             Path("app/build.gradle.kts").read_text())
    except ValueError as error:
        parser.error(str(error))
    args.notes.write_text(notes)
    if args.output:
        with args.output.open("a") as output:
            print(f"version={version}\nversion_code={code}", file=output)


if __name__ == "__main__":
    main()
