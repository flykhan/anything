package dev.fastsearch.android;

import java.net.URI;
import java.util.List;

public final class BrowserMediaChoicesTest {
    private static final URI PAGE=URI.create("https://page.example.com/watch?entry=home");
    private static int count;

    public static void main(String[] args){
        if(args.length==1&&"dump".equals(args[0])){System.out.print(BrowserMediaChoices.INSPECT_SCRIPT);return;}
        String mp4="https://cdn.example.net/media/lesson.mp4";
        String webm="https://page.example.com:443/media/lesson.webm";
        List<BrowserMediaChoices.Choice> offered=parse(row(mp4,"video/mp4; codecs=avc1","720p"),
                row(webm,"","1920 x 1080"),row("https://cdn.example.net/lesson-4k.m4v","video/mp4",""),
                row("https://cdn.example.net/%E0%A6%AC%E0%A6%BE%E0%A6%82%E0%A6%B2%E0%A6%BE.mov","video/quicktime","fhd"));
        check(offered.size()==4,"ordinary direct links, default port and public CDN both admitted");
        check(offered.get(0).url.toASCIIString().equals(mp4)&&offered.get(0).quality.equals("720p")
                &&offered.get(0).mime.equals("video/mp4")&&offered.get(0).label.equals("lesson.mp4"),
                "separate public address, safe label, MIME and explicit quality");
        check(offered.get(1).quality.equals("1920 × 1080"),"explicit dimensions are shown, not converted into a claim");
        check(offered.get(2).quality.isEmpty(),"do not infer 4K from a filename");
        check(offered.get(3).quality.equals("Full HD")&&offered.get(3).label.equals("বাংলা.mov"),"short Bengali label remains readable");
        check(parse(row(mp4,"video/mp4","Upgrade your account first")).get(0).quality.isEmpty(),"do not trust arbitrary display strings");
        check(parse(row(mp4,"","720"),row("https://CDN.example.net:443/media/lesson.mp4","","720p")).size()==1,"dedupe equivalent public links");
        check(parse(row(mp4,"",""),row(mp4,"","HD")).get(0).quality.equals("HD"),"prefer a consistent explicit label over unspecified");
        check(parse(row(mp4,"","720p"),row(mp4,"","1080p"),row(mp4,"","720p")).get(0).quality.isEmpty(),"conflicting labels are not guessed");
        check(parse(row(mp4,"text/html","1080p"),row(webm,"audio/webm","1080p")).isEmpty(),"declared non-video MIME rejects extension bait");

        for(String unsafe:new String[]{
                "http://cdn.example.net/file.mp4","blob:https://cdn.example.net/id.mp4",
                "data:video/mp4;base64,AAAA.mp4","file:///tmp/a.mp4","javascript:foo.mp4","https://user@cdn.example.net/file.mp4",
                "https://cdn.example.net:8443/file.mp4","https://cdn.internal/file.mp4","https://127.0.0.1/file.mp4",
                "https://cdn.example.net/file.m3u8","https://cdn.example.net/file.mpd","https://cdn.example.net/chunk.m4s",
                "https://cdn.example.net/file.mp4?token=a","https://cdn.example.net/file.mp4?",
                "https://cdn.example.net/file.mp4#start","https://cdn.example.net/file.mp4#",
                "https://cdn.example.net/file.mp4/other","https://cdn.example.net/file%2emp4","https://cdn.example.net//file.mp4",
                "https://cdn.example.net/u%2fhidden.mp4","https://cdn.example.net/u%5cprivate.mp4",
                "https://cdn.example.net/u%252fhidden.mp4","https://cdn.example.net/u;token=abc/file.mp4",
                "https://cdn.example.net/u%3Btoken=abc/file.mp4","https://cdn.example.net/../file.mp4",
                "https://cdn.example.net/%2E%2E/file.mp4","https://cdn.example.net/u%0afile.mp4",
                "https://cdn.example.net/u%e2%80%aefile.mp4","https://cdn.example.net/u%c0%af.mp4"
        })check(parse(row(unsafe,"","")).isEmpty(),"reject unsupported direct route: "+unsafe);
        check(parse(row("https://cdn.example.net/lesson%20one.ogv","video/ogg","SD")).get(0).label.equals("lesson one.ogv"),"ordinary percent encoded filename");
        check(parse(row("https://cdn.example.net/"+repeat("x",300)+".mp4","","")).get(0).label.length()<70,"bounded visible label");
        for(String invalid:new String[]{null,"null","{}", "\"[]\"","[null]", "[1]", "[[true,\"\",\"\"]]", "[[\"url\",\"\"]]", "[]{}","[ ]\u0000",
                 "["+row(mp4,"","")+",]", "[[\""+mp4+"\",\"video/mp4\",\"\\xAB\"]]",
                 "["+row(mp4,"",repeat("q",41))+"]"," ["+row("https://cdn.example.net/"+repeat("x",2048)+".mp4","","")+"]",
                 repeat(" ",48_001), "["+repeat(row(mp4,"","")+",",16)+row(mp4,"","")+"]"}){
            check(BrowserMediaChoices.parse(invalid,PAGE).isEmpty(),"fail closed on malformed or oversized result");
        }
        check(parse("[\"https:\\/\\/cdn.example.net/media/lesson.mp4\",\"\",\"\\u0037\\u0032\\u0030p\"]")
                .get(0).quality.equals("720p"),"strict JSON accepts valid escaped slashes and Unicode");
        check(BrowserMediaChoices.parse("["+row(mp4,"","")+"]",URI.create("http://page.example.com")).isEmpty(),
                "no results outside public HTTPS document");
        check(BrowserMediaChoices.parse("["+row(mp4,"","")+"]",null).isEmpty(),"require a captured page");
        try{offered.clear();throw new AssertionError("immutable list");}catch(UnsupportedOperationException expected){count++;}
        System.out.println("PASS "+count+" direct video source result validation checks");
    }
    private static List<BrowserMediaChoices.Choice> parse(String... rows){return BrowserMediaChoices.parse("["+String.join(",",rows)+"]",PAGE);}
    private static String row(String url,String mime,String quality){return "[\""+url+"\",\""+mime+"\",\""+quality+"\"]";}
    private static String repeat(String value,int n){return String.join("",java.util.Collections.nCopies(n,value));}
    private static void check(boolean pass,String name){if(!pass)throw new AssertionError(name);count++;}
}
