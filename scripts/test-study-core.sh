#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
cat > "$tmp/StudyCoreProbe.java" <<'JAVA'
package dev.fastsearch.core;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
final class StudyCoreProbe {
    static int checked;
    static byte[] utf(String s){return s.getBytes(StandardCharsets.UTF_8);}
    public static void main(String[] args)throws Exception{
        byte[] fixture=utf("\ufefffront,back\r\nかな,漢字\r\n\"বাংলা, বাংলা\",\"এক\r\nদুই\"\r\nمرحبا,\"أهلاً \"\"وسهلاً\"\" 😀\"\n\n");
        byte[] untouched=fixture.clone();
        List<StudyText.Card> cards=StudyText.decode(fixture,',',true);
        check(cards.size()==3&&cards.get(0).front.equals("かな")&&cards.get(2).back.equals("أهلاً \"وسهلاً\" 😀"),"Unicode and doubled quotes");
        check(cards.get(1).front.equals("বাংলা, বাংলা")&&cards.get(1).back.equals("এক\r\nদুই"),"multiline preserved byte-for-byte through Unicode");
        check(Arrays.equals(fixture,untouched),"the parser never modifies input");
        byte[] export=StudyText.exportTsv(cards);
        check(StudyText.decode(export,'\t',true).equals(cards),"UTF-8 TSV round trip");
        check(!new StudyText.Card("同じ","Back").equals(new StudyText.Card("同じ","Different")),"same front with different back is distinct");
        check(!new StudyText.Card("  A","B").equals(new StudyText.Card("A","B")),"whitespace is preserved in duplicate identity");
        check(!new StudyText.Card("Café","B").equals(new StudyText.Card("Cafe\u0301","B")),"Unicode normalization not applied");
        fails(utf("a,b,c\n"),',',false,"two columns");
        fails(utf("a\n"),',',false,"second");
        fails(utf("a,b\n\"broken,b"),',',false,"Unclosed quotes");
        fails(utf("\"a\" extra,b"),',',false,"closing quotes");
        fails(utf("a, \n"),',',false,"required");
        fails(utf("question,answer\na,b"),',',true,"header");
        fails(new byte[]{(byte)0xff,',','b'},',',false,"UTF-8");
        fails(new byte[StudyText.MAX_BYTES+1],',',false,"2 MiB");
        try{new StudyText.Card("broken\ud800","text");throw new AssertionError("surrogate accepted");}
        catch(IOException expected){checked++;}
        final String anki="#separator:tab\n#html:false\n";
        byte[] ankiFixture=utf("\ufeff#separator:tab\r\n#html:false\r\n#invalid");
        ankiFails(ankiFixture,"Additional Anki metadata");
        ankiFixture=utf("\ufeff#separator:tab\r\n#html:false\r\n"
                +"日本語\tالعربية\r\n\"# বাংলা\tঅর্থ\"\t\"দুই\r\n#not metadata \"\"🔖\"\"\"\r\n"
                +"Plain\t<script>literal text only</script> [sound:a.mp3] =1+1");
        byte[] ankiOriginal=ankiFixture.clone();
        List<StudyText.Card> nativeAnki=StudyText.decodeAnkiPlainText(ankiFixture);
        check(nativeAnki.size()==3&&nativeAnki.get(0).equals(new StudyText.Card("日本語","العربية")),"actual Anki header and fields");
        check(nativeAnki.get(1).equals(new StudyText.Card("# বাংলা\tঅর্থ","দুই\r\n#not metadata \"🔖\"")),"quoted hash, embedded tab, multiline, emoji and doubled quotes");
        check(nativeAnki.get(2).back.equals("<script>literal text only</script> [sound:a.mp3] =1+1"),"markup, media markers and formulas remain literal text");
        check(Arrays.equals(ankiOriginal,ankiFixture),"Anki input bytes stay unchanged");
        check(StudyText.decodeAnkiPlainText(utf(anki+"front\tback\nfront\tBack\nfront\tback\n"))
                .equals(Arrays.asList(new StudyText.Card("front","back"),new StudyText.Card("front","Back"),new StudyText.Card("front","back"))),
                "no auto-header, case folding or implicit dedupe");
        fails(ankiFixture,'\t',false,"second"); // regular TSV path never guesses the Anki format
        ankiFails(utf("front\tback"),"Cards in Plain Text");
        ankiFails(utf("#separator:comma\n#html:false\nfront,back"),"Cards in Plain Text");
        ankiFails(utf("#separator:tab\n#html:true\nA\tB"),"Turn off HTML");
        ankiFails(utf("#separator:tab\n#html:falseX\nA\tB"),"Turn off HTML");
        ankiFails(utf(anki+"#tags column:3\nA\tB\tx"),"Additional Anki metadata");
        ankiFails(utf(anki+"A\tB\nC\tD\tE"),"two columns"); // no partial import after a valid row
        ankiFails(utf(anki+"A\tB\n#deck column:1\nD\tE"),"Additional Anki metadata");
        ankiFails(utf(anki+"A\t "), "required");
        ankiFails(utf(anki+"A\tB\n\"unterminated\tB"),"Unclosed quotes");
        ankiFails(utf(anki+"A\tB\nX\u0000\tC"),"Unsupported control");
        ankiFails(utf(anki+"\n"),"No cards found");
        ankiFails(new byte[]{'P','K',3,4},"Compatible Anki deck");
        ankiFails(new byte[]{'P','K',5,6},"Compatible Anki deck");
        ankiFails(new byte[]{(byte)0xff},"UTF-8");
        ankiFails(new byte[StudyText.MAX_BYTES+1],"2 MiB");
        StringBuilder tooMany=new StringBuilder(anki);
        for(int i=0;i<=StudyText.MAX_ROWS;i++)tooMany.append("A\tB\n");
        ankiFails(utf(tooMany.toString()),"2,000");
        StringBuilder longSide=new StringBuilder(anki);
        for(int i=0;i<=StudyText.MAX_FIELD;i++)longSide.append('a');
        ankiFails(utf(longSide+"\tB\n"),"4,096");
        Thread.currentThread().interrupt();
        try{ankiFails(utf(anki+"A\tB"),"canceled");}finally{Thread.interrupted();}
        long now=123456789L,day=86_400_000L;
        check(StudySchedule.after(0,StudySchedule.Choice.AGAIN,now).due==now+600_000,"Again 10 minutes");
        check(StudySchedule.after(0,StudySchedule.Choice.HARD,now).due==now+day/2,"Hard first half day");
        check(StudySchedule.after(0,StudySchedule.Choice.GOOD,now).due==now+day,"Good first one day");
        check(StudySchedule.after(0,StudySchedule.Choice.EASY,now).due==now+day*3,"Easy first three days");
        for(int i=0;i<=StudySchedule.MAX_RUNG;i++){
            StudySchedule.Next again=StudySchedule.after(i,StudySchedule.Choice.AGAIN,now);
            StudySchedule.Next hard=StudySchedule.after(i,StudySchedule.Choice.HARD,now);
            StudySchedule.Next good=StudySchedule.after(i,StudySchedule.Choice.GOOD,now);
            StudySchedule.Next easy=StudySchedule.after(i,StudySchedule.Choice.EASY,now);
            check(again.rung==0&&hard.rung==i&&good.rung>=hard.rung&&easy.rung>=good.rung,"progression");
            check(again.due<hard.due&&hard.due<=good.due&&good.due<=easy.due&&easy.due<=now+240*day,"bounded intervals");
        }
        System.out.println("PASS "+checked+" local Study schedule, CSV/TSV, Anki text, Unicode and preservation assertions");
    }
    static void ankiFails(byte[] payload,String reason)throws Exception{
        try{StudyText.decodeAnkiPlainText(payload);throw new AssertionError("Invalid Anki source accepted: "+reason);}
        catch(IOException expected){check(expected.getMessage().contains(reason),expected.getMessage());}
    }
    static void fails(byte[] payload,char sep,boolean header,String reason)throws Exception{
        try{StudyText.decode(payload,sep,header);throw new AssertionError("Invalid source accepted: "+reason);}
        catch(IOException expected){check(expected.getMessage().contains(reason),expected.getMessage());}
    }
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);checked++;}
}
JAVA
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
base=core/src/main/java/dev/fastsearch/core
"${compiler[@]}" -d "$tmp" "$base/StudyText.java" "$base/StudySchedule.java" "$tmp/StudyCoreProbe.java"
java -cp "$tmp" dev.fastsearch.core.StudyCoreProbe
