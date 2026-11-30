package dev.fastsearch.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.format.Formatter;

import java.net.URI;
import java.util.UUID;

/** Keeps an approved browser transfer alive while its download notification is active. */
public final class BrowserDownloadService extends Service {
    private static final String CHANNEL="browser-downloads";
    private static final int NOTIFICATION=7201;
    private static final int SETTLED_NOTIFICATION=7202;
    private static final String START="start-browser-download", PAUSE="pause-browser-download",
            RESUME="resume-browser-download", CANCEL="cancel-browser-download", UPDATE="update-browser-download";
    static final String OPEN="dev.fastsearch.android.browser.DOWNLOADS";
    static final String REFRESH="dev.fastsearch.android.browser.REFRESH_LINK";
    static final String JOB_ID="browser_download_id";
    private static final int IMMUTABLE=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
    private static Job current;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable poll=this::update;
    private int startedId;
    private boolean promoted;

    // The Activity and Service access the registry on Android's main thread.
    static Job current(){return current;}

    static final class Job {
        final String id=UUID.randomUUID().toString();
        final BrowserDirectDownload direct;
        final BrowserHlsJob hls;
        URI sourcePage;

        Job(BrowserDirectDownload direct,BrowserHlsJob hls,URI sourcePage){
            this.direct=direct;this.hls=hls;this.sourcePage=sourcePage;
        }

        String name(){return direct!=null?direct.name:hls.name;}
        String message(){return direct!=null?direct.message():hls.message();}
        boolean finished(){return direct!=null?direct.finished():hls.finished();}
        boolean paused(){return direct!=null?direct.state()==BrowserDirectDownload.State.PAUSED:hls.state()==BrowserHlsJob.State.PAUSED;}
        boolean pausable(){return direct!=null?direct.pauseAvailable():hls.canPause();}
        boolean cancellable(){
            return direct!=null?!direct.finished()&&direct.state()!=BrowserDirectDownload.State.CANCELLING
                    :hls.canCancel();
        }
        boolean refreshable(){return paused()&&(sourcePage!=null||direct!=null&&direct.acceptsManualRefresh());}
        long bytes(){return direct!=null?direct.received():hls.bytes();}
        long total(){return direct!=null?direct.total():hls.totalSegments();}
        long progress(){return direct!=null?direct.received():hls.completedSegments();}
        void start(){if(direct!=null)direct.start();else hls.start();}
        void pause(){if(direct!=null)direct.pause();else hls.pause();}
        void cancel(){if(direct!=null)direct.cancel();else hls.cancel();}
    }

    static boolean start(Context context,BrowserDirectDownload direct,BrowserHlsJob hls,URI page){
        if(current!=null&&!current.finished())return false;
        Job previous=current;
        Job job=new Job(direct,hls,page);
        current=job;
        if(signal(context,job,START))return true;
        current=previous;
        return false;
    }

    static boolean resume(Context context,Job job){return signal(context,job,RESUME);}
    static boolean pause(Context context,Job job){return signal(context,job,PAUSE);}
    static boolean cancel(Context context,Job job){return signal(context,job,CANCEL);}
    static boolean watch(Context context,Job job){return signal(context,job,UPDATE);}

    private static boolean signal(Context context,Job job,String action){
        if(job==null||job!=current)return false;
        try{
            return context.startForegroundService(command(context,job,action))!=null;
        }catch(RuntimeException unavailable){return false;}
    }

    private static Intent command(Context context,Job job,String action){
        return new Intent(context,BrowserDownloadService.class).setAction(action).putExtra(JOB_ID,job.id);
    }

    static Intent browserIntent(Context context,Job job,String action){
        return new Intent(context,BrowserActivity.class).setAction(action).putExtra(JOB_ID,job.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    @Override public void onCreate(){
        super.onCreate();
        manager().createNotificationChannel(new NotificationChannel(CHANNEL,getString(R.string.browser_download_channel),
                NotificationManager.IMPORTANCE_LOW));
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId){
        startedId=startId;
        Job job=current;
        if(job==null||intent==null||!job.id.equals(intent.getStringExtra(JOB_ID))){
            // A notification can outlive the in-process transfer after Android restarts the app.
            if(job==null){promote(base().setContentText(getString(R.string.browser_download_unavailable)).build());stopSelfResult(startId);}
            else {promote(notification(job));update();}
            return START_NOT_STICKY;
        }
        promote(notification(job));
        manager().cancel(SETTLED_NOTIFICATION);
        String action=intent.getAction();
        if(START.equals(action)||RESUME.equals(action))job.start();
        else if(PAUSE.equals(action))job.pause();
        else if(CANCEL.equals(action))job.cancel();
        update();
        return START_NOT_STICKY;
    }

    private void update(){
        main.removeCallbacks(poll);
        Job job=current;
        if(job==null){stopForeground(STOP_FOREGROUND_REMOVE);stopSelfResult(startedId);return;}
        if(job.finished())job.sourcePage=null;
        Notification note=notification(job);
        if(job.finished()||job.paused()){
            stopForeground(STOP_FOREGROUND_REMOVE);
            promoted=false;
            // Give the paused or final notification its own record so Android's
            // asynchronous foreground removal cannot replace its actions.
            manager().notify(SETTLED_NOTIFICATION,note);
            stopSelfResult(startedId);
        }else{
            if(promoted)manager().notify(NOTIFICATION,note);
            else promote(note);
            main.postDelayed(poll,900);
        }
    }

    private void promote(Notification note){
        if(android.os.Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTIFICATION,note);
        promoted=true;
    }

    private NotificationManager manager(){return getSystemService(NotificationManager.class);}

    private Notification.Builder base(){
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
                .setOnlyAlertOnce(true).setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(Notification.CATEGORY_PROGRESS).setContentTitle(getString(R.string.browser_download_channel));
    }

    private Notification notification(Job job){
        int key=job.id.hashCode();
        Notification.Builder note=base().setContentTitle(job.name()).setContentText(job.message())
                .setContentIntent(PendingIntent.getActivity(this,key,browserIntent(this,job,OPEN),IMMUTABLE))
                .setOngoing(!job.finished()&&!job.paused()).setAutoCancel(job.finished());
        if(!job.finished()){
            long total=job.total();
            int percent=total>0?(int)Math.min(100,100*job.progress()/total):0;
            note.setProgress(100,percent,total<=0&&!job.paused())
                    .setSubText(Formatter.formatShortFileSize(this,job.bytes()));
            if(job.pausable())note.addAction(action(job,PAUSE,R.string.browser_download_pause));
            if(job.paused())note.addAction(action(job,RESUME,R.string.browser_download_resume));
            if(job.refreshable()){
                PendingIntent refresh=PendingIntent.getActivity(this,key,browserIntent(this,job,REFRESH),IMMUTABLE);
                note.addAction(new Notification.Action.Builder(null,getString(R.string.browser_download_refresh),refresh).build());
            }
            if(job.cancellable())note.addAction(action(job,CANCEL,R.string.browser_download_cancel));
        }
        return note.build();
    }

    private Notification.Action action(Job job,String action,int label){
        PendingIntent pending=PendingIntent.getForegroundService(this,job.id.hashCode(),command(this,job,action),IMMUTABLE);
        return new Notification.Action.Builder(null,getString(label),pending).build();
    }

    @Override public void onTimeout(int startId,int type){
        Job job=current;
        if(job!=null){
            if(job.pausable())job.pause();
            else if(!job.paused())job.cancel();
            manager().notify(NOTIFICATION,notification(job));
        }
        stopForeground(STOP_FOREGROUND_DETACH);
        stopSelf();
    }

    @Override public void onDestroy(){main.removeCallbacksAndMessages(null);super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
}
