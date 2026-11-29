#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/StudyBackupProbe.java" <<'JAVA'
package dev.fastsearch.core;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
final class StudyBackupProbe {
    static int checks;
    public static void main(String[] args)throws Exception{
        long now=12_000;
        StudySchedule.Next first=StudySchedule.after(0,StudySchedule.Choice.GOOD,now);
        StudySchedule.Next second=StudySchedule.after(first.rung,StudySchedule.Choice.AGAIN,first.due);
        StudyBackup.Review one=new StudyBackup.Review(now,StudySchedule.Choice.GOOD,1,0,now,first.rung,first.due);
        StudyBackup.Review two=new StudyBackup.Review(first.due,StudySchedule.Choice.AGAIN,1,first.rung,first.due,second.rung,second.due);
        StudyText.Card text=new StudyText.Card("日本語 · العربية","বাংলা\r\n😀");
        StudyBackup.Card learned=new StudyBackup.Card(text,second.due,second.rung,3,Arrays.asList(one,two));
        StudyBackup.Card unseen=new StudyBackup.Card(new StudyText.Card("Same timing","new"),now,0,0,Collections.emptyList());
        StudyBackup.Deck deck=new StudyBackup.Deck("Study 日本語",Arrays.asList(learned,unseen));
        byte[] packed=StudyBackup.encode(deck),unchanged=packed.clone();
        StudyBackup.Deck verified=StudyBackup.decode(packed);
        check(Arrays.equals(packed,unchanged),"source unchanged");
        check(Arrays.equals(packed,StudyBackup.encode(verified)),"complete deterministic checksum round trip");
        check(verified.cards.get(0).text.equals(text)&&verified.cards.get(0).revision==3
                &&verified.cards.get(0).due==second.due&&verified.cards.get(0).rung==0
                &&verified.cards.get(0).reviews.get(1).beforeDue==first.due&&verified.reviewCount()==2,"full card and history");
        check(verified.cards.get(1).reviews.isEmpty()&&verified.cards.get(1).due==now,"new card due and empty history");
        check(StudyBackup.decode(StudyBackup.encode(new StudyBackup.Deck("Empty",Collections.emptyList()))).cards.isEmpty(),"empty decks are valid");
        byte[] corrupt=packed.clone();corrupt[corrupt.length-1]^=1;
        fail(()->StudyBackup.decode(corrupt),"checksum");
        fail(()->StudyBackup.decode(Arrays.copyOf(packed,packed.length-1)),"checksum");
        fail(()->StudyBackup.decode(Arrays.copyOf(packed,packed.length+1)),"checksum");
        byte[] unknown=packed.clone();ByteBuffer.wrap(unknown).putInt(8,2);
        fail(()->StudyBackup.decode(unknown),"Unsupported");
        byte[] wrongType=packed.clone();wrongType[0]^=1;
        fail(()->StudyBackup.decode(wrongType),"not an Anything Study backup");
        byte[] impossibleHistory=packed.clone();
        ByteBuffer d=ByteBuffer.wrap(impossibleHistory);d.position(48);
        d.position(d.position()+4+d.getInt(d.position()));d.getInt(); // deck title, card count
        d.position(d.position()+4+d.getInt(d.position())); // first card front
        d.position(d.position()+4+d.getInt(d.position())); // first card back
        d.putLong(d.position(),23456); // forge card due without reworking last review
        MessageDigest replacement=MessageDigest.getInstance("SHA-256");
        replacement.update(impossibleHistory,48,impossibleHistory.length-48);
        System.arraycopy(replacement.digest(),0,impossibleHistory,16,32);
        fail(()->StudyBackup.decode(impossibleHistory),"invalid card or review");
        fail(()->StudyBackup.encode(new StudyBackup.Deck("Same deck",Arrays.asList(unseen,unseen))),"invalid card or review");
        fail(()->StudyBackup.encode(new StudyBackup.Deck("Bad history",Collections.singletonList(
                new StudyBackup.Card(text,first.due,first.rung,1,Collections.singletonList(two))))),"invalid card or review");
        fail(()->StudyBackup.checkSize(0,0,100_001),"16 MiB");
        fail(()->StudyBackup.checkSize(StudyBackup.MAX_BYTES,1,0),"16 MiB");
        check(!StudyBackup.validName("bad\nname")&&!StudyBackup.validName("broken\ud800"),"unsafe name refused");
        System.out.println("PASS "+checks+" Study backup history, Unicode, framing, and corruption checks");
    }
    interface Task{void run()throws IOException;}
    static void fail(Task task,String expected)throws Exception{
        try{task.run();throw new AssertionError("Accepted invalid file: "+expected);}
        catch(IOException denied){check(denied.getMessage().contains(expected),denied.getMessage());}
    }
    static void check(boolean good,String label){if(!good)throw new AssertionError(label);checks++;}
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
base=core/src/main/java/dev/fastsearch/core
"${compiler[@]}" -d "$tmp" "$base/StudyText.java" "$base/StudySchedule.java" "$base/StudyBackup.java" "$tmp/StudyBackupProbe.java"
java -cp "$tmp" dev.fastsearch.core.StudyBackupProbe
