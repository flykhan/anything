#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
d="$(mktemp -d -t anything-ocr-model.XXXXXXXX)"
trap 'rm -rf "$d"' EXIT
cat > "$d/OcrStoreTest.java" <<'JAVA'
package dev.fastsearch.android;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;

public final class OcrStoreTest {
    static int assertions;
    static final byte[] model="trusted synthetic model".getBytes(StandardCharsets.UTF_8);
    static final byte[] wrong="wrong asset".getBytes(StandardCharsets.UTF_8);

    public static void main(String[] args)throws Exception{
        Path base=Paths.get(args[0]), file=base.resolve("model.traineddata"), sentinel=base.resolve("keeper");
        String expected=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(model));
        OcrModelStore.ensure(file,expected,()->new ByteArrayInputStream(model));
        check(Arrays.equals(Files.readAllBytes(file),model));
        OcrModelStore.ensure(file,expected,()->{throw new AssertionError("valid cached model should not need source");});
        check(Arrays.equals(Files.readAllBytes(file),model));
        Files.write(file,wrong);
        expectIOException(()->OcrModelStore.ensure(file,expected,()->new ByteArrayInputStream(wrong)));
        check(Arrays.equals(Files.readAllBytes(file),wrong));
        try(java.util.stream.Stream<Path> entries=Files.list(base)){
            check(entries.noneMatch(p->p.getFileName().toString().endsWith(".tmp")));
        }
        OcrModelStore.ensure(file,expected,()->new ByteArrayInputStream(model));
        check(Arrays.equals(Files.readAllBytes(file),model));
        Files.delete(file);
        Files.write(sentinel,wrong);
        Files.createSymbolicLink(file,sentinel);
        OcrModelStore.ensure(file,expected,()->new ByteArrayInputStream(model));
        check(!Files.isSymbolicLink(file)&&Arrays.equals(Files.readAllBytes(sentinel),wrong)
                &&Arrays.equals(Files.readAllBytes(file),model));
        Thread.currentThread().interrupt();
        try{
            OcrModelStore.ensure(file,expected,()->new ByteArrayInputStream(wrong));
            throw new AssertionError("interrupted setup accepted");
        }catch(InterruptedIOException stopped){check(true);}
        finally{Thread.interrupted();}
        check(Arrays.equals(Files.readAllBytes(file),model));
        Files.delete(file);
        expectIOException(()->OcrModelStore.ensure(file,expected,()->new ByteArrayInputStream(new byte[(8<<20)+1])));
        check(!Files.exists(file));
        System.out.println("PASS "+assertions+" OCR model verification, setup, repair, interruption and no-follow checks");
    }
    private interface Task {void run()throws Exception;}
    private static void expectIOException(Task t)throws Exception{
        try{t.run();throw new AssertionError("accepted invalid model");}catch(IOException good){check(true);}
    }
    private static void check(boolean value){if(!value)throw new AssertionError(assertions);assertions++;}
}
JAVA
"${JAVAC:-javac}" -d "$d" app/src/main/java/dev/fastsearch/android/OcrModelStore.java "$d/OcrStoreTest.java"
java -cp "$d" dev.fastsearch.android.OcrStoreTest "$d"
