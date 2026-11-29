package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;

import dev.fastsearch.core.FileEntry;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Runtime acceptance only on the pinned disposable Android image and fresh debug package. */
public final class NativeVideoControlsProbe extends Instrumentation {
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String PACKAGE="com.callcraftstudio.anything.videocontrols.fresh";
    private boolean disposable;
    private int count;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);disposable=args!=null&&"true".equals(args.getString("emulatorShared"));start();
    }
    @Override public void onStart(){
        Bundle report=new Bundle();File folder=null;FileViewerActivity viewer=null;int result=Activity.RESULT_CANCELED;
        AudioManager audio=null;int originalVolume=-1;
        try{
            Context app=getTargetContext();
            check(disposable&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&"ranchu".equals(Build.HARDWARE)
                    &&IMAGE.equals(Build.FINGERPRINT)&&PACKAGE.equals(app.getPackageName())
                    &&(PACKAGE+".test").equals(getContext().getPackageName())
                    &&android.os.Process.myUid()==app.getApplicationInfo().uid,"pinned disposable installation");
            AccessibilityManager access=app.getSystemService(AccessibilityManager.class);
            check(access!=null&&!access.isEnabled(),"touch-only fullscreen acceptance requires unassisted pinned image");
            File fresh=new File(app.getCacheDir().getCanonicalFile(),"VideoControlsProbe-"+UUID.randomUUID());
            check(fresh.mkdir(),"isolated synthetic fixture folder");folder=fresh;
            File video=new File(folder,"focus.mp4");
            try(InputStream fixture=getContext().getAssets().open("video-controls/focus.mp4")){Files.copy(fixture,video.toPath());}
            FileEntry source=new FileEntry(video.getCanonicalPath(),false,video.length(),video.lastModified());
            PreviewSession session=PreviewSession.create(Collections.singletonList(source),source.path(),false);
            viewer=(FileViewerActivity)startActivitySync(FileViewerActivity.intent(app,null,source.name,source.path(),source.size)
                    .putExtra(PreviewSession.EXTRA,session.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            FileViewerActivity stage=viewer;
            await(()->main(()->playing(stage)&&field(stage,"videoPlainSurface") instanceof android.view.SurfaceView),14000,
                    "default Fit uses the native hardware surface");
            MediaPlayer player=main(()->(MediaPlayer)field(stage,"player"));
            main(()->{
                nativeKey(stage,KeyEvent.KEYCODE_MEDIA_PAUSE);
                click(stage,R.id.media_speed);
                AppSheet speed=(AppSheet)field(stage,"activeSheet");
                SeekBar slider=speed.findViewById(R.id.video_speed_slider);
                progress(slider,20f);
                check(Math.abs((float)field(stage,"playbackSpeed")-1.5)<.01&&!playing(stage),"paused slider queues updated speed without starting");
                Button reset=button(speed.actions,"Reset to 1×");
                check(reset!=null&&reset.performClick()&&(float)field(stage,"playbackSpeed")==1f,"accessible reset returns to 1×");
                progress(slider,20f);
                button(speed.actions,"Done").performClick();
                click(stage,R.id.video_rotate);
                return true;
            });
            await(()->main(()->field(stage,"videoTexture") instanceof android.view.TextureView&&field(stage,"videoOutput")!=null),5000,
                    "explicit quarter-turn attaches transformed native output");
            main(()->{
                check((boolean)field(stage,"videoTurned")&&field(stage,"player")==player&&!playing(stage),"rotation keeps the same paused player");
                check("Fit".contentEquals(((Button)stage.findViewById(R.id.video_aspect)).getText()),"Fit labeled");
                click(stage,R.id.video_aspect);
                check("Fill".contentEquals(((Button)stage.findViewById(R.id.video_aspect)).getText()),"Fill labeled");
                click(stage,R.id.video_aspect);
                check("Stretch".contentEquals(((Button)stage.findViewById(R.id.video_aspect)).getText()),"Stretch labeled");
                click(stage,R.id.video_aspect);click(stage,R.id.video_rotate);
                check(!(boolean)field(stage,"videoTurned")&&field(stage,"player")==player,"reset rotation retains renderer/player");
                SeekBar scrub=stage.findViewById(R.id.media_seek);
                progress(scrub,8000f);
                return true;
            });
            await(()->main(()->!(boolean)field(stage,"seeking")&&player.getCurrentPosition()>=7500&&!playing(stage)),5500,
                    "seek preserves pause and position");
            audio=app.getSystemService(AudioManager.class);
            if(audio!=null)originalVolume=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            final AudioManager output=audio;final int beforeVolume=originalVolume;
            main(()->{
                android.view.WindowManager.LayoutParams attr=stage.getWindow().getAttributes();attr.screenBrightness=.5f;stage.getWindow().setAttributes(attr);
                View anchor=(View)field(stage,"mediaAnchor");vertical(anchor,.25f,.45f,.23f);
                float light=stage.getWindow().getAttributes().screenBrightness;
                check(light>.52f&&(output==null||output.getStreamVolume(AudioManager.STREAM_MUSIC)==beforeVolume),
                        "left-side vertical swipe changes only player-window brightness");
                check(((TextView)stage.findViewById(R.id.video_level_indicator)).getText().toString().startsWith("Brightness"),"brightness readout appears");
                if(output!=null&&!output.isVolumeFixed()&&output.getStreamMaxVolume(AudioManager.STREAM_MUSIC)>0){
                    if(beforeVolume==0)vertical(anchor,.76f,.48f,.18f);
                    else vertical(anchor,.76f,.12f,.7f);
                    check(output.getStreamVolume(AudioManager.STREAM_MUSIC)!=beforeVolume
                            &&stage.getWindow().getAttributes().screenBrightness==light,
                            "right-side vertical swipe changes only system media volume");
                }
                click(stage,R.id.video_fullscreen);
                check((boolean)field(stage,"videoFullscreen")&&((View)field(stage,"viewerBar")).getVisibility()==View.GONE,
                        "full screen removes the file viewer chrome");
                nativeKey(stage,KeyEvent.KEYCODE_MEDIA_PLAY);return true;
            });
            await(()->main(()->playing(stage)&&Math.abs(player.getPlaybackParams().getSpeed()-1.5)<.01),5500,
                    "speed takes effect only on playback");
            await(()->main(()->!((PlaybackControls)field(stage,"controller")).isShowing()&&((View)field(stage,"viewerRoot"))
                    .getRootWindowInsets()!=null&&!((View)field(stage,"viewerRoot")).getRootWindowInsets().isVisible(WindowInsets.Type.systemBars())),
                    8500,"active playback hides panel and system bars");
            main(()->{
                ((View)field(stage,"mediaAnchor")).performClick();
                check(((PlaybackControls)field(stage,"controller")).isShowing(),"single player tap restores controls");
                nativeKey(stage,KeyEvent.KEYCODE_MEDIA_PAUSE);
                stage.onBackPressed();
                check(!(boolean)field(stage,"videoFullscreen")&&!stage.isFinishing()&&!playing(stage),"Back exits fullscreen without discarding paused playback");
                return true;
            });
            report.putString("stream","PASS "+count+" native video speed, aspect, rotation, gestures and fullscreen assertions.\n");
            result=Activity.RESULT_OK;
        }catch(Throwable error){
            java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));
            report.putString("stream","FAIL after "+count+" video-control assertions.\n"+trace);
        }finally{
            if(viewer!=null)runOnMainSync(viewer::finish);
            if(audio!=null&&originalVolume>=0&&!audio.isVolumeFixed())try{audio.setStreamVolume(AudioManager.STREAM_MUSIC,originalVolume,0);}catch(RuntimeException ignored){}
            if(folder!=null){File[] children=folder.listFiles();if(children!=null)for(File file:children)file.delete();folder.delete();}
        }
        finish(result,report);
    }
    private static Object field(FileViewerActivity a,String name){
        try{java.lang.reflect.Field f=FileViewerActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(a);}
        catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    private static boolean playing(FileViewerActivity a){
        return (boolean)field(a,"prepared")&&field(a,"player") instanceof MediaPlayer&&((MediaPlayer)field(a,"player")).isPlaying();
    }
    private void click(Activity activity,int id){
        View action=activity.findViewById(id);
        check(action!=null&&action.isEnabled()&&action.performClick(),"enabled video control: "+id);
    }
    private void progress(SeekBar slider,float value){
        check(slider!=null,"seek or speed slider present");
        Bundle argument=new Bundle();argument.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value);
        check(slider.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),argument),
                "accessible progress action applied");
    }
    private static void nativeKey(Activity a,int code){
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));
    }
    private static Button button(View node,String text){
        if(node instanceof Button&&text.contentEquals(((Button)node).getText()))return (Button)node;
        if(node instanceof ViewGroup){
            ViewGroup group=(ViewGroup)node;
            for(int i=0;i<group.getChildCount();i++){Button value=button(group.getChildAt(i),text);if(value!=null)return value;}
        }
        return null;
    }
    private static void vertical(View view,float xRatio,float first,float last){
        long t=SystemClock.uptimeMillis();float x=view.getWidth()*xRatio,a=view.getHeight()*first,b=view.getHeight()*last;
        touch(view,t,t,MotionEvent.ACTION_DOWN,x,a);
        touch(view,t,t+100,MotionEvent.ACTION_MOVE,x,b);
        touch(view,t,t+120,MotionEvent.ACTION_UP,x,b);
    }
    private static void touch(View view,long down,long now,int action,float x,float y){
        MotionEvent event=MotionEvent.obtain(down,now,action,x,y,0);
        try{view.dispatchTouchEvent(event);}finally{event.recycle();}
    }
    private <T> T main(java.util.function.Supplier<T> invoke){
        AtomicReference<T> result=new AtomicReference<>();runOnMainSync(()->result.set(invoke.get()));return result.get();
    }
    private void await(BooleanSupplier result,long wait,String name){
        long end=SystemClock.uptimeMillis()+wait;
        do{if(result.getAsBoolean()){check(true,name);return;}SystemClock.sleep(85);}while(SystemClock.uptimeMillis()<end);
        check(false,name);
    }
    private void check(boolean yes,String label){if(!yes)throw new AssertionError(label);count++;}
}
