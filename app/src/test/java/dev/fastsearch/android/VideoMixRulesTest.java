package dev.fastsearch.android;

import java.io.IOException;
import java.nio.ByteBuffer;

public final class VideoMixRulesTest {
    private static int count;
    public static void main(String[] args)throws Exception{
        check(config(48000,1,0x11,0x88));
        check(config(48000,2,0x11,0x90));
        check(config(44100,1,0x12,0x08));
        check(config(44100,2,0x12,0x10));
        check(config(48000,1,0x11,0x88,0x56,0xe5,0));
        check(!config(44100,1,0x11,0x88));
        check(!config(48000,1,0x11,0x8c)); // non-default frame length
        check(!config(48000,1,0x29,0x88)); // HE-AAC
        check(!config(48000,1,0x11,0x88,0x56,0xe5,0x80)); // SBR present
        check(!config(48000,3,0x11,0x98));
        check(!config(96000,1,0x10,0x08));
        check(!config(48000,1,0x11));
        VideoMixRules.requireTiming(21333,1024,48000);count++;
        VideoMixRules.requireTiming(23219,1024,44100);count++;
        reject(-1,0);reject(24000,1024);reject(88000,1024);
        check(VideoMixRules.fitsPacket(0,23334,48000));
        check(!VideoMixRules.fitsPacket(0,23333,48000));
        check(VideoMixRules.fitsPacket(490000,Long.MAX_VALUE,48000));
        check(!VideoMixRules.fitsPacket(490000,500000,48000));
        System.out.println("PASS "+count+" bounded AAC configuration, timeline and complete-packet cutoff checks");
    }
    private static boolean config(int rate,int channels,int...bytes){
        ByteBuffer padded=ByteBuffer.allocate(bytes.length+1);padded.put((byte)0);
        for(int b:bytes)padded.put((byte)b);
        padded.flip();padded.position(1);
        boolean result=VideoMixRules.config(padded,rate,channels);
        if(padded.position()!=1)throw new AssertionError("changed caller position");
        return result;
    }
    private static void reject(long pts,long frames)throws Exception{
        try{VideoMixRules.requireTiming(pts,frames,48000);throw new AssertionError("accepted discontinuity");}
        catch(IOException expected){count++;}
    }
    private static void check(boolean pass){
        if(!pass)throw new AssertionError("check "+(count+1));count++;
    }
}
