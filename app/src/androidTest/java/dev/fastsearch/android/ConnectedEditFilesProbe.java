package dev.fastsearch.android;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static dev.fastsearch.android.ConnectedEditFixtureProvider.*;

/** Exercises a separate test-APK DocumentsProvider through stock Android tree picker and app dialogs. */
public final class ConnectedEditFilesProbe extends Instrumentation {
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String APP="com.callcraftstudio.anything.connectededit.fresh";
    private static final String FILES="com.android.documentsui";
    private Activity screen;
    private Context app;
    private Application application;
    private final java.util.concurrent.atomic.AtomicInteger mainStops=new java.util.concurrent.atomic.AtomicInteger();
    private final Application.ActivityLifecycleCallbacks lifecycle=new Application.ActivityLifecycleCallbacks(){
        @Override public void onActivityStopped(Activity a){if(a==screen)mainStops.incrementAndGet();}
        @Override public void onActivityCreated(Activity a,Bundle state){}
        @Override public void onActivityStarted(Activity a){}
        @Override public void onActivityResumed(Activity a){}
        @Override public void onActivityPaused(Activity a){}
        @Override public void onActivitySaveInstanceState(Activity a,Bundle state){}
        @Override public void onActivityDestroyed(Activity a){}
    };
    private UiAutomation ui;
    private boolean authorized;
    private int checks;
    private String phase="guard";
    @Override public void onCreate(Bundle args){
        super.onCreate(args);authorized=args!=null&&"true".equals(args.getString("syntheticProvider"));start();
    }
    @Override public void onStart(){
        Bundle result=new Bundle();int status=Activity.RESULT_CANCELED;
        try{
            app=getTargetContext();
            require(authorized&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&IMAGE.equals(Build.FINGERPRINT)
                    &&"ranchu".equals(Build.HARDWARE)&&APP.equals(BuildConfig.APPLICATION_ID)&&APP.equals(app.getPackageName())
                    &&(APP+".test").equals(getContext().getPackageName()),"only exact opted-in disposable packages on pinned Android 15 emulator");
            ui=getUiAutomation();
            AccessibilityServiceInfo info=ui.getServiceInfo();info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;ui.setServiceInfo(info);
            phase="open native Connected folders";
            screen=startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            ToolsEntryActions.open(ui,APP,"Connected folders");
            await(()->exists(APP,"No connected folders yet")&&exists(APP,"Pick one file")&&exists(APP,"Read-only by default"),
                    "empty launcher state exposes read-only mode and both next actions");
            await(()->action(APP,"Add folder"),"open actual read-only picker");
            phase="read-only tree grant";
            chooseRoot();
            await(()->exists(APP,ORIGINAL_NAME)&&exists(APP,"Read-only")&&exists(APP,"Up"),
                    "the provider row and the scoped read-only header are visible");
            Uri tree=Uri.parse("content://"+APP+".connected.edit.fixture/tree/"+ROOT);
            Uri source=DocumentsContract.buildDocumentUriUsingTree(tree,SOURCE);
            require(CloudDocumentActions.grant(app,source,Intent.FLAG_GRANT_READ_URI_PERMISSION),"actual source read grant");
            byte[] expected=ORIGINAL.getBytes(StandardCharsets.UTF_8);
            require(Arrays.equals(expected,bytes(source)),"actual provider's original starts unchanged");
            await(()->action(APP,ORIGINAL_NAME),"open read-only details");
            require(!exists(APP,"Edit as copy…"),"native edit action unavailable without explicit edit session");
            await(()->action(APP,"Close"),"close details");
            require(childCount(tree)==1,"baseline contains only original");
            phase="local read-only copy cancel";
            await(()->action(APP,ORIGINAL_NAME),"reopen the read-only item");
            await(()->exists(APP,"Save local copy…"),"read-only provider file offers a local copy");
            await(()->action(APP,"Save local copy…"),"opens explicit local-copy review");
            application=screen.getApplication();
            application.registerActivityLifecycleCallbacks(lifecycle);
            int beforePicker=mainStops.get();
            await(()->action(APP,"Choose local location"),"stages read-only fixture and opens local Files");
            await(()->scoped(FILES,n->true,null),"trusted Android Files is foreground");
            await(()->mainStops.get()>beforePicker,"the actual parent stopped while Files was foreground");
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            await(()->exists(APP,"Local copy canceled. Nothing was saved."),"picker cancellation returns without a local copy");
            require(childCount(tree)==1&&Arrays.equals(expected,bytes(source)),"provider stayed unchanged after local-copy cancellation");
            await(()->exists(APP,"Back to saved locations"),"the live folder retains direct navigation after picker return");
            phase="temporary same-folder edit grant";
            await(()->action(APP,"Allow edits…"),"select explicit edit session");
            await(()->action(APP,"Choose folder"),"approve temporary scoped picker launch");
            chooseRoot();
            await(()->exists(APP,"Save copy here…")&&exists(APP,ORIGINAL_NAME),"provider write capability and current grant visible");
            phase="native editor preview then cancel";
            openEditor();
            require(editableText(ORIGINAL),"editor loads exact synthetic UTF-8");
            replaceText("Revised text",REVISED);
            await(()->action(APP,"Review copy…"),"opening review does not write");
            require(childCount(tree)==1&&Arrays.equals(expected,bytes(source)),"no provider writes before confirmation");
            await(()->action(APP,"Cancel"),"cancel confirmation returns to draft");
            require(editableText(REVISED)&&childCount(tree)==1,"cancel preserves only draft, never creates a file");
            phase="save revised text under a new name";
            await(()->action(APP,"Review copy…"),"review the same retained draft");
            replaceText(null,COPY_NAME);
            await(()->action(APP,"Save revised copy"),"explicitly commit the provider copy");
            await(()->exists(APP,COPY_NAME),"app reload shows the newly created document");
            require(childCount(tree)==2&&Arrays.equals(expected,bytes(source)),"independently reopened original unchanged");
            Uri copy=DocumentsContract.buildDocumentUriUsingTree(tree,COPY);
            require(Arrays.equals(bytes(copy),REVISED.getBytes(StandardCharsets.UTF_8)),"new provider document equals confirmed UTF-8 revision");
            require(app.getContentResolver().getPersistedUriPermissions().stream().noneMatch(grant->grant.getUri().equals(tree)&&grant.isWritePermission()),
                    "no durable write grant was stored");
            result.putString("stream","PASS "+checks+" stock Android picker and synthetic DocumentsProvider revised-copy checks.\n");
            status=Activity.RESULT_OK;
        }catch(Throwable failure){
            result.putString("stream","FAIL after "+checks+" checks, phase="+phase+"\n"+android.util.Log.getStackTraceString(failure));
        }finally{
            if(application!=null)application.unregisterActivityLifecycleCallbacks(lifecycle);
            if(screen!=null)runOnMainSync(screen::finish);
        }
        finish(status,result);
    }
    private void openEditor(){
        await(()->action(APP,ORIGINAL_NAME),"open provider source details");
        await(()->action(APP,"Edit as copy…"),"select genuine editor action");
        await(()->exists(APP,"Review copy…"),"native editor loaded");
    }
    private void chooseRoot(){
        await(()->scoped(FILES,n->true,null),"stock Android DocumentsUI foreground");
        if(!exists(FILES,ORIGINAL_NAME)){
            await(()->exists(FILES,ROOT_TITLE)||action(FILES,"Show roots")||action(FILES,"Open navigation drawer"),
                    "open stock Files sidebar if fixture is not already selected");
            await(()->action(FILES,ROOT_TITLE),"select exact test provider root");
        }
        await(()->exists(FILES,ORIGINAL_NAME),"picker displays synthetic file in the exact fixture folder");
        await(()->action(FILES,"Use this folder")||action(FILES,"USE THIS FOLDER"),"stock picker selects displayed test folder");
        await(()->action(FILES,"Allow")||action(FILES,"ALLOW"),"stock picker returns actual URI grant");
    }
    private int childCount(Uri tree)throws Exception{
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,ROOT);
        try(Cursor result=app.getContentResolver().query(children,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID},null,null,null)){
            require(result!=null,"actual provider returned child cursor");return result.getCount();
        }
    }
    private byte[] bytes(Uri target)throws Exception{
        try(InputStream in=app.getContentResolver().openInputStream(target);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            if(in==null)throw new AssertionError("Synthetic source unavailable");
            byte[] b=new byte[512];
            for(int n;(n=in.read(b))!=-1;){
                if(n<=0||out.size()+n>4096)throw new AssertionError("Fixture read bound");
                out.write(b,0,n);
            }
            return out.toByteArray();
        }
    }
    private void replaceText(String description,String text){
        await(()->scoped(APP,n->n.isEditable()&&(description==null||description.contentEquals(String.valueOf(n.getContentDescription()))),
                n->{Bundle args=new Bundle();args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text);
                    return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args);}),"replace text through native accessibility input");
    }
    private boolean editableText(String value){return scoped(APP,n->n.isEditable()&&value.contentEquals(String.valueOf(n.getText())),null);}
    private boolean exists(String pkg,String label){return scoped(pkg,n->n.isVisibleToUser()&&label(n,label),null);}
    private boolean action(String pkg,String label){return scoped(pkg,n->n.isVisibleToUser()&&label(n,label),this::click);}
    private static boolean label(AccessibilityNodeInfo n,String x){
        return x.contentEquals(String.valueOf(n.getText()))||x.contentEquals(String.valueOf(n.getContentDescription()));
    }
    private static String id(AccessibilityNodeInfo n){return n.getViewIdResourceName()==null?"":n.getViewIdResourceName();}
    private boolean click(AccessibilityNodeInfo n){
        if(n.isEnabled()&&n.isClickable()&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
        AccessibilityNodeInfo p=n.getParent();
        for(int i=0;i<5&&p!=null;i++){
            if(p.isEnabled()&&p.isClickable()&&p.performAction(AccessibilityNodeInfo.ACTION_CLICK)){p.recycle();return true;}
            AccessibilityNodeInfo next=p.getParent();p.recycle();p=next;
        }
        if(p!=null)p.recycle();
        return false;
    }
    private boolean scoped(String pkg,Predicate<AccessibilityNodeInfo> test,Predicate<AccessibilityNodeInfo> apply){
        AccessibilityNodeInfo root=ui.getRootInActiveWindow();
        if(root==null)return false;
        try{return pkg.contentEquals(String.valueOf(root.getPackageName()))&&walk(root,test,apply,0);}
        finally{root.recycle();}
    }
    private static boolean walk(AccessibilityNodeInfo n,Predicate<AccessibilityNodeInfo> test,Predicate<AccessibilityNodeInfo> apply,int depth){
        if(test.test(n)&&(apply==null||apply.test(n)))return true;
        if(depth>=24)return false;
        for(int i=0;i<Math.min(80,n.getChildCount());i++){
            AccessibilityNodeInfo child=n.getChild(i);if(child==null)continue;
            try{if(walk(child,test,apply,depth+1))return true;}finally{child.recycle();}
        }
        return false;
    }
    private void await(BooleanSupplier condition,String message){
        long until=SystemClock.elapsedRealtime()+25_000;
        while(SystemClock.elapsedRealtime()<until){
            if(condition.getAsBoolean()){checks++;return;}
            SystemClock.sleep(120);
        }
        throw new AssertionError(message);
    }
    private void require(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
}
