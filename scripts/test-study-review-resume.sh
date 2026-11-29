#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
src=app/src/main/java/dev/fastsearch/android
cat > "$out/ReviewPositionProbe.java" <<'JAVA'
package dev.fastsearch.android;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
final class ReviewPositionProbe {
    public static void main(String[] args)throws Exception{
        Path path=Paths.get(args[0]);
        if(args[1].equals("save")){
            StudyReviewPosition marker=new StudyReviewPosition(22,99,8,true);
            Files.write(path,marker.encode().getBytes(StandardCharsets.US_ASCII));
            return;
        }
        StudyReviewPosition opened=StudyReviewPosition.parse(new String(Files.readAllBytes(path),StandardCharsets.US_ASCII));
        if(opened==null||opened.deck!=22||opened.card!=99||opened.revision!=8||!opened.revealed)
            throw new AssertionError("marker did not round-trip across JVM restart");
        String[] invalid={null,"","2:22:99:8:1","1:22:99:8","1:22:99:8:1:extra","1:22:99:8:2",
                "1:22:99:-1:1","1:0:99:8:1","1:22:0:8:1","1:22:099:8:1","1:+22:99:8:1",
                "1:22:99:9223372036854775808:1","1:22:না:8:1","1:22:99:8:1\n",
                new String(new char[97]).replace('\0','1')};
        for(String s:invalid)if(StudyReviewPosition.parse(s)!=null)throw new AssertionError("accepted malformed marker");
        StudyReviewPosition front=StudyReviewPosition.parse("1:1:1:0:0");
        if(front==null||front.revealed||front.revision!=0)throw new AssertionError("front marker");
        System.out.println("PASS "+(invalid.length+2)+" review marker assertions, including disk reopen in a new JVM");
    }
}
JAVA
javac -source 8 -target 8 -Xlint:-options -d "$out" "$src/StudyReviewPosition.java" "$out/ReviewPositionProbe.java"
java -cp "$out" dev.fastsearch.android.ReviewPositionProbe "$out/marker" save
java -cp "$out" dev.fastsearch.android.ReviewPositionProbe "$out/marker" reopen
python3 - "$src/StudyStore.java" "$out/reviews.db" <<'PY'
# Replay the app's real selection predicates with host SQLite against a synthetic store.
import pathlib, re, sqlite3, sys
source=pathlib.Path(sys.argv[1]).read_text()
card=re.search(r'private static final String CARD="([^"]+)"', source)[1]
def sql(method):
    part=source.split('Card '+method+'(',1)[1].split('try(Cursor',1)[1]
    return card+re.search(r'rawQuery\(CARD\+"([^"]+)"', part)[1]
resume,next_card=sql('resumeDue'),sql('next')
def open_db():return sqlite3.connect(sys.argv[2])
db=open_db()
db.executescript('''
CREATE TABLE cards(id INTEGER PRIMARY KEY, deck INTEGER, front TEXT, back TEXT, due INTEGER, rung INTEGER, revision INTEGER);
CREATE TABLE reviews(id INTEGER PRIMARY KEY, card INTEGER);
INSERT INTO cards VALUES (1,7,'বাংলা','এক',100,0,0), (2,7,'Next','Back',101,0,0), (3,8,'Other','Deck',90,0,0);
''')
def fetch(conn,stmt,args):return conn.execute(stmt,args).fetchone()
assert fetch(db,resume,(1,7,0,101))[0]==1
assert fetch(db,resume,(1,8,0,101)) is None
assert fetch(db,resume,(2,7,0,100)) is None
# Simulate the existing successful grade transaction, before any cursor-file update.
db.execute('UPDATE cards SET due=?,rung=?,revision=? WHERE id=?',(201,1,1,1))
db.execute('INSERT INTO reviews(card) VALUES (1)')
db.commit()
db.close()
db=open_db()
assert fetch(db,resume,(1,7,0,102)) is None
assert fetch(db,resume,(1,7,0,999)) is None
assert fetch(db,next_card,(7,102))[0]==2
assert db.execute('SELECT COUNT(*) FROM reviews').fetchone()==(1,)
db.execute("UPDATE cards SET front='Edited', revision=1 WHERE id=2")
assert fetch(db,resume,(2,7,0,102)) is None
assert fetch(db,next_card,(7,102))[2]=='Edited'
print('PASS 9 host SQLite checks of app selection SQL and post-commit stale cursor behavior; not Android runtime')
PY
