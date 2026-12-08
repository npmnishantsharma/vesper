import unittest
from release_notes import release_notes

GRADLE = 'versionCode = 2\nversionName = "0.1.1"\n'
CHANGELOG = """# Changelog

## [0.1.1] — Fixes

### Fixed
- Playback issue.

## [0.1.0] — Initial release

- Older notes.
"""

class ReleaseNotesTest(unittest.TestCase):
    def test_exact_section(self):
        self.assertEqual(release_notes("v0.1.1", CHANGELOG, GRADLE),
                         ("0.1.1", 2, "### Fixed\n- Playback issue.\n"))

    def test_wrong_tag(self):
        with self.assertRaises(ValueError):
            release_notes("v0.1.0", CHANGELOG, GRADLE)

    def test_missing_section(self):
        with self.assertRaises(ValueError):
            release_notes("v0.1.1", "## [0.1.0]\nOld", GRADLE)

    def test_duplicate_section(self):
        with self.assertRaises(ValueError):
            release_notes("v0.1.1", CHANGELOG + "\n## [0.1.1]\nDuplicate", GRADLE)

    def test_empty_section(self):
        with self.assertRaises(ValueError):
            release_notes("v0.1.1", "## [0.1.1]\n\n## [0.1.0]\nOld", GRADLE)

    def test_prerelease(self):
        self.assertEqual(release_notes("v0.2.0-beta.1", "## [0.2.0-beta.1]\nBeta notes.",
                         'versionCode = 3\nversionName = "0.2.0-beta.1"'),
                         ("0.2.0-beta.1", 3, "Beta notes.\n"))

    def test_invalid_tag(self):
        with self.assertRaises(ValueError):
            release_notes("v0.1.1;anything", CHANGELOG, GRADLE)

if __name__ == "__main__":
    unittest.main()
