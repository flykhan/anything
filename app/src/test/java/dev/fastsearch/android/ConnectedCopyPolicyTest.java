package dev.fastsearch.android;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

public final class ConnectedCopyPolicyTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        int limit=ConnectedCopyPolicy.MAX_BYTES;
        check(ConnectedCopyPolicy.eligible(false,false,0),"zero byte file");
        check(ConnectedCopyPolicy.eligible(false,false,limit),"exact 8 MiB limit");
        check(!ConnectedCopyPolicy.eligible(false,false,-1)&&!ConnectedCopyPolicy.eligible(false,false,limit+1),"reject unknown/oversized");
        check(!ConnectedCopyPolicy.eligible(false,true,1)&&!ConnectedCopyPolicy.eligible(true,false,1),"reject virtual and folders");
        check(ConnectedCopyPolicy.sameMetadata("id","name","text/plain",2,10,"id","name","text/plain",2,10),"same metadata");
        check(!ConnectedCopyPolicy.sameMetadata("id","name","text/plain",2,10,"other","name","text/plain",2,10),"reject changed identity");
        check(!ConnectedCopyPolicy.sameMetadata("id","name","text/plain",2,10,"id","renamed","text/plain",2,10),"reject renamed source");
        check(!ConnectedCopyPolicy.sameMetadata("id","name","text/plain",2,10,"id","name","application/pdf",2,10),"reject changed MIME");
        check(!ConnectedCopyPolicy.sameMetadata("id","name","text/plain",2,10,"id","name","text/plain",2,11),"reject changed timestamp");
        check(!ConnectedCopyPolicy.sameMetadata("id","name","text/plain",2,10,"id","name","text/plain",3,10),"reject changed length");
        check(ConnectedCopyPolicy.filename("বাংলা.txt").equals("বাংলা.txt"),"preserve ordinary Bengali name");
        check(!ConnectedCopyPolicy.filename("../../escape\\a\n\u202e.txt").matches(".*[/\\\\\n\u202e].*"),"sanitize separators and hidden characters");
        check(ConnectedCopyPolicy.filename(String.format("%0120d",0)+".docx").length()==100,"bounded filename with suffix");
        check(ConnectedCopyPolicy.filename("....").equals("Local copy"),"safe default name");
        byte[] bytes=new byte[132_000];
        new java.util.Random(61).nextBytes(bytes);
        check(Arrays.equals(bytes,ConnectedCopyPolicy.read(new ByteArrayInputStream(bytes),bytes.length,()->false)),"exact multi-block snapshot");
        check(ConnectedCopyPolicy.read(new ByteArrayInputStream(new byte[0]),0,()->false).length==0,"legitimate empty copy");
        reject(()->ConnectedCopyPolicy.read(new ByteArrayInputStream(bytes),bytes.length-1,()->false),"reject provider overflow");
        reject(()->ConnectedCopyPolicy.read(new ByteArrayInputStream(bytes),bytes.length+1,()->false),"reject provider truncation");
        AtomicInteger calls=new AtomicInteger();
        reject(()->ConnectedCopyPolicy.read(new ByteArrayInputStream(bytes),bytes.length,()->calls.incrementAndGet()>1),"cancel during snapshot");
        byte[] block=Arrays.copyOfRange(bytes,24,44);
        check(ConnectedCopyPolicy.match(bytes,24,block,20),"read-back comparison handles offset");
        block[9]^=1;
        check(!ConnectedCopyPolicy.match(bytes,24,block,20),"detect one different byte");
        check(!ConnectedCopyPolicy.match(bytes,24,block,99)&&!ConnectedCopyPolicy.match(bytes,bytes.length-1,block,5),"reject readback offsets outside either buffer");
        System.out.println("PASS "+checks+" Connected local copy policy checks");
    }
    interface Task{void run()throws Exception;}
    private static void reject(Task test,String label)throws Exception{
        try{test.run();throw new AssertionError(label);}catch(IOException expected){checks++;}
    }
    private static void check(boolean okay,String label){if(!okay)throw new AssertionError(label);checks++;}
}
