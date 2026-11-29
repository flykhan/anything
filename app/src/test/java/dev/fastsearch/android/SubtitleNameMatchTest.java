package dev.fastsearch.android;

final class SubtitleNameMatchTest {
    private static int count;
    private static void eq(String video,String subtitle,int score,String language){
        count++;
        SubtitleNameMatch.Match actual=SubtitleNameMatch.match(video,subtitle);
        if(score==0){if(actual!=null)throw new AssertionError("Unexpected: "+video+" → "+subtitle);return;}
        if(actual==null||actual.score!=score||!actual.language.equals(language))
            throw new AssertionError("Missing or incorrect: "+video+" → "+subtitle);
    }
    public static void main(String[] args){
        final int x=SubtitleNameMatch.EXACT, e=SubtitleNameMatch.EXPLICIT_ONLY;
        eq("The Film.mkv","The Film.srt",x,"");
        eq("The Film.mp4","the.film.SRT",x,"");
        eq("The Film.mp4","the_film.vtt",x,"");
        eq("The Film.mp4","the.film.en.srt",x,"en");
        eq("The Film.mp4","the.film.bn.vtt",x,"bn");
        eq("The Film.mp4","the.film.bengali.srt",x,"bengali");
        eq("The Film.mp4","the.film.pt-BR.forced.srt",x,"pt-br");
        eq("The Film.mp4","the.film.en.sdh.srt",x,"en");
        eq("The Film.mp4","The Film en.srt",x,"en");
        eq("The Film.mp4","The Film.hi.srt",x,"hi");
        eq("The Film.en.mp4","the.film.en.srt",x,"");
        eq("The Film 2024.mp4","The Film 2025.srt",0,"");
        eq("The Film.mp4","The Film Extended.srt",0,"");
        eq("The Film.mp4","Film.srt",0,"");
        eq("The Film.mp4","The Film.exe",0,"");
        eq("The Film.mp4","The Film.srt.bak",0,"");
        eq("The Film.mp4","The Film.ass",0,"");
        eq("The Film.mp4","../The Film.srt",0,"");
        eq("The Film.mp4","dir\\The Film.srt",0,"");
        eq("The Film.mp4",".The Film.srt",0,"");
        eq("The Film.mp4","The Film"+(char)0x202e+".srt",0,"");
        eq("The Film.mp4","The Film"+(char)0+".srt",0,"");
        eq("The Film","The Film.srt",0,"");
        eq("CAFÉ.mp4","Cafe\u0301.en.srt",x,"en");
        eq("বাংলা সিনেমা.mkv","বাংলা.সিনেমা.bn.srt",x,"bn");
        eq("Ｆｉｌｍ.mp4","Film.srt",x,"");
        eq("Series.S01E02.1080p.WEB-DL.x265.mkv","series.1x2.720p.eng.srt",e,"eng");
        eq("Series.S01E002.1080p.mkv","series.S1E2.vtt",e,"");
        eq("Series.S01E02.1080p.mkv","series.S01E03.en.srt",0,"");
        eq("Series.S01E02.1080p.mkv","series.S02E02.en.srt",0,"");
        eq("Series.S01E02.1080p.mkv","Other Series.S01E02.en.srt",0,"");
        eq("Series.S01E02.1080p.mkv","series.S01E02.E03.en.srt",0,"");
        eq("Series.S01E02.1080p.mkv","series.S01E02.special.en.srt",0,"");
        eq("Series.S01E02.Part1.mkv","series.S01E02.Part2.en.srt",0,"");
        eq("Series.S01E02.Part1.mkv","series.S01E02.Part1.en.srt",x,"en");
        eq("S01E02.mkv","S1E2.srt",0,"");
        eq("Series.S01E02.mkv","series.s01 e02.2160p.vtt",e,"");
        eq("Mini 1x4.mkv","mini S1E04.CC.srt",e,"");
        eq("বাংলা সিনেমা.mkv","বাংলা সিনেমা.বাংলা.srt",x,"bn");
        eq("বাংলা সিরিজ.S০১E০২.mkv","বাংলা সিরিজ.s01e02.bn.srt",x,"bn");
        eq("বাংলা সিরিজ.S০১E০২.mkv","বাংলা সিরিজ.s01e03.bn.srt",0,"");
        eq("الفيلم ١٢.mp4","الفيلم 12.العربية.srt",x,"ar");
        eq("मेरा वीडियो.mp4","मेरा वीडियो.हिंदी.srt",x,"hi");
        eq("日本映画.mp4","日本映画.日本語.srt",x,"ja");
        System.out.println("PASS "+count+" deterministic local subtitle filename matches");
    }
}
