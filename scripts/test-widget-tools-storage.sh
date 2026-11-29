#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

javac -d "$work" \
  app/src/main/java/dev/fastsearch/android/{WidgetStorageModel,WidgetFolderRules}.java \
  app/src/test/java/dev/fastsearch/android/{WidgetStorageModelTest,WidgetFolderRulesTest}.java
java -cp "$work" dev.fastsearch.android.WidgetStorageModelTest
java -cp "$work" dev.fastsearch.android.WidgetFolderRulesTest

python3 - <<'PYTHON'
from pathlib import Path
import re
from xml.etree import ElementTree as XML
ANDROID = "{http://schemas.android.com/apk/res/android}"
main = Path("app/src/main")
info = XML.parse(main / "res/xml/widget_tools.xml").getroot()
assert info.attrib[ANDROID + "widgetCategory"] == "home_screen"
assert info.attrib[ANDROID + "updatePeriodMillis"] == "1800000"
for unchanged in ["widget_files", "widget_search"]:
    assert XML.parse(main / f"res/xml/{unchanged}.xml").getroot().attrib[ANDROID + "updatePeriodMillis"] == "0"
views = {node.attrib.get(ANDROID + "id"): node for node in XML.parse(main / "res/layout/widget_tools.xml").iter()}
assert views["@+id/widget_tools_storage_status"].attrib[ANDROID + "visibility"] == "gone"
assert views["@+id/widget_tools_storage_progress"].attrib[ANDROID + "visibility"] == "gone"
assert ANDROID + "text" not in views["@+id/widget_tools_storage_status"].attrib
application = XML.parse(main / "AndroidManifest.xml").find("application")
route = next(node for node in application.findall("activity") if node.attrib.get(ANDROID + "name") == ".WidgetToolsRouteActivity")
assert route.attrib[ANDROID + "exported"] == "false"
en = {n.attrib["name"]: n.text for n in XML.parse(main / "res/values/widget.xml").findall("string")}
bn = {n.attrib["name"]: n.text for n in XML.parse(main / "res/values-bn/widget.xml").findall("string")}
assert en.keys() == bn.keys()
for key in en:
    assert bn[key] and en[key] != bn[key], key
    args = lambda value: sorted(re.findall(r"%[0-9]+\$s", value))
    assert args(en[key]) == args(bn[key]), key
print("PASS source XML: home-screen only, estimate hidden in initial and preview layout, private action route, matching English and Bengali strings")
PYTHON
