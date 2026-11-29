#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
python3 - "$tmp" <<'PY'
import hashlib, pathlib, struct, sys, wave
p = pathlib.Path(sys.argv[1])
def write(name, frames, rate, width):
    with wave.open(str(p / name), 'wb') as f:
        f.setparams((1, width, rate, 0, 'NONE', 'not compressed'))
        f.writeframes(frames)
write('a.wav', struct.pack('<8000h', *(i-4000 for i in range(8000))), 8000, 2)
write('b.wav', struct.pack('<4000h', *(17000+i for i in range(4000))), 8000, 2)
write('diff.wav', bytes(200), 11025, 2)
write('odd.wav', b'\x12\x99', 8000, 1)
write('u8-b.wav', b'\x10\xff\x80\x00', 8000, 1)
def stereo(name, count, left, right):
    with wave.open(str(p / name), 'wb') as f:
        f.setparams((2, 2, 48000, 0, 'NONE', 'not compressed'))
        f.writeframes(struct.pack('<hh',left,right) * count)
stereo('stereo-a.wav', 17003, 32767, -32768)
stereo('stereo-b.wav', 16431, 32767, -32768)
a = (p / 'a.wav').read_bytes()
padded = a[:12] + b'JUNK\x03\x00\x00\x00abc\x00' + a[12:]
(p / 'a.wav').write_bytes(padded[:4] + struct.pack('<I', len(padded)-8) + padded[8:])
(p / 'truncated.wav').write_bytes(a[:-1])
(p / 'compressed.wav').write_bytes(a[:20] + b'\x03\x00' + a[22:])
for f in p.glob('*.wav'): (p / (f.name + '.sha')).write_text(hashlib.sha256(f.read_bytes()).hexdigest())
PY
cat > "$tmp/Probe.java" <<'JAVA'
package dev.fastsearch.android;
import java.io.*;
import java.nio.file.*;
import java.util.*;
final class Probe {
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]), stage = new File(dir, "stage");
        if (!stage.mkdir()) throw new AssertionError();
        File a = new File(dir,"a.wav"), b = new File(dir,"b.wav");
        PcmWavStage.Layout timing = PcmWavStage.inspect(a);
        if (PcmWavEditorPlan.frame("0.250",timing)!=2000 || PcmWavEditorPlan.frame("0.750",timing)!=6000
                || !"0.5".equals(PcmWavEditorPlan.midpoint(timing))) throw new AssertionError("Time conversion");
        PcmWavStage.Layout fractional = new PcmWavStage.Layout(44100,2,16,44,4L*44101);
        if (PcmWavEditorPlan.frame(PcmWavEditorPlan.end(fractional),fractional)!=44101
                || PcmWavEditorPlan.frame("0.000012",fractional)!=1
                || PcmWavEditorPlan.frame("0.000011",fractional)!=0)
            throw new AssertionError("Fractional final-frame round-trip/rounding");
        for (String t : new String[]{"-1","2","0.1234567","0,5","NaN","1E-4"}) {
            try{PcmWavEditorPlan.frame(t,timing);throw new AssertionError("accepted "+t);}
            catch(IOException expected){}
        }
        export(dir, stage, "trimmed", new PcmWavStage.Slice(a,
                PcmWavEditorPlan.frame("0.25",timing),PcmWavEditorPlan.frame("0.75",timing)));
        File joined = export(dir, stage, "joined", new PcmWavStage.Slice(a,0,8000),
                new PcmWavStage.Slice(b,0,4000));
        export(dir, stage, "first", new PcmWavStage.Slice(joined,0,8000));
        export(dir, stage, "second", new PcmWavStage.Slice(joined,8000,12000));
        export(dir, stage, "odd-slice", new PcmWavStage.Slice(new File(dir,"odd.wav"),1,2));
        Files.move(PcmWavStage.mix(a,b,75,stage).toPath(),new File(dir,"mixed75.wav").toPath());
        Files.move(PcmWavStage.mix(new File(dir,"odd.wav"),new File(dir,"u8-b.wav"),50,stage).toPath(),
                new File(dir,"mixed-u8.wav").toPath());
        File sa=new File(dir,"stereo-a.wav"),sb=new File(dir,"stereo-b.wav");
        Files.move(PcmWavStage.mix(sa,sb,50,stage).toPath(),new File(dir,"mixed-stereo.wav").toPath());
        Files.move(PcmWavStage.mix(a,b,100,stage).toPath(),new File(dir,"mixed-first.wav").toPath());
        try{PcmWavStage.mix(a,b,101,stage);throw new AssertionError("Invalid balance accepted");}
        catch(IOException expected){}
        try{PcmWavStage.mix(a,new File(dir,"diff.wav"),50,stage);throw new AssertionError("Invalid mix rate accepted");}
        catch(IOException expected){}
        Thread.currentThread().interrupt();
        try{PcmWavStage.mix(a,b,50,stage);throw new AssertionError("Canceled mix completed");}
        catch(InterruptedIOException expected){Thread.interrupted();}
        for (String name : new String[]{"diff","truncated","compressed"}) {
            try {
                PcmWavStage.stage(Arrays.asList(new PcmWavStage.Slice(a,0,8000),
                        new PcmWavStage.Slice(new File(dir,name+".wav"),0,1)), stage);
                throw new AssertionError("Accepted " + name);
            } catch (IOException expected) {}
        }
        Thread.currentThread().interrupt();
        try {
            PcmWavStage.stage(Collections.singletonList(new PcmWavStage.Slice(a,0,8000)), stage);
            throw new AssertionError("Accepted cancellation");
        } catch (InterruptedIOException expected) {
            Thread.interrupted();
        }
        if (stage.list().length != 0) throw new AssertionError("Leftover stage output");
    }
    private static File export(File dir, File stage, String name, PcmWavStage.Slice... slices)
            throws IOException {
        File destination = new File(dir, name+".wav");
        Files.move(PcmWavStage.stage(Arrays.asList(slices),stage).toPath(),destination.toPath());
        return destination;
    }
}
JAVA
if command -v javac >/dev/null; then
    compiler=(javac --release 8)
else
    compiler=(java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options)
fi
"${compiler[@]}" -d "$tmp" app/src/main/java/dev/fastsearch/android/PcmWav{Stage,EditorPlan}.java "$tmp/Probe.java"
java -cp "$tmp" dev.fastsearch.android.Probe "$tmp"
python3 - "$tmp" <<'PY'
import hashlib, pathlib, struct, sys, wave
p = pathlib.Path(sys.argv[1])
for f in p.glob('*.sha'):
    assert hashlib.sha256(f.with_suffix('').read_bytes()).hexdigest() == f.read_text(), f
def inspect(name):
    with wave.open(str(p / (name + '.wav')), 'rb') as f:
        params = f.getparams()
        return params[:4], f.readframes(params.nframes)
assert inspect('trimmed') == ((1, 2, 8000, 4000), inspect('a')[1][4000:12000])
assert inspect('first') == inspect('a')
assert inspect('second') == inspect('b')
params, samples = inspect('joined')
assert params == (1, 2, 8000, 12000) and len(samples) == 24000
assert samples == inspect('a')[1] + inspect('b')[1]
assert inspect('odd-slice') == ((1, 1, 8000, 1), b'\x99')
assert (p / 'odd-slice.wav').stat().st_size == 46
def rounded(n): return (-1 if n<0 else 1) * ((abs(n)+50)//100)
a = struct.unpack('<8000h', inspect('a')[1])
b = struct.unpack('<4000h', inspect('b')[1])
want = [rounded(x*75 + (b[i] if i<len(b) else 0)*25) for i,x in enumerate(a)]
assert inspect('mixed75') == ((1, 2, 8000, 8000), struct.pack('<8000h', *want))
assert inspect('mixed-first') == inspect('a')
u8 = bytes(128+rounded((i-128)*50+(j-128)*50) for i,j in zip(b'\x12\x99\x80\x80', b'\x10\xff\x80\x00'))
assert inspect('mixed-u8') == ((1, 1, 8000, 4),u8)
assert inspect('mixed-stereo') == ((2, 2, 48000, 17003), struct.pack('<hh',32767,-32768)*16431+struct.pack('<hh',16384,-16384)*572)
print('PASS: exact 75/25 signed PCM, 8-bit unsigned silence, stereo channel/full-scale preservation across buffer boundaries, original hashes, mismatch and canceled mix.')
print('PASS: exact PCM trim and frame rounding, ordered 1.5-second PCM join (24,000 exact sample bytes), split/rejoin samples, odd RIFF padding, unchanged originals, mismatch and malformed/canceled rejection.')
PY
