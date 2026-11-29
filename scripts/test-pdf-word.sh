#!/usr/bin/env bash
# Host format/reflow test. Optional actual PDF fixture input is extracted by Poppler, not Android.
set -euo pipefail
fixture_dir="${1:-}"
if [[ -n "$fixture_dir" ]]; then fixture_dir="$(realpath "$fixture_dir")"; fi
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/PdfWordProbe.java" <<'JAVA'
package dev.fastsearch.android;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
final class PdfWordProbe {
    private static PdfSelectableText.Chunk line(String t,int y,int h){
        return new PdfSelectableText.Chunk(t,Collections.singletonList(new PdfSelectableText.Box(36,y,288,y+h)));
    }
    private static PdfSelectableText.Page raw(String text){
        return new PdfSelectableText.Page(Collections.singletonList(new PdfSelectableText.Chunk(text,Collections.emptyList())));
    }
    static void assertTrue(boolean good){if(!good)throw new AssertionError();}
    private static void refusedRange(String raw,int pageCount,String message)throws Exception{
        try{PdfWordRange.parse(raw,pageCount);throw new AssertionError("Accepted "+raw);}
        catch(IOException expected){assertTrue(expected.getMessage().contains(message));}
    }
    public static void main(String[] args)throws Exception{
        PdfWordRange range=PdfWordRange.parse("32 – 34",35);
        assertTrue(range.first==32&&range.last==34&&range.count()==3
                &&range.firstIndex()==31&&range.endExclusive()==34
                &&range.copyTitle().equals("Converted PDF - pages 32-34.docx"));
        assertTrue(PdfWordRange.parse("1 - 30",10000).count()==30);
        assertTrue(PdfWordRange.parse("৩২-৩৪",35).inputLabel().equals("32-34"));
        assertTrue(PdfWordRange.parse("𝟚",35).first==2);
        assertTrue(PdfWordRange.parse("10000",10000).firstIndex()==9999);
        assertTrue(PdfWordRange.parse("4",6).copyTitle().equals("Converted PDF - page 4.docx"));
        refusedRange("1-31",35,"30 pages");refusedRange("5-2",8,"smaller page first");
        refusedRange("0",2,"1 to 2");refusedRange("3-4",3,"1 to 3");
        refusedRange("2,4",8,"one range");refusedRange("-1",8,"one range");
        refusedRange("99999999999999999999",35,"one range");refusedRange("1",10001,"10,000");
        String mixed="Cafe\u0301 <paper> & ink 😀\tfirst\r\nঅনুচ্ছেদ";
        PdfSelectableText.Page first=new PdfSelectableText.Page(Arrays.asList(line("A clearer heading",10,23),
                line(mixed,41,11),line("this line is part of the body",56,11),
                line("This is another paragraph.",100,11)));
        PdfSelectableText.Page empty=new PdfSelectableText.Page(Collections.emptyList());
        PdfTextDocx.Draft draft=PdfTextDocx.reflow(Arrays.asList(first,empty));
        assertTrue(draft.blank==1&&draft.pages.get(0).size()==3&&draft.pages.get(0).get(0).heading);
        Files.write(Paths.get(args[0],"synthetic.docx"),PdfTextDocx.encode(draft));
        if(args.length>2){
            String[] text=new String(Files.readAllBytes(Paths.get(args[2])),StandardCharsets.UTF_8).split("\f",-1);
            List<PdfSelectableText.Page> pages=new ArrayList<>();
            for(int i=0;i<text.length-1;i++)pages.add(raw(text[i]));
            PdfTextDocx.Draft actual=PdfTextDocx.reflow(pages);
            assertTrue(actual.pages.size()==2&&actual.blank==0&&!actual.pages.get(0).get(0).heading);
            actual=PdfTextDocx.withFirstLinesAsHeadings(actual,new boolean[]{true,true});
            assertTrue(actual.pages.get(0).get(0).heading&&actual.pages.get(1).get(0).heading);
            Files.write(Paths.get(args[0],"fixture.docx"),PdfTextDocx.encode(actual));
            PdfWordRange second=PdfWordRange.parse("2",pages.size());
            PdfTextDocx.Draft one=PdfTextDocx.reflow(pages.subList(second.firstIndex(),second.endExclusive()));
            assertTrue(one.pages.size()==1);
            Files.write(Paths.get(args[0],"selected-second.docx"),PdfTextDocx.encode(one));
            String raster=new String(Files.readAllBytes(Paths.get(args[3])),StandardCharsets.UTF_8);
            try{PdfTextDocx.reflow(Collections.singletonList(raw(raster)));throw new AssertionError("Raster-only accepted");}
            catch(IOException expected){assertTrue(expected.getMessage().contains("No selectable text"));}
        }
        String fixture=new String(Files.readAllBytes(Paths.get(args[1])),StandardCharsets.UTF_8);
        String[] selected=fixture.split("\f",-1);
        assertTrue(selected.length==5&&selected[0].contains("Q179")&&selected[3].contains("Q487"));
        PdfWordRange selection=PdfWordRange.parse("2-3",4);
        List<PdfSelectableText.Page> selectionPages=new ArrayList<>();
        for(int n=selection.firstIndex();n<selection.endExclusive();n++)selectionPages.add(raw(selected[n]));
        PdfTextDocx.Draft selectedDraft=PdfTextDocx.reflow(selectionPages);
        String originalLayout=PdfTextDocx.pageText(selectedDraft,1);
        assertTrue(originalLayout.contains("Q356")&&originalLayout.contains("Q381"));
        assertTrue(PdfTextDocx.replacePageText(selectedDraft,1,originalLayout)==selectedDraft);
        PdfTextDocx.Draft edited=PdfTextDocx.replacePageText(selectedDraft,1,"SELECTED LAYOUT Q356\n\nLEFT ONE Q361\nLEFT TWO Q362\nLEFT THREE Q363"
                +"\n\nRIGHT ONE Q371\nRIGHT TWO Q372\nRIGHT THREE Q373\n\nSIDEBAR Q381\n\nCORRECTION Q399");
        assertTrue(edited.pages.get(0)==selectedDraft.pages.get(0)&&edited.pages.get(1).size()==5);
        assertTrue(PdfTextDocx.pageText(selectedDraft,1).equals(originalLayout));
        assertTrue(PdfTextDocx.restorePage(edited,selectedDraft,1).pages.get(1)==selectedDraft.pages.get(1));
        assertTrue(PdfTextDocx.replacePageText(edited,1,"\r\n \t").blank==1);
        try{
            PdfTextDocx.replacePageText(edited,1,String.join("",Collections.nCopies(90_000,"x")));
            throw new AssertionError("Aggregate edit exceeds document limit");
        }catch(IOException expected){assertTrue(expected.getMessage().contains("limit"));}
        try{
            PdfTextDocx.replacePageText(edited,1,String.join("",Collections.nCopies(3_502,"x\n\n")));
            throw new AssertionError("Too many edited paragraphs");
        }catch(IOException expected){assertTrue(expected.getMessage().contains("limit"));}
        Files.write(Paths.get(args[0],"corrected-host.docx"),PdfTextDocx.encode(edited));
        Files.write(Paths.get(args[0],"uncorrected-host.docx"),PdfTextDocx.encode(selectedDraft));
        List<PdfSelectableText.Page> longer=new ArrayList<>();
        for(int i=1;i<=35;i++)longer.add(i==33?empty:raw("Synthetic source page "+i));
        PdfTextDocx.Draft rangeDraft=PdfTextDocx.reflow(longer.subList(range.firstIndex(),range.endExclusive()));
        assertTrue(rangeDraft.pages.size()==3&&rangeDraft.blank==1);
        Files.write(Paths.get(args[0],"selected-range.docx"),PdfTextDocx.encode(rangeDraft));
        try{PdfTextDocx.reflow(longer.subList(32,33));throw new AssertionError("Blank-only selected range accepted");}
        catch(IOException expected){assertTrue(expected.getMessage().contains("No selectable text"));}
        try{PdfTextDocx.reflow(Collections.singletonList(raw(new String(new char[90_001]))));throw new AssertionError("Truncated draft accepted");}
        catch(IOException expected){assertTrue(expected.getMessage().contains("limits"));}
        String decoded = new String(new char[45_001]).replace('\u0000','a');
        try{PdfTextDocx.reflow(Arrays.asList(raw(decoded),raw(decoded)));throw new AssertionError("Range silently truncated");}
        catch(IOException expected){assertTrue(expected.getMessage().contains("limits"));}
        assertTrue("safe📄\n".equals(PdfSelectableText.normalize("\u0000safe📄\r\n\udaaa")));
    }
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
src=app/src/main/java/dev/fastsearch/android
"${compiler[@]}" -d "$tmp" "$src/PdfSelectableText.java" "$src/PdfWordRange.java" "$src/PdfTextDocx.java" "$tmp/PdfWordProbe.java"
order_fixture=app/src/androidTest/assets/pdf-word-range/Anything-PDF-Word-Selected-Range.pdf
pdftotext -layout "$order_fixture" "$tmp/order.txt"
extra=()
if [[ -n "$fixture_dir" ]]; then
    before="$(sha256sum "$fixture_dir/01-prose.pdf" "$fixture_dir/04-raster-scan.pdf")"
    pdftotext -layout "$fixture_dir/01-prose.pdf" "$tmp/prose.txt"
    pdftotext -layout "$fixture_dir/04-raster-scan.pdf" "$tmp/raster.txt"
    extra=("$tmp/prose.txt" "$tmp/raster.txt")
fi
java -cp "$tmp" dev.fastsearch.android.PdfWordProbe "$tmp" "$tmp/order.txt" "${extra[@]}"
python scripts/test-pdf-word-range-files.py --verify-only "$order_fixture" "$tmp/corrected-host.docx"
if python scripts/test-pdf-word-range-files.py --verify-only "$order_fixture" "$tmp/uncorrected-host.docx" > "$tmp/expected-rejection" 2>&1; then
    echo "Uncorrected spatial order unexpectedly passed" >&2; exit 1
fi
grep -q "second output page must be source page 3 only, in the corrected order" "$tmp/expected-rejection"
python - "$tmp" <<'PY'
import pathlib,sys,zipfile,xml.etree.ElementTree as ET
from docx import Document
base=pathlib.Path(sys.argv[1])
f=base/'synthetic.docx'
doc=Document(f)
assert doc.paragraphs[0].text=='A clearer heading' and doc.paragraphs[0].style.name=='Heading 1'
assert doc.paragraphs[1].text=='Café <paper> & ink 😀\tfirst\nঅনুচ্ছেদ this line is part of the body'
assert doc.paragraphs[2].text=='This is another paragraph.'
with zipfile.ZipFile(f) as z:
    assert not z.testzip()
    assert set(z.namelist()) == {'[Content_Types].xml','_rels/.rels','word/_rels/document.xml.rels',
                               'word/document.xml','word/styles.xml'}
    for n in z.namelist(): ET.fromstring(z.read(n))
    ns={'w':'http://schemas.openxmlformats.org/wordprocessingml/2006/main'}
    xml=ET.fromstring(z.read('word/document.xml'))
    assert len(xml.findall(".//w:br[@w:type='page']",ns))==1
with zipfile.ZipFile(base/'selected-range.docx') as z:
    xml=ET.fromstring(z.read('word/document.xml'))
    assert len(xml.findall(".//w:br[@w:type='page']",ns))==2
draft=Document(base/'selected-range.docx')
assert [p.text for p in draft.paragraphs if p.text.strip()] == ['Synthetic source page 32','Synthetic source page 34']
if (base/'fixture.docx').exists():
    doc=Document(base/'fixture.docx')
    assert [p.text for p in doc.paragraphs if p.style.name=='Heading 1']==["Local conversion test","Second page"]
    body='\n'.join(p.text for p in doc.paragraphs)
    assert body.index('without carrying')<body.index('This line starts')<body.index("Second page")
    assert 'Touch neither the source file nor any other documents.' in body
    page2=Document(base/'selected-second.docx')
    second='\n'.join(p.text for p in page2.paragraphs)
    assert 'Second page' in second and 'Local conversion test' not in second and 'without carrying' not in second
    with zipfile.ZipFile(base/'selected-second.docx') as z:
        xml=ET.fromstring(z.read('word/document.xml'))
        assert not xml.findall(".//w:br[@w:type='page']",ns)
    print('PASS: Poppler-extracted synthetic PDF reflow and physical-page subset reopen in Word-compatible parser; raster PDF rejected (not Android runtime).')
print('PASS: range bounds, blank-only rejection, preserved intermediate blank, headings, page breaks, Unicode, and no image/active output parts.')
PY
if [[ -n "$fixture_dir" ]]; then
    test "$before" = "$(sha256sum "$fixture_dir/01-prose.pdf" "$fixture_dir/04-raster-scan.pdf")"
fi
