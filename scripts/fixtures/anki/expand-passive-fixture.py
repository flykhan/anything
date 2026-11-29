"""Generate multi-page test archives by expanding the known synthetic official fixture."""
from pathlib import Path
import sqlite3
import sys
import zipfile

fixture, temporary = map(Path, sys.argv[1:])
with zipfile.ZipFile(fixture) as supported:
    db_original = supported.read("collection.anki21")
    dummy = supported.read("collection.anki2")

for page_size in (512, 1024, 4096):
    db_file = temporary / f"page-{page_size}.sqlite"
    db_file.write_bytes(db_original)
    with sqlite3.connect(db_file) as db:
        db.execute(f"PRAGMA page_size={page_size}")
        db.execute("PRAGMA journal_mode=DELETE")
        db.execute("VACUUM")
        note_model = db.execute("SELECT mid FROM notes LIMIT 1").fetchone()[0]
        deck = db.execute("SELECT did FROM cards LIMIT 1").fetchone()[0]
        for i in range(72):
            note = 4_000_000_000_001 + i
            front, back = f"ছোট প্রশ্ন {i}", "Answer " + ("x" * 3800)
            db.execute("INSERT INTO notes VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                       (note, f"synthetic{i}", note_model, 0, -1, "", front + "\x1f" + back, front, 0, 0, ""))
            db.execute("INSERT INTO cards VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                       (note + 100, note, deck, 0, 0, -1, 0, 0, i + 1, 0, 0, 0, 0, 0, 0, 0, 0, ""))
    db.close()
    with zipfile.ZipFile(temporary / f"page-{page_size}.apkg", "w", compression=zipfile.ZIP_DEFLATED) as package:
        package.writestr("meta", b"\x08\x02")
        package.writestr("collection.anki21", db_file.read_bytes())
        package.writestr("collection.anki2", dummy)
        package.writestr("media", b"{}")
