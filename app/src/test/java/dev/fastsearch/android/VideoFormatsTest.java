package dev.fastsearch.android;

public final class VideoFormatsTest {
    public static void main(String[] args) {
        check("mp4", "video/mp4");
        check("m4v", "video/mp4");
        check("mkv", "video/x-matroska");
        check("webm", "video/webm");
        check("mov", "video/quicktime");
        check("avi", "video/avi");
        check("3gp", "video/3gpp");
        check("3gpp", "video/3gpp");
        check("mpg", "video/mpeg");
        check("mpeg", "video/mpeg");
        check("m2ts", "video/mp2t");
        // No static video type for TypeScript/transport stream ambiguity or adjacent formats.
        for (String extension : new String[]{"ts","mts","mts.txt","m4a","mka","mp3","srt","m3u8","", "mp4 "})
            check(extension, null);
        require("video/x-msvideo".equals(VideoFormats.outgoingMime("avi", "video/x-msvideo")));
        require("video/x-matroska".equals(VideoFormats.outgoingMime("mkv", "video/matroska")));
        require("video/mp2t".equals(VideoFormats.outgoingMime("m2ts", null)));
        require("video/mp4".equals(VideoFormats.outgoingMime("m4v", "application/octet-stream")));
        require(VideoFormats.outgoingMime("ts", "video/mp2ts") == null);
        require(VideoFormats.outgoingMime("mts", "video/mp2t") == null);
        require(VideoFormats.acceptsTransportHint("ts","VIDEO/MP2T"));
        require(VideoFormats.acceptsTransportHint("mts","video/mp2ts"));
        require(!VideoFormats.acceptsTransportHint("mts","video/mp4"));
        require(!VideoFormats.acceptsTransportHint("mts",null));
        require(!VideoFormats.ambiguousTransport("m2ts"));
        System.out.println("PASS 32 video MIME and ambiguous transport routing hints (not playback claims)");
    }

    private static void check(String extension, String expected) {
        String actual = VideoFormats.mimeForExtension(extension);
        if (!java.util.Objects.equals(actual, expected))
            throw new AssertionError(extension + " expected " + expected + " but got " + actual);
    }
    private static void require(boolean accepted) {
        if (!accepted) throw new AssertionError("Unexpected MIME fallback");
    }
}
