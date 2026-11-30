package dev.fastsearch.android;

import android.content.Context;
import android.os.StatFs;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One-request-at-a-time public HTTPS transfer with an in-process partial file. */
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
    private BrowserDownloadProtocol.PlaybackContext playback,replacementPlayback;
    private final long maxBytes;
    final String name;
    private URI uri,replacement;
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
    BrowserDirectDownload(Context app,URI uri,String name){this(app,uri,name,null);}
    BrowserDirectDownload(Context app,URI uri,String name,BrowserDownloadProtocol.PlaybackContext playback){
        this.app=app;this.uri=uri;this.name=name;this.playback=playback;
        maxBytes=playback==null?BrowserDownloadProtocol.MAX_BYTES:BrowserDownloadProtocol.MAX_CAPTURED_BYTES;
    }
    State state(){return state;}
    String message(){return message;}
    long total(){BrowserDownloadProtocol.Identity proof=identity;return proof==null?-1:proof.length;}
    long received(){return received;}
    boolean pauseAvailable(){return state==State.DOWNLOADING&&identity!=null&&identity.canPause()&&received>0&&received<identity.length;}
    synchronized boolean acceptsManualRefresh(){return state==State.PAUSED&&playback==null;}
    boolean finished(){State now=state;return now==State.COMPLETE||now==State.CANCELLED||now==State.FAILED||now==State.REVIEW_DOWNLOADS;}
    synchronized void start(){
        if(closed||running||finished()||state!=State.CONNECTING&&state!=State.PAUSED)return;
        synchronized(LEASE){
            if(owner!=null&&owner!=this){fail("Close the other direct download first.");return;}
            owner=this;
        }
        pause=false;running=true;deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(playback==null?5:20);
        state=State.CONNECTING;message=received>0?"Checking the saved bytes…":"Connecting over HTTPS…";
        try{WORK.execute(this::transfer);}
        catch(java.util.concurrent.RejectedExecutionException busy){running=false;fail("Another direct download is finishing. Try again.");}
    }
    synchronized void pause(){
        if(!pauseAvailable())return;
        pause=true;state=State.PAUSING;message="Pausing…";
        BrowserPublicTls.shut(active);
    }
    synchronized boolean refresh(URI candidate,BrowserDownloadProtocol.PlaybackContext context){
        if(state!=State.PAUSED||running||candidate==null||(playback==null)!=(context==null))return false;
        URI selected=context==null?BrowserDownloadProtocol.direct(candidate.toASCIIString())
                :BrowserDownloadProtocol.capturedAddress(candidate);
        if(selected==null)return false;
        replacement=selected;replacementPlayback=context;
        start();
        return true;
    }
    synchronized void background(){
        if(pauseAvailable())pause();
        else if(state==State.CONNECTING||state==State.DOWNLOADING||state==State.SAVING)cancel();
    }
    synchronized void cancel(){
        if(finished())return;
        cancel=true;state=State.CANCELLING;message="Cancelling…";
        BrowserPublicTls.shut(active);
        if(!running)end(State.CANCELLED,"Cancelled",true);
    }
    @Override public synchronized void close(){closed=true;cancel();}

    private void transfer(){
        Exception outcome=null;
        boolean checkingReplacement=replacement!=null;
        try{
            long start=received;
            long requested=start==0?0:BrowserDownloadProtocol.resumeStart(start,maxBytes);
            URI target;
            BrowserDownloadProtocol.PlaybackContext requestContext;
            synchronized(this){
                target=checkingReplacement?replacement:uri;
                requestContext=checkingReplacement?replacementPlayback:playback;
            }
            check();
            String tag=start==0?null:identity.tag;
            byte[] request=requestContext==null?BrowserDownloadProtocol.request(target,requested,tag)
                    :BrowserDownloadProtocol.capturedRequest(target,requestContext,true,requested,tag);
            URI socketTarget=requestContext==null?target:BrowserDownloadProtocol.capturedTlsAddress(target);
            try(BrowserPublicTls.Link socket=BrowserPublicTls.open(socketTarget,this::check,this::attachSocket)){
                socket.output().write(request);
                socket.output().flush();
                BrowserDownloadProtocol.Head head=BrowserDownloadProtocol.readHead(new java.io.FilterInputStream(socket.input){
                    @Override public int read()throws IOException{check();return super.read();}
                });
                if(start==0){
                    BrowserDownloadProtocol.Identity initial=requestContext==null?BrowserDownloadProtocol.initial(head)
                            :BrowserDownloadProtocol.initialVideo(head);
                    check();
                    openStage(initial.length);
                    identity=initial;
                }else BrowserDownloadProtocol.resumed(head,identity,requested,requestContext!=null);
                try(RandomAccessFile data=new RandomAccessFile(stage,"rw")){
                    if(start>0)BrowserDownloadProtocol.verifySavedOverlap(socket.input,data,start,requested,this::check,maxBytes);
                    synchronized(this){
                        check();
                        if(checkingReplacement){
                            uri=target;playback=requestContext;replacement=null;replacementPlayback=null;
                            checkingReplacement=false;
                        }
                        state=State.DOWNLOADING;message="Downloading";
                    }
                    BrowserDownloadProtocol.append(socket.input,data,identity,start,this::check,written->received=written);
                }
            }
            synchronized(this){check();state=State.SAVING;message="Saving completed file…";}
            save();
        }catch(Exception failure){
            outcome=failure;
        }finally{
            finishTransfer(outcome,checkingReplacement);
        }
    }

    /** Publish a stable resumable state only after this run relinquishes its socket and worker flag. */
    private synchronized void finishTransfer(Exception failure,boolean checkingReplacement){
        BrowserPublicTls.shut(active);active=null;running=false;
        // Cancel may arrive while the previous transfer is unwinding, including after a pause.
        if(finished())return;
        if(cancel){
            end(State.CANCELLED,"Cancelled",true);
        }else if(failure!=null){
            boolean expired=failure instanceof BrowserDownloadProtocol.Rejected
                    &&((BrowserDownloadProtocol.Rejected)failure).canRefresh();
            boolean resumable=identity!=null&&identity.canPause()&&received>0&&received<identity.length
                    &&stage!=null&&stage.length()==received;
            if((checkingReplacement||expired)&&(received==0||resumable)){
                if(received==0&&stage!=null){
                    try{java.nio.file.Files.deleteIfExists(stage.toPath());}
                    catch(IOException cleanup){fail("The partial download could not be reset.");return;}
                    stage=null;identity=null;
                }
                replacement=null;replacementPlayback=null;
                message=checkingReplacement?"The refreshed link could not be verified. Your download is still paused."
                        :((BrowserDownloadProtocol.Rejected)failure).refreshMessage();
                state=State.PAUSED;
            }else if((pause||failure instanceof EOFException||failure instanceof SocketTimeoutException||failure instanceof SocketException)
                    &&resumable){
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
        replacement=null;replacementPlayback=null;playback=null;
        synchronized(LEASE){if(owner==this)owner=null;}
    }
    private void check()throws IOException{
        if(cancel||pause||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        if(System.nanoTime()-deadline>=0)throw new SocketTimeoutException("Direct request timed out.");
    }

    private synchronized void attachSocket(Socket socket)throws IOException{
        check();active=socket;
    }

    private void save()throws Exception{
        if(stage==null||identity==null||stage.length()!=identity.length)throw new IOException("Incomplete private download.");
        check();
        if(playback!=null&&!BrowserDownloadDestination.hasVideoSample(stage.toPath(),this::check))
            throw BrowserDownloadProtocol.reject("The received file could not be read as video.");
        try(BrowserDownloadDestination output=playback==null?BrowserDownloadDestination.reserve(app,name)
                :BrowserDownloadDestination.reserve(app,name,"video/mp4")){
            output.verifyCopy(stage,identity.length,this::check,maxBytes);
            synchronized(this){
                check();
                if(output.publish())end(State.COMPLETE,"Saved to Downloads as "+output.displayName(),true);
                else end(State.REVIEW_DOWNLOADS,"Android could not confirm the final file. Check Downloads.",true);
            }
        }
    }
}
