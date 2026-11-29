#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/ProviderTextDraftTest.java" <<'JAVA'
package dev.fastsearch.android;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
final class ProviderTextDraftTest {
    static int n;
    static byte[] utf(String v){return v.getBytes(StandardCharsets.UTF_8);}
    static ProviderTextDraft read(byte[] b)throws IOException{return read(b,b.length);}
    static ProviderTextDraft read(byte[] b,int size)throws IOException{
        return ProviderTextDraft.read(new ByteArrayInputStream(b),size,()->{});
    }
    interface Action{void run()throws Exception;}
    static void rejects(Action call)throws Exception{
        try{call.run();throw new AssertionError("Unexpectedly accepted");}catch(IOException expected){n++;}
    }
    static void check(boolean okay){if(!okay)throw new AssertionError();n++;}
    public static void main(String[] args)throws Exception{
        String first="বাংলা\r\nStyle <script> stays inert\t😀\n";
        String revised="日本語\r\nRevised 🙂\n";
        ProviderTextDraft bom=read(utf("\ufeff"+first)),ordinary=read(utf(first));
        check(bom.text.equals(first)&&ordinary.text.equals(first));
        check(Arrays.equals(utf("\ufeff"+revised),bom.revise(revised)));
        check(Arrays.equals(utf(revised),ordinary.revise(revised)));
        check(bom.sameSource(read(utf("\ufeff"+first)))&&!bom.sameSource(ordinary));
        check(!ordinary.sameSource(read(utf(first.replace("ব","ক")))));
        check(read(utf("")).text.equals(""));
        check(bom.revise("").length==3&&ordinary.revise("").length==0);
        rejects(()->ordinary.revise(first));
        rejects(()->ordinary.revise("\ud800"));
        rejects(()->ordinary.revise("NUL \u0000"));
        rejects(()->read(utf("C1 \u0085")));
        rejects(()->read(new byte[]{(byte)0xc3,0x20}));
        rejects(()->read(utf("unexpected EOF"),100));
        rejects(()->read(utf("not fully listed"),4));
        rejects(()->read(new byte[0],ProviderTextDraft.MAX_BYTES+1));
        char[] full=new char[ProviderTextDraft.MAX_BYTES];Arrays.fill(full,'x');
        check(read(utf(new String(full))).text.length()==ProviderTextDraft.MAX_BYTES);
        check(ordinary.revise(new String(full)).length==ProviderTextDraft.MAX_BYTES);
        rejects(()->bom.revise(new String(full)));
        Arrays.fill(full,'語');rejects(()->ordinary.revise(new String(full)));
        try{ProviderTextDraft.read(new ByteArrayInputStream(utf("cancel")),6,()->{throw new IllegalStateException();});
            throw new AssertionError("Cancellation ignored");}catch(IllegalStateException expected){n++;}
        check(ProviderTextDraft.copyName("File.TXT").equals("File (revised).txt"));
        check(ProviderTextDraft.copyName("বাংলা").equals("বাংলা (revised).txt"));
        System.out.println("PASS "+n+" bounded provider UTF-8 draft checks");
    }
}
JAVA
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 8 -target 8 -Xlint:-options -d "$tmp" \
  app/src/main/java/dev/fastsearch/android/ProviderTextDraft.java "$tmp/ProviderTextDraftTest.java"
java -cp "$tmp" dev.fastsearch.android.ProviderTextDraftTest
