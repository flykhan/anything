#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/ScanPageTuningProbe.java" <<'JAVA'
package dev.fastsearch.android;
import java.util.Arrays;
final class ScanPageTuningProbe {
    private static int assertions;
    public static void main(String[] args){
        int w=150,h=180;
        int dark=0xff302c31,paper=0xfff2f0e4;
        int[] photo=new int[w*h];Arrays.fill(photo,dark);
        for(int y=22;y<155;y++)for(int x=18;x<126;x++)photo[y*w+x]=paper;
        for(int y=47;y<140;y+=7)for(int x=25;x<113;x++)photo[y*w+x]=0xff29292a;
        int[] original=photo.clone();
        int[] crop=ScanPageTuning.suggest(photo,w,h);
        check(crop!=null,"bright axis-aligned sheet detected");
        ScanPageTuning.Recipe base=new ScanPageTuning.Recipe(ScanPageTuning.Mode.ORIGINAL,0,165,crop[0],crop[1],crop[2],crop[3]);
        ScanPageTuning.Pixels detected=base.pixels(w,h);
        check(detected.l<=18&&detected.l>=16&&detected.t<=22&&detected.t>=20
                &&detected.r>=126&&detected.r<=128&&detected.b>=155&&detected.b<=157,"no edge clipping");
        check(Arrays.equals(photo,original),"never modifies the input pixels");
        int[] full=new int[w*h];Arrays.fill(full,paper);
        check(ScanPageTuning.suggest(full,w,h)==null,"blank full-frame page keeps full image");
        int[] flat=new int[w*h];Arrays.fill(flat,0xffb1adac);
        check(ScanPageTuning.suggest(flat,w,h)==null,"low contrast cannot be suggested");
        int[] touches=photo.clone();
        for(int y=0;y<22;y++)for(int x=18;x<126;x++)touches[y*w+x]=paper;
        check(ScanPageTuning.suggest(touches,w,h)==null,"paper touches border, needs manual review");
        int[] cross=new int[w*h];Arrays.fill(cross,dark);
        for(int y=22;y<155;y++)for(int x=18;x<126;x++)if((x>=34&&x<111)||(y>=38&&y<138))cross[y*w+x]=paper;
        check(ScanPageTuning.suggest(cross,w,h)==null,"missing corners rejected");
        int color=0xffb06030,tint=0x8050a040;
        ScanPageTuning.Recipe gray=new ScanPageTuning.Recipe(ScanPageTuning.Mode.GRAY,0,165,0,0,0,0);
        ScanPageTuning.Recipe stretch=new ScanPageTuning.Recipe(ScanPageTuning.Mode.GRAY,60,165,0,0,0,0);
        ScanPageTuning.Recipe cleaner=new ScanPageTuning.Recipe(ScanPageTuning.Mode.COLOR,30,165,0,0,0,0);
        ScanPageTuning.Recipe lower=new ScanPageTuning.Recipe(ScanPageTuning.Mode.BW,0,100,0,0,0,0);
        ScanPageTuning.Recipe higher=new ScanPageTuning.Recipe(ScanPageTuning.Mode.BW,0,180,0,0,0,0);
        check(ScanPageTuning.apply(tint,ScanPageTuning.ORIGINAL)==tint,"Original preserves actual ARGB");
        int g=ScanPageTuning.apply(color,gray),c=ScanPageTuning.apply(color,cleaner);
        check((g&255)==(g>>>8&255)&&(g&255)==(g>>>16&255),"grayscale channels equal");
        check((c>>>16&255)>(color>>>16&255)&&(c&255)<(color&255)&&c!=g,"color cleanup keeps channel distinctions");
        check(ScanPageTuning.apply(0xff7c7c7c,stretch)<0xff7c7c7c,"contrast control affects neutral midtone");
        for(int level=0;level<256;level++){
            int sample=0xff000000|level*0x010101;
            int blackLow=ScanPageTuning.apply(sample,lower),blackHigh=ScanPageTuning.apply(sample,higher);
            check(blackLow==(level<100?0xff000000:0xffffffff),"true black and white");
            check(blackHigh==(level<180?0xff000000:0xffffffff),"adjustable cutoff");
        }
        check(ScanPageTuning.apply(0x00000000,higher)==0xffffffff,"transparent paper flattened white");
        ScanPageTuning.Pixels tiny=new ScanPageTuning.Recipe(ScanPageTuning.Mode.ORIGINAL,0,165,750,750,750,750).pixels(1,1);
        check(tiny.width()==1&&tiny.height()==1,"manual crop always positive even tiny inputs");
        check(ScanPageTuning.ORIGINAL.pixels(300,20).width()==300,"Reset restores complete photo");
        System.out.println("PASS "+assertions+" scanner crop, color, contrast and two-tone pixel assertions");
    }
    private static void check(boolean pass,String label){if(!pass)throw new AssertionError(label);assertions++;}
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" app/src/main/java/dev/fastsearch/android/Scan{PageTuning,Perspective}.java "$tmp/ScanPageTuningProbe.java" app/src/main/java/dev/fastsearch/android/ScanCornerSuggestion.java app/src/test/java/dev/fastsearch/android/Scan{Perspective,CornerSuggestion}Test.java
java -cp "$tmp" dev.fastsearch.android.ScanPageTuningProbe
java -cp "$tmp" dev.fastsearch.android.ScanPerspectiveTest
java -cp "$tmp" dev.fastsearch.android.ScanCornerSuggestionTest
