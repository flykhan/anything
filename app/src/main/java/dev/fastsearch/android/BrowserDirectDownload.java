package dev.fastsearch.android;

import android.content.Context;
import android.os.StatFs;
import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Activity-bound, one-request-at-a-time, anonymous HTTPS download. Never persists URL or partial state. */
@android.annotation.TargetApi(29)
final class BrowserDirectDownload implements AutoCloseable {
    enum State{CONNECTING,DOWNLOADING,PAUSING,PAUSED,SAVING,COMPLETE,CANCELLING,CANCELLED,FAILED,REVIEW_DOWNLOADS}
    private static final ThreadPoolExecutor WORK=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1),task->{Thread t=new Thread(task,"browser-download");t.setDaemon(true);return t;},
            new ThreadPoolExecutor.AbortPolicy());
    static{WORK.allowCoreThreadTimeOut(true);}
    private static final long FREE_FLOOR=32L*1024*1024;
    private static final String TEMP_PREFIX="browser-transfer-";
    private static final Object LEASE=new Object();
    private static BrowserDirectDownload owner;
    private static boolean cleaned;
    private final Context app;
    final String name;
    private URI uri;
    private File stage;
    private Socket active;
    private volatile BrowserDownloadProtocol.Identity identity;
    private volatile long received;
    private volatile State state=State.CONNECTING;
    private volatile String message="Connecting over HTTPS…";
    private volatile boolean pause,cancel;
    private boolean running;
    private long deadline;
    private boolean closed;
    BrowserDirectDownload(Context app,URI uri,String name){this.app=app;this.uri=uri;this.name=name;}
    State state(){return state;}
    String message(){return message;}
    long total(){BrowserDownloadProtocol.Identity proof=identity;return proof==null?-1:proof.length;}
    long received(){return received;}
    boolean pauseAvailable(){return state==State.DOWNLOADING&&identity!=null&&identity.canPause()&&received>0&&received<identity.length;}
    boolean finished(){State now=state;return now==State.COMPLETE||now==State.CANCELLED||now==State.FAILED||now==State.REVIEW_DOWNLOADS;}
    synchronized void start(){
        if(closed||running||finished()||state!=State.CONNECTING&&state!=State.PAUSED)return;
        synchronized(LEASE){
            if(owner!=null&&owner!=this){fail("Close the other direct download first.");return;}
            owner=this;
        }
        pause=false;running=true;deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(5);state=State.CONNECTING;message=received>0?"Checking the saved bytes…":"Connecting over HTTPS…";
        try{WORK.execute(this::transfer);}
        catch(java.util.concurrent.RejectedExecutionException busy){running=false;fail("Another direct download is finishing. Try again.");}
    }
    synchronized void pause(){
        if(!pauseAvailable())return;
        pause=true;state=State.PAUSING;message="Pausing…";
        shut(active);
    }
    synchronized void background(){
        if(pauseAvailable())pause();
        else if(state==State.CONNECTING||state==State.DOWNLOADING||state==State.SAVING)cancel();
    }
    synchronized void cancel(){
        if(finished())return;
        cancel=true;state=State.CANCELLING;message="Cancelling…";
        shut(active);
        if(!running)end(State.CANCELLED,"Cancelled",true);
    }
    @Override public synchronized void close(){closed=true;cancel();}

    private void transfer(){
        Exception outcome=null;
        try{
            long start=received;
            long requested=start==0?0:BrowserDownloadProtocol.resumeStart(start);
            URI target;
            synchronized(this){target=uri;}
            check();
            try(Link socket=connect(target)){
                socket.output().write(BrowserDownloadProtocol.request(target,requested,start==0?null:identity.tag));
                socket.output().flush();
                BrowserDownloadProtocol.Head head=BrowserDownloadProtocol.readHead(new java.io.FilterInputStream(socket.input){
                    @Override public int read()throws IOException{check();return super.read();}
                });
                if(start==0){
                    BrowserDownloadProtocol.Identity initial=BrowserDownloadProtocol.initial(head);
                    check();
                    openStage(initial.length);
                    identity=initial;
                }else BrowserDownloadProtocol.resumed(head,identity,requested);
                try(RandomAccessFile data=new RandomAccessFile(stage,"rw")){
                    if(start>0)BrowserDownloadProtocol.verifySavedOverlap(socket.input,data,start,requested,this::check);
                    synchronized(this){check();state=State.DOWNLOADING;message="Downloading";}
                    BrowserDownloadProtocol.append(socket.input,data,identity,start,this::check,written->received=written);
                }
            }
            synchronized(this){check();state=State.SAVING;message="Saving completed file…";}
            save();
        }catch(Exception failure){
            outcome=failure;
        }finally{
            finishTransfer(outcome);
        }
    }

    /** Publish a stable resumable state only after this run relinquishes its socket and worker flag. */
    private synchronized void finishTransfer(Exception failure){
        shut(active);active=null;running=false;
        // Cancel may arrive while the previous transfer is unwinding, including after a pause.
        if(finished())return;
        if(cancel){
            end(State.CANCELLED,"Cancelled",true);
        }else if(failure!=null){
            if((pause||failure instanceof EOFException||failure instanceof SocketTimeoutException||failure instanceof SocketException)
                    &&identity!=null&&identity.canPause()&&received>0&&received<identity.length
                    &&stage!=null&&stage.length()==received){
                message=pause?"Paused. Tap Resume to verify and continue.":"Connection stopped. Tap Resume to verify and continue.";
                state=State.PAUSED;
            }else fail(failure instanceof BrowserDownloadProtocol.Rejected?failure.getMessage()
                    :"Couldn’t finish this direct download. No file was published.");
        }
    }

    private void openStage(long length)throws Exception{
        File dir=app.getCacheDir();
        if(!cleaned){
            try(java.nio.file.DirectoryStream<java.nio.file.Path> stale=java.nio.file.Files.newDirectoryStream(
                    dir.toPath(),TEMP_PREFIX+"*.part")){
                for(java.nio.file.Path old:stale)java.nio.file.Files.deleteIfExists(old);
            }
            cleaned=true;
        }
        long free=new StatFs(dir.getPath()).getAvailableBytes();
        if(length>free-FREE_FLOOR)throw BrowserDownloadProtocol.reject("Not enough space for this download.");
        stage=File.createTempFile(TEMP_PREFIX,".part",dir);
    }
    private synchronized void fail(String detail){end(State.FAILED,detail,true);}
    private void end(State result,String detail,boolean cleanup){
        if(cleanup&&stage!=null){
            try{java.nio.file.Files.deleteIfExists(stage.toPath());}
            catch(Exception ignored){cleaned=false;/* Reconcile before the next job. */}
            stage=null;
        }
        state=result;message=detail;uri=null;
        synchronized(LEASE){if(owner==this)owner=null;}
    }
    private void check()throws IOException{
        if(cancel||pause||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        if(System.nanoTime()-deadline>=0)throw new SocketTimeoutException("Direct request timed out.");
    }

    private Link connect(URI target)throws Exception{
        if(target==null)throw BrowserDownloadProtocol.reject("Missing download address.");
        ProxySelector proxies=ProxySelector.getDefault();
        List<Proxy> choices=proxies==null?null:proxies.select(target);
        if(choices!=null)for(Proxy proxy:choices)if(proxy!=null&&proxy.type()!=Proxy.Type.DIRECT)
            throw BrowserDownloadProtocol.reject("This network uses a proxy. Choose Android download instead.");
        InetAddress[] addresses=InetAddress.getAllByName(target.getHost());
        if(addresses.length==0||addresses.length>32)throw BrowserDownloadProtocol.reject("Couldn’t verify a public server address.");
        for(InetAddress address:addresses)if(!BrowserDownloadProtocol.publicAddress(address))
            throw BrowserDownloadProtocol.reject("The address is not a public HTTPS server.");
        Socket raw=new Socket(Proxy.NO_PROXY);
        synchronized(this){try{check();active=raw;}catch(IOException stopped){shut(raw);throw stopped;}}
        SSLSocket tls=null;
        try{
            // Connect to exactly the vetted address; validation isn't a separate, racy DNS lookup.
            raw.connect(new InetSocketAddress(addresses[0],443),6500);
            raw.setSoTimeout(6500);check();
            SSLSocketFactory factory=(SSLSocketFactory)SSLSocketFactory.getDefault();
            tls=(SSLSocket)factory.createSocket(raw,target.getHost(),443,true);
            SSLParameters params=tls.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(params);
            java.util.ArrayList<String> secure=new java.util.ArrayList<>();
            for(String version:tls.getSupportedProtocols())
                if("TLSv1.3".equals(version)||"TLSv1.2".equals(version))secure.add(version);
            if(secure.isEmpty())throw new IOException("TLS 1.2 or newer is required.");
            tls.setEnabledProtocols(secure.toArray(new String[0]));tls.setSoTimeout(6500);tls.startHandshake();check();
            return new Link(tls);
        }catch(Exception failure){shut(raw);shut(tls);throw failure;}
    }

    private void save()throws Exception{
        if(stage==null||identity==null||stage.length()!=identity.length)throw new IOException("Incomplete private download.");
        check();
        try(BrowserDownloadDestination output=BrowserDownloadDestination.reserve(app,name)){
            output.verifyCopy(stage,identity.length,this::check);
            synchronized(this){
                check();
                if(output.publish())end(State.COMPLETE,"Saved to Downloads as "+output.displayName(),true);
                else end(State.REVIEW_DOWNLOADS,"Android could not confirm the final file. Check Downloads.",true);
            }
        }
    }
    private static void shut(Closeable close){if(close!=null)try{close.close();}catch(IOException ignored){}}
    private static final class Link implements AutoCloseable{
        final SSLSocket socket;
        final BufferedInputStream input;
        Link(SSLSocket socket)throws IOException{this.socket=socket;input=new BufferedInputStream(socket.getInputStream(),32*1024);}
        java.io.OutputStream output()throws IOException{return socket.getOutputStream();}
        @Override public void close(){shut(socket);}
    }
}
