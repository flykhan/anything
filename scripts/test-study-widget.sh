#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
python3 - "$work/widget.db" <<'PY'
from pathlib import Path
import re
import sqlite3
import sys
from xml.etree import ElementTree as XML
main=Path('app/src/main')
src=main/'java/dev/fastsearch/android'
ns='{http://schemas.android.com/apk/res/android}'
info=XML.parse(main/'res/xml/widget_tools.xml').getroot()
assert info.attrib[ns+'widgetCategory']=='home_screen' and info.attrib[ns+'updatePeriodMillis']=='1800000'
layout=XML.parse(main/'res/layout/widget_tools.xml')
tile=next(node for node in layout.iter() if node.attrib.get(ns+'id')=='@+id/widget_tools_study')
status=next(node for node in tile.iter() if node.attrib.get(ns+'id')=='@+id/widget_tools_study_status')
assert status.attrib[ns+'visibility']=='gone' and ns+'text' not in status.attrib
assert tile.attrib[ns+'contentDescription']=='@string/widget_tools_open_study'
assert {i.attrib[ns+'text'] for i in tile.iter() if ns+'text' in i.attrib}=={'@string/widget_tools_study_label'}
app=XML.parse(main/'AndroidManifest.xml').find('application')
for kind,name in [('receiver','.WidgetToolsProvider'),('activity','.WidgetToolsRouteActivity'),('activity','.StudyActivity')]:
    node=next(i for i in app.findall(kind) if i.attrib[ns+'name']==name)
    assert node.attrib[ns+'exported']=='false'
route=(src/'WidgetToolsRouteActivity.java').read_text()
assert route.index('if(!WidgetToolsProvider.owns(this,id))')<route.index('if(action==WidgetToolsProvider.Action.STUDY)')
assert 'startActivity(new Intent(this,StudyActivity.class));' in route
provider=(src/'WidgetToolsProvider.java').read_text()
assert 'getBoolean("study-count."+id,false)' in provider
assert 'remove("study-count."+id)' in provider
assert 'showStudyCount(context,id)&&homeScreen(manager,id)' in provider
assert 'PendingIntent.FLAG_IMMUTABLE' in provider
assert 'dueEnabled?StudyStore.dueForWidget(' in provider
assert 'boolean showDue=!pending&&due!=null&&due>=0&&shouldCount(context,manager,id);' in provider
print('PASS Study tile source privacy, non-exported owned tap, rechecked per-instance opt-in and reset')
store=(src/'StudyStore.java').read_text()
sql=re.search(r'rawQuery\("(SELECT COALESCE\(SUM\(\(SELECT COUNT\(\*\) FROM cards WHERE deck[^"]+)"',store)[1]
assert 'SQLiteDatabase.OPEN_READONLY' in store and 'broken->{}' in store
db=sqlite3.connect(sys.argv[1])
db.executescript('''
CREATE TABLE decks(id INTEGER PRIMARY KEY,name TEXT NOT NULL);
CREATE TABLE cards(id INTEGER PRIMARY KEY,deck INTEGER,due INTEGER);
CREATE INDEX queue ON cards(deck,due,id);
''')
with db:
    assert db.execute(sql,(15,)).fetchone()==(0,)
    db.executemany('INSERT INTO decks VALUES(?,?)',[(1,'Private 1'),(2,'Private 2'),(3,'Empty')])
    db.executemany('INSERT INTO cards VALUES(?,?,?)',[(1,1,10),(2,1,16),(3,2,15),(4,2,100)])
db.close()
path=Path(sys.argv[1])
original=path.read_bytes()
db=sqlite3.connect(path.resolve().as_uri()+'?mode=ro',uri=True)
for when,count in [(1,0),(10,1),(14,1),(15,2),(16,3),(99,3),(100,4)]:
    assert db.execute(sql,(when,)).fetchone()==(count,)
plan=' '.join(str(row) for row in db.execute('EXPLAIN QUERY PLAN '+sql,(15,)))
assert 'COVERING INDEX queue' in plan and 'deck=? AND due<?' in plan,plan
db.close()
assert original==path.read_bytes()
print('PASS 10 host SQLite checks: exact aggregate, due boundary, covering index and read-only file preservation')
PY
