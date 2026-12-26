# SPDX-License-Identifier: AGPL-3.0-or-later
"""One read-only snapshot, with allow-list filtering on the Android side of ADB."""
import re
import subprocess

# Use fixed sed replacements only. Never send dumps, identifiers or log lines to the host.
# The digits after an answer are HAL transitions, not BluetoothHeadset.STATE_AUDIO_*.
SNAPSHOT = r"""
dumpsys bluetooth_manager </dev/null 2>/dev/null | sed -nE '
/^[ ]*Profile: HeadsetService[ ]*$/,/^[ ]*Profile:/ {
s/^[ ]*Profile: HeadsetService[ ]*$/HFP/p
s/^[ ]*Telecom\.is(InCall|Ringing)\(\): (true|false)$/\1=\2/p
s/^[ ]*mActiveDevice: null$/active=0/p
s/^[ ]*mActiveDevice: ([[:xdigit:]Xx]{2}:){5}[[:xdigit:]Xx]{2}$/active=1/p
s/^[ ]*mAudioRouteAllowed: (true|false)$/allowed=\1/p
s/^[ ]*==== StateMachine for .+ ====$/DEVICE/p
s/^[ ]*mConnectionState: ([0-3])$/state=\1/p
s/^[ ]*mAudioState: (1[012])$/audio=\1/p
s/^[ ]*mHsClientAudioPolicy: BluetoothSinkAudioPolicy\{mCallEstablishPolicy: ([012]), mConnectingTimePolicy: ([012]), mInBandRingtonePolicy: [012]\}$/policy=\1,\2/p
s/^[ ]*rec\[[0-9]+\]: .*STACK_EVENT: arg1=[0-9]+, arg2=[0-9]+, obj=EVENT_TYPE_ANSWER_CALL\[4\], .*$/A/p
s/^[ ]*rec\[[0-9]+\]: .*STACK_EVENT: arg1=[0-9]+, arg2=[0-9]+, obj=EVENT_TYPE_AUDIO_STATE_CHANGED\[2\], valInt=([0-3]), .*$/\1/p
s/^[ ]*rec\[[0-9]+\]: .*STACK_EVENT: arg1=[0-9]+, arg2=[0-9]+, obj=EVENT_TYPE_(HANGUP_CALL|CONNECTION_STATE_CHANGED)\[[15]\], .*$/END/p
}' 2>/dev/null
# Compare the UID locally, for the current Android user only. No package list or UID leaves ADB.
wa=$(cmd package list packages -U --user current com.whatsapp </dev/null 2>/dev/null |
    sed -nE 's/^package:com\.whatsapp uid:([0-9]+)$/\1/p' 2>/dev/null)
case "$wa" in ''|*[!0-9]*|0) wa=unknown ;; esac
dumpsys audio </dev/null 2>/dev/null | sed -nE '
/setCommunicationRouteForClient for uid: '"$wa"' device: .* from API: setCommunicationDevice\(\) from u\/pid:'"$wa"'\/[0-9]+$/ {
s/^.* device: AudioDeviceAttributes: role:output type:(earpiece|speaker|bt_sco|bt_sco_hs|bt_sco_carkit|ble_headset) addr:.*$/WA=\1/p
t
s/^.*$/WA=other/p
}
s/^[ ]*mScoManagedByAudio: (true|false)$/managed=\1/p
s/^[ ]*mBluetoothHeadsetDevice: null$/mapped=0/p
s/^[ ]*mBluetoothHeadsetDevice: ([[:xdigit:]Xx]{2}:){5}[[:xdigit:]Xx]{2}$/mapped=1/p
s/^[ ]*mBluetoothHeadsetDevice\.DeviceClass: 0x0704$/watchClass=1/p
' 2>/dev/null
"""


def field(lines, key, allowed):
    values = [line.split("=", 1)[1] for line in lines if line.startswith(key + "=")]
    return values[0] if len(values) == 1 and re.fullmatch(allowed, values[0]) else "?"


def summary(text):
    lines = text.splitlines()
    if "InCall=true" in lines or "Ringing=true" in lines:
        return "HFP | ocupado"
    if lines.count("HFP") != 1:
        return f"HFP | sin datos | audioSO={field(lines, 'mapped', '[01]')}"
    idle = all(field(lines, k, "false") == "false" for k in ("InCall", "Ringing"))
    # Last explicit selection retained, not necessarily the last call or an applied route.
    requests = [line for line in lines if line.startswith("WA=")]
    wa = field(requests[-1:], "WA", "earpiece|speaker|bt_sco|bt_sco_hs|bt_sco_carkit|ble_headset|other")
    devices = []
    for line in lines:
        if line == "DEVICE":
            devices.append([])
        elif devices:
            devices[-1].append(line)
    states = [field(d, "state", "[0-3]") for d in devices]
    count = states.count("2") if states and set(states) <= {"0", "2"} else "?"
    device = devices[states.index("2")] if count == 1 else []
    policy = field(device, "policy", "[012],[012]")
    # Only the last retained answer, ending at hang-up, reconnect or SCO disconnect.
    # Absence of a marker says nothing about an earlier call or its originating app.
    events = "?"
    if idle and "A" in device:
        events = "A"
        last_answer = max(i for i, item in enumerate(device) if item == "A")
        for token in device[last_answer + 1:]:
            if token == "END":
                break
            if token in ("0", "1", "2", "3"):
                events += token
                if token == "0" or len(events) == 9:
                    break
    return (f"HFP={count} reposo={'si' if idle else '?'} "
            f"activo={field(lines, 'active', '[01]')} audioSO={field(lines, 'mapped', '[01]')} "
            f"gestorSO={field(lines, 'managed', 'true|false')} "
            f"claseReloj={field(lines, 'watchClass', '1')} "
            f"permite={field(lines, 'allowed', 'true|false')} "
            f"estado={field(device, 'audio', '1[012]')} "
            f"contestar,conectar={policy} historial={events} solicitudWA={wa if idle else '?'}")


def main():
    try:
        result = subprocess.run(["adb", "shell", "-T", "sh"], input=SNAPSHOT.encode("ascii"),
                                capture_output=True, timeout=20, check=True)
        print(summary(result.stdout.decode("ascii", errors="replace")))
    except (OSError, subprocess.SubprocessError):
        print("HFP | ADB no disponible")


if __name__ == "__main__":
    main()
