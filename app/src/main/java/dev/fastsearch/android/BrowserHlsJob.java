package dev.fastsearch.android;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.StatFs;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** An explicitly approved HLS job with in-process, segment-boundary checkpoints. */
final class BrowserHlsJob {
    private static final String SCRATCH="browser-hls-media-";
    private static final long MiB=1024L*1024, FLOOR=32*MiB;
    private static final ThreadPoolExecutor WORK=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2),task->{
                Thread t=new Thread(task,"browser-hls");t.setDaemon(true);return t;
            },new ThreadPoolExecutor.AbortPolicy());
    static{WORK.allowCoreThreadTimeOut(true);}

    enum State { DOWNLOADING, PAUSING, PAUSED, VERIFYING, CANCELLING, PUBLISHING, COMPLETE, CANCELLED, FAILED, REVIEW_DOWNLOADS }
    interface Inspection {void result(Request request,BrowserHlsPlan.Playlist candidate,String error);}

    static final class Request {
        private volatile boolean cancelled;
        private Socket active;
        synchronized void attach(Socket socket)throws IOException {check();active=socket;}
        synchronized void cancel(){cancelled=true;BrowserPublicTls.shut(active);active=null;}
        synchronized void finish(){BrowserPublicTls.shut(active);active=null;}
        void check()throws IOException{
            if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        }
    }

    static Request inspect(URI uri,BrowserHlsPlan.Playlist master,BrowserHlsPlan.Variant variant,
            BrowserDownloadProtocol.PlaybackContext playback,Inspection callback) {
        Request request=new Request();
        try{
            WORK.execute(()->{
                BrowserHlsPlan.Playlist result=null;String problem="";
                try{
                    BrowserHlsTransfer.Client client=BrowserHlsTransfer.publicClient(request::attach,playback);
                    result=master==null?BrowserHlsTransfer.inspect(uri,client,request::check,playback!=null)
                            :BrowserHlsTransfer.inspectVariant(master,variant,client,request::check);
                }catch(BrowserHlsPlan.Rejected error){problem=explain(error);}
                catch(BrowserDownloadProtocol.Rejected error){problem=error.getMessage();}
                catch(IOException|RuntimeException error){problem="Could not inspect this public HLS playlist.";}
                finally{request.finish();}
                if(!request.cancelled)callback.result(request,result,problem);
            });
        }catch(RejectedExecutionException busy){callback.result(request,null,"Another HLS operation is finishing. Try again.");}
        return request;
    }

    private static String explain(BrowserHlsPlan.Rejected error){
        switch(error.reason){
            case LIVE:return "Live playlists cannot be saved here.";
            case PROTECTED:return "This playlist uses protected or encrypted video.";
            case ADDRESS:return "This playlist uses cross-site, private or unsupported URLs.";
            case LIMIT:return "This playlist exceeds the download limits.";
            case FORMAT:return "The server returned a malformed playlist or a playlist with unexpected values.";
            case UNSUPPORTED:return error.detail.isEmpty()?"This HLS playlist uses an unsupported feature.":error.detail;
            default:return "This HLS playlist could not be validated.";
        }
    }

    private final Context app;
    private BrowserHlsPlan.Playlist plan, replacement;
    private final Request transfer=new Request();
    private final BrowserHlsTransfer.Checkpoint checkpoint=new BrowserHlsTransfer.Checkpoint();
    private final PrivateStage stage=new PrivateStage();
    private final int segmentCount;
    final String name;
    private volatile State state=State.DOWNLOADING;
    private volatile String message="Connecting over HTTPS\u2026";
    private volatile int segments;
    private volatile long bytes;
    private boolean running;
    private volatile boolean pause;

    private final BrowserHlsTransfer.Client offlineClient;
    private final Consumer<Uri> pendingObserver;
    private BrowserDownloadProtocol.PlaybackContext playback,replacementPlayback;

    BrowserHlsJob(Context app,BrowserHlsPlan.Playlist plan,String name,BrowserDownloadProtocol.PlaybackContext playback){
        this(app,plan,name,playback,null,null);
    }

    private BrowserHlsJob(Context app,BrowserHlsPlan.Playlist plan,String name,BrowserDownloadProtocol.PlaybackContext playback,
            BrowserHlsTransfer.Client offlineClient,Consumer<Uri> pendingObserver){
        if(Build.VERSION.SDK_INT<29)throw new IllegalStateException("HLS output requires Android 10.");
        this.app=app;this.plan=plan;this.name=name;
        this.segmentCount=plan.segments.size();
        this.playback=playback;
        this.offlineClient=offlineClient;this.pendingObserver=pendingObserver;
    }

    /** No offline-client override for release packages or user-supplied filenames. */
    static BrowserHlsJob syntheticFixture(Context app,BrowserHlsPlan.Playlist plan,String name,
            BrowserHlsTransfer.Client client,Consumer<Uri> observer) {
        String owner=app.getPackageName();
        if(!BuildConfig.DEBUG||(!owner.equals("com.callcraftstudio.anything.hlsspike.fresh")
                &&!owner.equals("com.callcraftstudio.anything.cleanerfollowup.fresh")
                &&!owner.equals("com.callcraftstudio.anything.followupvalidation.fresh"))
                ||!name.matches("Anything-HLS-fixture-[a-f0-9]{32}\\.ts")||client==null||observer==null)
            throw new SecurityException("Only the isolated synthetic HLS fixture can override transport.");
        return new BrowserHlsJob(app,plan,name,null,client,observer);
    }

    State state(){return state;}
    String message(){return message;}
    int completedSegments(){return segments;}
    int totalSegments(){return segmentCount;}
    long bytes(){return bytes;}
    boolean canPause(){return state==State.DOWNLOADING;}
    boolean canCancel(){return canPause()||state==State.PAUSING||state==State.PAUSED||state==State.VERIFYING;}
    boolean finished(){return state==State.COMPLETE||state==State.CANCELLED||state==State.FAILED||state==State.REVIEW_DOWNLOADS;}

    synchronized void start(){
        if(running||finished()||(state!=State.DOWNLOADING&&state!=State.PAUSED))return;
        pause=false;running=true;
        state=State.DOWNLOADING;
        message=replacement==null?"Connecting over HTTPS…":"Checking saved segments against the refreshed link…";
        try{WORK.execute(this::run);}
        catch(RejectedExecutionException busy){
            running=false;
            message="Another HLS operation is finishing. Tap Resume to try again.";
            state=State.PAUSED;
        }
    }

    synchronized void pause(){
        if(!running||!canPause())return;
        pause=true;state=State.PAUSING;message="Pausing after the current segment…";
    }

    synchronized boolean refresh(BrowserHlsPlan.Playlist candidate,BrowserDownloadProtocol.PlaybackContext context){
        if(state!=State.PAUSED||running||candidate==null||candidate.isMaster()
                ||plan.captured!=candidate.captured||candidate.captured!=(context!=null)
                ||candidate.segments.size()!=segmentCount)return false;
        for(int i=0;i<segmentCount;i++)
            if(candidate.segments.get(i).durationUs!=plan.segments.get(i).durationUs)return false;
        replacement=candidate;replacementPlayback=context;
        start();
        return true;
    }

    synchronized void cancel(){
        if(!canCancel())return;
        state=State.CANCELLING;message="Cancelling\u2026";transfer.cancel();
        if(!running)finishTerminal(State.CANCELLED,"Cancelled");
    }

    private void run(){
        boolean checkingReplacement=replacement!=null;
        boolean completed=false;
        Exception failure=null;
        try{
            BrowserHlsTransfer.Client client=offlineClient==null
                    ?BrowserHlsTransfer.publicClient(transfer::attach,checkingReplacement?replacementPlayback:playback)
                    :offlineClient;
            if(checkingReplacement){
                if(checkpoint.bytes>0){
                    try(InputStream saved=stage.openSaved(checkpoint.bytes)){
                        BrowserHlsTransfer.verifyPrefix(replacement,client,saved,checkpoint,transfer::check);
                    }
                }
                synchronized(this){
                    transfer.check();
                    plan=replacement;playback=replacementPlayback;
                    replacement=null;replacementPlayback=null;
                }
                checkingReplacement=false;
            }
            completed=BrowserHlsTransfer.transfer(plan,client,stage,transfer::check,
                    (done,total,stored)->{
                        bytes=stored;segments=done;
                        if(done>0&&state==State.DOWNLOADING)message="Downloading MPEG-TS video";
                    },checkpoint,()->pause);
        }catch(IOException|RuntimeException error){
            failure=error;
        }finally{finishRun(completed,checkingReplacement,failure);}
    }

    private synchronized void finishRun(boolean completed,boolean checkingReplacement,Exception failure){
        transfer.finish();running=false;
        if(finished())return;
        if(transfer.cancelled){finishTerminal(State.CANCELLED,"Cancelled");return;}
        if(failure instanceof UnknownPublication){
            finishTerminal(State.REVIEW_DOWNLOADS,"Android could not confirm the final file. Check Downloads.");return;
        }
        boolean expired=failure instanceof BrowserDownloadProtocol.Rejected
                &&((BrowserDownloadProtocol.Rejected)failure).canRefresh();
        boolean network=failure instanceof EOFException||failure instanceof SocketTimeoutException||failure instanceof SocketException;
        if(!completed&&(checkingReplacement||pause||failure==null||expired||network)
                &&state!=State.PUBLISHING&&state!=State.VERIFYING){
            try{
                stage.truncate(checkpoint.bytes);
                replacement=null;replacementPlayback=null;
                message=checkingReplacement?"The refreshed link could not be verified. Your saved segments are still paused."
                        :expired?((BrowserDownloadProtocol.Rejected)failure).refreshMessage()
                        :network?"Connection stopped. Tap Resume to continue.":"Paused after "+checkpoint.segments+" segments.";
                state=State.PAUSED;
                return;
            }catch(IOException damaged){failure=damaged;}
        }
        finishTerminal(State.FAILED,failure instanceof BrowserDownloadProtocol.Rejected?failure.getMessage()
                :"Could not save this HLS video. No finished file was confirmed.");
    }

    private synchronized void finishTerminal(State terminal,String detail){
        try{stage.discard();}catch(IOException orphan){/* The next job cleans abandoned staging files. */}
        plan=null;playback=null;replacement=null;replacementPlayback=null;
        message=detail;state=terminal;
    }

    private final class PrivateStage implements BrowserHlsTransfer.Stage {
        private Path scratch;
        @Override public OutputStream begin()throws IOException{return beginAt(0);}
        @Override public OutputStream beginAt(long bytes)throws IOException{
            transfer.check();
            File dir=app.getCacheDir();
            if(scratch==null){
                if(bytes!=0)throw new IOException("The partial video is missing.");
                try(DirectoryStream<Path> stale=Files.newDirectoryStream(dir.toPath(),SCRATCH+"*.part")){
                    for(Path orphan:stale)Files.deleteIfExists(orphan);
                }
                ensureSpace(dir);
                scratch=Files.createTempFile(dir.toPath(),SCRATCH,".part");
            }
            ensureSpace(dir);
            if(Files.size(scratch)!=bytes)throw new IOException("The partial video changed.");
            final OutputStream output=Files.newOutputStream(scratch,StandardOpenOption.APPEND);
            return new OutputStream(){
                private long untilCheck=MiB;
                @Override public void write(int value)throws IOException{checkSpace(1);output.write(value);}
                @Override public void write(byte[] value,int first,int count)throws IOException{
                    checkSpace(count);output.write(value,first,count);
                }
                private void checkSpace(int consumed)throws IOException{
                    untilCheck-=consumed;
                    if(untilCheck<=0){ensureSpace(dir);untilCheck=MiB;}
                }
                @Override public void close()throws IOException{output.close();}
            };
        }
        InputStream openSaved(long bytes)throws IOException{
            if(scratch==null||Files.size(scratch)!=bytes)throw new IOException("The partial video changed.");
            return Files.newInputStream(scratch);
        }
        void truncate(long bytes)throws IOException{
            if(scratch==null&&bytes==0)return;
            if(scratch==null||Files.size(scratch)<bytes)throw new IOException("The partial video changed.");
            try(RandomAccessFile file=new RandomAccessFile(scratch.toFile(),"rw")){file.setLength(bytes);}
        }
        @Override public void verify(long size,BrowserDownloadProtocol.Gate gate)throws IOException{
            synchronized(BrowserHlsJob.this){
                gate.check();
                if(pause)throw new InterruptedIOException();
                state=State.VERIFYING;message="Checking the saved video\u2026";
            }
            if(scratch==null||Files.size(scratch)!=size||!BrowserDownloadDestination.hasVideoSample(scratch,gate))
                throw new IOException("The staged MPEG-TS file could not be read as video.");
        }
        @Override public void publish(long size,BrowserDownloadProtocol.Gate gate)throws IOException{
            gate.check();
            try(BrowserDownloadDestination pending=BrowserDownloadDestination.reserve(app,name,storageMime())){
                pending.prepareOwnedEmpty();
                if(!pending.displayName().toLowerCase(java.util.Locale.ROOT).endsWith(".ts"))
                    throw new IOException("Android renamed the transport stream to an unexpected file type.");
                if(pendingObserver!=null)pendingObserver.accept(pending.uri());
                long limit=plan.captured?Long.MAX_VALUE:BrowserDownloadProtocol.MAX_BYTES;
                pending.verifyCopy(scratch.toFile(),size,gate,limit);
                // No UI monitor is held during ContentProvider I/O. This short transition
                // makes cancellation stop at the last confirmed pre-publication boundary.
                synchronized(BrowserHlsJob.this){
                    gate.check();state=State.PUBLISHING;message="Finishing in Downloads\u2026";
                }
                if(!pending.publish())throw new UnknownPublication();
                finishTerminal(State.COMPLETE,"Saved to Downloads as "+pending.displayName());
            }catch(IOException|RuntimeException failure){throw failure;}
            catch(Exception failure){throw new IOException("Could not verify the pending Downloads file.",failure);}
            finally{try{discard();}catch(IOException orphan){/* Next job clears only worker scratch. */}}
        }
        @Override public void discard()throws IOException{
            if(scratch!=null){Files.deleteIfExists(scratch);scratch=null;}
        }
    }

    private static String storageMime(){
        // The wire media type remains video/mp2t. Android maps that spelling to
        // .m2ts, and maps .ts to video/mp2ts; ask Android to preserve the .ts name.
        String platform=MimeTypeMap.getSingleton().getMimeTypeFromExtension("ts");
        return "video/mp2t".equals(platform)||"video/mp2ts".equals(platform) ? platform : "video/mp2ts";
    }

    private static void ensureSpace(File dir)throws IOException{
        if(new StatFs(dir.getPath()).getAvailableBytes()<FLOOR)throw new IOException("Not enough private staging space.");
    }

    private static final class UnknownPublication extends IOException {
        private static final long serialVersionUID=1L;
    }
}
