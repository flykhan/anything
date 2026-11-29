package dev.fastsearch.android;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

public final class SubdlSubtitleProviderTest {
    private static final byte[] CAPTION="1\n00:00:01,000 --> 00:00:02,000\nবাংলা cue\n".getBytes(StandardCharsets.UTF_8);
    private static final char[] KEY="synthetic_test_key".toCharArray();
    private static final LocalSubtitleTrack.Guard READY=()->{};
    private static int checks;
    public static void main(String[] args)throws Exception{
        selection();limits();quotas();
        System.out.println("PASS "+checks+" SubDL mocked pipeline checks");
    }
    private static final class Mock implements SubdlSubtitleProvider.Transport{
        final ArrayDeque<SubdlSubtitleProvider.Response> responses=new ArrayDeque<>();
        SubdlSubtitleProvider.Request last;
        int calls;
        int closed;
        char[] sent;
        @Override public SubdlSubtitleProvider.Response get(SubdlSubtitleProvider.Request request,char[] key,LocalSubtitleTrack.Guard guard){
            check(request.intendedEndpoint(),"fixed HTTPS vendor and endpoint");
            check(Arrays.equals(KEY,key),"only provided user key");
            calls++;last=request;sent=key;
            return responses.remove();
        }
        void queue(int status,String format,String encoding,long contentLength,byte[] bytes,String retry,String remaining,String reset){
            responses.add(new SubdlSubtitleProvider.Response(status,format,encoding,contentLength,retry,remaining,reset,
                    new ByteArrayInputStream(bytes),()->closed++));
        }
        void json(String string){byte[] data=string.getBytes(StandardCharsets.UTF_8);queue(200,"application/json; charset=utf-8",null,data.length,data,null,null,null);}
        void raw(String type,byte[] bytes){queue(200,type,null,bytes.length,bytes,null,null,null);}
    }
    private static SubdlSubtitleProvider.Criteria criterion(){return new SubdlSubtitleProvider.Criteria("Bengali Movie & more? #1","BN");}
    private static String row(String id,String format,String lang,long size,String label){
        return "{\"n_id\":\""+id+"\",\"url\":\"https://unapproved.invalid/path\",\"unpack_files\":[{"
                +"\"format\":\""+format+"\",\"language\":\""+lang+"\",\"size\":"+size+",\"release_name\":\""+label+"\"}]}";
    }
    private static String list(String rows){return "{\"status\":true,\"subtitles\":["+rows+"]}";}
    private static String valid(){return list(row("abc_safe","srt","BN",CAPTION.length,"Release one"));}
    private static void selection()throws Exception{
        Mock fake=new Mock();
        try(SubdlSubtitleProvider api=new SubdlSubtitleProvider(fake,new SubdlSubtitleProvider.RateGate(),KEY)){
            fake.json(list(row("abc_safe","srt","BN",CAPTION.length,"Release one")+","
                    +row("bad_id","vtt","BN",CAPTION.length,"Wrong format")+","
                    +row("wrong_lang","srt","EN",CAPTION.length,"Wrong language")+","
                    +row("large","srt","BN",3_000_000,"Too large")+","
                    +row("duplicate","srt","BN",CAPTION.length,"One")+","
                    +row("duplicate","srt","BN",CAPTION.length,"Two")));
            List<SubdlSubtitleProvider.Candidate> options=api.search(criterion(),READY);
            check(options.size()==1&&options.get(0).label.equals("Release one"),"single exact safe candidate; alternatives ignored");
            check(fake.calls==1&&fake.last.operation==SubdlSubtitleProvider.Operation.SEARCH,"search never fetches");
            String request=fake.last.endpoint.toASCIIString();
            check(request.contains("film_name=Bengali+Movie+%26+more%3F+%231")
                    &&request.contains("languages=bn")&&!request.contains("api_key")&&!request.contains("filename")
                    &&!request.contains("unapproved"),"only explicit encoded title/language; no key or file path in URI");
            check(zero(fake.sent),"temporary request-key clone zeroed");
            fake.raw("application/x-subrip",CAPTION);
            LocalSubtitleTrack track=api.fetch(options.get(0),READY);
            check(track.frameAt(1350,0).text().equals("বাংলা cue"),"selected raw subtitle becomes bounded validated text track");
            check(fake.last.endpoint.toASCIIString().equals("https://api.subdl.com/api/v2/subtitles/abc_safe/download?format=file")
                    &&fake.calls==2&&fake.closed==2,"documented raw path; response-controlled URL ignored");
            fake.json(valid());
            api.search(criterion(),READY);
            fails(()->api.fetch(options.get(0),READY),"stale visible result");
            check(fake.calls==3,"stale candidate never requests");
            try(SubdlSubtitleProvider different=new SubdlSubtitleProvider(fake,new SubdlSubtitleProvider.RateGate(),KEY)){
                fails(()->different.fetch(options.get(0),READY),"foreign-session candidate");
            }
        }
        for(String title:new String[]{"Film.mp4","/private/file","https://example.invalid","C:\\Users\\File","a\u202e.txt"})
            try{new SubdlSubtitleProvider.Criteria(title,"en");throw new AssertionError("Accepted path/control");}
            catch(IllegalArgumentException expected){checks++;}
        check(!SubdlSubtitleProvider.validKey("Authorization:\n X".toCharArray()),"HTTP header injection key refused");
    }
    private static void limits()throws Exception{
        Mock fake=new Mock();
        try(SubdlSubtitleProvider api=new SubdlSubtitleProvider(fake,new SubdlSubtitleProvider.RateGate(),KEY)){
            fake.json("{\"data\":[]}");fails(()->api.search(criterion(),READY),"undocumented envelope");
            fake.json("{\"subtitles\":[],\"subtitles\":[]}");fails(()->api.search(criterion(),READY),"duplicate JSON keys");
            fake.json("{\"subtitles\":{},\"status\":false}");fails(()->api.search(criterion(),READY),"provider error envelope");
            fake.queue(301,"text/html",null,0,new byte[0],null,null,null);
            fails(()->api.search(criterion(),READY),"redirect refused");
            check(fake.calls==4,"no retry/redirect issued");
            fake.queue(200,"application/json","gzip",-1,valid().getBytes(StandardCharsets.UTF_8),null,null,null);
            fails(()->api.search(criterion(),READY),"compressed JSON refused");
            fake.queue(200,"application/json",null,-1,new byte[1024*1024+1],null,null,null);
            fails(()->api.search(criterion(),READY),"unknown-length body cannot exceed byte bound");
            fake.json(valid());SubdlSubtitleProvider.Candidate option=api.search(criterion(),READY).get(0);
            fake.raw("application/zip",CAPTION);fails(()->api.fetch(option,READY),"archive media type refused");
            fake.raw("text/plain",Arrays.copyOf(CAPTION,CAPTION.length-1));fails(()->api.fetch(option,READY),"changed byte count");
            byte[] vtt=Arrays.copyOf("WEBVTT\n\n00:01.000 --> 00:02.000\nCue\n".getBytes(StandardCharsets.UTF_8),CAPTION.length);
            for(int i=0;i<vtt.length;i++)if(vtt[i]==0)vtt[i]=' ';
            fake.raw("text/plain",vtt);fails(()->api.fetch(option,READY),"WebVTT claims are not raw SRT");
            byte[] zip=new byte[CAPTION.length];zip[0]='P';zip[1]='K';
            fake.raw("application/octet-stream",zip);fails(()->api.fetch(option,READY),"raw zip signature not parsed");
            check(fake.closed==fake.calls,"all rejection streams closed");
        }
    }
    private static void quotas()throws Exception{
        Mock fake=new Mock();long[] now={1_700_000_000_000L};
        SubdlSubtitleProvider.RateGate shared=new SubdlSubtitleProvider.RateGate();
        try(SubdlSubtitleProvider api=new SubdlSubtitleProvider(fake,shared,KEY,()->now[0])){
            fake.queue(429,"application/json",null,0,new byte[0],"120","0",null);
            fails(()->api.search(criterion(),READY),"server rate limit");
            fails(()->api.search(criterion(),READY),"no immediate retries");
            check(fake.calls==1,"blocked search did not consume quota");
            now[0]+=121000;
            fake.json(valid());SubdlSubtitleProvider.Candidate file=api.search(criterion(),READY).get(0);
            fake.queue(200,"text/plain",null,CAPTION.length,CAPTION,null,"0",Long.toString((now[0]+90_000)/1000));
            check(api.fetch(file,READY).cues.size()==1,"last permitted download succeeds");
            fails(()->api.fetch(file,READY),"remaining zero blocks further request before HTTP");
            check(fake.calls==3,"download quota stayed blocked");
            fake.queue(401,"application/json",null,0,new byte[0],null,null,null);
            fails(()->api.search(criterion(),READY),"auth failure");
            fails(()->api.search(criterion(),READY),"same rejected key invalidated");
            check(fake.calls==4,"never repeat rejected key");
        }
    }
    private static boolean zero(char[] value){for(char c:value)if(c!=0)return false;return true;}
    interface Checked{void run()throws Exception;}
    private static void fails(Checked action,String label)throws Exception{
        try{action.run();throw new AssertionError("Accepted "+label);}catch(IOException expected){checks++;}
    }
    private static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);checks++;}
}
