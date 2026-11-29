"""Static smoke inspection of the pinned Android Zstd AAR; does not load any native library."""
from io import BytesIO
from hashlib import sha256
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile
import struct
import sys

artifact = Path(sys.argv[1]).read_bytes()
source_build = len(sys.argv) == 3 and sys.argv[2] == "--sdk36-source-build"
if not source_build:
    assert sha256(artifact).hexdigest() == "f988dfb48506eb0be707347d5f04af3066ee3ce0f8bff19d70d18a811ec8a510"
expected = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86": (1, 3), "x86_64": (2, 62)}
binaries = {}
api = "{http://schemas.android.com/apk/res/android}"
with ZipFile(BytesIO(artifact)) as archive:
    manifest = ElementTree.fromstring(archive.read("AndroidManifest.xml"))
    assert manifest.attrib["package"] == "com.github.luben.zstd"
    assert len(manifest) == 1 and manifest[0].tag == "uses-sdk" and manifest[0].attrib[api + "minSdkVersion"] == ("26" if source_build else "21")
    if source_build:
        metadata = archive.read("META-INF/com/android/build/gradle/aar-metadata.properties").decode()
        assert "minCompileSdk=36" in metadata.splitlines()
    with ZipFile(BytesIO(archive.read("classes.jar"))) as classes:
        assert "com/github/luben/zstd/ZstdInputStreamNoFinalizer.class" in classes.namelist()
    for path in archive.namelist():
        if not path.endswith(".so"):
            continue
        jni, abi, lib = path.split("/")
        assert jni == "jni" and abi in expected and abi not in binaries and lib == "libzstd-jni-1.6.0-1.so"
        raw = archive.read(path)
        assert raw[:4] == b"\x7fELF" and raw[5] == 1
        kind, machine = expected[abi]
        assert raw[4] == kind and struct.unpack_from("<H", raw, 18)[0] == machine
        is64 = kind == 2
        offset = struct.unpack_from("<Q" if is64 else "<I", raw, 32 if is64 else 28)[0]
        header_size, count = struct.unpack_from("<HH", raw, 54 if is64 else 42)
        seen = 0
        for index in range(count):
            at = offset + header_size * index
            if struct.unpack_from("<I", raw, at)[0] != 1:
                continue
            load,va = struct.unpack_from("<QQ" if is64 else "<II", raw, at + (8 if is64 else 4))
            alignment = struct.unpack_from("<Q" if is64 else "<I", raw, at + (48 if is64 else 28))[0]
            assert alignment >= 16384 and alignment & (alignment - 1) == 0 and load % 16384 == va % 16384
            seen += 1
        assert seen > 0
        binaries[abi] = seen
assert set(binaries) == set(expected)
print("PASS pinned Zstd AAR manifest and all Android ELF 16 KiB load segments:", binaries)
