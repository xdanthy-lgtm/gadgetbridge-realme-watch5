# SPDX-License-Identifier: AGPL-3.0-or-later
"""Offline fixtures only. Do not invoke ADB, publish notifications or open audio."""
from pathlib import Path
import runpy
import subprocess
import unittest

probe = runpy.run_path(str(Path(__file__).resolve().parents[1] / "hfp_idle.py"))
HEADER = """Profile: A2dpService
  mActiveDevice: 11:22:33:44:55:66
Profile: HeadsetService
  mActiveDevice: null
  mAudioRouteAllowed: true
  Telecom.isInCall(): false
  Telecom.isRinging(): false
"""
DEVICE = """  ==== StateMachine for 11:22:33:44:55:66 ====
    mConnectionState: 2
    mAudioState: 10
    mHsClientAudioPolicy: BluetoothSinkAudioPolicy{mCallEstablishPolicy: 2, mConnectingTimePolicy: 0, mInBandRingtonePolicy: 1}
"""
LOG = "      rec[2]: ... STACK_EVENT: arg1=0, arg2=0, obj=EVENT_TYPE_"
AUDIO = "    mScoManagedByAudio: true\n    mBluetoothHeadsetDevice: null\n"


class IdleTest(unittest.TestCase):
    def snapshot(self, bluetooth, audio=AUDIO, package="package:com.whatsapp uid:12345"):
        # Feed only local fixtures through the actual two device-side sed filters.
        stub = """cmd() { printf '%s\\n' "$PACKAGE"; }
dumpsys() {
case "$1" in
bluetooth_manager) printf '%s' "$BT" ;;
audio) printf '%s' "$AUDIO" ;;
esac
}
"""
        filtered = subprocess.run(["sh"], input=stub + probe["SNAPSHOT"], check=True,
                                  env={"BT": bluetooth, "AUDIO": audio, "PACKAGE": package},
                                  text=True, capture_output=True).stdout
        for secret in (":", "SECRET", "55555555", "12345", "11:22", "XX:XX", "valInt", "rec["):
            self.assertNotIn(secret, filtered)
        return probe["summary"](filtered)

    def test_inactive_is_not_unknown_and_a2dp_is_ignored(self):
        self.assertEqual(self.snapshot(HEADER + DEVICE + "Profile: GattService\n" + DEVICE),
                         "HFP=1 reposo=si activo=0 audioSO=0 gestorSO=true claseReloj=? permite=true "
                         "estado=10 contestar,conectar=2,0 historial=? solicitudWA=?")

    def test_redacted_active_and_mapped(self):
        address = "XX:XX:XX:XX:55:66"
        result = self.snapshot(HEADER.replace("null", address) + DEVICE,
                               AUDIO.replace("null", address) +
                               "    mBluetoothHeadsetDevice.DeviceClass: 0x0704\n")
        self.assertIn("activo=1 audioSO=1 gestorSO=true claseReloj=1", result)

    def test_no_inference_on_missing_or_malformed_fields(self):
        self.assertEqual(self.snapshot("Profile: HeadsetClientService\n" + DEVICE), "HFP | sin datos | audioSO=0")
        result = self.snapshot(HEADER.replace("null", "SECRET") +
                               DEVICE.replace("Policy: 2", "Policy: 9"), "")
        self.assertIn("activo=? audioSO=?", result)
        self.assertIn("contestar,conectar=?", result)

    def test_never_assign_another_device_policy(self):
        other = DEVICE.replace("Policy: 2", "Policy: 1")
        self.assertIn("contestar,conectar=1,0", self.snapshot(
            HEADER + DEVICE.replace("State: 2", "State: 0") + other))
        self.assertIn("estado=? contestar,conectar=?", self.snapshot(HEADER + DEVICE + other))
        self.assertIn("HFP=?", self.snapshot(HEADER + DEVICE + other.replace("State: 2", "State: 1")))

    def test_only_bounded_hal_tags_after_last_marker(self):
        answer = LOG + "ANSWER_CALL[4], valString=SECRET\n"
        def transitions(digits):
            return "".join(LOG + f"AUDIO_STATE_CHANGED[2], valInt={i}, device=SECRET\n" for i in digits)
        rows = HEADER + DEVICE + transitions("1") + answer + transitions("10")
        rows += answer + transitions("12301") + LOG + "DIAL_CALL[7], valString=55555555\n"
        self.assertIn("historial=A1230", self.snapshot(rows))
        self.assertIn("historial=A", self.snapshot(rows + answer +
                      LOG + "HANGUP_CALL[5], valString=SECRET\n" + transitions("12")))
        self.assertIn("historial=?", self.snapshot(HEADER + DEVICE + transitions("120")))

    def test_refuse_busy_and_hide_history_if_idle_not_confirmed(self):
        self.assertEqual(probe["summary"]("InCall=true"), "HFP | ocupado")
        self.assertEqual(probe["summary"]("Ringing=true"), "HFP | ocupado")
        result = self.snapshot(HEADER.replace("false", "-") + DEVICE + LOG + "ANSWER_CALL[4], ...\n")
        self.assertIn("reposo=?", result)
        self.assertIn("historial=?", result)

    def test_only_whatsapp_explicit_output_for_current_user(self):
        def request(uid, kind, client="12345"):
            return (f"00:00 setCommunicationRouteForClient for uid: {client} device: "
                    f"AudioDeviceAttributes: role:output type:{kind} addr:XX:XX name:SECRET "
                    f"isPrivileged: false from API: setCommunicationDevice() from u/pid:{uid}/77\n")
        selection = request("12345", "earpiece")
        rows = AUDIO + selection + request("12345", "bt_sco_hs")
        rows += request("123456", "speaker") + request("12345", "speaker", "123456")
        self.assertIn("solicitudWA=bt_sco_hs", self.snapshot(HEADER + DEVICE, rows))
        self.assertIn("solicitudWA=earpiece", self.snapshot(HEADER + DEVICE, rows + selection))
        self.assertIn("solicitudWA=other", self.snapshot(HEADER + DEVICE, rows + request("12345", "SECRET")))
        for package in ("", "package:com.whatsapp.w4b uid:12345", "package:com.whatsapp uid:1.*",
                        "package:com.whatsapp uid:12345\npackage:com.whatsapp uid:23456"):
            self.assertIn("solicitudWA=?", self.snapshot(HEADER + DEVICE, rows, package))

    def test_host_never_echoes_unexpected_values(self):
        report = probe["summary"]("HFP\nactive=SECRET\nDEVICE\nstate=2\npolicy=SECRET\n")
        self.assertNotIn("SECRET", report)


if __name__ == "__main__":
    unittest.main()
