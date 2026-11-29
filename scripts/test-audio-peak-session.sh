#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/AudioPeakProbe.java" <<'JAVA'
package dev.fastsearch.core;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;

final class AudioPeakProbe {
    static int checks;
    private static void test(boolean passed,String what){if(!passed)throw new AssertionError(what);checks++;}
    static class Queue implements Executor {
        final ArrayDeque<Runnable> next=new ArrayDeque<>();
        @Override public void execute(Runnable job){next.add(job);}
        void run(){while(!next.isEmpty())next.remove().run();}
    }
    static final class FakeFactory implements AudioPeakSession.Factory{
        boolean supported=true,throwsAttach,bad;
        int attempts,opened,closed,lastID;
        Runnable lost;
        FakeEffect effect;
        @Override public boolean supported(){return supported;}
        @Override public AudioPeakSession.Effect attach(int session,int channels,AudioPeakSession.Preset p,Runnable lost){
            attempts++;
            if(throwsAttach)throw new UnsupportedOperationException("synthetic OEM refusal");
            test(session>0&&channels>=1&&channels<=2,"never attach mix or out-of-range channels");
            test(p.linkGroup==0&&p.inputGainDb==0&&p.makeupGainDb==0,"linked zero-boost preset only");
            this.lost=lost;lastID=session;opened++;
            return effect=new FakeEffect(!bad);
        }
        final class FakeEffect implements AudioPeakSession.Effect{
            boolean healthy,disposed;
            FakeEffect(boolean ready){healthy=ready;}
            @Override public boolean healthy(){return !disposed&&healthy;}
            @Override public void close(){test(!disposed,"close effect exactly once");disposed=true;closed++;}
        }
    }
    public static void main(String[] args){
        AudioPeakSession.Preset p=AudioPeakSession.PRESET;
        test(p.attackMs==1&&p.releaseMs==80&&p.ratio==20&&p.thresholdDbfs==-5f,"fixed conservative configuration");
        for(float input=-120;input<=6;input+=.25f){
            float target=p.steadyOutputDbfs(input);
            test(target<=input,"no static gain boost at "+input);
            if(input<=p.thresholdDbfs)test(target==input,"sub-threshold levels unchanged");
        }
        test(Math.abs(p.steadyOutputDbfs(0)-(-4.75))<.001,"strong attenuation for hot steady input");
        Queue serial=new Queue();FakeFactory nativeEffect=new FakeFactory();
        try(AudioPeakSession peak=new AudioPeakSession(nativeEffect,serial)){
            test(peak.status()==AudioPeakSession.Status.ORIGINAL,"original by default");
            peak.player(7,2,true);test(nativeEffect.attempts==0,"no silent activation");
            peak.select(AudioPeakSession.Choice.TAME_PEAKS);
            test(peak.status()==AudioPeakSession.Status.ACTIVE&&nativeEffect.lastID==7,"explicit tame, one owned session");
            Runnable obsolete=nativeEffect.lost;
            peak.player(8,2,true);
            test(nativeEffect.closed==1&&nativeEffect.lastID==8,"close old on prepared player replacement");
            obsolete.run();serial.run();
            test(peak.status()==AudioPeakSession.Status.ACTIVE,"stale native callback cannot close new session");
            peak.player(0,0,true);
            test(peak.status()==AudioPeakSession.Status.WAITING_FOR_PLAYER&&nativeEffect.closed==2,"session zero never attaches");
            peak.player(12,6,true);
            test(peak.status()==AudioPeakSession.Status.NOT_SUPPORTED&&nativeEffect.attempts==2,"multichannel refusal");
            peak.player(12,1,false);
            test(peak.status()==AudioPeakSession.Status.NOT_SUPPORTED&&nativeEffect.attempts==2,"route not qualified");
            nativeEffect.supported=false;peak.player(12,1,true);
            test(peak.status()==AudioPeakSession.Status.NOT_SUPPORTED&&nativeEffect.attempts==2,"Android 8/OEM unavailable");
            nativeEffect.supported=true;nativeEffect.throwsAttach=true;peak.select(AudioPeakSession.Choice.TAME_PEAKS);
            test(peak.status()==AudioPeakSession.Status.UNAVAILABLE,"OEM setup failure stays Original");
            nativeEffect.throwsAttach=false;nativeEffect.bad=true;peak.select(AudioPeakSession.Choice.TAME_PEAKS);
            test(peak.status()==AudioPeakSession.Status.UNAVAILABLE&&nativeEffect.closed==3,"bad readback released");
            nativeEffect.bad=false;peak.select(AudioPeakSession.Choice.TAME_PEAKS);
            test(peak.status()==AudioPeakSession.Status.ACTIVE,"retry only on an explicit choice");
            nativeEffect.lost.run();serial.run();
            test(peak.status()==AudioPeakSession.Status.CONTROL_LOST&&nativeEffect.closed==4,"effect control loss falls back");
            peak.player(17,2,true);
            test(peak.status()==AudioPeakSession.Status.ORIGINAL&&nativeEffect.closed==4,"does not reacquire after control loss");
            peak.select(AudioPeakSession.Choice.TAME_PEAKS);
            nativeEffect.effect.healthy=false;peak.health();
            test(peak.status()==AudioPeakSession.Status.CONTROL_LOST&&nativeEffect.closed==5,"explicit health check fallback");
            peak.select(AudioPeakSession.Choice.TAME_PEAKS);
            peak.select(AudioPeakSession.Choice.ORIGINAL);
            test(peak.status()==AudioPeakSession.Status.ORIGINAL&&nativeEffect.closed==6,"Original disables/releases app-owned effect");
            peak.select(AudioPeakSession.Choice.TAME_PEAKS);
            peak.close();peak.close();peak.player(30,2,true);peak.select(AudioPeakSession.Choice.TAME_PEAKS);
            test(peak.status()==AudioPeakSession.Status.ORIGINAL,"closed owner stays Original");
            test(nativeEffect.opened==nativeEffect.closed,"all real attachments are closed");
        }
        System.out.println("PASS "+checks+" audio peak policy/lifecycle assertions (no Android engine measurements).");
    }
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" core/src/main/java/dev/fastsearch/core/AudioPeakSession.java "$tmp/AudioPeakProbe.java"
java -cp "$tmp" dev.fastsearch.core.AudioPeakProbe
