#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
python3 - app/src/main/java/dev/fastsearch/android/StudyStore.java "$out/probe.db" <<'PY'
# Replay the exact app update/delete guards in host SQLite with synthetic review history.
import pathlib
import re
import sqlite3
import sys

source=pathlib.Path(sys.argv[1]).read_text()
grade_guard=re.search(r'db\.update\("cards",change,"([^"]+)"', source)[1]
undo_guard=re.search(r'db\.update\("cards",restore,"([^"]+)"', source)[1]
delete_guard=''.join(re.search(r'db\.delete\("reviews","([^"]+)"\s*\+\s*"([^"]+)"',source).groups())
db=sqlite3.connect(sys.argv[2])
db.executescript("""
CREATE TABLE cards(id INTEGER PRIMARY KEY, deck INTEGER, front TEXT, due INTEGER, rung INTEGER, revision INTEGER);
CREATE TABLE reviews(id INTEGER PRIMARY KEY, card INTEGER, event_time INTEGER, rating TEXT, schedule_ver INTEGER,
    rung_before INTEGER, due_before INTEGER, rung_after INTEGER, due_after INTEGER);
INSERT INTO cards VALUES (8,1,'Question',120,1,1),(9,2,'Other',150,0,0);
INSERT INTO reviews VALUES(10,8,100,'GOOD',1,0,100,1,120);
""")
set_prefix='UPDATE cards SET due=?,rung=?,revision=? WHERE '
undo_sql=set_prefix+undo_guard
delete_sql='DELETE FROM reviews WHERE '+delete_guard

def answer(card, deck, before_rev, before_due, before_rung, when, choice, next_due, next_rung):
    with db:
        changed=db.execute(set_prefix+grade_guard,
                         (next_due,next_rung,before_rev+1,card,deck,before_rev,before_due,before_rung,when))
        if changed.rowcount!=1:
            return None
        event=db.execute('INSERT INTO reviews(card,event_time,rating,schedule_ver,rung_before,due_before,rung_after,due_after)'
                        ' VALUES(?,?,?,1,?,?,?,?)',(card,when,choice,before_rung,before_due,next_rung,next_due)).lastrowid
    return ((before_due,before_rung,before_rev+2,card,deck,before_rev+1,next_due,next_rung),
            (event,card,when,choice,1,before_rung,before_due,next_rung,next_due))

def state(card=8):
    return db.execute('SELECT front,due,rung,revision FROM cards WHERE id=?',(card,)).fetchone()

def events():
    return db.execute('SELECT * FROM reviews ORDER BY id').fetchall()

def undo(receipt):
    with db:
        if db.execute(undo_sql,receipt[0]).rowcount!=1:
            raise RuntimeError('card changed')
        if db.execute(delete_sql,receipt[1]).rowcount!=1:
            raise RuntimeError('review changed')

def must_fail(receipt, exceptions):
    original=(state(),state(9),events())
    try:
        undo(receipt)
    except exceptions:
        assert original==(state(),state(9),events()),'rollback altered the database'
    else:
        raise AssertionError('unsafe undo succeeded')

assert answer(8,1,1,119,1,120,'EASY',220,3) is None  # stale despite matching revision
assert answer(8,1,1,120,1,119,'EASY',220,3) is None  # not due
older=events()[0]
change=answer(8,1,1,120,1,120,'EASY',220,3)
assert change and state()==('Question',220,3,2) and len(events())==2
db.execute("CREATE TRIGGER test_abort BEFORE DELETE ON reviews BEGIN SELECT RAISE(ABORT,'synthetic'); END")
must_fail(change,sqlite3.IntegrityError)
db.execute('DROP TRIGGER test_abort')
undo(change)
assert state()==('Question',120,1,3) and events()==[older]
must_fail(change,RuntimeError)
db.close()
db=sqlite3.connect(sys.argv[2])
assert state()==('Question',120,1,3) and events()==[older]
regraded=answer(8,1,3,120,1,120,'HARD',145,1)
assert regraded[1][0]==change[1][0]  # row IDs can be reused; the revision still prevents stale undo
must_fail(change,RuntimeError)
newer=answer(9,2,0,150,0,150,'AGAIN',151,0)
must_fail(regraded,RuntimeError)
assert events()[0]==older and state(9)==('Other',151,0,1)
undo(newer)
with db:
    db.execute("UPDATE reviews SET rating='GOOD' WHERE id=?",(regraded[1][0],))
must_fail(regraded,RuntimeError)  # exact event receipt, not merely a row ID and latest status
with db:
    db.execute("UPDATE reviews SET rating='HARD' WHERE id=?",(regraded[1][0],))
    db.execute("UPDATE cards SET front='Later edit', revision=revision+1 WHERE id=8")
must_fail(regraded,RuntimeError)
assert state()==('Later edit',145,1,5) and events()[0]==older
print('PASS 14 host SQLite scenario checks of the app SQL: atomic rollback, revision, exact latest-only undo, reopen and preservation')
PY
