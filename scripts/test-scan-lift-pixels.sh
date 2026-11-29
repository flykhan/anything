#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/LiftProbe.java" <<'JAVA'
package dev.fastsearch.android;
import java.util.Arrays;
final class LiftProbe {
    public static void main(String[] args){
        int white=0xffffffff,ink=0xff171717,blue=0xff3456c0,gray=0xffe1e1e1;
        int[] input={white,white,white,white, 0xff853111,ink,blue,white, white,gray,white,white};
        int[] original=input.clone();
        ScanLiftPixels.Crop middle=ScanLiftPixels.crop(4,3,25,0,25,0);
        require(middle.left==1&&middle.right==3,"manual crop");
        int[] crop=ScanLiftPixels.extract(input,4,3,middle,false,20);
        require(Arrays.equals(crop,new int[]{white,white,ink,blue,gray,white}),"unfiltered crop preserves original colors");
        int[] lift=ScanLiftPixels.extract(input,4,3,middle,true,20);
        require(!ScanLiftPixels.hasTransparency(crop)&&ScanLiftPixels.hasTransparency(lift),
                "only actual alpha enables a transparent copy");
        require(lift[0]==0&&lift[1]==0&&lift[5]==0,"white paper transparent");
        require(lift[2]==ink&&lift[3]==blue,"dark and colored ink preserved");
        require((lift[4]>>>24)>0&&(lift[4]>>>24)<255,"light edge remains feathered");
        require((lift[4]&255)<(gray&255),"white contamination removed from feathered edge");
        int[] cleanShadow=ScanLiftPixels.extract(input,4,3,middle,true,40);
        require(cleanShadow[4]==0,"stronger paper setting removes synthetic lighter shadow");
        require(Arrays.equals(input,original),"original input untouched");
        require(!ScanLiftPixels.hasVisibleInk(new int[]{0,0x07000000})&&ScanLiftPixels.hasVisibleInk(new int[]{ink}),
                "empty ink gate");
        int translucent=ScanLiftPixels.extract(new int[]{0x803456c0},1,1,ScanLiftPixels.crop(1,1,0,0,0,0),true,20)[0];
        require(translucent==0x803456c0,"existing alpha preserved");
        ScanLiftPixels.Crop tiny=ScanLiftPixels.crop(1,1,90,90,90,90);
        require(tiny.width()==1&&tiny.height()==1,"crop clamped for small sources");
        try{ScanLiftPixels.crop(500,500,0,0,0,0);throw new AssertionError("unbounded image accepted");}
        catch(IllegalArgumentException expected){}
        System.out.println("PASS: manual crop, white-paper alpha, colored strokes, adjustable shadow removal, transparent-copy eligibility, no original mutation and bounded pixels");
    }
    static void require(boolean check,String label){if(!check)throw new AssertionError(label);}
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" app/src/main/java/dev/fastsearch/android/ScanLiftPixels.java "$tmp/LiftProbe.java"
java -cp "$tmp" dev.fastsearch.android.LiftProbe
