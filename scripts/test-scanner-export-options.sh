#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/Probe.java" <<'JAVA'
package dev.fastsearch.android;
import java.nio.file.Files;
import java.nio.file.Path;
final class Probe {
    private static int checks;
    private static void require(boolean ok){if(!ok)throw new AssertionError("Check "+checks);checks++;}
    static void invalid(String range,int total){
        try{ScanExportPlan.create(range,total,ScanExportPlan.Paper.LETTER,ScanExportPlan.Quality.STANDARD,false);}
        catch(IllegalArgumentException expected){checks++;return;}
        throw new AssertionError("Range accepted: "+range);
    }
    public static void main(String[] args)throws Exception{
        var full=ScanExportPlan.standard(32);
        require(full.all(32)&&full.count()==32&&full.width==612&&full.height==792&&full.margin==24);
        var subset=ScanExportPlan.create(" ২–৩ ",4,ScanExportPlan.Paper.A4,ScanExportPlan.Quality.DETAIL,true);
        require(subset.start==1&&subset.end==3&&subset.count()==2&&!subset.all(4));
        require(subset.width==842&&subset.height==595&&subset.margin==23);
        require(subset.quality.edge==2400&&subset.quality.maxPixels==3_200_000);
        var selected=ScanExportPlan.create("2",4,ScanExportPlan.Paper.A5,ScanExportPlan.Quality.SMALL,false);
        require(selected.start==1&&selected.count()==1&&selected.width==420&&selected.height==595);
        require(selected.quality.edge==1000&&selected.quality.maxPixels==620_000);
        for(String wrong:new String[]{"0","3-2","1-9","2,3","١٢٣","1-","abc"})invalid(wrong,4);
        invalid("",0);invalid("",33);
        try(var file=Files.newOutputStream(Path.of(args[0]))){
            var pdf=new ScanRasterPdf(file,200_000,subset.count(),subset.width,subset.height,()->{});
            for(int i=subset.start;i<subset.end;i++){
                int color=i==1?0xffff1260:0xff1060ff;
                var image=new ScanRasterPdf.Image(4,8,true,(y,row)->java.util.Arrays.fill(row,color));
                pdf.page(image,ScanRasterPdf.fit(subset.width,subset.height,subset.margin,4,8,i),null,null,255);
            }
            pdf.finish();
        }
        System.out.println("PASS "+checks+" scanner range, quality and paper-size checks.");
    }
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
base=app/src/main/java/dev/fastsearch/android
"${compiler[@]}" -d "$tmp" "$base/ScanExportPlan.java" "$base/ScanRasterPdf.java" "$tmp/Probe.java"
java -cp "$tmp" dev.fastsearch.android.Probe "$tmp/subset.pdf"
if command -v pdfinfo >/dev/null; then
    pdfinfo "$tmp/subset.pdf" > "$tmp/info"
    grep -Eq '^Pages:[[:space:]]+2$' "$tmp/info"
    grep -Eq '^Page size:[[:space:]]+842 x 595 pts' "$tmp/info"
    printf 'PASS independent PDF parser verified 2 landscape A4 pages.\n'
fi
