#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/TerminalProbe.java" <<'JAVA'
package dev.fastsearch.android;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TerminalProbe {
    static int checks;
    static class FakeProcess extends Process {
        final PipedInputStream appRead=new PipedInputStream(65536),deviceRead=new PipedInputStream(65536);
        final PipedOutputStream appWrite,deviceWrite;
        final CountDownLatch ranUser=new CountDownLatch(1),stop=new CountDownLatch(1);
        volatile String command;
        FakeProcess(int id,boolean answer)throws IOException{
            appWrite=new PipedOutputStream(deviceRead);deviceWrite=new PipedOutputStream(appRead);
            Thread fake=new Thread(()->{
                try{
                    java.io.BufferedReader input=new java.io.BufferedReader(new java.io.InputStreamReader(deviceRead,StandardCharsets.UTF_8));
                    String handshake=input.readLine();
                    if(!answer){stop.await(20,TimeUnit.SECONDS);return;}
                    Matcher m=Pattern.compile("ANY_UID_([a-f0-9]{32})").matcher(handshake);
                    if(!m.find())throw new AssertionError("bad challenge");
                    deviceWrite.write(("ignored startup text\nANY_UID_"+m.group(1)+"_"+id+"\nhello বাংলা\n").getBytes(StandardCharsets.UTF_8));
                    deviceWrite.flush();
                    command=input.readLine();ranUser.countDown();
                    stop.await(4,TimeUnit.SECONDS);
                }catch(IOException|InterruptedException canceled){/* simulated process stopped */}
            },"mock-terminal");fake.setDaemon(true);fake.start();
        }
        @Override public OutputStream getOutputStream(){return appWrite;}
        @Override public InputStream getInputStream(){return appRead;}
        @Override public InputStream getErrorStream(){return new java.io.ByteArrayInputStream(new byte[0]);}
        @Override public int waitFor()throws InterruptedException{stop.await();return 0;}
        @Override public int exitValue(){return 0;}
        @Override public Process destroyForcibly(){destroy();return this;}
        @Override public void destroy(){
            stop.countDown();
            try{deviceWrite.close();deviceRead.close();}catch(IOException ignored){}
        }
    }
    public static void main(String[] args)throws Exception{
        require(TerminalPolicy.launcher(false,"/system/bin/su",x->true)[0].equals("/system/bin/sh"),"app launch never uses su");
        require(TerminalPolicy.launcher(true,"su",x->true)==null&&TerminalPolicy.launcher(true,null,x->true)==null
                &&TerminalPolicy.launcher(true,"/system/bin/su",x->false)==null,"no path/missing-binary/elevation fallback");
        require(TerminalPolicy.launcher(true,"/system/bin/su",x->true)[0].equals("/system/bin/su"),"mock only: absolute approved candidate");
        require(TerminalPolicy.command("printf sample",false).equals("printf sample"),"manual app command unchanged");
        require(TerminalPolicy.command("printf one\nprintf two",false)==null,"multiline cannot run");
        require(TerminalPolicy.command("id",true).equals("/system/bin/id -u")&&TerminalPolicy.command("system dirs",true).startsWith("/system/bin/ls"),"root input maps to fixed read-only programs");
        require(TerminalPolicy.command("id ; pwd",true)==null&&TerminalPolicy.command("df &",true)==null
                &&TerminalPolicy.command("id $var",true)==null&&TerminalPolicy.command("write file",true)==null,"no arbitrary privileged shell text");
        FakeProcess actual=new FakeProcess(476,false);
        CountDownLatch launched=new CountDownLatch(1);
        try(TerminalSession deferred=new TerminalSession(false,476)){
            deferred.open(()->{launched.countDown();return actual;});
            require(launched.await(1,TimeUnit.SECONDS),"fake startup started");
            require(!deferred.send("ignored"),"no command before UID handshake");
        }
        require(actual.stop.await(2,TimeUnit.SECONDS),"unfocused/closed startup destroys fake process");
        TerminalSession canceled=new TerminalSession(true,0);canceled.close();
        canceled.open(()->{throw new AssertionError("closed session must never launch");});
        require(canceled.state()==TerminalSession.State.ENDED&&!canceled.send("id"),"no launch or input after close");
        FakeProcess uid=new FakeProcess(476,true);
        try(TerminalSession session=new TerminalSession(false,476)){
            session.open(()->uid);
            waitFor(()->session.state()==TerminalSession.State.ACTIVE);
            waitFor(()->session.output().read().contains("hello বাংলা"));
            require(!session.output().read().contains("ANY_UID")&&!session.output().read().contains("startup"),"private handshake never displayed");
            require(session.send("printf sample"),"send after UID check");
            require(uid.ranUser.await(2,TimeUnit.SECONDS)&&"printf sample".equals(uid.command),"one manual app command dispatched");
        }
        require(uid.stop.await(2,TimeUnit.SECONDS),"closing shell releases managed process");
        FakeProcess denied=new FakeProcess(476,true);AtomicInteger attempts=new AtomicInteger();
        try(TerminalSession root=new TerminalSession(true,0)){
            root.open(()->{attempts.incrementAndGet();return denied;});
            waitFor(()->root.state()==TerminalSession.State.DENIED);
            require(!root.send("id")&&attempts.get()==1,"non-root response cannot fall back or accept commands");
        }
        FakeProcess mockRoot=new FakeProcess(0,true);
        try(TerminalSession root=new TerminalSession(true,0)){
            root.open(()->mockRoot);
            waitFor(()->root.state()==TerminalSession.State.ACTIVE);
            require(!root.send("echo not approved")&&root.send("id"),"root only dispatches fixed diagnostic");
            require(mockRoot.ranUser.await(2,TimeUnit.SECONDS)&&"/system/bin/id -u".equals(mockRoot.command),"only mocked root command");
        }
        TerminalTranscript text=new TerminalTranscript();
        text.append("normal\r\nx");text.append("\u001b[31mfoo\u001b");text.append("]52;unsafe\u0007hidden\u202e!\u0000");
        require(text.read().equals("normal\nxfoohidden!"),"strip ANSI/OSC split across batches, bidi controls and control output");
        text.append("x".repeat(57_000));
        require(text.read().startsWith("[Older output was dropped.]")&&text.read().length()<49_000,"transcript bounded");
        text.clear();require(text.read().isEmpty(),"clear has no history");
        System.out.println("PASS "+checks+" terminal scope, no-root-fallback and sanitized pipe lifecycle checks (mocked subprocesses)");
    }
    static void waitFor(BooleanSupplier condition)throws InterruptedException{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
        while(!condition.getAsBoolean()&&System.nanoTime()<deadline)Thread.sleep(5);
        require(condition.getAsBoolean(),"subprocess state deadline");
    }
    static void require(boolean good,String detail){if(!good)throw new AssertionError(detail);checks++;}
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
base=app/src/debug/java/dev/fastsearch/android
"${compiler[@]}" -d "$tmp" "$base/TerminalPolicy.java" "$base/TerminalTranscript.java" "$base/TerminalSession.java" "$tmp/TerminalProbe.java"
java -cp "$tmp" dev.fastsearch.android.TerminalProbe
