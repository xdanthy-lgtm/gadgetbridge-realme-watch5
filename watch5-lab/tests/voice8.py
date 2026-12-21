"""Decode only the four bundled demo tones to a pipe. No audio output or temporary files."""
from array import array
from pathlib import Path
from subprocess import check_output
import json
import sys

assets = Path(__file__).resolve().parents[2] / 'app/src/main/assets/watch5'
for duration in (5, 15, 30, 60):
    source = str(assets / f'voice{duration}.opus')
    meta = json.loads(check_output(['ffprobe', '-v', 'error', '-show_streams', '-of', 'json', source]))
    stream, = meta['streams']
    assert stream['codec_name'] == 'opus' and stream['channels'] == 1
    samples = array('h', check_output(['ffmpeg', '-nostdin', '-v', 'error', '-i', source,
                                      '-ar', '48000', '-f', 's16le', 'pipe:1']))
    if sys.byteorder != 'little':
        samples.byteswap()
    assert len(samples) == duration * 48000
    assert 0 < max(map(abs, samples)) < 4096
    crossings = sum(a <= 0 < b for a, b in zip(samples, samples[1:]))
    assert abs(crossings / duration - (400 + duration * 6)) < 2
    print(f'Opus mono {duration} s · {len(samples)} samples · {crossings / duration:.1f} Hz')
