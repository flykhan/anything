package dev.fastsearch.android;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.StatFs;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Activity-owned HLS work. No permission, background service, persistence, or implicit start. */
final class BrowserHlsJob {
    private static final String SCRATCH="browser-hls-media-";
    private static final long MiB=1024L*1024, FLOOR=32*MiB;
    private static final ThreadPoolExecutor WORK=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2),task->{
                Thread t=new Thread(task,"browser-hls");t.setDaemon(true);return t;
            },new ThreadPoolExecutor.AbortPolicy());
    static{WORK.allowCoreThreadTimeOut(true);}

    enum State { DOWNLOADING, VERIFYING, CANCELLING, PUBLISHING, COMPLETE, CANCELLED, FAILED, REVIEW_DOWNLOADS }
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

    static Request inspect(URI uri,BrowserHlsPlan.Playlist master,BrowserHlsPlan.Variant variant,Inspection callback) {
        Request request=new Request();
        try{
            WORK.execute(()->{
                BrowserHlsPlan.Playlist result=null;String problem="";
                try{
                    BrowserHlsTransfer.Client client=BrowserHlsTransfer.publicClient(request::attach);
                    result=master==null?BrowserHlsTransfer.inspect(uri,client,request::check)
                            :BrowserHlsTransfer.inspectVariant(master,variant,client,request::check);
                }catch(BrowserHlsPlan.Rejected error){problem=explain(error);}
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
            default:return "This playlist is not a supported finite MPEG-TS video.";
        }
    }

    private final Context app;
    private final BrowserHlsPlan.Playlist plan;
    private final Request transfer=new Request();
    final String name;
    private volatile State state=State.DOWNLOADING;
    private volatile String message="Connecting over HTTPS\u2026";
    private volatile int segments;
    private volatile long bytes;
    private boolean started;

    private final BrowserHlsTransfer.Client offlineClient;
    private final Consumer<Uri> pendingObserver;

    BrowserHlsJob(Context app,BrowserHlsPlan.Playlist plan,String name){
        this(app,plan,name,null,null);
    }

    private BrowserHlsJob(Context app,BrowserHlsPlan.Playlist plan,String name,
            BrowserHlsTransfer.Client offlineClient,Consumer<Uri> pendingObserver){
        if(Build.VERSION.SDK_INT<29)throw new IllegalStateException("HLS output requires Android 10.");
        this.app=app;this.plan=plan;this.name=name;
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
        return new BrowserHlsJob(app,plan,name,client,observer);
    }

    State state(){return state;}
    String message(){return message;}
    int completedSegments(){return segments;}
    int totalSegments(){return plan.segments.size();}
    long bytes(){return bytes;}
    boolean canCancel(){return state==State.DOWNLOADING||state==State.VERIFYING;}
    boolean finished(){return state==State.COMPLETE||state==State.CANCELLED||state==State.FAILED||state==State.REVIEW_DOWNLOADS;}

    synchronized void start(){
        if(started||!canCancel())return;
        started=true;
        try{WORK.execute(this::run);}
        catch(RejectedExecutionException busy){message="Another HLS job is finishing. Try again.";state=State.FAILED;}
    }

    synchronized void cancel(){
        if(!canCancel())return;
        state=State.CANCELLING;message="Cancelling\u2026";transfer.cancel();
    }

    private void run(){
        try{
            BrowserHlsTransfer.Client client=offlineClient==null?BrowserHlsTransfer.publicClient(transfer::attach):offlineClient;
            BrowserHlsTransfer.save(plan,client,new PrivateStage(),transfer::check,
                    (done,total,stored)->{
                        bytes=stored;segments=done;
                        if(done>0&&state==State.DOWNLOADING)message="Downloading MPEG-TS video";
                    });
        }catch(UnknownPublication uncertain){end(State.REVIEW_DOWNLOADS,"Android could not confirm the final file. Check Downloads.");}
        catch(IOException|RuntimeException error){
            end(transfer.cancelled?State.CANCELLED:State.FAILED,
                    transfer.cancelled?"Cancelled":"Could not save this HLS video. No finished file was confirmed.");
        }finally{transfer.finish();}
    }

    private synchronized void end(State terminal,String detail){message=detail;state=terminal;}

    private final class PrivateStage implements BrowserHlsTransfer.Stage {
        private Path scratch;
        @Override public OutputStream begin()throws IOException{
            transfer.check();
            File dir=app.getCacheDir();
            // WORK is serial across instances; these are only abandoned files owned by this worker.
            try(DirectoryStream<Path> stale=Files.newDirectoryStream(dir.toPath(),SCRATCH+"*.part")){
                for(Path orphan:stale)Files.deleteIfExists(orphan);
            }
            ensureSpace(dir);
            scratch=Files.createTempFile(dir.toPath(),SCRATCH,".part");
            final OutputStream output=Files.newOutputStream(scratch);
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
        @Override public void verify(long size,BrowserDownloadProtocol.Gate gate)throws IOException{
            synchronized(BrowserHlsJob.this){gate.check();state=State.VERIFYING;message="Checking the saved video\u2026";}
            if(scratch==null||Files.size(scratch)!=size||!hasVideoSample(scratch,gate))
                throw new IOException("The staged MPEG-TS file could not be read as video.");
        }
        @Override public void publish(long size,BrowserDownloadProtocol.Gate gate)throws IOException{
            gate.check();
            try(BrowserDownloadDestination pending=BrowserDownloadDestination.reserve(app,name,storageMime())){
                pending.prepareOwnedEmpty();
                if(!pending.displayName().toLowerCase(java.util.Locale.ROOT).endsWith(".ts"))
                    throw new IOException("Android renamed the transport stream to an unexpected file type.");
                if(pendingObserver!=null)pendingObserver.accept(pending.uri());
                pending.verifyCopy(scratch.toFile(),size,gate);
                // No UI monitor is held during ContentProvider I/O. This short transition
                // makes cancellation stop at the last confirmed pre-publication boundary.
                synchronized(BrowserHlsJob.this){
                    gate.check();state=State.PUBLISHING;message="Finishing in Downloads\u2026";
                }
                if(!pending.publish())throw new UnknownPublication();
                end(State.COMPLETE,"Saved to Downloads as "+pending.displayName());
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

    private static boolean hasVideoSample(Path file,BrowserDownloadProtocol.Gate gate)throws IOException{
        if(Build.VERSION.SDK_INT<29)return false;
        MediaExtractor media=new MediaExtractor();
        try{
            gate.check();media.setDataSource(file.toString());gate.check();
            int tracks=media.getTrackCount();
            if(tracks<=0||tracks>32)return false;
            for(int i=0;i<tracks;i++){
                gate.check();
                MediaFormat format=media.getTrackFormat(i);
                String mime=format.getString(MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("video/")){
                    media.selectTrack(i);
                    return media.getSampleTrackIndex()==i&&media.getSampleTime()>=0&&media.getSampleSize()>0;
                }
            }
            return false;
        }finally{media.release();}
    }

    private static final class UnknownPublication extends IOException {
        private static final long serialVersionUID=1L;
    }
}
