package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import dev.fastsearch.core.FileEntry;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipFile;

/** Runs only on an owner-authored fixture. Neither the APK nor its DEX is installed or executed. */
public final class DexCompatibilityProbe extends Instrumentation {
    private int assertions;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle report=new Bundle();
        String failure="";
        File directory=null;
        boolean success=false;
        try {
            Context app=getTargetContext();
            directory=Files.createTempDirectory(app.getCacheDir().toPath(),"dex-compat-").toFile();
            File apk=new File(directory,"large-literal.apk");
            try(InputStream input=getContext().getAssets().open("dex-compat/large-literal.apk")) {
                Files.copy(input,apk.toPath());
            }
            File dex=new File(directory,"large-literal.dex");
            try(ZipFile zip=new ZipFile(apk); InputStream input=zip.getInputStream(zip.getEntry("classes.dex"))) {
                Files.copy(input,dex.toPath());
            }
            browse(app,apk);
            browse(app,dex);
            success=true;
        } catch(Throwable t) {
            java.io.StringWriter trace=new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(trace));
            failure=trace.toString();
        } finally {
            if(directory!=null){
                File[] files=directory.listFiles();
                if(files!=null)for(File file:files)file.delete();
                directory.delete();
            }
        }
        report.putString("stream",failure+(success?"PASS ":"FAIL ")+assertions+" DEX compatibility assertions\n");
        report.putBoolean("passed",success);
        report.putInt("assertions",assertions);
        finish(success?Activity.RESULT_OK:Activity.RESULT_CANCELED,report);
    }

    private void browse(Context app,File file) throws Exception {
        FileEntry entry=new FileEntry(file.getCanonicalPath(),false,file.length(),file.lastModified());
        Activity preview=startActivitySync(FileViewerActivity.intent(app,RootFileProvider.issue(app,entry,false),
                file.getName(),file.getCanonicalPath(),file.length()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Activity inspector=null;
        ActivityMonitor monitor=addMonitor(DexViewerActivity.class.getName(),null,false);
        try {
            TextView action=await(preview,"Browse DEX classes");
            runOnMainSync(action::performClick);
            inspector=waitForMonitorWithTimeout(monitor,15_000);
            if(inspector==null)throw new AssertionError("DEX inspector didn't open from "+file.getName());
            Activity viewer=inspector;
            await(viewer,"2 classes");
            await(viewer,"dev.anything.fixture.dexcompat.Normal");
            View screen=viewer.getWindow().getDecorView();
            runOnMainSync(()->type(screen,EditText.class).setText("Normal"));
            await(viewer,"1 class · Read-only Smali");
            openFirst(screen);
            await(viewer,"answer()I");
            runOnMainSync(viewer::onBackPressed);
            await(viewer,"1 class · Read-only Smali");
            runOnMainSync(()->type(screen,EditText.class).setText("LongLiterals"));
            await(viewer,"dev.anything.fixture.dexcompat.LongLiterals");
            openFirst(screen);
            await(viewer,"# Preview limit reached.");
            runOnMainSync(()->{
                TextView code=find(screen,"# Preview limit reached.");
                if(code.length()>DexInspector.MAX_CODE_CHARS+30)
                    throw new AssertionError("Long literal escaped the preview output limit");
                assertions++;
            });
        } finally {
            removeMonitor(monitor);
            Activity opened=inspector;
            runOnMainSync(()->{if(opened!=null)opened.finish();preview.finish();});
        }
    }

    private void openFirst(View screen) {
        runOnMainSync(()->{
            ListView rows=type(screen,ListView.class);
            if(rows==null || rows.getCount()!=1 || !rows.performItemClick(rows.getChildAt(0),0,0))
                throw new AssertionError("Cannot open the filtered class");
        });
    }

    private TextView await(Activity activity,String text) {
        long deadline=SystemClock.uptimeMillis()+15_000;
        AtomicReference<TextView> hit=new AtomicReference<>();
        while(SystemClock.uptimeMillis()<deadline){
            runOnMainSync(()->hit.set(find(activity.getWindow().getDecorView(),text)));
            if(hit.get()!=null){assertions++;return hit.get();}
            SystemClock.sleep(50);
        }
        throw new AssertionError("Missing "+text);
    }

    private static TextView find(View view,String text) {
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView && ((TextView)view).getText().toString().contains(text))return (TextView)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            TextView found=find(((ViewGroup)view).getChildAt(i),text);
            if(found!=null)return found;
        }
        return null;
    }

    private static <T extends View> T type(View view,Class<T> kind) {
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(kind.isInstance(view))return kind.cast(view);
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            T found=type(((ViewGroup)view).getChildAt(i),kind);
            if(found!=null)return found;
        }
        return null;
    }
}
