# SPDX-License-Identifier: AGPL-3.0-or-later
"""All host and device processes are replaced. Tests never run Gradle, ADB or an installer."""
import contextlib
import io
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch

module = runpy.run_path(str(Path(__file__).resolve().parents[1] / "install95.py"))
install = module["install"]
APK = Path("watch-test.apk")


class LocalInstallTest(unittest.TestCase):
    def setUp(self):
        self.responses = {
            "badging": "package: name='nodomain.freeyourgadget.gadgetbridge.watchlab' "
                       "versionCode='269' versionName='2026.12.0-watch5-v9.5'",
            "devices": "List of devices attached\nsynthetic\tdevice",
            "model": "Pixel 9 Pro XL",
            "path": "package:/test/base.apk",
            "old": "a" * 64, "new": "a" * 64,
            "version": "versionCode=269 minSdk=24\n versionName=2026.12.0-watch5-v9.5"
        }
        self.installs = []

    def command(self, *args):
        if args[0] == "aapt":
            return self.responses["badging"]
        if args[0] == "signer":
            key = "new" if args[-1] == APK else "old"
            return "Signer #1 certificate SHA-256 digest: " + self.responses[key]
        if args[1] == "devices":
            return self.responses["devices"]
        self.assertEqual(args[:3], ("adb", "-s", "synthetic"))
        if args[3:5] == ("shell", "getprop"):
            return self.responses["model"]
        if args[3:6] == ("shell", "pm", "path"):
            return self.responses["path"]
        if args[3] == "pull":
            self.assertEqual(args[4], "/test/base.apk")
            return ""
        if args[3] == "install":
            self.installs.append(args[3:])
            return "Performing Streamed Install\nSuccess"
        if args[3:6] == ("shell", "dumpsys", "package"):
            return self.responses["version"]
        self.fail("Unexpected command")

    def attempt(self, *version):
        output = io.StringIO()
        with patch.dict(install.__globals__, run=self.command, sdk_tools=lambda: ("aapt", "signer")), \
                patch("shutil.which", return_value="adb"), contextlib.redirect_stdout(output):
            install(APK, *version)
        return output.getvalue().strip()

    def test_update_matches_and_reports_no_identifier(self):
        self.assertEqual(self.attempt(), "269 instalada | firma coincidente")
        self.assertEqual(self.installs, [("install", "-r", APK)])

    def test_refuse_other_phones_ambiguous_devices_unverified_signatures_and_packages(self):
        for key, value in [("devices", ""), ("devices", "a\tdevice\nb\tdevice"),
                           ("devices", "a\tunauthorized"), ("model", "other"),
                           ("path", ""), ("old", "b" * 64), ("new", ""),
                           ("badging", "unrelated package")]:
            with self.subTest(key=key), patch.dict(self.responses, {key: value}):
                with self.assertRaises(RuntimeError):
                    self.attempt()
                self.assertFalse(self.installs)

    def test_hardware_build_requires_270_and_matching_signer(self):
        args = ("2026.12.0-watch5-v9.6", "270")
        with self.assertRaises(RuntimeError):
            self.attempt(*args)
        for key in ("badging", "version"):
            self.responses[key] = self.responses[key].replace("269", "270").replace("v9.5", "v9.6")
        self.responses["new"] = "b" * 64
        with self.assertRaises(RuntimeError):
            self.attempt(*args)
        self.assertFalse(self.installs)
        self.responses["new"] = self.responses["old"]
        self.assertEqual(self.attempt(*args), "270 instalada | firma coincidente")
        self.assertEqual(self.installs, [("install", "-r", APK)])

    def test_private_view_keeps_previous_install_on_older_apk_or_signature_mismatch(self):
        args = ("2026.12.0-watch5-v9.7", "271")
        for key in ("badging", "version"):
            self.responses[key] = self.responses[key].replace("269", "270").replace("v9.5", "v9.6")
        with self.assertRaises(RuntimeError):
            self.attempt(*args)
        for key in ("badging", "version"):
            self.responses[key] = self.responses[key].replace("270", "271").replace("v9.6", "v9.7")
        with patch.dict(self.responses, new="b" * 64):
            with self.assertRaises(RuntimeError):
                self.attempt(*args)
        self.assertFalse(self.installs)
        self.assertEqual(self.attempt(*args), "271 instalada | firma coincidente")
        self.assertEqual(self.installs, [("install", "-r", APK)])

    def test_no_retry_on_missing_version(self):
        self.responses["version"] = "versionCode=267"
        with self.assertRaises(RuntimeError):
            self.attempt()
        self.assertEqual(len(self.installs), 1)


if __name__ == "__main__":
    unittest.main()
