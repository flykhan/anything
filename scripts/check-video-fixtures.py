#!/usr/bin/env python3
"""Validate a synthetic playback QA folder with ffprobe; not Android playback evidence."""
import argparse
import json
from pathlib import Path
import subprocess

# Form (ffprobe format marker, tracks in container order, required extra signals).
FIXTURES = {
    '01-avc-aac.mp4': ('mp4', ['h264', 'aac'], {}),
    '02-vp9-opus.webm': ('webm', ['vp9', 'opus'], {}),
    '03-avc-aac.mkv': ('matroska', ['h264', 'aac'], {}),
    '04-hevc-aac.mp4': ('mp4', ['hevc', 'aac'], {'codec_tag_string': 'hvc1'}),
    '05-av1-10bit.mkv': ('matroska', ['av1', 'opus'], {'pix_fmt': 'yuv420p10le'}),
    '06-mpeg4-mp3.avi': ('avi', ['mpeg4', 'mp3'], {}),
    '07-avc-aac.ts': ('mpegts', ['h264', 'aac'], {}),
    '08-prores-pcm.mov': ('mov', ['prores', 'pcm_s16le'], {}),
    '10-avc-aac-embedded.mkv': ('matroska', ['h264', 'aac', 'subrip'], {}),
    '11-avc-aac.mov': ('mov', ['h264', 'aac'], {}),
    '12-avc-aac.m2ts': ('mpegts', ['h264', 'aac'], {}),
    '13-legacy-mpeg2.mpg': ('mpeg', ['mpeg2video', 'mp2'], {}),
    '14-mjpeg-pcm.avi': ('avi', ['mjpeg', 'pcm_s16le'], {}),
    '16-avc-baseline-aac.mp4': ('mp4', ['h264', 'aac'], {'profile': 'Constrained Baseline'}),
}


def result(file):
    return subprocess.run(['ffprobe', '-v', 'error', '-show_format', '-show_streams', '-of', 'json', str(file.resolve())],
                          text=True, capture_output=True, timeout=20)


def main():
    p = argparse.ArgumentParser()
    p.add_argument('directory', type=Path)
    p.add_argument('--extras', type=Path, help='optional separate folder for cases 11–16')
    args = p.parse_args()
    for name, (fmt, codecs, flags) in FIXTURES.items():
        if name.startswith(('11-', '12-', '13-', '14-', '16-')):
            if args.extras is None:
                continue
            f = args.extras / name
        else:
            f = args.directory / name
        if not f.is_file():
            raise SystemExit(f'missing {f.name}')
        cmd = result(f)
        if cmd.returncode:
            raise SystemExit(f'{f.name}: ffprobe rejected: {cmd.stderr.strip()}')
        data = json.loads(cmd.stdout)
        streams = data['streams']
        if fmt not in data['format']['format_name'].split(',') or codecs != [s['codec_name'] for s in streams]:
            raise SystemExit(f'{f.name}: wrong container or tracks')
        if name.endswith('.mov') and data['format']['tags'].get('major_brand', '').strip() != 'qt':
            raise SystemExit(f'{f.name}: not QuickTime major brand')
        # MOV and MP4 share a demuxer; major brands on our generated specimens distinguish them.
        if name.endswith('.mp4') and data['format']['tags'].get('major_brand', '').strip() == 'qt':
            raise SystemExit(f'{f.name}: expected non-QuickTime MP4')
        for k, v in flags.items():
            if streams[0].get(k) != v:
                raise SystemExit(f'{f.name}: expected {k}={v}')
        if name.endswith(('.ts', '.m2ts')):
            packet = 192 if name.endswith('.m2ts') else 188
            offset = 4 if packet == 192 else 0
            with f.open('rb') as stream:
                prefix = stream.read(packet * 4)
            if len(prefix) < packet * 4 or any(prefix[offset + i * packet] != 0x47 for i in range(4)):
                raise SystemExit(f'{f.name}: missing expected transport packet cadence')
        print(f'PASS {f.name}: {fmt} / {", ".join(codecs)}')
    invalid = [args.directory / '09-invalid.mp4']
    if args.extras is not None:
        invalid.append(args.extras / '15-typescript.ts')
    for f in invalid:
        if not f.is_file() or f.stat().st_size == 0 or result(f).returncode == 0:
            raise SystemExit(f'{f.name}: negative fixture missing, empty, or recognized')
        print(f'PASS {f.name}: not playable media in FFprobe')
    print('Host container/track validation only. No Android playback was measured.')


if __name__ == '__main__':
    main()
