package dev.fastsearch.android;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

final class AnkiZstdFrameProbe{
    private static int count;
    private static final int MAX=AnkiZstdFrame.MAX;
    private static void yes(boolean ok){if(!ok)throw new AssertionError();count++;}
    private static void reject(byte[] bytes,int quota,String reason){
        try{AnkiZstdFrame.inspect(bytes,quota);throw new AssertionError(reason);}
        catch(IOException refused){yes(refused.getMessage().contains(reason));}
    }
    private static byte[] bytes(int... values){
        byte[] data=new byte[values.length];for(int i=0;i<values.length;i++)data[i]=(byte)values[i];return data;
    }
    public static void main(String[] args)throws Exception{
        Path fixture=Paths.get(args[0]);
        byte[] actual=Files.readAllBytes(fixture.resolve("pinned.zstd"));
        AnkiZstdFrame.Frame pinned=AnkiZstdFrame.inspect(actual,MAX);
        yes(pinned.window>0&&pinned.window<=MAX&&pinned.blocks>=1&&pinned.declared==-1);
        int n=Math.toIntExact(Files.size(fixture.resolve("pinned-modern.sqlite")));
        pinned.requireDecodedLength(n,MAX);count++;
        try{pinned.requireDecodedLength(n,n-1);throw new AssertionError("output quota");}
        catch(IOException expected){count++;}
        byte[] empty=Files.readAllBytes(fixture.resolve("media.zstd"));
        AnkiZstdFrame.Frame media=AnkiZstdFrame.inspect(empty,0);
        yes(media.window==0&&media.declared==0&&media.blocks==1);
        media.requireDecodedLength(0,0);count++;
        byte[] raw=bytes(0x28,0xb5,0x2f,0xfd,0x20,3,25,0,0,4,5,6);
        AnkiZstdFrame.Frame rawFrame=AnkiZstdFrame.inspect(raw,3);
        yes(rawFrame.minimum==3&&rawFrame.maximum==3&&rawFrame.declared==3);
        rawFrame.requireDecodedLength(3,3);count++;
        reject(raw,2,"declared size");
        reject(Arrays.copyOf(raw,raw.length-1),MAX,"truncated");
        byte[] joined=Arrays.copyOf(raw,raw.length+empty.length);
        System.arraycopy(empty,0,joined,raw.length,empty.length);
        reject(joined,MAX,"multiple frames");
        byte[] extra=Arrays.copyOf(raw,raw.length+1);
        reject(extra,MAX,"trailing bytes");
        byte[] dict=raw.clone();dict[4]|=1;reject(dict,MAX,"dictionary");
        byte[] reserved=raw.clone();reserved[4]|=8;reject(reserved,MAX,"reserved flag");
        byte[] invalidBlock=raw.clone();invalidBlock[6]|=6;reject(invalidBlock,MAX,"block type");
        byte[] invalidSize=raw.clone();invalidSize[5]=4;reject(invalidSize,MAX,"contradictory declared size");
        byte[] hugeWindow=bytes(0x28,0xb5,0x2f,0xfd,0,0x78,1,0,0);
        reject(hugeWindow,MAX,"window exceeds");
        byte[] skippable=raw.clone();skippable[0]=0x50;reject(skippable,MAX,"magic");
        byte[] unknownSize=bytes(0x28,0xb5,0x2f,0xfd,0,0,25,0,0,4,5,6);
        reject(unknownSize,2,"raw/RLE output");
        byte[] rle=bytes(0x28,0xb5,0x2f,0xfd,0x20,3,27,0,0,7);
        yes(AnkiZstdFrame.inspect(rle,MAX).minimum==3);
        byte[] checksum=Arrays.copyOf(raw,raw.length+4);checksum[4]|=4;
        yes(AnkiZstdFrame.inspect(checksum,MAX).checksum);
        reject(Arrays.copyOf(checksum,checksum.length-1),MAX,"truncated");
        byte[] largeDeclared=bytes(0x28,0xb5,0x2f,0xfd,0xe0,0,0,0,0,0,0,0,128,1,0,0);
        reject(largeDeclared,MAX,"declared size");
        byte[] manyBlocks=new byte[6+(AnkiZstdFrame.MAX_BLOCKS+1)*3];
        System.arraycopy(unknownSize,0,manyBlocks,0,6);
        manyBlocks[manyBlocks.length-3]=1;
        reject(manyBlocks,MAX,"block count");
        Thread.currentThread().interrupt();
        try{reject(actual,MAX,"canceled");}finally{Thread.interrupted();}
        System.out.println("PASS "+count+" modern Anki Zstandard framing/budget assertions.");
    }
}
