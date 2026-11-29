package dev.fastsearch.android;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;

public final class MediaAppendRulesTest {
    private static int checks;
    public static void main(String[] args)throws Exception{
        MediaAppendRules.Shape normal=shape(40_000,80_000,120_000);
        require(normal.period==40_000&&normal.count==3&&normal.duration==120_000,"exact equal-frame video extent");
        MediaAppendRules.requirePair(normal,shape(40_000,80_000,120_000));checks++;
        rejected(()->MediaAppendRules.requirePair(normal,shape(50_000,100_000,150_000)));
        rejected(()->shape(40_000,80_100,120_100));
        rejected(()->shape(40_000,40_000,80_000));
        rejected(()->shape(40_000,80_000,119_999));
        rejected(()->shape(40_000,10_000,80_000));
        rejected(()->shape(400,800,1200));
        rejected(()->MediaAppendRules.requirePair(
                new MediaAppendRules.Shape(40000,65000,2600000000L),
                new MediaAppendRules.Shape(40000,65000,2600000000L)));
        rejected(()->new MediaAppendRules.Clock().packet(0,false));
        rejected(()->new MediaAppendRules.Clock().packet(40_000,true));
        rejected(()->new MediaAppendRules.Clock().packet(-1,true));
        accepted(true,new byte[]{0,0,0,1,0x65,4,0,0,1,0x65,12});
        accepted(true,new byte[]{0,0,1,9,3,0,0,1,6,6,4,0,0,1,0x65,8});
        accepted(false,new byte[]{0,0,0,1,0x41,7});
        rejectUnit(true,new byte[]{0,0,0,1,0x41,7});
        rejectUnit(false,new byte[]{0,0,0,1,0x65,7});
        rejectUnit(true,new byte[]{0,0,1,0x67,5,0,0,1,0x65,7});
        rejectUnit(true,new byte[]{0,0,1,0x68,5,0,0,1,0x65,7});
        rejectUnit(true,new byte[]{0,0,1,0x65,5,0,0,1,0x41,7});
        rejectUnit(true,new byte[]{0,0,1,(byte)0xe5,7});
        rejectUnit(true,new byte[]{0,0,0,5,0x65,7});
        rejectUnit(true,new byte[]{0,0,1,0x65});
        rejectUnit(true,new byte[]{0,0,1,0x65,7,0,0,1});
        rejectUnit(false,new byte[]{0,0,1,9,3,0,0,1,6,2});
        byte[] sample={0,0,1,0x65,7};
        byte[] digest=hash(sample,40_000,true);
        MediaAppendRules.requireSameDigest(digest,hash(sample,40_000,true));checks++;
        rejected(()->MediaAppendRules.requireSameDigest(digest,hash(sample,40_001,true)));
        rejected(()->MediaAppendRules.requireSameDigest(digest,hash(sample,40_000,false)));
        rejected(()->MediaAppendRules.requireSameDigest(digest,hash(new byte[]{0,0,1,0x65,8},40_000,true)));
        System.out.println("PASS "+checks+" exact H.264 append clock, IDR, and payload checks");
    }
    static byte[] hash(byte[] bytes,long time,boolean sync)throws Exception{
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        MediaAppendRules.digestPacket(digest,ByteBuffer.allocate(16),ByteBuffer.wrap(bytes),bytes.length,time,sync);
        return digest.digest();
    }
    private static MediaAppendRules.Shape shape(long middle,long last,long duration)throws IOException{
        MediaAppendRules.Clock clock=new MediaAppendRules.Clock();
        clock.packet(0,true);clock.packet(middle,false);clock.packet(last,false);return clock.finish(duration);
    }
    private static void accepted(boolean sync,byte[] sample)throws IOException{
        MediaAppendRules.requireAccessUnit(ByteBuffer.wrap(sample),sample.length,sync);checks++;
    }
    private static void rejectUnit(boolean sync,byte[] sample)throws Exception{
        rejected(()->MediaAppendRules.requireAccessUnit(ByteBuffer.wrap(sample),sample.length,sync));
    }
    private static void rejected(Task action)throws Exception{
        try{action.run();}catch(IOException correct){checks++;return;}
        throw new AssertionError("unsafe media candidate accepted");
    }
    static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
    private interface Task {void run()throws Exception;}
}
