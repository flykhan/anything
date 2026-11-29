# Copy-only media timing release gate

On the Android 8 emulator, the unguarded feature snapped a 1.150000–3.275000 s request to 2.000000–4.021333 s per Android's extractor. It advanced the first retained AAC timestamp from an expected 5,333 μs after video to 0. An independent FFmpeg decode and FFplay audio playback both worked, but the timing test failed. Independent FFprobe raw-packet inspection mapped that first AAC payload to 1.984 s in the source's presentation timeline because its AAC edit list accounts for 1,024 priming samples. The earlier distinctive 1,643 Hz tone and magenta image were absent; the first decoded output frame was cyan and the remaining 440 Hz tone dominated. This did not prove the requested boundary or sync.

The conservative gate accepts only non-fragmented MP4-family inputs and outputs with no timing edit lists. Copies are staged, and every output sample is checked against one common time origin (maximum timestamp spread 2 ms). If the muxer shifts timing or the container needs an unverifiable timing map, export stops without publishing those files. There is no conversion fallback. This may exclude otherwise playable files, including AAC files that use edit lists for priming.

`MediaTimingGuardProbe` uses the original synthetic examples plus two references produced with:
```sh
ffmpeg -i fixture.mp4 -map 0:v -c copy -use_editlist 0 -movflags +faststart plain-video.mp4
ffmpeg -i fixture.mp4 -map 0 -c copy -avoid_negative_ts make_zero -use_editlist 0 -movflags +faststart plain-av.mp4
```
The earlier unguarded boundary test belongs to the preceding experiment; the guard probe is the validation for this narrower workaround.

The earlier unguarded `MediaEditProbe` is kept as historical source but no longer registered in the latest test manifest. It should not be invoked on the guarded build; some of its original positive fixtures intentionally contain edit lists. Use `MediaTimingGuardProbe` for trim/split timing and `MediaAppendProbe` for the separate append action.
