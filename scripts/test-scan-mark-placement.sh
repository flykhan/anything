#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/MarkProbe.java" <<'JAVA'
package dev.fastsearch.android;
final class MarkProbe {
    public static void main(String[] args) {
        int checks=0;
        int[][] dimensions={{100,20},{60,1000},{400,400},{800,1},{1,800}};
        for(int[] d:dimensions)for(float x:new float[]{0,.13f,.50f,.99f,1})for(float y:new float[]{0,.77f,1})
            for(float scale:new float[]{0,.2f,1}){
                ScanMarkPlacement mark=ScanMarkPlacement.at(x,y,scale,d[0],d[1]);
                require(mark.left>=ScanMarkPlacement.INSET&&mark.top>=ScanMarkPlacement.INSET);
                require(mark.left+mark.width<=ScanMarkPlacement.WIDTH-ScanMarkPlacement.INSET+.001f);
                require(mark.top+mark.height<=ScanMarkPlacement.HEIGHT-ScanMarkPlacement.INSET+.001f);
                require(Math.abs((mark.height/mark.width)/(d[1]/(float)d[0])-1)<.001f);
                require(Math.abs(mark.xForCenter(mark.left+mark.width/2)-x)<.001f);
                require(Math.abs(mark.yForCenter(mark.top+mark.height/2)-y)<.001f);
                checks+=6;
            }
        ScanMarkPlacement clipped=ScanMarkPlacement.at(Float.NaN,Float.POSITIVE_INFINITY,5,20,20);
        require(clipped.left==ScanMarkPlacement.INSET);
        require(Math.abs(clipped.top+clipped.height-(ScanMarkPlacement.HEIGHT-ScanMarkPlacement.INSET))<.001f);
        require(clipped.xForCenter(-900)==0&&clipped.xForCenter(900)==1);
        require(clipped.yForCenter(-900)==0&&clipped.yForCenter(900)==1);
        System.out.println("PASS "+(checks+4)+" mark placement checks (preview/export shared paper geometry)");
    }
    private static void require(boolean pass){if(!pass)throw new AssertionError("Mark placement mismatch");}
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" app/src/main/java/dev/fastsearch/android/ScanMarkPlacement.java "$tmp/MarkProbe.java"
java -cp "$tmp" dev.fastsearch.android.MarkProbe
