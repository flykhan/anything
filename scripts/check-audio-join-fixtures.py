#!/usr/bin/env python3
"""Desktop oracle for synthetic fixtures, never an Android implementation test."""
import json
import pathlib
import subprocess
import tempfile

FIXTURES = pathlib.Path(__file__).resolve().parent.parent / "app/src/androidTest/assets/audio-join"


def run(*args):
    return subprocess.check_output(args)


def probe(path):
    data = json.loads(run(
        "ffprobe", "-v", "error", "-show_data_hash", "sha256",
        "-show_entries", "packet=pts,duration,data_hash:stream=codec_name,profile,sample_rate,channels,time_base,duration_ts",
        "-of", "json", path,
    ))
    stream, = data["streams"]
    assert stream["codec_name"] == "aac" and stream["profile"] == "LC" and stream["channels"] == 1
    return stream, data["packets"]


def assert_continuous(stream, packets, rate, expected_count):
    assert stream["time_base"] == f"1/{rate}"
    assert int(stream["sample_rate"]) == rate and stream["duration_ts"] == expected_count * 1024
    assert len(packets) == expected_count
    assert all(packet["pts"] == i * 1024 and packet["duration"] == 1024 for i, packet in enumerate(packets))


def ffmpeg(source, *args):
    run("ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", source, *args)


with tempfile.TemporaryDirectory(prefix="audio-join-fixtures-") as root:
    directory = pathlib.Path(root)
    for key, rate in (("44", 44100), ("48", 48000)):
        a, b = (FIXTURES / f"{which}{key}.m4a" for which in ("a", "b"))
        left, right = probe(a), probe(b)
        assert_continuous(*left, rate, 13)
        assert_continuous(*right, rate, 18)
        raw = directory / "joined.aac"
        chunks = []
        for source in (a, b):
            dest = directory / f"{source.stem}.aac"
            ffmpeg(source, "-c:a", "copy", "-f", "adts", dest)
            chunks.append(dest.read_bytes())
        raw.write_bytes(b"".join(chunks))
        output = directory / f"joined{key}.m4a"
        ffmpeg(raw, "-c:a", "copy", "-use_editlist", "0", output)
        result = probe(output)
        assert_continuous(*result, rate, 31)
        assert [packet["data_hash"] for packet in result[1]] == [
            packet["data_hash"] for packet in left[1] + right[1]
        ]
        ffmpeg(output, "-f", "null", "-")
        print(f"PASS host oracle {rate} Hz: 13 + 18 packet hashes unchanged, exact seam, FFmpeg decodes")

    partial, packets = probe(FIXTURES / "partial.m4a")
    assert partial["duration_ts"] < len(packets) * 1024 and packets[-1]["duration"] < 1024
    edited, packets = probe(FIXTURES / "edited.m4a")
    assert packets[0]["pts"] < 0 and edited["duration_ts"] < len(packets) * 1024
    print("PASS rejection fixtures have a partial final AAC packet and a priming edit list respectively")
