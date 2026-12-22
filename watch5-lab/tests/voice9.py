"""Prepare only the bundled synthetic Opus probes for IDO's 44.1 kHz MP3 library.
No device access. Optional output is a new, exclusive ZIP with a size manifest.
"""
from pathlib import Path
from subprocess import check_output
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from array import array
import argparse
import json
import sys


def prepare(folder, seconds):
    source = Path(__file__).resolve().parents[2] / f'app/src/main/assets/watch5/voice{seconds}.opus'
    target = folder / f'W5T{seconds:02}.mp3'
    check_output(['ffmpeg', '-nostdin', '-v', 'error', '-n', '-i', str(source), '-map_metadata', '-1',
                  '-ar', '44100', '-ac', '1', '-codec:a', 'libmp3lame', '-b:a', '96k', str(target)])
    stream, = json.loads(check_output(['ffprobe', '-v', 'error', '-show_streams', '-of', 'json',
                                      str(target)]))['streams']
    if (stream['codec_name'], stream['sample_rate'], stream['channels']) != ('mp3', '44100', 1):
        raise ValueError('Unexpected stream')
    samples = array('h', check_output(['ffmpeg', '-nostdin', '-v', 'error', '-i', str(target),
                                       '-f', 's16le', 'pipe:1']))
    if sys.byteorder != 'little':
        samples.byteswap()
    if len(samples) != seconds * 44100 or not 0 < max(map(abs, samples)) < 4096:
        raise ValueError('Duration or amplitude outside fixture limits')
    hz = sum(a <= 0 < b for a, b in zip(samples, samples[1:])) / seconds
    if abs(hz - (400 + seconds * 6)) >= 2:
        raise ValueError('Unexpected tone')
    return dict(file=target.name, bytes=target.stat().st_size, seconds=seconds, rate=44100, frequency=hz)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--zip', type=Path)
    args = parser.parse_args()
    with TemporaryDirectory() as tmp:
        folder = Path(tmp)
        results = [prepare(folder, n) for n in (5, 15, 30, 60)]
        manifest = json.dumps(results, indent=2)
        print(manifest)
        if args.zip:
            with ZipFile(args.zip, 'x') as archive:
                for item in results:
                    archive.write(folder / item['file'], item['file'])
                archive.writestr('manifest.json', manifest)
