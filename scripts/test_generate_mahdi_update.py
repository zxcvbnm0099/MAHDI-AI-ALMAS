"""Offline checks for MAHDI AI ALMAS update manifest generation."""
import hashlib
from pathlib import Path
import tempfile
import unittest

from generate_mahdi_update import ASSET_NAME, build_manifest


class GenerateMahdiUpdateTest(unittest.TestCase):
    def test_manifest_uses_the_real_apk_and_release_metadata(self):
        with tempfile.TemporaryDirectory() as temp:
            apk = Path(temp) / ASSET_NAME
            payload = b"signed apk bytes"
            apk.write_bytes(payload)
            block = {
                "version_code": 201,
                "version_name": "2.1.0-MAHDI-ALMAS",
                "changelog": ["Floating bubble fixes"],
            }
            manifest = build_manifest(apk, "zxcvbnm0099/MAHDI-AI-ALMAS", block)
            self.assertEqual(manifest["versionCode"], 201)
            self.assertEqual(manifest["versionName"], "2.1.0-MAHDI-ALMAS")
            self.assertEqual(manifest["sizeBytes"], len(payload))
            self.assertEqual(manifest["sha256"], hashlib.sha256(payload).hexdigest())
            self.assertEqual(
                manifest["apkUrl"],
                "https://github.com/zxcvbnm0099/MAHDI-AI-ALMAS/releases/latest/download/mahdi-ai-almas.apk",
            )
            self.assertEqual(manifest["mirrorUrls"], [manifest["apkUrl"]])
            self.assertFalse(manifest["force"])

    def test_invalid_asset_name_and_repository_are_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            apk = Path(temp) / "other.apk"
            apk.write_bytes(b"test")
            block = {"version_code": 1, "version_name": "1.0.0", "changelog": []}
            with self.assertRaises(ValueError):
                build_manifest(apk, "zxcvbnm0099/MAHDI-AI-ALMAS", block)
            apk = Path(temp) / ASSET_NAME
            apk.write_bytes(b"test")
            with self.assertRaises(ValueError):
                build_manifest(apk, "not-a-repository", block)


if __name__ == "__main__":
    unittest.main()
