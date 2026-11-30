package dev.fastsearch.android;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.zip.CRC32;

/**
 * Strict response/packet checks for a possible staged HLS worker. Packet framing alone is
 * not continuity, codec, or playback verification. No network or publication happens here.
 */
final class BrowserHlsEnvelope {
    static final int PACKET_BYTES=188;
    private static final int BLOCK_BYTES=PACKET_BYTES*128;
    private static final long MAX_SEGMENT_BYTES=16L*1024*1024;
    private static final int MAX_IMAGE_PREFIX=64*1024, SYNCS_TO_PROBE=6;
    private static final byte[] PNG_SIGNATURE={(byte)0x89,'P','N','G',13,10,26,10};

    private BrowserHlsEnvelope(){}

    static int playlistLength(BrowserDownloadProtocol.Head head)throws IOException {
        return playlistLength(head,false);
    }

    static int playlistLength(BrowserDownloadProtocol.Head head,boolean captured)throws IOException {
        long size=BrowserDownloadProtocol.initial(head,captured,BrowserHlsPlan.MAX_PLAYLIST_BYTES).length;
        String mime=mime(head);
        if(size<=0||size>BrowserHlsPlan.MAX_PLAYLIST_BYTES||
                !("application/vnd.apple.mpegurl".equals(mime)||"audio/mpegurl".equals(mime)
                        ||"application/x-mpegurl".equals(mime)||"audio/x-mpegurl".equals(mime)))
            throw BrowserDownloadProtocol.reject("Unsupported playlist response.");
        return (int)size;
    }

    static long segmentLength(BrowserDownloadProtocol.Head head,long stagedBytes)throws IOException {
        return segmentLength(head,stagedBytes,false);
    }

    static long segmentLength(BrowserDownloadProtocol.Head head,long stagedBytes,boolean captured)throws IOException {
        long size=BrowserDownloadProtocol.initial(head,captured,captured?Long.MAX_VALUE:BrowserDownloadProtocol.MAX_BYTES).length;
        String mime=mime(head);
        if(!captured&&!"video/mp2t".equals(mime)&&!"application/octet-stream".equals(mime))
            throw BrowserDownloadProtocol.reject("The server did not return an MPEG-TS segment.");
        if(captured){
            if(size<=0)throw BrowserDownloadProtocol.reject("The server returned an empty segment.");
        }else checkLength(size,stagedBytes,false);
        return size;
    }

    private static String mime(BrowserDownloadProtocol.Head response) {
        String raw=response.get("content-type");
        if(raw==null)return "";
        int param=raw.indexOf(';');
        return (param<0?raw:raw.substring(0,param)).trim().toLowerCase(Locale.ROOT);
    }

    private static void checkLength(long length,long stagedBytes,boolean captured)throws IOException {
        long limit=captured?Long.MAX_VALUE:BrowserDownloadProtocol.MAX_BYTES;
        if(stagedBytes<0||stagedBytes>limit||length<=0
                ||(!captured&&length>MAX_SEGMENT_BYTES)||length>limit-stagedBytes
                ||length%PACKET_BYTES!=0)
            throw BrowserDownloadProtocol.reject("Unsupported segment size or download limit reached.");
    }

    /** Writes to private staging only. Caller must discard the entire stage on any failure. */
    static void copySegment(InputStream source,OutputStream privateStage,long length,long stagedBytes,
            BrowserDownloadProtocol.Gate gate)throws IOException {
        copySegment(source,privateStage,length,stagedBytes,gate,false);
    }

    static long copySegment(InputStream source,OutputStream privateStage,long length,long stagedBytes,
            BrowserDownloadProtocol.Gate gate,boolean captured)throws IOException {
        if(captured&&length>=PNG_SIGNATURE.length){
            byte[] first=new byte[PNG_SIGNATURE.length];
            readFully(source,first,0,first.length,gate);
            int skip=0;
            byte[] prefix=first;
            if(Arrays.equals(first,PNG_SIGNATURE)){
                prefix=Arrays.copyOf(first,(int)Math.min(length,MAX_IMAGE_PREFIX+SYNCS_TO_PROBE*PACKET_BYTES));
                readFully(source,prefix,first.length,prefix.length-first.length,gate);
                skip=wrappedTransportOffset(prefix,length);
            }
            source=new SequenceInputStream(new ByteArrayInputStream(prefix,skip,prefix.length-skip),source);
            length-=skip;
        }
        checkLength(length,stagedBytes,captured);
        byte[] buffer=new byte[BLOCK_BYTES];
        for(long remaining=length;remaining>0;){
            int want=(int)Math.min(remaining,buffer.length);
            readFully(source,buffer,0,want,gate);
            for(int p=0;p<want;p+=PACKET_BYTES)packet(buffer,p);
            gate.check();
            privateStage.write(buffer,0,want);
            remaining-=want;
        }
        return length;
    }

    private static void readFully(InputStream source,byte[] bytes,int offset,int length,
            BrowserDownloadProtocol.Gate gate)throws IOException{
        while(length>0){
            gate.check();
            int count=source.read(bytes,offset,length);
            if(count<=0)throw new EOFException("Truncated MPEG-TS segment.");
            offset+=count;
            length-=count;
        }
    }

    private static int wrappedTransportOffset(byte[] bytes,long wireLength)throws IOException{
        int imageEnd=pngEnd(bytes);
        int max=Math.min(MAX_IMAGE_PREFIX,bytes.length-SYNCS_TO_PROBE*PACKET_BYTES);
        int start=imageEnd+(int)Math.floorMod(wireLength-imageEnd,(long)PACKET_BYTES);
        for(int offset=start;offset<=max;offset+=PACKET_BYTES){
            boolean found=true;
            for(int i=0;i<SYNCS_TO_PROBE;i++){
                if(!validPacket(bytes,offset+i*PACKET_BYTES)){found=false;break;}
            }
            if(found)return offset;
        }
        throw BrowserDownloadProtocol.reject("The image response did not contain aligned MPEG-TS packets.");
    }

    private static int pngEnd(byte[] bytes)throws IOException{
        int offset=PNG_SIGNATURE.length;
        boolean header=false,data=false;
        CRC32 crc=new CRC32();
        while(offset<=Math.min(bytes.length,MAX_IMAGE_PREFIX)-12){
            long size=unsignedInt(bytes,offset);
            if(size>Math.min(bytes.length,MAX_IMAGE_PREFIX)-offset-12)break;
            int type=offset+4,end=type+4+(int)size;
            long kind=unsignedInt(bytes,type);
            crc.reset();
            crc.update(bytes,type,(int)size+4);
            if(crc.getValue()!=unsignedInt(bytes,end))break;
            if(!header){
                if(kind!=0x49484452L||size!=13)break; // IHDR
                header=true;
            }else if(kind==0x49444154L){ // IDAT
                data=true;
            }else if(kind==0x49454e44L){ // IEND
                if(size==0&&data)return end+4;
                break;
            }
            offset=end+4;
        }
        throw BrowserDownloadProtocol.reject("The segment has an invalid or oversized PNG prefix.");
    }

    private static long unsignedInt(byte[] bytes,int offset){
        return (bytes[offset]&255L)<<24|(bytes[offset+1]&255L)<<16
                |(bytes[offset+2]&255L)<<8|(bytes[offset+3]&255L);
    }

    private static void packet(byte[] packet,int p)throws IOException {
        if(!validPacket(packet,p))
            throw BrowserDownloadProtocol.reject("Invalid or scrambled MPEG-TS packet.");
    }

    private static boolean validPacket(byte[] packet,int p){
        int flags=packet[p+3]&255, adaptation=(flags>>>4)&3;
        if((packet[p]&255)!=0x47||(packet[p+1]&128)!=0||(flags&192)!=0||adaptation==0)
            return false;
        if((adaptation&2)!=0){
            int size=packet[p+4]&255;
            return adaptation==2?size==183:size<=182;
        }
        return true;
    }
}
