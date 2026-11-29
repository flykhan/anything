#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/SubtitleTranslationProbe.java" <<'JAVA'
package dev.fastsearch.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

final class SubtitleTranslationProbe {
    static int checks;
    static final SubtitleTranslation.Pair EN_BN=new SubtitleTranslation.Pair("en","bn");
    static final class Fake implements SubtitleTranslation.Backend {
        volatile SubtitleTranslation.Readiness availability=SubtitleTranslation.Readiness.READY;
        volatile CountDownLatch entered,release;
        final CountDownLatch closed=new CountDownLatch(1);
        volatile String held;
        final AtomicInteger calls=new AtomicInteger();
        final Set<String> visited=Collections.synchronizedSet(new HashSet<String>());
        @Override public SubtitleTranslation.Readiness readiness(SubtitleTranslation.Pair pair,long deadline){
            require(Thread.currentThread().getName().equals("subtitle-translation"),"readiness off player thread");
            require("en".equals(pair.source)&&"bn".equals(pair.target),"requested pair unchanged");
            return availability;
        }
        @Override public String translate(SubtitleTranslation.Pair pair,String original,long deadline)throws Exception{
            require(Thread.currentThread().getName().equals("subtitle-translation"),"translation off player thread");
            calls.incrementAndGet();visited.add(original);
            if(original.equals(held)){
                entered.countDown();
                if(!release.await(3,TimeUnit.SECONDS))throw new IllegalStateException("probe gate stalled");
            }
            if("bad".equals(original))return "\0";
            if("error".equals(original))throw new IllegalStateException("synthetic failure");
            if("delete\nline".equals(original))return "One collapsed line";
            return "বাংলা: "+original;
        }
        @Override public void close(){closed.countDown();}
    }
    public static void main(String[] args)throws Exception{
        require("bn-BD".equals(new SubtitleTranslation.Pair("en","BN-bd").target),"normalize without dropping region");
        require(new SubtitleTranslation.Pair("not a tag","bn").source.isEmpty(),"reject invalid source tag");
        Fake f=new Fake();
        try(SubtitleTranslation.Session session=new SubtitleTranslation.Session(EN_BN,f)){
            String original=new String("  Exact timing text  ");
            Cue cue=new Cue(950,3310,original);
            require(session.textFor(cue.text)==cue.text,"before opt-in work return original exact");
            f.availability=SubtitleTranslation.Readiness.MODEL_NEEDED;
            session.requestWindow(Arrays.asList(cue.text,cue.text));
            await(()->session.state()==SubtitleTranslation.State.MODEL_NEEDED);
            require(f.calls.get()==0&&session.textFor(cue.text)==cue.text,"missing model never translated or downloaded");
            f.availability=SubtitleTranslation.Readiness.READY;
            session.retry(Arrays.asList(cue.text,cue.text,"first\nsecond"));
            await(()->session.state()==SubtitleTranslation.State.AVAILABLE);
            require(f.calls.get()==2,"dedupe identical display text");
            require(session.textFor(cue.text).startsWith("বাংলা: ")&&cue.start==950&&cue.end==3310
                    &&cue.text==original,"render projection leaves source text and timing unchanged");
            require(session.textFor("first\nsecond").contains("\n"),"multiple speaker lines preserved");
            session.requestWindow(Collections.singletonList(cue.text));
            await(()->session.state()==SubtitleTranslation.State.AVAILABLE);
            require(f.calls.get()==2,"cache hit no translator call");
            session.requestWindow(Arrays.asList("bad","error","delete\nline"));
            await(()->session.state()==SubtitleTranslation.State.ORIGINAL);
            require("bad".equals(session.textFor("bad"))&&"error".equals(session.textFor("error"))
                &&"delete\nline".equals(session.textFor("delete\nline")),"exact source on malformed/failed replacement");
            f.held="slow";f.entered=new CountDownLatch(1);f.release=new CountDownLatch(1);
            session.requestWindow(Collections.singletonList("slow"));
            require(f.entered.await(1,TimeUnit.SECONDS),"slow backend entered");
            long start=System.nanoTime();
            for(int i=0;i<10000;i++)require("slow".equals(session.textFor("slow")),"lookup during slow backend");
            require(System.nanoTime()-start<TimeUnit.MILLISECONDS.toNanos(350),"player lookup never waits for backend");
            Thread.sleep(400);f.release.countDown();
            await(()->session.state()==SubtitleTranslation.State.ORIGINAL);
            require("slow".equals(session.textFor("slow")),"late translation not shown");
            f.held="cancel";f.entered=new CountDownLatch(1);f.release=new CountDownLatch(1);
            session.requestWindow(Collections.singletonList("cancel"));
            require(f.entered.await(1,TimeUnit.SECONDS),"cancel test entered backend");
            session.cancelWindow();
            require(session.textFor(cue.text)==cue.text,"cancel clears prior cached output");
            session.requestWindow(Collections.singletonList("obsolete seek"));
            session.requestWindow(Collections.singletonList("seeked"));
            f.release.countDown();
            await(()->session.state()==SubtitleTranslation.State.AVAILABLE);
            require("cancel".equals(session.textFor("cancel"))&&session.textFor("seeked").startsWith("বাংলা"),
                    "late canceled answer cannot affect new window");
            require(!f.visited.contains("obsolete seek"),"coalesced pending request never runs");
            List<String> oversized=new ArrayList<>();
            oversized.add(new String(new char[513]));
            for(int i=0;i<50;i++)oversized.add("window "+i);
            session.requestWindow(oversized);
            await(()->session.state()==SubtitleTranslation.State.AVAILABLE);
            require(f.visited.contains("window 7")&&!f.visited.contains("window 8"),"hard cap on cue window");
            for(int group=0;group<9;group++){
                List<String> batch=new ArrayList<>();
                for(int i=0;i<8;i++)batch.add("cache "+group+":"+i);
                session.requestWindow(batch);await(()->session.state()==SubtitleTranslation.State.AVAILABLE);
            }
            require(session.textFor("cache 0:0").equals("cache 0:0"),"bounded cache evicts old strings");
            require(session.textFor("cache 8:0").startsWith("বাংলা"),"last window cached");
            f.availability=SubtitleTranslation.Readiness.UNSUPPORTED;
            session.requestWindow(Collections.singletonList("unsupported"));
            await(()->session.state()==SubtitleTranslation.State.UNSUPPORTED);
            require(session.textFor("unsupported").equals("unsupported")&&session.textFor("cache 8:0").equals("cache 8:0"),
                    "unsupported backend clears translations");
        }
        require(f.closed.await(1,TimeUnit.SECONDS),"backend closed on owning worker");
        System.out.println("PASS: "+checks+" synthetic subtitle translation adapter assertions; no translation SDK or Android runtime.");
    }
    static void await(BooleanSupplier condition)throws InterruptedException{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
        while(!condition.getAsBoolean()&&System.nanoTime()<deadline)Thread.sleep(4);
        require(condition.getAsBoolean(),"bounded probe wait");
    }
    private static synchronized void require(boolean good,String label){if(!good)throw new AssertionError(label);checks++;}
    private static final class Cue{
        final int start,end;final String text;
        Cue(int start,int end,String text){this.start=start;this.end=end;this.text=text;}
    }
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" core/src/main/java/dev/fastsearch/core/SubtitleTranslation.java "$tmp/SubtitleTranslationProbe.java"
java -cp "$tmp" dev.fastsearch.core.SubtitleTranslationProbe
