package dev.fastsearch.android;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Actual Sidebar and stock Files route; no personal media or broad storage permissions. */
public final class ZipWorkspaceProbe extends Instrumentation {
    private static final String PKG = "com.callcraftstudio.anything.zipworkspace.fresh";
    private static final String DEVICE = "Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String MEMBER = "folder/notes.txt", ORIGINAL = "বাংলা original", EDITED = "বাংলা revised";
    private static final String EXPORTED = "Saved in Downloads/Anything: ";
    private boolean allowed;
    private int checks;
    private String phase = "guard", filename, folder, files;
    private Context app;
    private UiAutomation automation;

    @Override public void onCreate(Bundle arg) { super.onCreate(arg); allowed = arg != null && "true".equals(arg.getString("emulatorShared")); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle(); int status = Activity.RESULT_CANCELED;
        try {
            app = getTargetContext();
            require(allowed && BuildConfig.DEBUG && Build.VERSION.SDK_INT == 35 && DEVICE.equals(Build.FINGERPRINT)
                    && ("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE))
                    && PKG.equals(app.getPackageName()) && BuildConfig.APPLICATION_ID.equals(PKG)
                    && (PKG+".test").equals(getContext().getPackageName())
                    && app.getApplicationInfo().uid==android.os.Process.myUid(), "fresh pinned disposable target");
            require(!new java.io.File(app.getNoBackupFilesDir(),"managed-zip-v1").exists(),"uses a previously unused workspace; no reset");
            require(!android.os.Environment.isExternalStorageManager(),"no all-files grant");
            automation = getUiAutomation();
            AccessibilityServiceInfo service = automation.getServiceInfo();
            service.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            automation.setServiceInfo(service);
            String token = UUID.randomUUID().toString().substring(0,12);
            filename = "Workspace-"+token+".zip"; folder = "AnythingZipSource-"+token;
            byte[] original = zip(ORIGINAL);
            Uri source = stage(original);
            phase = "sidebar and cancel";
            Activity main = startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("permissionProbe",true));
            runOnMainSync(() -> {
                View sidebar = main.findViewById(R.id.browse_locations);
                if (sidebar==null || !sidebar.performClick()) throw new AssertionError("normal sidebar cannot open");
            });
            await(() -> action(PKG,"ZIP workspace",false),"workspace from actual Sidebar");
            await(() -> text(PKG,"No working copies yet."),"initial workspace screen");
            openFiles();
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(() -> text(PKG,"Import canceled.") && text(PKG,"No working copies yet."),"Files cancel did not import");
            phase = "real Files selection";
            openFiles();
            selectExact();
            await(() -> text(PKG, MEMBER) && text(PKG,"Imported a separate copy. The original wasn’t changed."),"real Files URI imported and parsed");
            require(Arrays.equals(original,read(app.getContentResolver().openInputStream(source))),"source bytes intact after import");
            phase = "edit, cancel, save with backup";
            await(() -> action(PKG,MEMBER,false),"open exact editable member");
            await(() -> scoped(PKG,n -> label(n).equals(ORIGINAL) && "android.widget.EditText".equals(String.valueOf(n.getClassName())),null),"exact original content visible");
            await(() -> scoped(PKG,n -> n.isVisibleToUser() && "Workspace ZIP text".equals(description(n)),n -> {
                Bundle arguments=new Bundle(); arguments.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,EDITED);
                return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,arguments);
            }),"enter revised text");
            dismissKeyboard();
            await(() -> action(PKG,"Save with backup",false),"show confirmation");
            await(() -> text(PKG,"Save changes in workspace?") && action(PKG,"Cancel",false),"cancel confirmation without write");
            await(() -> action(PKG,"Save with backup",false),"reopen confirmation");
            await(() -> text(PKG,"Save changes in workspace?") && action(PKG,"Save",false),"explicit Workspace save");
            await(() -> text(PKG,"Backups (1)") && text(PKG,"Workspace ZIP saved. A verified backup is available."),"real save success and history");
            phase = "save new Downloads copy";
            String editedOutput = export();
            require(EDITED.equals(readMember(findExport(editedOutput))),"external independent edited ZIP member matches");
            require(Arrays.equals(original,read(app.getContentResolver().openInputStream(source))),"source bytes intact after save and export");
            phase = "restore and export";
            await(() -> action(PKG,"Backups (1)",false),"show persisted backup");
            await(() -> scoped(PKG,n->n.isVisibleToUser()&&label(n).startsWith("Export backup "),ZipWorkspaceProbe::click),
                    "choose direct backup export without restoring");
            await(() -> text(PKG,"Export backup copy") && action(PKG,"Export copy",false),"confirm exact older revision export");
            require(Arrays.equals(original,findExport(exportReceipt())),"backup export independently matches original bytes");
            await(() -> scoped(PKG,n->n.isVisibleToUser()&&label(n).startsWith("Restore "),ZipWorkspaceProbe::click),"choose previous backup");
            await(() -> text(PKG,"Restore this backup?") && action(PKG,"Restore",false),"confirm real restore");
            await(() -> text(PKG,"Backup restored. The previous revision was preserved."),"restore success");
            await(() -> action(PKG,"Editable files",false),"return to current archive");
            await(() -> text(PKG,"Backups (2)"),"restore retained the previously active revision");
            String restoredOutput = export();
            require(!restoredOutput.equals(editedOutput),"both exports have distinct new names");
            require(Arrays.equals(original,findExport(restoredOutput)),"restored exported ZIP independently matches original bytes");
            require(Arrays.equals(original,read(app.getContentResolver().openInputStream(source))),"source unchanged throughout");
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(() -> text(PKG,"Import ZIP copy"),"normal Android Back returns to workspaces");
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            status = Activity.RESULT_OK;
            result.putString("stream","PASS "+checks+" actual ZIP workspace Sidebar, Files, save, history, restore, and export checks.\n");
        } catch(Throwable error) {
            result.putString("stream","FAIL after "+checks+" ZIP workspace checks at "+phase+"\n"+android.util.Log.getStackTraceString(error));
        }
        finish(status,result);
    }

    private String export() {
        await(() -> action(PKG,"Export copy to Downloads",false),"open new export confirmation");
        await(() -> text(PKG,"Export ZIP copy") && action(PKG,"Export copy",false),"confirm new export");
        return exportReceipt();
    }

    private String exportReceipt() {
        final String[] file = {null};
        await(() -> scoped(PKG,n -> n.isVisibleToUser() && label(n).startsWith(EXPORTED),n -> {
            file[0]=label(n).substring(EXPORTED.length()); return true;
        }),"verified Downloads copy visible");
        return file[0];
    }

    private void openFiles() {
        await(() -> action(PKG,"Import ZIP copy",false),"launch actual stock Files");
        await(() -> {
            for(String candidate:new String[]{"com.android.documentsui","com.google.android.documentsui"})
                if(scoped(candidate,n->true,null)){files=candidate;return true;}
            return false;
        },"stock Files in foreground");
    }

    private void selectExact() {
        if (!inFolder()) {
            if (!action(files,folder,false)) {
                await(() -> scoped(files,n->id(n).endsWith(":id/roots_list"),null) || action(files,"Show roots",true)
                        || action(files,"Open navigation drawer",true) || action(files,"Show navigation drawer",true),"show stock root navigation");
                await(() -> action(files,"Downloads",false),"choose Downloads root in stock Files");
                await(() -> action(files,folder,false),"open exact nonce fixture folder");
            }
            await(this::inFolder,"exact fixture visible");
        }
        await(() -> scoped(files,n -> n.isVisibleToUser() && label(n).equals(filename),n -> {
            Rect r = new Rect(); n.getBoundsInScreen(r);
            return r.width() > 8 && r.height() > 8 && tap(r);
        }),"tap fixture title, not Android selection hotspot");
        await(() -> scoped(PKG,n->true,null),"Files finishes after exact fixture activation");
    }

    private boolean inFolder() { return text(files,filename); }

    private void dismissKeyboard() {
        AccessibilityNodeInfo root=automation.getRootInActiveWindow();
        if(root==null)return;
        root.recycle();
        // Keyboard visibility can vary by build; save control may already be visible.
        if (!text(PKG,"Save with backup")) sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    }

    private Uri stage(byte[] zip) throws Exception {
        ContentResolver resolver=app.getContentResolver();
        String dir="Download/"+folder+"/";
        ContentValues values=new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME,filename); values.put(MediaStore.Downloads.RELATIVE_PATH,dir);
        values.put(MediaStore.Downloads.MIME_TYPE,"application/zip"); values.put(MediaStore.Downloads.IS_PENDING,1);
        Uri created=resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),values);
        require(created!=null,"seed one owned fixture");
        try(OutputStream out=resolver.openOutputStream(created,"w")){if(out==null)throw new IOException("fixture channel");out.write(zip);}
        values.clear(); values.put(MediaStore.Downloads.IS_PENDING,0);
        require(resolver.update(created,values,null,null)==1,"fixture published");
        require(Arrays.equals(zip,read(resolver.openInputStream(created))),"fixture readback");
        return created;
    }

    private byte[] findExport(String name) throws IOException {
        Uri collection=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri row;
        ContentResolver resolver=app.getContentResolver();
        String sel=MediaStore.Downloads.DISPLAY_NAME+"=? AND "+MediaStore.Downloads.RELATIVE_PATH+"=?";
        try(Cursor cursor=resolver.query(collection,new String[]{MediaStore.Downloads._ID,MediaStore.Downloads.OWNER_PACKAGE_NAME,
                MediaStore.Downloads.IS_PENDING},sel,new String[]{name,"Download/Anything/"},null)) {
            require(cursor!=null&&cursor.getCount()==1&&cursor.moveToFirst()&&PKG.equals(cursor.getString(1))&&cursor.getInt(2)==0,
                    "specific newly published owned export");
            row=android.content.ContentUris.withAppendedId(collection,cursor.getLong(0));
        }
        return read(resolver.openInputStream(row));
    }

    private static byte[] zip(String body)throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(bytes,StandardCharsets.UTF_8)){
            z.putNextEntry(new ZipEntry(MEMBER));
            z.write(body.getBytes(StandardCharsets.UTF_8)); z.closeEntry();
            z.putNextEntry(new ZipEntry("media.bin")); z.write(new byte[]{1,2,3,4}); z.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static byte[] read(InputStream stream)throws IOException {
        if(stream==null)throw new IOException("missing synthetic readback");
        try(InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[1024]; for(int n;(n=in.read(b))!=-1;){
                if(n<=0||out.size()+n>128*1024)throw new IOException("invalid fixture data");
                out.write(b,0,n);
            }
            return out.toByteArray();
        }
    }

    private static String readMember(byte[] zip) throws IOException {
        try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(zip),StandardCharsets.UTF_8)){
            for(ZipEntry e;(e=in.getNextEntry())!=null;)if(e.getName().equals(MEMBER))
                return new String(read(in),StandardCharsets.UTF_8);
        }
        throw new IOException("missing edited member");
    }

    private boolean text(String pkg,String name){ return scoped(pkg,n->n.isVisibleToUser() && label(n).equals(name),null); }
    private boolean action(String pkg,String name,boolean includeDescription){
        return scoped(pkg,n->n.isVisibleToUser()&&(label(n).equals(name)||includeDescription&&description(n).equalsIgnoreCase(name)),ZipWorkspaceProbe::click);
    }
    private interface Node { boolean test(AccessibilityNodeInfo n); }
    private boolean scoped(String pkg,Node condition,Node act){
        AccessibilityNodeInfo root=automation.getRootInActiveWindow();
        if(root==null||pkg==null)return false;
        try{ return pkg.equals(String.valueOf(root.getPackageName()))&&walk(root,condition,act); }
        finally { root.recycle(); }
    }
    private static boolean walk(AccessibilityNodeInfo node,Node condition,Node act){
        if(condition.test(node)&&(act==null||act.test(node)))return true;
        for(int i=0;i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i); if(child==null)continue;
            try{if(walk(child,condition,act))return true;}finally{child.recycle();}
        }
        return false;
    }
    private static boolean click(AccessibilityNodeInfo n){
        if(n.isEnabled()&&n.isClickable()&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
        AccessibilityNodeInfo root=n.getParent();
        for(int i=0;root!=null&&i<3;i++){
            AccessibilityNodeInfo next=null;
            try{
                if(root.isEnabled()&&root.isClickable()&&root.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
                if(i<2)next=root.getParent();
            }finally{root.recycle();}
            root=next;
        }
        return false;
    }
    private boolean tap(Rect r){
        long now=SystemClock.uptimeMillis();
        for(int detail:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(now,SystemClock.uptimeMillis(),detail,r.exactCenterX(),r.exactCenterY(),0);
            e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try{if(!automation.injectInputEvent(e,true))return false;}finally{e.recycle();}
        }
        return true;
    }
    private static String label(AccessibilityNodeInfo n){return String.valueOf(n.getText());}
    private static String id(AccessibilityNodeInfo n){return String.valueOf(n.getViewIdResourceName());}
    private static String description(AccessibilityNodeInfo n){return String.valueOf(n.getContentDescription());}
    private void await(BooleanSupplier done,String description){
        long end=SystemClock.uptimeMillis()+16000L;
        while(SystemClock.uptimeMillis()<end){if(done.getAsBoolean()){require(true,description);return;}SystemClock.sleep(110);}
        require(false,description);
    }
    private void require(boolean passed,String description){if(!passed)throw new AssertionError(description);checks++;}
}
