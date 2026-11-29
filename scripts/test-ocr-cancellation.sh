#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
d="$(mktemp -d -t anything-ocr-cancel.XXXXXXXX)"
trap 'rm -rf "$d"' EXIT
cat > "$d/OcrCancellationTest.java" <<'JAVA'
package dev.fastsearch.android;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class OcrCancellationTest {
    private static int checks;
    public static void main(String[] args)throws Exception{
        OcrCancellation disabled=new OcrCancellation();
        disabled.cancel();
        check(disabled.canceled()&&!disabled.begin());
        check(!Thread.currentThread().isInterrupted());
        CountDownLatch entered=new CountDownLatch(1), release=new CountDownLatch(1);
        AtomicBoolean interrupted=new AtomicBoolean();
        OcrCancellation active=new OcrCancellation();
        Thread worker=new Thread(()->{
            if(!active.begin())return;
            entered.countDown();
            try{release.await(2,TimeUnit.SECONDS);}
            catch(InterruptedException expected){interrupted.set(true);}
            finally{active.end();}
        });
        worker.start();
        check(entered.await(2,TimeUnit.SECONDS));
        active.cancel();
        worker.join(2500);
        check(!worker.isAlive()&&interrupted.get()&&active.canceled());
        release.countDown();
        OcrCancellation finished=new OcrCancellation();
        check(finished.begin());
        finished.end();
        finished.cancel();
        check(finished.canceled()&&!Thread.currentThread().isInterrupted());
        OcrCancellation next=new OcrCancellation();
        check(next.begin()&&!next.canceled());
        next.end();
        System.out.println("PASS "+checks+" OCR worker cancellation assertions");
    }
    private static void check(boolean value){if(!value)throw new AssertionError(checks);checks++;}
}
JAVA
"${JAVAC:-javac}" -d "$d" app/src/main/java/dev/fastsearch/android/OcrCancellation.java "$d/OcrCancellationTest.java"
java -cp "$d" dev.fastsearch.android.OcrCancellationTest
