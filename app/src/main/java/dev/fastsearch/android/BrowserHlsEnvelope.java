package dev.fastsearch.android;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * Strict response/packet checks for a possible staged HLS worker. Packet framing alone is
 * not continuity, codec, or playback verification. No network or publication happens here.
 */
final class BrowserHlsEnvelope {
    static final int PACKET_BYTES=188;
    private static final int BLOCK_BYTES=PACKET_BYTES*128;
    private static final long MAX_SEGMENT_BYTES=16L*1024*1024;

    private BrowserHlsEnvelope(){}

    static int playlistLength(BrowserDownloadProtocol.Head head)throws IOException {
        long size=BrowserDownloadProtocol.initial(head).length;
        String mime=mime(head);
        if(size<=0||size>BrowserHlsPlan.MAX_PLAYLIST_BYTES||
                !("application/vnd.apple.mpegurl".equals(mime)||"audio/mpegurl".equals(mime)
                        ||"application/x-mpegurl".equals(mime)||"audio/x-mpegurl".equals(mime)))
            throw BrowserDownloadProtocol.reject("Unsupported playlist response.");
        return (int)size;
    }

    static long segmentLength(BrowserDownloadProtocol.Head head,long stagedBytes)throws IOException {
        long size=BrowserDownloadProtocol.initial(head).length;
        String mime=mime(head);
        if(!"video/mp2t".equals(mime)&&!"application/octet-stream".equals(mime))
            throw BrowserDownloadProtocol.reject("The server did not return an MPEG-TS segment.");
        checkLength(size,stagedBytes);
        return size;
    }

    private static String mime(BrowserDownloadProtocol.Head response) {
        String raw=response.get("content-type");
        if(raw==null)return "";
        int param=raw.indexOf(';');
        return (param<0?raw:raw.substring(0,param)).trim().toLowerCase(Locale.ROOT);
    }

    private static void checkLength(long length,long stagedBytes)throws IOException {
        if(stagedBytes<0||stagedBytes>BrowserDownloadProtocol.MAX_BYTES||length<=0
                ||length>MAX_SEGMENT_BYTES||length>BrowserDownloadProtocol.MAX_BYTES-stagedBytes
                ||length%PACKET_BYTES!=0)
            throw BrowserDownloadProtocol.reject("Unsupported segment size or download limit reached.");
    }

    /** Writes to private staging only. Caller must discard the entire stage on any failure. */
    static void copySegment(InputStream source,OutputStream privateStage,long length,long stagedBytes,
            BrowserDownloadProtocol.Gate gate)throws IOException {
        checkLength(length,stagedBytes);
        byte[] buffer=new byte[BLOCK_BYTES];
        for(long remaining=length;remaining>0;){
            int want=(int)Math.min(remaining,buffer.length),got=0;
            while(got<want){
                gate.check();
                int count=source.read(buffer,got,want-got);
                if(count<=0)throw new EOFException("Truncated MPEG-TS segment.");
                got+=count;
            }
            for(int p=0;p<want;p+=PACKET_BYTES)packet(buffer,p);
            gate.check();
            privateStage.write(buffer,0,want);
            remaining-=want;
        }
    }

    private static void packet(byte[] packet,int p)throws IOException {
        int flags=packet[p+3]&255, adaptation=(flags>>>4)&3;
        if((packet[p]&255)!=0x47||(packet[p+1]&128)!=0||(flags&192)!=0||adaptation==0)
            throw BrowserDownloadProtocol.reject("Invalid or scrambled MPEG-TS packet.");
        if((adaptation&2)!=0){
            int size=packet[p+4]&255;
            if(adaptation==2?size!=183:size>182)
                throw BrowserDownloadProtocol.reject("Invalid MPEG-TS adaptation field.");
        }
    }
}
