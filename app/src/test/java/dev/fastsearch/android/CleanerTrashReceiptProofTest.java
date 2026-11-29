package dev.fastsearch.android;

import dev.fastsearch.core.DuplicateFinder;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

public final class CleanerTrashReceiptProofTest {
    private static int checks;
    private static final byte[] ORIGINAL="reviewed picture".getBytes(StandardCharsets.UTF_8);
    private static final String REVIEWED=sha(ORIGINAL);
    private static final DuplicateFinder.Stamp MOVED=new DuplicateFinder.Stamp("dev:ino","after rename",ORIGINAL.length,1);
    private static final class PinnedFile implements DuplicateFinder.ReadFile {
        final InputStream stream;
        final int failAt;
        int identityChecks, readCalls;
        PinnedFile(byte[] bytes,int failAt){
            this.failAt=failAt;
            stream=new ByteArrayInputStream(bytes){
                @Override public synchronized int read(byte[] data,int off,int len){
                    readCalls++;
                    return super.read(data,off,len);
                }
                @Override public synchronized int read(){
                    readCalls++;
                    return super.read();
                }
            };
        }
        @Override public DuplicateFinder.Stamp stamp(){return MOVED;}
        @Override public InputStream stream(){return stream;}
        @Override public boolean stillSame(DuplicateFinder.Stamp before){return before.same(MOVED)&&++identityChecks!=failAt;}
        @Override public void close(){}
    }

    public static void main(String[] args)throws Exception{
        PinnedFile exact=new PinnedFile(ORIGINAL,0);
        check(CleanerTrashReceiptProof.matches(exact,MOVED,REVIEWED,ORIGINAL.length),"exact moved duplicate");
        check(exact.identityChecks==2&&exact.readCalls>0,"read under both identity checks");
        byte[] changed=ORIGINAL.clone(); changed[0]='R';
        check(!CleanerTrashReceiptProof.matches(new PinnedFile(changed,0),MOVED,REVIEWED,ORIGINAL.length),
                "same inode, length, revision and links cannot hide changed bytes");
        PinnedFile replaced=new PinnedFile(ORIGINAL,1);
        check(!CleanerTrashReceiptProof.matches(replaced,MOVED,REVIEWED,ORIGINAL.length)&&replaced.readCalls==0,
                "unstable path before reading");
        check(!CleanerTrashReceiptProof.matches(new PinnedFile(ORIGINAL,2),MOVED,REVIEWED,ORIGINAL.length),
                "stable bytes did not compensate for changed path after read");
        check(!CleanerTrashReceiptProof.matches(new PinnedFile(new byte[0],0),MOVED,REVIEWED,ORIGINAL.length),
                "truncated stream must not pass");
        check(!CleanerTrashReceiptProof.matches(new PinnedFile(java.util.Arrays.copyOf(ORIGINAL,ORIGINAL.length+1),0),
                MOVED,REVIEWED,ORIGINAL.length),"growing stream must not pass");
        for(long budget:new long[]{-1,0,ORIGINAL.length-1,CleanerTrashReceiptProof.MAX_TOTAL_BYTES+1}){
            PinnedFile tooMuch=new PinnedFile(ORIGINAL,0);
            check(!CleanerTrashReceiptProof.matches(tooMuch,MOVED,REVIEWED,budget)&&tooMuch.readCalls==0,"invalid budget does not read");
        }
        for(String hash:new String[]{null,"a",REVIEWED.toUpperCase(Locale.ROOT),"x"+REVIEWED.substring(1)}){
            PinnedFile invalid=new PinnedFile(ORIGINAL,0);
            check(!CleanerTrashReceiptProof.matches(invalid,MOVED,hash,ORIGINAL.length)&&invalid.readCalls==0,"invalid digest does not read");
        }
        Thread.currentThread().interrupt();
        try{
            PinnedFile interrupted=new PinnedFile(ORIGINAL,0);
            try{CleanerTrashReceiptProof.matches(interrupted,MOVED,REVIEWED,ORIGINAL.length);throw new AssertionError("interruption not observed");}
            catch(InterruptedIOException stopped){check(interrupted.readCalls==0&&Thread.currentThread().isInterrupted(),"interruption preserves flag and avoids IO");}
        }finally{Thread.interrupted();}
        System.out.println("PASS "+checks+" post-consent duplicate Trash receipt checks");
    }
    private static void check(boolean value,String label){
        if(!value)throw new AssertionError(label);
        checks++;
    }
    private static String sha(byte[] bytes){
        try{
            StringBuilder out=new StringBuilder(64);
            for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))out.append(String.format(Locale.ROOT,"%02x",b&255));
            return out.toString();
        }catch(Exception impossible){throw new AssertionError(impossible);}
    }
}
