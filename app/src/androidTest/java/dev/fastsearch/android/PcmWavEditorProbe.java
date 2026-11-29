package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import dev.fastsearch.core.FileEntry;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** WAV-only fixture: no user paths, no real picker selection and no source mutation. */
public final class PcmWavEditorProbe extends Instrumentation {
    private int checks;
    private Activity viewer,editor;
    private boolean ui;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);ui=args==null||!"true".equals(args.getString("headless"));start();
    }

    @Override public void onStart(){
        Context app=getTargetContext();
        File dir=null;
        Bundle result=new Bundle();
        boolean passed=false;
        try{
            dir=Files.createTempDirectory(app.getCacheDir().toPath(),"wav-editor-probe-").toFile();
            File source=fixture(dir);byte[] unchanged=Files.readAllBytes(source.toPath());
            PcmWavStage.Layout format=PcmWavStage.inspect(source);
            require(format.frames()==8000,"exact fixture frame count");
            require(PcmWavEditorPlan.frame("0.250",format)==2000&&PcmWavEditorPlan.frame("0.75",format)==6000,
                    "milliseconds map to expected frames");
            File stage=PcmWavStage.stage(Collections.singletonList(new PcmWavStage.Slice(source,2000,6000)),dir);
            byte[] staged=Files.readAllBytes(stage.toPath());
            require(staged.length==8044&&Arrays.equals(Arrays.copyOfRange(staged,44,8044),
                    Arrays.copyOfRange(unchanged,4044,12044)),"trimmed copy preserves exact input samples");
            File copy=new File(dir,"Copy.wav");
            require(copy.createNewFile(),"new output slot");
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(copy,ParcelFileDescriptor.MODE_READ_WRITE)){
                PcmWavDocuments.publishCopy(stage,fd);
            }
            require(Arrays.equals(staged,Files.readAllBytes(copy.toPath())),"output verified byte for byte");
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_WRITE)){
                try{PcmWavDocuments.publishCopy(stage,fd);throw new AssertionError("Accepted existing source as output");}
                catch(IOException protectedCopy){checks++;}
            }
            if(ui)ui(app,source);
            require(Arrays.equals(unchanged,Files.readAllBytes(source.toPath())),"WAV original was never changed");
            passed=true;
            result.putString("stream","PASS "+checks+" WAV editor assertions.\n");
        }catch(Throwable failure){
            java.io.StringWriter detail=new java.io.StringWriter();
            failure.printStackTrace(new java.io.PrintWriter(detail));
            result.putString("stream","FAIL after "+checks+" assertions.\n"+detail);
        }finally{
            runOnMainSync(()->{if(editor!=null)editor.finish();if(viewer!=null)viewer.finish();});
            File[] children=dir==null?null:dir.listFiles();
            if(children!=null)for(File child:children)child.delete();
            if(dir!=null)dir.delete();
        }
        result.putBoolean("passed",passed);finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }

    private File fixture(File directory)throws IOException{
        File file=new File(directory,"Known tone.wav");
        try(DataOutputStream out=new DataOutputStream(new FileOutputStream(file))){
            out.writeBytes("RIFF");le32(out,16036);out.writeBytes("WAVEfmt ");
            le32(out,16);le16(out,1);le16(out,1);le32(out,8000);le32(out,16000);le16(out,2);le16(out,16);
            out.writeBytes("data");le32(out,16000);
            for(int i=0;i<8000;i++)le16(out,(int)(3000*Math.sin(i*Math.PI/12)));
        }
        return file;
    }
    private static void le32(DataOutputStream out,int value)throws IOException{out.writeInt(Integer.reverseBytes(value));}
    private static void le16(DataOutputStream out,int value)throws IOException{out.writeShort(Short.reverseBytes((short)value));}

    private void ui(Context app,File source)throws Exception{
        FileEntry entry=new FileEntry(source.getCanonicalPath(),false,source.length(),source.lastModified());
        PreviewSession session=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        viewer=startActivitySync(FileViewerActivity.intent(app,null,source.getName(),entry.path(),source.length())
                .putExtra(PreviewSession.EXTRA,session.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        require(await(()->onMain(()->{
            Object shown=field(viewer,FileViewerActivity.class,"shown");
            return shown!=null&&field(shown,shown.getClass(),"identity")!=null;
        })),"real viewer has a verified WAV source");
        ActivityMonitor editorMonitor=addMonitor(PcmWavEditorActivity.class.getName(),null,false);
        try{
            require(onMain(()->tap(viewer.getWindow().getDecorView(),"More file actions")),"open real viewer menu");
            require(await(()->onMain(()->named(menu(),"Edit PCM WAV")!=null)),"WAV editor action is present");
            require(onMain(()->tap(menu(),"Edit PCM WAV")),"open WAV editor action");
            editor=waitForMonitorWithTimeout(editorMonitor,15_000);
            require(editor instanceof PcmWavEditorActivity,"native editor opens through the viewer");
        }finally{removeMonitor(editorMonitor);}
        require(await(()->onMain(()->available("Save trimmed copy"))),"trim is ready with source loaded");
        require(onMain(()->tap(editor.getWindow().getDecorView(),"Split")),"switch to Split");
        require(onMain(()->available("Save first part")&&available("Save second part")),"two independently saved split parts");
        require(onMain(()->tap(editor.getWindow().getDecorView(),"Merge")),"switch to Merge");
        require(onMain(()->available("Choose second WAV")&&!available("Save merged copy")),"merge requires a matching second source");
        require(onMain(()->tap(editor.getWindow().getDecorView(),"Trim")),"return to Trim");
        IntentFilter filter=new IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
        filter.addCategory(Intent.CATEGORY_OPENABLE);filter.addDataType("application/octet-stream");
        ActivityMonitor picker=addMonitor(filter,new ActivityResult(Activity.RESULT_CANCELED,null),true);
        try{
            require(onMain(()->tap(editor.getWindow().getDecorView(),"Save trimmed copy")),"tap Save trimmed copy");
            if(SmaliDocumentExport.localPicker(app,"fixture.wav")!=null){
                require(await(()->onMain(()->picker.getHits()==1)),"verified stage opens local copy picker");
                require(await(()->onMain(()->named(editor.getWindow().getDecorView(),
                        "Canceled. Originals were not changed.")!=null)),"cancel keeps source unchanged");
            }else require(await(()->onMain(()->named(editor.getWindow().getDecorView(),
                    "The local Files picker is not available.")!=null)),"no untrusted picker fallback");
        }finally{removeMonitor(picker);}
    }

    private View menu(){
        Object actions=field(viewer,FileViewerActivity.class,"previewActions");
        return actions==null?null:(View)field(actions,FileHoldActions.class,"card");
    }
    private boolean available(String label){View view=named(editor.getWindow().getDecorView(),label);return view!=null&&view.isEnabled();}
    private static boolean tap(View root,String label){View view=named(root,label);return view!=null&&view.isEnabled()&&view.performClick();}
    private static View named(View root,String label){
        if(root==null||root.getVisibility()!=View.VISIBLE)return null;
        if(label.contentEquals(String.valueOf(root.getContentDescription()))
                ||(root instanceof TextView&&label.contentEquals(((TextView)root).getText())))return root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){View match=named(group.getChildAt(i),label);if(match!=null)return match;}
        }
        return null;
    }
    private static Object field(Object value,Class<?> type,String name){
        try{java.lang.reflect.Field member=type.getDeclaredField(name);member.setAccessible(true);return member.get(value);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private <T>T onMain(Supplier<T> work){
        AtomicReference<T> result=new AtomicReference<>();runOnMainSync(()->result.set(work.get()));return result.get();
    }
    private boolean await(BooleanSupplier ready){
        long limit=SystemClock.elapsedRealtime()+30_000;
        do{if(ready.getAsBoolean())return true;SystemClock.sleep(125);}while(SystemClock.elapsedRealtime()<limit);
        return false;
    }
    private void require(boolean value,String description){if(!value)throw new AssertionError(description);checks++;}
}
