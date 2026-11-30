package dev.fastsearch.android;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.nio.file.Files;

/** Host-only checks on real finalization; no sockets are connected, no Android methods invoked. */
final class BrowserDownloadLifecycleTest {
    private static int checks;
    public static void main(String[] ignored)throws Exception{
        for(boolean userPause:new boolean[]{true,false}){
            Fixture f=new Fixture(99,100,userPause);
            try{
                f.finish(userPause?new InterruptedIOException():new SocketException());
                check(f.download.state()==BrowserDirectDownload.State.PAUSED,"eligible partial stays resumable");
                check(f.socket.isClosed()&&get(f.download,"active")==null&&Boolean.FALSE.equals(get(f.download,"running")),
                        "PAUSED never advertises a live previous request");
                check(f.file.exists()&&f.file.length()==99,"resume keeps only staged bytes");
                f.download.cancel();
                check(f.download.state()==BrowserDirectDownload.State.CANCELLED&&!f.file.exists(),"Cancel from paused erases private partial");
            }finally{f.dispose();}
        }
        Fixture cancelDuringUnwind=new Fixture(99,100,true);
        try{
            cancelDuringUnwind.download.cancel();
            check(cancelDuringUnwind.download.state()==BrowserDirectDownload.State.CANCELLING,
                    "running request defers cleanup to worker");
            cancelDuringUnwind.finish(new SocketException());
            check(cancelDuringUnwind.download.state()==BrowserDirectDownload.State.CANCELLED
                    &&!cancelDuringUnwind.file.exists()&&Boolean.FALSE.equals(get(cancelDuringUnwind.download,"running")),
                    "cancellation cannot be dropped while request unwinds");
        }finally{cancelDuringUnwind.dispose();}
        Fixture atEnd=new Fixture(100,100,true);
        try{
            atEnd.finish(new InterruptedIOException());
            check(atEnd.download.state()==BrowserDirectDownload.State.FAILED&&!atEnd.file.exists(),
                    "complete-but-unpublished stage does not falsely advertise resume");
        }finally{atEnd.dispose();}
        Fixture mismatch=new Fixture(99,100,false);
        try{
            mismatch.finish(BrowserDownloadProtocol.reject("validator changed"));
            check(mismatch.download.state()==BrowserDirectDownload.State.FAILED&&!mismatch.file.exists()
                    &&mismatch.download.message().contains("validator changed"),"validator failure must discard partial");
        }finally{mismatch.dispose();}
        Fixture replacement=new Fixture(99,100,false);
        try{
            replacement.finish(BrowserDownloadProtocol.reject("validator changed"),true);
            check(replacement.download.state()==BrowserDirectDownload.State.PAUSED
                    &&replacement.file.length()==99,"a mismatched replacement preserves the original partial");
        }finally{replacement.dispose();}
        System.out.println("PASS "+checks+" direct download finalization assertions with no network");
    }
    private static final class Fixture {
        final BrowserDirectDownload download=new BrowserDirectDownload(null,URI.create("https://example.com/fixture"),"fixture");
        final Socket socket=new Socket();
        final File file=Files.createTempFile("browser-host-lifecycle-",".tmp").toFile();
        Fixture(int size,int total,boolean userPause)throws Exception{
            Files.write(file.toPath(),new byte[size]);
            set(download,"active",socket);set(download,"running",true);set(download,"pause",userPause);
            set(download,"identity",new BrowserDownloadProtocol.Identity(total,"\"pinned-fixture\""));
            set(download,"stage",file);set(download,"received",(long)size);
        }
        void finish(IOException stopped)throws Exception{
            finish(stopped,false);
        }
        void finish(IOException stopped,boolean checkingReplacement)throws Exception{
            Method method=BrowserDirectDownload.class.getDeclaredMethod("finishTransfer",Exception.class,boolean.class);
            method.setAccessible(true);method.invoke(download,stopped,checkingReplacement);
        }
        void dispose()throws Exception{socket.close();Files.deleteIfExists(file.toPath());}
    }
    private static void set(Object target,String name,Object value)throws Exception{
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private static Object get(Object target,String name)throws Exception{
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    private static void check(boolean pass,String name){if(!pass)throw new AssertionError(name);checks++;}
}
