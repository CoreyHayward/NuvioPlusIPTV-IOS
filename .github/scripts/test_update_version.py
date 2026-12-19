# Copyright (C) 2026 ghbarker
# Originally developed for Nuvio + IPTV
# https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
# SPDX-License-Identifier: GPL-3.0-only

import unittest

from update_version import next_release


class ReleaseVersionTest(unittest.TestCase):
    def test_migrate_before_testing(self):
        legacy = ["downloader", "1.2.0-beta.6.2", "1.1.0-beta.6-iptv.3"]
        for base in ("1.1.0-beta.8", "1.2.0-beta.8"):
            with self.assertRaises(ValueError):
                next_release(base, legacy, "beta")
            version, tag, code = next_release(base, legacy, "stable")
            self.assertEqual(base.split("-")[0], version)
            self.assertEqual(version, tag)
            self.assertGreater(code, 108602)

    def test_tests_then_hotfix_then_more_tests(self):
        tags = ["1.2.9", "1.2.10", "test-1.2.10-beta.40"]
        codes = []
        for n in range(1, 13):
            version, tag, code = next_release("1.3.0-beta.1", tags, "beta")
            self.assertEqual(f"1.2.11-beta.{n}", version)
            self.assertEqual("test-" + version, tag)
            tags.append(tag)
            codes.append(code)
        version, tag, code = next_release("1.2.0-beta.8", tags, "stable")
        self.assertEqual("1.2.11", tag)
        codes.append(code)
        tags.append(tag)
        version, _, code = next_release("1.3.0", tags, "beta")
        self.assertEqual("1.2.12-beta.1", version)
        codes.append(code)
        self.assertEqual(sorted(set(codes)), codes)
        self.assertGreater(next_release("1.3.0", tags, "stable")[2], code)


if __name__ == "__main__":
    unittest.main()
