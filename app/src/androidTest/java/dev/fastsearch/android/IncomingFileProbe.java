package dev.fastsearch.android;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import dev.fastsearch.core.FileEntry;
import dev.fastsearch.core.SearchQuery;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.concurrent.atomic.AtomicReference;

/** Cross-APK synthetic sender plus exact encoded-name and one-time-route assertions. */
public final class IncomingFileProbe extends Instrumentation {
    private final AtomicReference<IncomingFileActivity> current=new AtomicReference<>();
    private final AtomicReference<FileViewerActivity> viewer=new AtomicReference<>();
    private Context app;
    private int checks;

    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        app=getTargetContext();
        Application application=(Application)app.getApplicationContext();
        Application.ActivityLifecycleCallbacks capture=new Application.ActivityLifecycleCallbacks(){
            @Override public void onActivityCreated(Activity a,Bundle s){}
            @Override public void onActivityStarted(Activity a){}
            @Override public void onActivityResumed(Activity a){
                if(a instanceof IncomingFileActivity)current.set((IncomingFileActivity)a);
                if(a instanceof FileViewerActivity)viewer.set((FileViewerActivity)a);
            }
            @Override public void onActivityPaused(Activity a){}
            @Override public void onActivityStopped(Activity a){}
            @Override public void onActivitySaveInstanceState(Activity a,Bundle s){}
            @Override public void onActivityDestroyed(Activity a){}
        };
        Bundle result=new Bundle();boolean pass=false;
        application.registerActivityLifecycleCallbacks(capture);
        try{
            intentValidation();
            literalSearch();
            for(String mode:new String[]{"view","share","clip"}){
                IncomingFileActivity screen=send(mode);
                waitFor(()->textExists(screen,IncomingFileSyntheticProvider.NAME)&&textExists(screen,"Preview read-only"),
                        "verify cross-APK "+mode+" read grant");
                check(textExists(screen,"Search by name")&&!textExists(screen,"Locate in Anything"),
                        "private provider path and spoofed _data never count as exact");
                if("view".equals(mode)){
                    click(screen,"Preview read-only");
                    waitFor(()->viewer.get()!=null&&textExists(viewer.get(),IncomingFileSyntheticProvider.BODY.trim()),
                            "preview copies only granted synthetic bytes into native read-only viewer");
                    FileViewerActivity open=viewer.get();
                    Uri lease=open.getIntent().getData();
                    check(ArchivePreviewSources.incoming(lease),"own private lease, not the incoming URI");
                    check(!textExists(open,"Edit")&&!textExists(open,"Open in another app"),"read-only native preview hides mutation/handoff");
                    runOnMainSync(open::finish);
                    waitFor(()->!leaseOpen(lease),"private lease released when preview closes");
                }
                close(screen);
            }
            for(String mode:new String[]{"noGrant","web","badName"}){
                IncomingFileActivity screen=send(mode);
                waitFor(()->textExists(screen,"didn’t provide a usable file"),"reject "+mode+" sender");
                check(!textExists(screen,"Preview read-only")&&!textExists(screen,"Search by name")&&!textExists(screen,"Locate in Anything"),
                        "unusable handoff has no file actions");
                close(screen);
            }
            IncomingFileActivity unsupported=send("unsupported");
            waitFor(()->textExists(unsupported,"No read-only preview is available")&&textExists(unsupported,"Search by name"),
                    "unknown provider MIME only allows explicit search");
            close(unsupported);
            pass=true;
        }catch(Throwable failure){result.putString("stream",android.util.Log.getStackTraceString(failure));}
        finally{application.unregisterActivityLifecycleCallbacks(capture);}
        result.putBoolean("passed",pass);result.putInt("assertions",checks);
        if(pass)result.putString("stream","PASS "+checks+" inbound file route assertions");
        finish(pass?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private void intentValidation(){
        Uri content=Uri.parse("content://synthetic.test/current");
        Uri other=Uri.parse("content://synthetic.test/other");
        Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(content,"text/plain")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM,content)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        check(content.equals(IncomingFile.received(view))&&content.equals(IncomingFile.received(share)),"VIEW and SEND accept only declared read stream");
        check(IncomingFile.received(new Intent(view).setData(Uri.parse("file:///sdcard/x.txt")))==null,
                "raw file path rejected");
        check(IncomingFile.received(new Intent(view).setData(Uri.parse("content://10@synthetic.test/x")))==null,
                "cross-user authority rejected");
        check(IncomingFile.received(new Intent(view).setFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION))==null,
                "write grant is not a read grant");
        Intent mismatch=new Intent(share);mismatch.setClipData(ClipData.newRawUri("",other));
        check(IncomingFile.received(mismatch)==null,"conflicting stream representations rejected");
        Intent multiple=new Intent(share);ClipData clips=ClipData.newRawUri("",content);clips.addItem(new ClipData.Item(other));
        multiple.setClipData(clips);
        check(IncomingFile.received(multiple)==null,"batch clips rejected");
        check(IncomingFile.received(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT,"https://example.invalid").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))==null,
                "shared text and links are not a file");
        for(String mime:new String[]{"text/plain","image/jpeg","application/pdf","application/zip"}){
            Intent androidView=new Intent(Intent.ACTION_VIEW).setDataAndType(content,mime);
            check(resolves(androidView),"Android advertises the content VIEW route for "+mime);
            check(resolves(new Intent(Intent.ACTION_SEND).setType(mime)),"Android advertises the file SEND route for "+mime);
        }
        check(!resolves(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.invalid"),"text/plain")),
                "no link intent-filter");
        check(!resolves(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("file:///shared/a.txt"),"text/plain")),
                "no raw path intent-filter");
    }
    private boolean resolves(Intent intent){
        for(ResolveInfo match:app.getPackageManager().queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY))
            if(match.activityInfo!=null&&app.getPackageName().equals(match.activityInfo.packageName)
                    &&IncomingFileActivity.class.getName().equals(match.activityInfo.name))return true;
        return false;
    }
    private void literalSearch(){
        String name="Title \"A\" &quot: ! * ?.txt";
        SearchQuery match=SearchQuery.compile(IncomingFile.literalNameQuery(name),new SearchQuery.Options());
        check(match.matches(new FileEntry("/test/a/"+name,false,1,0))
                &&match.matches(new FileEntry("/test/b/"+name,false,1,0)),
                "same-name files remain separate matches, never auto-located");
        check(!match.matches(new FileEntry("/test/Title A wrong x.txt",false,1,0)),"no wildcards or operators");
        check(IncomingFile.safeName("../data")==null&&IncomingFile.safeName("abc\u202Etxt")==null,
                "unsafe display paths and bidi controls rejected");
        Intent forged=new Intent(app,MainActivity.class).putExtra(IncomingFile.EXTRA_ROUTE,
                "01234567-89ab-cdef-0123-456789abcdef").putExtra("path",new File(app.getCacheDir(),"example").toString());
        check(IncomingFile.takeRoute(forged)==null,"exported Main cannot accept forged path");
        try(IncomingFile.Verified sample=new IncomingFile.Verified(name,null,"unused",0,null)){
            Intent internal=IncomingFile.route(app,sample,false);
            IncomingFile.Route accepted=IncomingFile.takeRoute(internal);
            check(accepted!=null&&accepted.path==null&&accepted.name.equals(name)&&IncomingFile.takeRoute(internal)==null,
                    "in-app search handoff is one-time and contains no path");
            try{IncomingFile.route(app,sample,true);throw new AssertionError("unverified Locate issued");}
            catch(IllegalArgumentException expected){checks++;}
        }
    }
    private IncomingFileActivity send(String mode){
        current.set(null);
        Context test=getContext();
        Intent sender=new Intent().setClassName(test.getPackageName(),IncomingFileSyntheticSender.class.getName())
                .putExtra("testTarget",app.getPackageName()).putExtra("testMode",mode).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        app.startActivity(sender);
        waitFor(()->current.get()!=null,"external synthetic sender starts Anything");
        return current.get();
    }
    private void click(Activity activity,String label){
        runOnMainSync(()->{
            View view=find(activity.getWindow().getDecorView(),label);
            if(!(view instanceof Button)||!view.performClick())throw new AssertionError("Missing button "+label);
        });
    }
    private void close(Activity activity){runOnMainSync(activity::finish);waitFor(activity::isDestroyed,"receiver closes");}
    private boolean textExists(Activity activity,String label){
        if(activity==null)return false;
        AtomicReference<View> result=new AtomicReference<>();
        runOnMainSync(()->result.set(find(activity.getWindow().getDecorView(),label)));
        return result.get()!=null;
    }
    private static View find(View view,String label){
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView&&((TextView)view).getText().toString().contains(label))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            View found=find(((ViewGroup)view).getChildAt(i),label);if(found!=null)return found;
        }
        return null;
    }
    private static boolean leaseOpen(Uri uri){
        try(ParcelFileDescriptor handle=ArchivePreviewSources.open(uri)){return handle!=null;}
        catch(FileNotFoundException gone){return false;}
        catch(java.io.IOException error){throw new AssertionError(error);}
    }
    interface Condition{boolean test();}
    private void waitFor(Condition condition,String detail){
        long limit=SystemClock.uptimeMillis()+15_000;
        do{
            if(condition.test()){checks++;return;}
            SystemClock.sleep(40);
        }while(SystemClock.uptimeMillis()<limit);
        throw new AssertionError("Timeout: "+detail);
    }
    private void check(boolean value,String detail){if(!value)throw new AssertionError(detail);checks++;}
}
