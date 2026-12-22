#!/usr/bin/env bash
# Offline only. No ADB, real notifications or sound output.
set -euo pipefail
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
pkg=nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit
javac --release 17 -d "$out" "app/src/main/java/${pkg//.//}/VoiceStream.java" watch5-lab/tests/SimVoice9.java
for seconds in 5 15 30 60; do
  ffmpeg -nostdin -v error -i "app/src/main/assets/watch5/voice$seconds.opus" -ar 48000 -ac 1 -f s16le pipe:1 |
    java -cp "$out" "$pkg.SimVoice9" "$seconds"
done
