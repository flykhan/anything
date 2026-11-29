"""Decode one pinned official modern export and build only synthetic host proof databases.

SQLite is never pointed at any user file. This script is deliberately not in the Android package.
"""
from hashlib import sha256
from contextlib import contextmanager
from io import BytesIO
from pathlib import Path
from zipfile import ZipFile
import sqlite3
import subprocess
import sys

root = Path(__file__).resolve().parents[3]
fixture = root / "app/src/androidTest/assets/anki-package/official-modern.apkg"
out = Path(sys.argv[1])
pin = "dc1c11e79a8a025650dd735aaad359b8d8e88f3ad31e201c119e00cd4e92dec7"
source = fixture.read_bytes()
assert sha256(source).hexdigest() == pin
with ZipFile(BytesIO(source)) as package:
    assert package.namelist() == ["meta", "collection.anki21b", "collection.anki2", "media"]
    assert package.read("meta") == bytes((8, 3))
    assert b"Please update to the latest Anki version" in package.read("collection.anki2")
    packed = out / "pinned.zstd"
    packed.write_bytes(package.read("collection.anki21b"))
    empty_media = out / "media.zstd"
    empty_media.write_bytes(package.read("media"))

def bounded_decode(blob, maximum):
    with subprocess.Popen(
        ["zstd", "-q", "--memory=16MB", "-d", "-c", str(blob)],
        stdout=subprocess.PIPE,
    ) as proc:
        output = proc.stdout.read(maximum + 1)
        if len(output) > maximum:
            proc.kill()
            raise AssertionError("Pinned decode limit exceeded")
        assert proc.wait(timeout=5) == 0
        return output

modern = bounded_decode(packed, 16 * 1024 * 1024)
assert bounded_decode(empty_media, 1024) == b""
(out / "pinned-modern.sqlite").write_bytes(modern)

@contextmanager
def fixture_db(name):
    path = out / (name + ".sqlite")
    path.write_bytes(modern)
    db = sqlite3.connect(path)
    db.create_collation("unicase", lambda a, b: (a.casefold() > b.casefold()) - (a.casefold() < b.casefold()))
    try:
        assert db.execute("PRAGMA journal_mode=DELETE").fetchone() == ("delete",)
        with db:
            yield db
    finally:
        db.close()

with fixture_db("stress") as db:
    db.execute("PRAGMA page_size=512")
    db.execute("PRAGMA journal_mode=DELETE")
    db.execute("VACUUM")
    member = db.execute("SELECT id,name,mtime_secs,usn,config FROM notetypes").fetchone()
    fields = db.execute("SELECT ord,name,config FROM fields WHERE ntid=? ORDER BY ord", (member[0],)).fetchall()
    template = db.execute("SELECT ord,name,mtime_secs,usn,config FROM templates WHERE ntid=?", (member[0],)).fetchone()
    deck = db.execute("SELECT did FROM cards LIMIT 1").fetchone()[0]
    for n in range(96):
        ntid, origin = 4_999_999_900_000 + n, 5_000_000_000_001 + n
        db.execute("INSERT INTO notetypes VALUES (?,?,?,?,?)", (ntid, "Basic "+str(n), *member[2:]))
        for field in fields:
            db.execute("INSERT INTO fields VALUES (?,?,?,?)", (ntid, *field))
        db.execute("INSERT INTO templates VALUES (?,?,?,?,?,?)", (ntid, *template))
        front, back = "বাংলা " + str(n), "Answer " + ("x" * 900)
        db.execute("INSERT INTO notes VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                   (origin, f"synthetic{n}", ntid, 0, -1, "", front + "\x1f" + back, front, 0, 0, ""))
        db.execute("INSERT INTO cards VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                   (origin + 200, origin, deck, 0, 0, -1, 0, 0, n + 1, 0, 0, 0, 0, 0, 0, 0, 0, ""))

with fixture_db("field-order") as db:
    db.execute("UPDATE fields SET name='Other' WHERE ord=0")
with fixture_db("duplicate-card") as db:
    db.execute("INSERT INTO cards SELECT id+1000,nid,did,ord,mod,usn,type,queue,due,ivl,factor,reps,lapses,left,odue,odid,flags,data FROM cards ORDER BY id LIMIT 1")
with fixture_db("template-format") as db:
    blob = db.execute("SELECT config FROM templates").fetchone()[0]
    assert b"{{Front}}" in blob
    db.execute("UPDATE templates SET config=?", (blob.replace(b"{{Front}}", b"{{Other}}", 1),))
with fixture_db("template-duplicate") as db:
    blob = db.execute("SELECT config FROM templates").fetchone()[0]
    db.execute("UPDATE templates SET config=?", (blob + b"\x0a\x09{{Front}}",))
with fixture_db("template-wire") as db:
    blob = db.execute("SELECT config FROM templates").fetchone()[0]
    assert blob[0] == 10
    db.execute("UPDATE templates SET config=?", (bytes((8,))+blob[1:],))
with fixture_db("non-basic-type") as db:
    blob = db.execute("SELECT config FROM notetypes").fetchone()[0]
    db.execute("UPDATE notetypes SET config=?", (b"\x08\x01"+blob,))
with fixture_db("markup") as db:
    db.execute("UPDATE notes SET flds='English prompt' || char(31) || '<b>Answer</b>' WHERE flds LIKE 'English%'")
with fixture_db("unknown-table") as db:
    db.execute("CREATE TABLE extra_fixture(x TEXT)")
assert fixture.read_bytes() == source
