package dev.fastsearch.android;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class LocalSubtitleTrackTest {
    private static int checks;
    private static final String OVERLAP="1\r\n00:00:01,000 --> 00:00:03,000\r\nবাংলা <i>plain</i>\r\n\r\n"
            +"2\r\n00:00:02,000 --> 00:00:04,250\r\nSecond &amp; third\r\nline 2\r\n\r\n"
            +"3\r\n00:00:04,250 --> 00:00:04,500\r\nEXACT\r\n";
    public static void main(String[] args)throws Exception{
        overlap();webvtt();playbackIdentity();security();scale();
        System.out.println("PASS "+checks+" bounded local subtitle assertions");
    }
    private static void overlap()throws Exception{
        LocalSubtitleTrack track=text(OVERLAP);
        check(track.cues.size()==3,"three cues");
        check(track.frameAt(-1,0).text().isEmpty()&&track.frameAt(999,0).nextAt==1000,"not reading video until its clock");
        check(track.frameAt(1000,0).text().equals("বাংলা plain"),"start inclusive, simple tags neutralized");
        check(track.frameAt(2850,0).text().equals("বাংলা plain\nSecond & third\nline 2"),"overlap with line structure");
        check(track.frameAt(3000,0).text().equals("Second & third\nline 2"),"end exclusive");
        check(track.frameAt(4250,0).text().equals("EXACT"),"remove and add at same timestamp");
        check(track.frameAt(4500,0).text().isEmpty()&&track.frameAt(6500,0).nextAt==Long.MAX_VALUE,"end clears next frame");
        check(track.frameAt(1234,250).text().isEmpty()&&track.frameAt(1250,250).nextAt==2250,"positive offset delays");
        check(track.frameAt(750,-250).text().equals("বাংলা plain"),"negative offset advances");
        check(track.frameAt(2100,0).text().contains("Second")&&track.frameAt(1750,0).text().equals("বাংলা plain"),
                "backward seek uses absolute media time");
        check(LocalSubtitleTrack.wallDelay(2900,3000,2f)==50&&LocalSubtitleTrack.wallDelay(2900,3000,.5f)==200
                &&LocalSubtitleTrack.wallDelay(2999,3000,1f)==16&&LocalSubtitleTrack.wallDelay(0,5000,1)==250,
                "speed affects next wake, not cue times; polling floor and ceiling");
        check(LocalSubtitleTrack.offset(Integer.MIN_VALUE)==-600000&&LocalSubtitleTrack.offset(Integer.MAX_VALUE)==600000,"safe delay cap");
        check(track.frameAt(Long.MAX_VALUE,600000).text().isEmpty(),"out-of-range clock ignored");
        byte[] utf=OVERLAP.getBytes(StandardCharsets.UTF_16LE);
        byte[] bom=new byte[utf.length+2];bom[0]=(byte)0xff;bom[1]=(byte)0xfe;System.arraycopy(utf,0,bom,2,utf.length);
        check(read(bom).frameAt(1500,0).text().startsWith("বাংলা"),"UTF-16 BOM on SRT");
    }
    private static void webvtt()throws Exception{
        String captions="\ufeffWEBVTT Caption file\nKind: captions\nLanguage: bn\n\nNOTE ignored\nIgnore me.\n\n"
                +"STYLE\n::cue { background-image: url(https://invalid.example/not-accessed); }\n\n"
                +"REGION\nid:segment\n\ncue-a\n00:01.001 --> 00:03.000 align:start position:30%\n"
                +"<v Narrator><c.red>Hello</c> <00:01.500>world</v> &lt;b&gt;\n\n"
                +"cue-b\n00:00:03.000 --> 00:00:04.000\n2 < 3 and 5 > 4\n";
        LocalSubtitleTrack result=text(captions);
        check(result.cues.size()==2,"valid WebVTT short and long timecodes");
        check(result.frameAt(1001,0).text().equals("Hello world <b>"),"WebVTT voice/class/timestamp neutral and literal entities");
        check(result.frameAt(3000,0).text().equals("2 < 3 and 5 > 4"),"ordinary punctuation preserved");
        check(result.frameAt(3999,0).cueCount()==1&&result.frameAt(3999,0).cueAt(0).start==3000,"stable immutable cue view");
        rejects("WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000\n\n"+captions,"unknown streaming timeline");
        rejects("WEBVTT\n00:01.000 --> 00:02.000\nword","missing required header separator");
    }
    private static void playbackIdentity()throws Exception{
        LocalSubtitleTrack srt=text("1\r\n00:00:01,000 --> 00:00:02,000\r\nবাংলা <i>first</i>\r\n");
        String vtt="WEBVTT\n\n00:01.000 --> 00:02.000\nবাংলা first\n";
        LocalSubtitleTrack equivalent=text(vtt);
        check(srt.samePlaybackAs(equivalent)&&equivalent.samePlaybackAs(srt),
                "identical displayed cues match across SRT and WebVTT");
        check(!srt.samePlaybackAs(text(vtt.replace("02.000","02.001"))),"different timing remains independent");
        check(!srt.samePlaybackAs(text(vtt.replace("first","FIRST"))),"different text remains independent");
        String first="00:01.000 --> 00:02.000\nfirst\n\n",second="00:01.000 --> 00:02.000\nsecond\n\n";
        check(!text("WEBVTT\n\n"+first+second).samePlaybackAs(text("WEBVTT\n\n"+second+first)),
                "different order of overlapping cues remains independent");
    }
    private static void security()throws Exception{
        LocalSubtitleTrack result=text("1\n00:00:00,500 --> 00:00:01,750\n<a href=\"https://example.invalid/never\">link text</a> {\\an8}﷽\u202e literal\n");
        check(result.frameAt(500,0).text().equals("link text ﷽ literal"),"strip active markup, ASS positioning and bidi override");
        rejects("<html><script>alert(1)</script></html>","not caption syntax");
        rejects("1\n00:00:02,000 --> 00:00:01,000\nNope","reversed timestamps");
        rejects("1\n00:00:02,0 --> 00:00:03,000\nNope","invalid fractional time not rounded");
        rejects("1\n00:61:59,000 --> 00:62:00,000\nNope","invalid clock");
        rejects("1\n73:00:00,000 --> 73:00:02,000\nNope","over 72 hours");
        rejects("1\n00:00:01,000 --> 00:00:01,001\n\u0000 No","binary nul");
        try{read(new byte[]{(byte)0xc3,(byte)0x28});throw new AssertionError("Malformed UTF-8");}catch(IOException expected){checks++;}
        try{read(new byte[LocalSubtitleTrack.MAX_BYTES+1]);throw new AssertionError("Exceeded byte cap");}
        catch(IOException expected){check(expected.getMessage().contains("2 MiB"),"byte quota before parse");}
        char[] huge=new char[5000];Arrays.fill(huge,'a');
        rejects("1\n00:00:01,000 --> 00:00:02,000\n"+new String(huge),"pathological cue");
        try{LocalSubtitleTrack.read(new ByteArrayInputStream(OVERLAP.getBytes(StandardCharsets.UTF_8)),()->{throw new InterruptedIOException();});
            throw new AssertionError("No cancellation");}catch(InterruptedIOException expected){checks++;}
    }
    private static void scale()throws Exception{
        StringBuilder many=new StringBuilder();
        for(int i=0;i<LocalSubtitleTrack.MAX_CUES;i++)
            many.append(i+1).append("\n00:00:01,000 --> 00:00:02,000\n").append(i+1).append("\n\n");
        LocalSubtitleTrack data=text(many.toString());
        check(data.cues.size()==LocalSubtitleTrack.MAX_CUES&&data.frameAt(1500,0).text().equals("1\n2\n3"),
                "thousands of overlapping cues keep bounded display fanout");
        rejects(many.append("12001\n00:00:01,000 --> 00:00:02,000\nToo many\n").toString(),"cue quota");
        char[] delimiters=new char[4000];Arrays.fill(delimiters,'&');
        String repeated=new String(delimiters);
        StringBuilder noClosers=new StringBuilder();
        for(int i=0;i<300;i++)noClosers.append(i+1).append("\n00:00:01,000 --> 00:00:02,000\n").append(repeated).append("\n\n");
        LocalSubtitleTrack literal=text(noClosers.toString());
        check(literal.cues.size()==300&&literal.cues.get(299).text.equals(repeated),"near-cap malformed delimiters stay literal and bounded");
    }
    private static LocalSubtitleTrack text(String input)throws IOException{return read(input.getBytes(StandardCharsets.UTF_8));}
    private static LocalSubtitleTrack read(byte[] input)throws IOException{return LocalSubtitleTrack.read(new ByteArrayInputStream(input),()->{});}
    private static void rejects(String input,String label)throws Exception{
        try{text(input);throw new AssertionError("Accepted "+label);}catch(IOException expected){checks++;}
    }
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
}
