package dev.fastsearch.android;

import java.io.IOException;

/** RFC 8878 framing preflight. Does not decompress sequences or validate a content checksum. */
final class AnkiZstdFrame {
    static final int MAX=16*1024*1024, MAX_BLOCKS=8192;
    static final class Frame{
        final long window,declared,minimum,maximum;
        final int blocks;
        final boolean checksum;
        Frame(long window,long declared,long minimum,long maximum,int blocks,boolean checksum){
            this.window=window;this.declared=declared;this.minimum=minimum;
            this.maximum=maximum;this.blocks=blocks;this.checksum=checksum;
        }
        void requireDecodedLength(int actual,int budget)throws IOException{
            if(budget<0||budget>MAX||actual<0||actual>budget||actual<minimum||actual>maximum||declared>=0&&actual!=declared)
                throw fail("decoded length");
        }
    }
    static Frame inspect(byte[] bytes,int outputBudget)throws IOException{
        if(bytes==null||bytes.length<9||bytes.length>MAX||outputBudget<0||outputBudget>MAX)
            throw fail("bounded input and output");
        AnkiZstdFrame f=new AnkiZstdFrame(bytes);
        if(f.le(4)!=0xFD2FB528L)throw fail("magic, skippable or non-frame input");
        int flags=(int)f.le(1);
        int sizeCode=flags>>>6;
        boolean single=(flags&0x20)!=0, checksum=(flags&4)!=0;
        if((flags&0x1b)!=0)throw fail("dictionary or reserved flag");
        long window;
        if(single)window=-1;
        else{
            int wd=(int)f.le(1);long base=1L<<(10+(wd>>>3));
            window=base+(base/8)*(wd&7);
            if(window>MAX)throw fail("window exceeds 16 MiB");
        }
        int field=sizeCode==0?(single?1:0):sizeCode==1?2:sizeCode==2?4:8;
        long declared=field==0?-1:f.le(field)+(field==2?256:0);
        if(field!=0&&(declared<0||declared>outputBudget))throw fail("declared size exceeds output budget");
        if(single)window=declared;
        long blockLimit=Math.min(window,128*1024);
        boolean last;int blocks=0;long min=0,max=0;
        do{
            if(Thread.currentThread().isInterrupted())throw fail("canceled");
            if(++blocks>MAX_BLOCKS)throw fail("block count");
            int h=(int)f.le(3);
            last=(h&1)!=0;
            int type=(h>>>1)&3, size=h>>>3;
            if(type==3||size>blockLimit||type!=0&&size==0)throw fail("invalid block type or size");
            f.advance(type==1?1:size);
            if(type==2)max+=blockLimit;
            else{min+=size;max+=size;}
            if(min>outputBudget)throw fail("raw/RLE output exceeds budget");
        }while(!last);
        if(checksum)f.advance(4);
        if(f.at!=bytes.length)throw fail("trailing bytes or multiple frames");
        if(declared>=0&&(declared<min||declared>max))throw fail("contradictory declared size");
        return new Frame(window,declared,min,max,blocks,checksum);
    }
    private final byte[] data;private int at;
    private AnkiZstdFrame(byte[] data){this.data=data;}
    private long le(int count)throws IOException{
        remaining(count);
        long value=0;
        for(int i=0;i<count;i++)value|=(data[at++]&255L)<<(8*i);
        return value;
    }
    private void advance(int n)throws IOException{remaining(n);at+=n;}
    private void remaining(int n)throws IOException{
        if(n<0||n>data.length-at)throw fail("truncated header, block or checksum");
    }
    private static IOException fail(String message){return new IOException("Unsupported Anki compressed frame: "+message);}
}
