#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/BatteryReadingsProbe.java" <<'JAVA'
package dev.fastsearch.core;
final class BatteryReadingsProbe {
    static int tested;
    public static void main(String[] args){
        check(BatteryReadings.milliamps(1_725_800)==1725.8,"microamps converted to signed mA");
        check(BatteryReadings.milliamps(-231_800)==-231.8,"negative current stays negative");
        check(BatteryReadings.milliamps(-1)==-.001,"tiny negative current is valid and not a sentinel");
        check(BatteryReadings.milliamps(0)==0,"reported zero remains zero");
        check(BatteryReadings.milliamps(Long.MIN_VALUE)==null,"SDK unsupported current remains unknown");
        check(BatteryReadings.milliamps(Integer.MIN_VALUE)==null,"widened OEM sentinel remains unknown");
        check(BatteryReadings.milliamps(Long.MAX_VALUE)==null,"out-of-range reading remains unknown");
        check(BatteryReadings.volts(4177)==4.177,"millivolts to battery volts");
        check(BatteryReadings.volts(0)==null&&BatteryReadings.volts(-1)==null,"invalid voltage unknown");
        check(BatteryReadings.celsius(345)==34.5&&BatteryReadings.celsius(-123)==-12.3,"temperature converts tenths, keeps sign");
        check(BatteryReadings.celsius(0)==0&&BatteryReadings.celsius(Integer.MIN_VALUE)==null,"distinct zero temperature and sentinel");
        check(BatteryReadings.percent(0,120)==0&&BatteryReadings.percent(120,120)==100,"empty and complete valid");
        check(BatteryReadings.percent(199,200)==99&&BatteryReadings.percent(15,60)==25,"clamp no false 100");
        check(BatteryReadings.percent(-1,100)==null&&BatteryReadings.percent(101,100)==null&&BatteryReadings.percent(0,0)==null,
                "invalid level or scale not guessed");
        check(BatteryReadings.remainingMinutes(129_000,true)==3,"estimated minutes rounded up");
        check(BatteryReadings.remainingMinutes(1,true)==1,"nonzero partial minute distinct");
        check(BatteryReadings.remainingMinutes(129_000,false)==null,"no ETA while not charging");
        check(BatteryReadings.remainingMinutes(-1,true)==null&&BatteryReadings.remainingMinutes(0,true)==null
                &&BatteryReadings.remainingMinutes(Long.MAX_VALUE,true)==null,"unknown/malformed ETA not guessed");
        BatteryTrend trend=new BatteryTrend();
        check(trend.snapshot().length==0,"empty live reading session");
        trend.add(-100d);trend.add(null);trend.add(0d);trend.add(200d);trend.add(Double.POSITIVE_INFINITY);
        double[] series=trend.snapshot(), range=BatteryTrend.range(series);
        check(series.length==5&&series[0]==-100&&Double.isNaN(series[1])&&series[2]==0&&series[3]==200
                &&Double.isNaN(series[4]),"gap, valid zero, signs and order stay distinct");
        check(range[0]==-100&&range[1]==200,"actual signed range ignores unknown samples");
        series[0]=10000;
        check(trend.snapshot()[0]==-100,"snapshot cannot change the recorded samples");
        for(int i=0;i<100;i++)trend.add((double)i);
        series=trend.snapshot();
        check(series.length==30&&series[0]==70&&series[29]==99,"oldest samples are evicted");
        trend.clear();
        check(trend.snapshot().length==0&&BatteryTrend.range(trend.snapshot())==null,"new session has no old data");
        trend.add(null);
        check(BatteryTrend.range(trend.snapshot())==null,"all unsupported samples remain unknown");
        trend.add(0d);range=BatteryTrend.range(trend.snapshot());
        check(range[0]==0&&range[1]==0,"reported zero is a real range");
        System.out.println("PASS "+tested+" Device info battery unit, sign, sentinel and estimate assertions");
    }
    static void check(boolean good,String label){if(!good)throw new AssertionError(label);tested++;}
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" core/src/main/java/dev/fastsearch/core/BatteryReadings.java core/src/main/java/dev/fastsearch/core/BatteryTrend.java "$tmp/BatteryReadingsProbe.java"
java -cp "$tmp" dev.fastsearch.core.BatteryReadingsProbe
