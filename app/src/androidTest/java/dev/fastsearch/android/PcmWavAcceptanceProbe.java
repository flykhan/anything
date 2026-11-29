package dev.fastsearch.android;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import dev.fastsearch.core.FileEntry;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Exact lab-only UI acceptance through the real system picker, no permission adoption or mock results. */
public final class PcmWavAcceptanceProbe extends Instrumentation {
    private static final String PACKAGE="com.callcraftstudio.anything.wavaccept.fresh";
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String EXT="com.android.externalstorage.documents",DL="com.android.providers.downloads.documents";
    private static final int MAX_READ=128*1024;
    private static final String INPUT="Synthetic input.wav";
    private final List<Uri> fixtures=new ArrayList<>(),saved=new ArrayList<>();
    private final List<Activity> openedActivities=new ArrayList<>();
    private boolean optIn,approved,audioTools;
    private int assertions,verifiedStages,stockSaves,providerReadbacks;
    private Context app;
    private UiAutomation automation;
    private Activity viewer,editor;
    private File privateFolder;
    private String folder,relative,wrongName,protectedName;
    private String step="guard",inputLeg="not attempted";
    private boolean sawExactInput,primaryRootMatched,compatibleResult,mismatchRejected;
    private String inputName="none",inputMime="unknown",inputReturn="not attempted",textActivation="not attempted";
    private int stockListScrolls,edgeRepositions;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);optIn=args!=null&&"true".equals(args.getString("emulatorShared"));
        audioTools=args!=null&&"true".equals(args.getString("audioTools"));start();
    }
    @Override public void onStart(){
        Bundle report=new Bundle();int result=Activity.RESULT_CANCELED;
        try{
            app=getTargetContext();
            check(optIn&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&IMAGE.equals(Build.FINGERPRINT)
                    &&("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE))
                    &&PACKAGE.equals(app.getPackageName())&&(PACKAGE+".test").equals(getContext().getPackageName())
                    &&android.os.Process.myUid()==app.getApplicationInfo().uid,"Exact opted-in disposable emulator/package required");
            approved=true;
            step="fixture preparation";
            automation=getUiAutomation();
            AccessibilityServiceInfo a=automation.getServiceInfo();
            a.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            automation.setServiceInfo(a);
            String token=UUID.randomUUID().toString().substring(0,18);
            folder="WavAccept-"+token;
            relative="Download/"+folder+"/";
            // Short, unique names remain inspectable even within the stock compact grid.
            String label=token.substring(0,8);
            wrongName="w-mismatch-"+label+".wav";
            protectedName="w-existing-"+label+".wav";
            privateFolder=Files.createTempDirectory(app.getCacheDir().getCanonicalFile().toPath(),"wav-accept-").toFile();
            byte[] firstPcm=pcm(8000,13),mismatched=wave(16000,pcm(2400,41));
            byte[] firstBytes=wave(8000,firstPcm);
            byte[] protectedBytes=wave(8000,pcm(92,72));
            File first=new File(privateFolder,INPUT);
            Files.write(first.toPath(),firstBytes,java.nio.file.StandardOpenOption.CREATE_NEW);
            Uri wrong=putFixture(wrongName,mismatched),target=putFixture(protectedName,protectedBytes);
            check(SmaliDocumentExport.localPicker(app,"copy.wav")!=null&&PcmWavDocuments.inputPicker(app)!=null,
                    "real local input/output picker required, no fallback");
            openViewer(first);
            step="trim UI";
            edit("Start (seconds)","0.125");edit("End (seconds)","0.625");
            export("Save trimmed copy","Synthetic input - trimmed.wav",slice(firstPcm,1000,5000),8000);
            step="split UI";
            press("Split");edit("Split at (seconds)","0.375");
            byte[] partOnePcm=slice(firstPcm,0,3000),partTwoPcm=slice(firstPcm,3000,8000);
            SavedOutput partOne=export("Save first part","Synthetic input - part 1.wav",partOnePcm,8000);
            SavedOutput partTwo=export("Save second part","Synthetic input - part 2.wav",partTwoPcm,8000);
            check(Arrays.equals(firstPcm,join(partOnePcm,partTwoPcm)),"split exactly partitions original frames");

            step="merge compatible split outputs";
            // Keep the original editor alive underneath so its stock Save As grants remain valid.
            // Part 1's byte-verified private copy enters the exact production viewer action used
            // by local WAVs. Part 2 must be activated in Files from the real earlier Save As.
            File partOneForViewer=new File(privateFolder,"Part one.wav");
            Files.write(partOneForViewer.toPath(),partOne.bytes,java.nio.file.StandardOpenOption.CREATE_NEW);
            openViewer(partOneForViewer);
            press("Merge");
            check(!enabled("Save merged copy"),"merge starts disabled without second input");
            chooseInput("Choose second WAV",partTwo.name,partTwo.uri);
            await(()->showing("Matching WAVs. Ready to merge.")&&enabled("Save merged copy"),
                    "matching WAV enabled through real input grant; observed "+editorStatus());
            verifyStagedSecond(partTwo.name,partTwo.bytes);
            compatibleResult=true;
            SavedOutput merged=export("Save merged copy","Part one - merged.wav",join(partOnePcm,partTwoPcm),8000);
            check(Arrays.equals(partOne.bytes,read(partOne.uri))&&Arrays.equals(partTwo.bytes,read(partTwo.uri)),
                    "both Files-saved split originals byte-identical after merge");
            check(Arrays.equals(partOne.bytes,Files.readAllBytes(partOneForViewer.toPath())),
                    "private part-one viewer source byte-identical after merge");

            if(audioTools){
                step="mix the same verified, compatible PCM parts";
                press("Mix");
                check(enabled("Save mixed copy"),"mix reuses the same reviewed second source");
                SavedOutput mixed=export("Save mixed copy","Part one - mixed.wav",mixHalf(partOnePcm,partTwoPcm),8000);
                check(Arrays.equals(partOne.bytes,Files.readAllBytes(partOneForViewer.toPath()))
                        &&Arrays.equals(partTwo.bytes,read(partTwo.uri))&&mixed.bytes.length>44,
                        "source bytes stayed intact after mixing");
                press("Merge");
            }
            step="merge mismatch after verified positive";
            chooseInput("Change second WAV",wrongName,wrong);
            await(()->showing("WAV settings do not match. Choose a different second file."),
                    "rate mismatch rejected before export; observed "+editorStatus());
            verifyStagedSecond(wrongName,mismatched);
            check(!enabled("Save merged copy"),"mismatched source cannot be saved");
            mismatchRejected=true;
            step="canceled Save As and protected destination";
            press("Trim");edit("Start (seconds)","0.125");edit("End (seconds)","0.250");
            press("Save trimmed copy");
            await(this::isPicker,"stock picker launched for canceled operation");
            goFolder();
            check(findInVerifiedFolder(protectedName,false),"existing named protected fixture visible");
            await(()->setSaveName(protectedName),"propose collision name without committing it");
            File stage=staged();
            checkWave(Files.readAllBytes(stage.toPath()),8000,slice(partOnePcm,1000,2000),"canceled stage");
            try(ParcelFileDescriptor existing=app.getContentResolver().openFileDescriptor(target,"rw")){
                check(existing!=null,"nonempty fixture descriptor");
                try{PcmWavDocuments.publishCopy(stage,existing);throw new AssertionError("Existing output was accepted");}
                catch(IOException refused){check(refused.getMessage().contains("No existing file was overwritten"),"actual editor destination guard refused nonempty fixture");}
            }
            // On a keyboard-focused Save As screen the first Back may only dismiss the IME.
            for(int n=0;n<3&&isPicker();n++){sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);SystemClock.sleep(420);}
            await(()->showing("Canceled. Originals were not changed.")&&!isPicker(),"real picker canceled; no manual result injection");
            check(Arrays.equals(firstBytes,Files.readAllBytes(first.toPath())),"primary unchanged");
            check(Arrays.equals(partTwo.bytes,read(partTwo.uri))&&Arrays.equals(mismatched,read(wrong)),"both selected auxiliary inputs unchanged");
            check(Arrays.equals(protectedBytes,read(target)),"canceled name and direct guard left existing destination untouched");
            check(Arrays.equals(merged.bytes,read(merged.uri)),"mismatch/canceled save left verified merge copy untouched");
            if(audioTools)convertToAac();
            report.putString("stream","PASS "+assertions+" WAV acceptance assertions. "+evidence()+"\n");
            result=Activity.RESULT_OK;
        }catch(Throwable failure){
            StringWriter trace=new StringWriter();failure.printStackTrace(new PrintWriter(trace));
            String statusAtFailure="unavailable";
            try{if(approved&&editor!=null)statusAtFailure=editorStatus();}catch(RuntimeException|AssertionError ignored){}
            report.putString("stream","FAIL after "+assertions+" WAV assertions; phase="+step+". "+evidence()
                    +" Editor status="+statusAtFailure+".\n"+trace);
        }finally{
            report.putInt("independentProviderReadbacks",providerReadbacks);
            report.putInt("verifiedPrivateStages",verifiedStages);
            report.putInt("stockSaveProductionReadbacks",stockSaves);
            report.putString("lastInputPickerLeg",inputLeg);
            report.putString("lastInputFixture",inputName);
            report.putString("knownFixtureMime",inputMime);
            report.putString("lastInputPickerReturn",inputReturn);
            report.putString("lastInputTextActivation",textActivation);
            report.putBoolean("compatibleInputVerified",compatibleResult);
            report.putBoolean("mismatchRejected",mismatchRejected);
            report.putBoolean("lastInputExactRowVisible",sawExactInput);
            report.putInt("stockListScrollActions",stockListScrolls);
            report.putInt("stockEdgeRepositions",edgeRepositions);
            report.putBoolean("primaryRootMatched",primaryRootMatched);
            if(approved){
                ContentResolver r=app.getContentResolver();
                // Delete only this run's independently verified generated URIs while grants are alive.
                for(Uri uri:saved)try{DocumentsContract.deleteDocument(r,uri);}catch(Exception ignored){}
                try{runOnMainSync(()->{for(int i=openedActivities.size()-1;i>=0;i--)openedActivities.get(i).finish();});}catch(Exception ignored){}
                for(Uri uri:fixtures)try{r.delete(uri,null,null);}catch(Exception ignored){}
                if(privateFolder!=null){File[] children=privateFolder.listFiles();if(children!=null)for(File file:children)file.delete();privateFolder.delete();}
            }
        }
        finish(result,report);
    }
    private void openViewer(File first)throws Exception{
        FileEntry entry=new FileEntry(first.getCanonicalPath(),false,first.length(),first.lastModified());
        PreviewSession session=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        Intent destination=FileViewerActivity.intent(app,null,entry.name,entry.path(),entry.size)
                .putExtra(PreviewSession.EXTRA,session.id);
        if(editor==null){
            viewer=startActivitySync(destination.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }else{
            // Launch from the existing task to keep its provider grants alive. No NEW_TASK:
            // a task-to-front result need not create a viewer, leaving startActivitySync waiting.
            Activity previous=editor,previousViewer=viewer;
            ActivityMonitor nextViewer=addMonitor(FileViewerActivity.class.getName(),null,false);
            try{
                runOnMainSync(()->previous.startActivity(destination));
                viewer=waitForMonitorWithTimeout(nextViewer,12000);
                check(viewer instanceof FileViewerActivity&&viewer!=previousViewer,"new viewer instance opened from the existing editor task");
            }finally{removeMonitor(nextViewer);}
        }
        openedActivities.add(viewer);
        await(()->onMain(()->field(viewer,"shown")!=null),"viewer pinned true WAV");
        ActivityMonitor monitor=addMonitor(PcmWavEditorActivity.class.getName(),null,false);
        try{
            check(onMain(()->click(viewer.getWindow().getDecorView(),"More file actions")),"real viewer file actions");
            await(()->onMain(()->node(viewerMenu(),"Edit PCM WAV",false)!=null),"typed PCM WAV viewer action");
            check(onMain(()->click(viewerMenu(),"Edit PCM WAV")),"real Edit PCM WAV action");
            editor=waitForMonitorWithTimeout(monitor,12000);
            check(editor instanceof PcmWavEditorActivity,"editor started through user-facing route");
            openedActivities.add(editor);
        }finally{removeMonitor(monitor);}
        await(()->enabled("Save trimmed copy"),"verified editor input");
    }
    private View viewerMenu(){
        Object menu=field(viewer,"previewActions");
        return menu==null?null:(View)field(menu,"card");
    }
    private String evidence(){
        return verifiedStages+"/4 independently verified private export stages; "
                +stockSaves+"/4 stock saves reached production byte readback; "
                +providerReadbacks+"/4 independent saved-provider readbacks. "
                +"Input route="+inputLeg+", exact row seen="+sawExactInput+", list scroll actions="+stockListScrolls
                +", edge repositions="+edgeRepositions+", primary root matched="+primaryRootMatched
                +", last input="+inputName+", owned fixture MIME="+inputMime+", activation="+textActivation
                +", return="+inputReturn+", compatible accepted="+compatibleResult+", mismatch rejected="+mismatchRejected+".";
    }
    private void chooseInput(String action,String exact,Uri knownFixture){
        inputLeg="Downloads";sawExactInput=false;inputName=exact;inputReturn="not attempted";textActivation="not attempted";
        inputMime="unavailable";
        try{inputMime=String.valueOf(app.getContentResolver().getType(knownFixture));}catch(RuntimeException ignored){}
        press(action);await(this::isPicker,"system input chooser");goFolder();
        if(!findInVerifiedFolder(exact,true)){
            check(isPicker(),"still in stock Files before alternate root");
            inputLeg="primary storage";
            navigatePrimary();
            check(findInVerifiedFolder(exact,true),"exact synthetic WAV activated in primary storage");
        }else check(true,"exact synthetic WAV activated in Downloads");
        inputReturn="stock picker closed to Anything; production callback not yet proven";
    }
    private String editorStatus(){
        return onMain(()->String.valueOf(((TextView)field(editor,"status")).getText()));
    }
    private void verifyStagedSecond(String exact,byte[] expected)throws Exception{
        PcmWavDocuments.Source source=onMain(()->(PcmWavDocuments.Source)field(editor,"second"));
        check(source!=null&&exact.equals(source.name)&&source.file.length()==expected.length
                        &&Arrays.equals(expected,Files.readAllBytes(source.file.toPath())),
                "real picker callback yielded exact named snapshot and byte-identical audio");
        inputReturn="production callback read exact synthetic WAV";
    }
    private static final class SavedOutput {
        final String name;final Uri uri;final byte[] bytes;
        SavedOutput(String name,Uri uri,byte[] bytes){this.name=name;this.uri=uri;this.bytes=bytes;}
    }
    private SavedOutput export(String action,String name,byte[] samples,int rate)throws Exception{
        press(action);await(this::isPicker,"system Save As launched for "+name);
        File stage=staged();
        checkWave(Files.readAllBytes(stage.toPath()),rate,samples,"verified stage "+name);
        verifiedStages++;
        goFolder();
        await(()->hasSaveName(name),"exact new filename in allowed folder; no collision confirmed");
        await(()->pickerClick("Save",true),"explicit stock Save action for "+name);
        await(()->showing("Saved and verified: "+name)&&!isPicker(),"production confirmed provider byte readback for "+name);
        stockSaves++;
        SavedOutput exact=independentSaved(name);
        check(exact!=null,"independent exact provider grant for "+name);
        checkWave(exact.bytes,rate,samples,"independent provider readback "+name);providerReadbacks++;
        return exact;
    }
    private File staged()throws Exception{
        File copy=onMain(()->(File)field(editor,"staged")),workspace=onMain(()->(File)field(editor,"workspace"));
        check(copy!=null&&workspace!=null&&workspace.getCanonicalFile().equals(copy.getCanonicalFile().getParentFile())&&copy.length()>43
                &&copy.length()<MAX_READ,"exact bounded private editor stage");
        return copy;
    }
    private Uri putFixture(String name,byte[] bytes)throws IOException{
        ContentResolver r=app.getContentResolver();
        ContentValues meta=new ContentValues();
        meta.put(MediaStore.Downloads.DISPLAY_NAME,name);meta.put(MediaStore.Downloads.RELATIVE_PATH,relative);
        meta.put(MediaStore.Downloads.MIME_TYPE,"audio/wav");meta.put(MediaStore.Downloads.IS_PENDING,1);
        Uri uri=r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,meta);
        if(uri==null)throw new IOException("Could not create owned synthetic Download fixture");
        fixtures.add(uri);
        try(OutputStream out=r.openOutputStream(uri,"wt")){
            if(out==null)throw new IOException("Could not open owned synthetic fixture");
            out.write(bytes);
        }
        meta.clear();meta.put(MediaStore.Downloads.IS_PENDING,0);
        check(r.update(uri,meta,null,null)==1,"published exact fixture "+name);
        try(Cursor row=r.query(uri,new String[]{MediaStore.Downloads.DISPLAY_NAME,MediaStore.Downloads.RELATIVE_PATH},null,null,null)){
            check(row!=null&&row.moveToFirst()&&name.equals(row.getString(0))&&relative.equals(row.getString(1)),"fixture belongs to exact random directory");
        }
        return uri;
    }
    private SavedOutput independentSaved(String name)throws Exception{
        List<Uri> candidates=new ArrayList<>();
        candidates.add(DocumentsContract.buildDocumentUri(EXT,"primary:"+relative+name));
        candidates.add(DocumentsContract.buildDocumentUri(DL,"raw:/storage/emulated/0/"+relative+name));
        ContentResolver r=app.getContentResolver();
        try(Cursor rows=r.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Downloads._ID},MediaStore.Downloads.RELATIVE_PATH+"=? AND "+MediaStore.Downloads.DISPLAY_NAME+"=?",
                new String[]{relative,name},null)){
            if(rows!=null&&rows.getCount()==1&&rows.moveToFirst()){
                long id=rows.getLong(0);
                candidates.add(DocumentsContract.buildDocumentUri(DL,"msf:"+id));
                candidates.add(DocumentsContract.buildDocumentUri(DL,Long.toString(id)));
            }
        }catch(SecurityException ignored){/* No broader access for diagnostics. */}
        for(Uri uri:candidates){
            if(app.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    !=PackageManager.PERMISSION_GRANTED)continue;
            try{
                byte[] bytes=read(uri);
                if(!saved.contains(uri))saved.add(uri);
                return new SavedOutput(name,uri,bytes);
            }catch(SecurityException|java.io.FileNotFoundException unavailable){/* Try next exact provider alias only. */}
        }
        return null;
    }
    private byte[] read(Uri uri)throws IOException{
        try(InputStream in=app.getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            if(in==null)throw new IOException("Granted WAV uri did not open");
            byte[] buffer=new byte[4096];
            for(int n;(n=in.read(buffer))!=-1;){
                if(n==0||out.size()+n>MAX_READ)throw new IOException("Unexpected oversized readback");
                out.write(buffer,0,n);
            }
            return out.toByteArray();
        }
    }
    private void goFolder(){
        if(folderLoaded())return;
        if(!pickerClick(folder,false)){
            openRoots();
            await(()->pickerClick("Downloads",false),"open stock Downloads location");
            await(()->pickerClick(folder,false),"open exact synthetic directory");
        }
        await(this::folderLoaded,"exact synthetic directory loaded");
    }
    private void openRoots(){
        await(()->pickerClick("Show roots",true)||pickerClick("Open navigation drawer",true)
                ||pickerClick("Show navigation drawer",true),"open system storage roots");
    }
    private boolean folderLoaded(){
        return visibleFolderBreadcrumb()||visibleInPicker(protectedName)&&visibleInPicker(wrongName);
    }
    private boolean visibleFolderBreadcrumb(){
        AccessibilityNodeInfo root=pickerRoot();if(root==null)return false;
        try{
            return visit(root,n->{
                String id=n.getViewIdResourceName();
                return n.isVisibleToUser()&&id!=null&&(id.contains("breadcrumb")||id.endsWith(":id/toolbar_title")||id.endsWith(":id/header_title"))
                        &&folder.contentEquals(String.valueOf(n.getText()));
            },null);
        }finally{root.recycle();}
    }
    private boolean visibleInPicker(String text){
        AccessibilityNodeInfo root=pickerRoot();if(root==null)return false;
        try{return visit(root,n->n.isVisibleToUser()&&text.contentEquals(String.valueOf(n.getText())),null);}
        finally{root.recycle();}
    }
    /** Only invoke after proving this run's random folder via path or run-unique sentinel rows. */
    private boolean findInVerifiedFolder(String exact,boolean select){
        if(!folderLoaded())return false;
        int repositions=0;
        for(int direction:new int[]{AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD}){
            for(int pages=0;pages<=6;pages++){
                if(!isPicker())return false;
                if(visibleInPicker(exact)){
                    if(!select)return true;
                    sawExactInput=true;
                    int edge=fixtureEdge(exact);
                    if(repositions<2&&edge!=0&&scrollDocumentList(edge)){
                        repositions++;edgeRepositions++;stockListScrolls++;
                        SystemClock.sleep(210);continue;
                    }
                    if(tapExactFixtureRow(exact)&&pickerReturned())return true;
                    if(isPicker()&&pickerClick(exact,false)&&pickerReturned())return true;
                }
                if(pages==6||!scrollDocumentList(direction))break;
                stockListScrolls++;
                SystemClock.sleep(210);
            }
        }
        return false;
    }
    private boolean pickerReturned(){
        long stop=SystemClock.uptimeMillis()+1300;
        do{
            AccessibilityNodeInfo root=automation.getRootInActiveWindow();
            if(root!=null)try{
                if(PACKAGE.contentEquals(String.valueOf(root.getPackageName())))return true;
            }finally{root.recycle();}
            SystemClock.sleep(70);
        }while(SystemClock.uptimeMillis()<stop);
        return false;
    }
    private static boolean isDocumentList(AccessibilityNodeInfo node){
        String id=node.getViewIdResourceName(),cls=String.valueOf(node.getClassName());
        return node.isVisibleToUser()&&((id!=null&&(id.endsWith(":id/dir_list")||id.endsWith(":id/list")))
                ||"androidx.recyclerview.widget.RecyclerView".equals(cls));
    }
    private boolean scrollDocumentList(int direction){
        AccessibilityNodeInfo root=pickerRoot();if(root==null)return false;
        try{return visit(root,n->isDocumentList(n)&&n.isScrollable(),n->n.performAction(direction));}
        finally{root.recycle();}
    }
    private Rect documentViewport(AccessibilityNodeInfo root){
        Rect result=new Rect(),window=new Rect();
        root.getBoundsInScreen(window);
        visit(root,PcmWavAcceptanceProbe::isDocumentList,n->{
            n.getBoundsInScreen(result);
            return !result.isEmpty();
        });
        if(!result.intersect(window)||result.width()<20||result.height()<20)return null;
        return result;
    }
    private static boolean isFixtureNode(AccessibilityNodeInfo n,String exact){
        return n.isVisibleToUser()&&n.isEnabled()&&exact.contentEquals(String.valueOf(n.getText()));
    }
    private int fixtureEdge(String exact){
        AccessibilityNodeInfo root=pickerRoot();if(root==null)return 0;
        try{
            Rect list=documentViewport(root),row=new Rect();
            if(list==null||!visit(root,n->isFixtureNode(n,exact),n->{n.getBoundsInScreen(row);return !row.isEmpty();}))return 0;
            int band=Math.min(96,Math.max(24,list.height()/12));
            if(row.bottom>list.bottom-band)return AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
            if(row.top<list.top+band)return AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
            return 0;
        }finally{root.recycle();}
    }
    private boolean tapExactFixtureRow(String exact){
        AccessibilityNodeInfo root=pickerRoot();if(root==null)return false;
        try{
            Rect list=documentViewport(root);
            if(list==null)return false;
            list.inset(4,8); // Do not inject into a clipped viewport edge or system bar.
            return visit(root,n->isFixtureNode(n,exact),n->{
                Rect row=new Rect();n.getBoundsInScreen(row);
                if(!row.intersect(list)||row.width()<8||row.height()<8)return false;
                textActivation=String.valueOf(n.getViewIdResourceName())+" "+String.valueOf(n.getClassName())+" "+row.flattenToString();
                boolean injected=tap(row);
                textActivation+=", touch injected="+injected;
                return injected;
            });
        }finally{root.recycle();}
    }
    private static MotionEvent touch(long downTime,int action,Rect visible){
        MotionEvent.PointerProperties finger=new MotionEvent.PointerProperties();
        finger.id=0;finger.toolType=MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords point=new MotionEvent.PointerCoords();
        point.x=visible.exactCenterX();point.y=visible.exactCenterY();point.size=1;
        point.pressure=action==MotionEvent.ACTION_UP?0:1;
        return MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),action,1,
                new MotionEvent.PointerProperties[]{finger},new MotionEvent.PointerCoords[]{point},
                0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
    }
    private boolean tap(Rect visible){
        long now=SystemClock.uptimeMillis();
        MotionEvent down=touch(now,MotionEvent.ACTION_DOWN,visible);
        try{
            if(!automation.injectInputEvent(down,true))return false;
        }finally{down.recycle();}
        MotionEvent up=touch(now,MotionEvent.ACTION_UP,visible);
        try{return automation.injectInputEvent(up,true);}
        finally{up.recycle();}
    }
    private boolean pickPrimaryDrawerRow(String volume){
        AccessibilityNodeInfo window=pickerRoot();if(window==null)return false;
        try{
            return visit(window,n->{
                String id=n.getViewIdResourceName();
                return n.isVisibleToUser()&&id!=null&&id.endsWith(":id/roots_list");
            },drawer->{
                Rect bounds=new Rect();drawer.getBoundsInScreen(bounds);
                return visit(drawer,n->{
                    String title=String.valueOf(n.getText()).trim();
                    return n.isVisibleToUser()&&n.isEnabled()&&(volume.equals(title)||Build.MODEL.equals(title)
                            ||"Android SDK built for x86_64".equals(title)||"Internal storage".equals(title));
                },row->{
                    if(clickNode(row))return true;
                    Rect visible=new Rect();row.getBoundsInScreen(visible);
                    return visible.intersect(bounds)&&visible.width()>=8&&visible.height()>=8&&tap(visible);
                });
            });
        }finally{window.recycle();}
    }
    private void navigatePrimary(){
        StorageManager manager=app.getSystemService(StorageManager.class);
        StorageVolume primary=manager==null?null:manager.getPrimaryStorageVolume();
        String volume=primary==null?null:primary.getDescription(app);
        check(primary!=null&&primary.isPrimary()&&primary.isEmulated()&&volume!=null&&!volume.trim().isEmpty(),
                "system primary emulated volume is identifiable");
        openRoots();
        // On the pinned image the primary device root is already present. Don't guess another
        // provider or change a preference if its exact known label isn't in the roots drawer.
        await(()->pickPrimaryDrawerRow(volume.trim()),"exact emulated primary root in stock Files drawer");
        primaryRootMatched=true;
        await(()->pickerClick("Download",false),"exact Download directory under primary storage");
        await(()->pickerClick(folder,false),"same minted primary-storage fixture directory");
        await(this::folderLoaded,"verified primary-storage fixture directory loaded");
    }
    private boolean hasSaveName(String name){
        return fileNameField(name,false);
    }
    private boolean setSaveName(String name){return fileNameField(name,true);}
    private boolean fileNameField(String name,boolean write){
        AccessibilityNodeInfo root=pickerRoot();if(root==null||!folderLoaded()){if(root!=null)root.recycle();return false;}
        try{return visit(root,n->n.isVisibleToUser()&&"android.widget.EditText".contentEquals(String.valueOf(n.getClassName())),n->{
            if(!write)return name.contentEquals(String.valueOf(n.getText()));
            Bundle input=new Bundle();input.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,name);
            return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,input);
        });}finally{root.recycle();}
    }
    private boolean isPicker(){AccessibilityNodeInfo root=pickerRoot();if(root==null)return false;root.recycle();return true;}
    private AccessibilityNodeInfo pickerRoot(){
        AccessibilityNodeInfo root=automation.getRootInActiveWindow();if(root==null)return null;
        String pkg=String.valueOf(root.getPackageName());
        if("com.android.documentsui".equals(pkg)||"com.google.android.documentsui".equals(pkg))return root;
        root.recycle();return null;
    }
    private boolean pickerClick(String label,boolean action){
        AccessibilityNodeInfo root=pickerRoot();if(root==null)return false;
        try{
            return visit(root,n->{
                String text=String.valueOf(n.getText()),desc=String.valueOf(n.getContentDescription());
                return n.isVisibleToUser()&&(action?(label.equalsIgnoreCase(text)||label.equalsIgnoreCase(desc)):label.equals(text));
            },PcmWavAcceptanceProbe::clickNode);
        }finally{root.recycle();}
    }
    private static boolean clickNode(AccessibilityNodeInfo node){
        if(node.isEnabled()&&node.isClickable()&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
        AccessibilityNodeInfo current=node.getParent();
        for(int hop=0;current!=null&&hop<3;hop++){
            AccessibilityNodeInfo next=null;
            try{
                if(current.isEnabled()&&current.isClickable()&&current.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
                if(hop<2)next=current.getParent();
            }finally{current.recycle();}
            current=next;
        }
        return false;
    }
    private interface NodeTest {boolean eval(AccessibilityNodeInfo node);}
    private static boolean visit(AccessibilityNodeInfo root,NodeTest match,NodeTest apply){
        if(match.eval(root)&&(apply==null||apply.eval(root)))return true;
        for(int i=0;i<root.getChildCount();i++){
            AccessibilityNodeInfo child=root.getChild(i);
            if(child==null)continue;
            try{if(visit(child,match,apply))return true;}finally{child.recycle();}
        }
        return false;
    }
    private void edit(String label,String value){
        check(onMain(()->{
            View candidate=node(editor.getWindow().getDecorView(),label,true);
            if(!(candidate instanceof EditText))return false;
            Bundle edit=new Bundle();edit.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value);
            return candidate.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_TEXT,edit)
                    &&value.contentEquals(((EditText)candidate).getText());
        }),"edit seconds through native input: "+label);
    }
    private void press(String caption){check(onMain(()->click(editor.getWindow().getDecorView(),caption)),"press native "+caption);}
    private boolean enabled(String caption){return onMain(()->{View v=node(editor.getWindow().getDecorView(),caption,false);return v instanceof Button&&v.isEnabled();});}
    private boolean showing(String caption){return editor!=null&&onMain(()->node(editor.getWindow().getDecorView(),caption,false)!=null);}
    private static boolean click(View root,String caption){
        View v=node(root,caption,false);
        return v!=null&&v.isEnabled()&&v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null);
    }
    private static View node(View root,String caption,boolean editOnly){
        if(root==null||root.getVisibility()!=View.VISIBLE)return null;
        if(editOnly?(root instanceof EditText&&caption.contentEquals(String.valueOf(root.getContentDescription())))
                :(caption.contentEquals(String.valueOf(root.getContentDescription()))
                    ||root instanceof TextView&&caption.contentEquals(((TextView)root).getText())))return root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;for(int i=0;i<group.getChildCount();i++){View v=node(group.getChildAt(i),caption,editOnly);if(v!=null)return v;}
        }
        return null;
    }
    private static Object field(Object o,String name){
        try{Field field=o.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(o);}
        catch(ReflectiveOperationException unavailable){throw new AssertionError(name,unavailable);}
    }
    private <T>T onMain(Supplier<T> action){
        AtomicReference<T> result=new AtomicReference<>();AtomicReference<Throwable> error=new AtomicReference<>();
        runOnMainSync(()->{try{result.set(action.get());}catch(Throwable e){error.set(e);}});
        if(error.get()!=null)throw new AssertionError("UI assertion failed",error.get());
        return result.get();
    }
    private void await(BooleanSupplier condition,String note){
        long end=SystemClock.uptimeMillis()+10000;
        do{if(condition.getAsBoolean()){assertions++;return;}SystemClock.sleep(100);}while(SystemClock.uptimeMillis()<end);
        throw new AssertionError("Timeout: "+note);
    }
    private void check(boolean pass,String note){if(!pass)throw new AssertionError(note);assertions++;}
    private void checkWave(byte[] actual,int hz,byte[] samples,String phase){
        check(actual.length==44+samples.length&&Arrays.equals(actual,wave(hz,samples)),
                phase+": exact RIFF chunk fields, "+(samples.length/2)+" ordered PCM frames, "+hz+" Hz");
    }
    private static byte[] slice(byte[] pcm,int from,int to){return Arrays.copyOfRange(pcm,from*2,to*2);}
    private static byte[] join(byte[] first,byte[] second){byte[] both=Arrays.copyOf(first,first.length+second.length);System.arraycopy(second,0,both,first.length,second.length);return both;}
    private static byte[] mixHalf(byte[] a,byte[] b){
        ByteBuffer out=ByteBuffer.allocate(Math.max(a.length,b.length)).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer one=ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN),two=ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        while(out.hasRemaining()){
            int sum=(one.hasRemaining()?one.getShort():0)+(two.hasRemaining()?two.getShort():0);
            out.putShort((short)(Integer.signum(sum)*((Math.abs(sum)+1)/2)));
        }
        return out.array();
    }
    private void convertToAac()throws Exception{
        step="explicit AAC conversion through stock Files";
        File waveFile=new File(privateFolder,"AAC input.wav");
        byte[] waveSource=wave(48000,pcm(48000,67));
        Files.write(waveFile.toPath(),waveSource,java.nio.file.StandardOpenOption.CREATE_NEW);
        openViewer(waveFile);
        press("Convert to AAC (M4A)");
        await(()->showing("AAC is compressed and lossy."),"native conversion disclosure");
        press("Prepare M4A copy");
        await(this::isPicker,"stock Save As launched for verified M4A");
        File aac=staged();
        byte[] expected=Files.readAllBytes(aac.toPath());
        verifyAac(aac);
        verifiedStages++;
        String name="AAC input.m4a";
        goFolder();
        await(()->hasSaveName(name),"exact typed audio/mp4 save filename");
        await(()->pickerClick("Save",true),"explicit stock Save action");
        await(()->showing("Saved and verified: "+name)&&!isPicker(),"production verified saved AAC");
        stockSaves++;
        SavedOutput reopened=independentSaved(name);
        check(reopened!=null&&Arrays.equals(reopened.bytes,expected),"independent provider readback matched encoded M4A bytes");
        providerReadbacks++;
        File independentlyOpened=new File(privateFolder,"verified-output.m4a");
        Files.write(independentlyOpened.toPath(),reopened.bytes,java.nio.file.StandardOpenOption.CREATE_NEW);
        verifyAac(independentlyOpened);
        check(Arrays.equals(waveSource,Files.readAllBytes(waveFile.toPath())),"WAV source remained byte-identical after lossy conversion");
    }
    private void verifyAac(File file)throws Exception{
        android.media.MediaExtractor reader=new android.media.MediaExtractor();
        try{
            reader.setDataSource(file.getPath());
            check(reader.getTrackCount()==1,"AAC output exposes just one audio track");
            android.media.MediaFormat format=reader.getTrackFormat(0);
            check(PcmAacEncoder.MIME.equals(format.getString(android.media.MediaFormat.KEY_MIME))
                    &&format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)==48000
                    &&format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)==1,"AAC track is 48 kHz mono");
        }finally{reader.release();}
        android.media.MediaPlayer player=new android.media.MediaPlayer();
        try{player.setDataSource(file.getPath());player.prepare();
            check(Math.abs(player.getDuration()-1000)<=150,"independent Android player opens the one-second converted audio");
        }finally{player.release();}
    }
    private static byte[] pcm(int frames,int seed){
        ByteBuffer b=ByteBuffer.allocate(frames*2).order(ByteOrder.LITTLE_ENDIAN);
        for(int n=0;n<frames;n++)b.putShort((short)(-1000+n*37+seed*401));
        return b.array();
    }
    private static byte[] wave(int hz,byte[] samples){
        ByteBuffer b=ByteBuffer.allocate(44+samples.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36+samples.length)
                .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short)1).putShort((short)1)
                .putInt(hz).putInt(hz*2).putShort((short)2).putShort((short)16)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(samples.length).put(samples);
        return b.array();
    }
}
