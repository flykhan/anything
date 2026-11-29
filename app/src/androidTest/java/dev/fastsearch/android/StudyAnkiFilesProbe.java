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
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import dev.fastsearch.core.StudySchedule;
import dev.fastsearch.core.StudyText;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Real Files -> Study preview -> confirmation on a fresh, separately named disposable guest. */
public final class StudyAnkiFilesProbe extends Instrumentation {
    private static final String COMPAT_LAB="com.callcraftstudio.anything.ankipackage.fresh";
    private String packageId,importChoice,explanation;
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String FILES_AOSP="com.android.documentsui",FILES_GOOGLE="com.google.android.documentsui";
    private static final String COMPAT_SHA="006328901fb181877b28b86f3082cd1ded81da9c237a2af2ecba409adeb404ac";
    private static final String MODERN_SHA="dc1c11e79a8a025650dd735aaad359b8d8e88f3ad31e201c119e00cd4e92dec7";
    private static final String NEW_BANGLA="বাংলা প্রশ্ন",BACK_BANGLA="বাংলা উত্তর";
    private static final int MAX_SOURCE=96*1024;
    private boolean optIn,approved,modernLab,contextProbe;
    private int checks,pickerLaunches,realReturns,commits;
    private String phase="guard",folder,relative,compatName,modernName,deckName;
    private String lastActivation="not attempted";
    private Context app;
    private Activity screen;
    private UiAutomation automation;
    private StudyStore store;
    private final List<Uri> ownedFixtures=new ArrayList<>();
    private String filesPackage;
    private long deckId,now;
    private StudyStore.Card reviewed;
    private List<String> reviewBaseline;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        optIn=args!=null&&"true".equals(args.getString("emulatorShared"));
        modernLab=args!=null&&"true".equals(args.getString("modernAnkiLab"));
        contextProbe=args!=null&&"true".equals(args.getString("testToolContext"));
        packageId=modernLab?StudyModernAnkiClient.LAB:COMPAT_LAB;
        importChoice=modernLab?"Anki Basic deck (.apkg)":"Compatible Anki deck (.apkg)";
        explanation=modernLab?"Import an Anki Basic deck":"Import a compatible Anki deck";
        start();
    }
    @Override public void onStart(){
        Bundle report=new Bundle();int outcome=Activity.RESULT_CANCELED;
        try{
            app=getTargetContext();
            require(optIn&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&IMAGE.equals(Build.FINGERPRINT)
                    &&("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE))
                    &&packageId.equals(BuildConfig.APPLICATION_ID)&&packageId.equals(app.getPackageName())
                    &&(packageId+".test").equals(getContext().getPackageName())
                    &&android.os.Process.myUid()==app.getApplicationInfo().uid,
                    "exact opted-in disposable Android image and isolated app/test package required");
            require(StudyModernAnkiClient.available(app)==modernLab,"expected isolated modern-reader availability; default build remains closed");
            require(!app.getDatabasePath(StudyStore.DB).exists(),"new isolated Study database required; test never resets an existing one");
            approved=true;
            phase="prepare synthetic data";
            automation=getUiAutomation();
            AccessibilityServiceInfo service=automation.getServiceInfo();
            service.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            automation.setServiceInfo(service);
            String token=UUID.randomUUID().toString().substring(0,14);
            folder="StudyPackage-"+token;relative="Download/"+folder+"/";
            compatName="Compatible-"+token+".apkg";modernName="Modern-"+token+".apkg";
            deckName="Package QA "+token;
            byte[] compat=read(getContext().getAssets().open("anki-package/official-compat.apkg"));
            byte[] modern=read(getContext().getAssets().open("anki-package/official-modern.apkg"));
            require(COMPAT_SHA.equals(sha(compat))&&MODERN_SHA.equals(sha(modern)),
                    "bundled fixtures match exact official Anki English/Bangla exports");
            Uri compatUri=stage(compatName,compat),modernUri=stage(modernName,modern);
            final String positiveName=modernLab?modernName:compatName;
            final String malformedName="Truncated-"+token+".apkg";
            final byte[] malformed=modernLab?truncateModernFrame(modern):null;
            final Uri malformedUri=modernLab?stage(malformedName,malformed):null;
            Intent picker=StudyFiles.pick(app,false,false);
            require(picker!=null&&picker.getComponent()!=null&&Intent.ACTION_OPEN_DOCUMENT.equals(picker.getAction())
                    &&picker.hasCategory(Intent.CATEGORY_OPENABLE)&&picker.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false),
                    "production local chooser intent resolves");
            filesPackage=picker.getComponent().getPackageName();
            require(FILES_AOSP.equals(filesPackage)||FILES_GOOGLE.equals(filesPackage),"exact stock Android DocumentsUI package");
            store=new StudyStore(app);now=System.currentTimeMillis();
            deckId=store.createDeck(deckName);
            StudyText.Card english=new StudyText.Card("English prompt","English answer");
            store.save(deckId,null,english,now);
            store.grade(store.cards(deckId,0).get(0),StudySchedule.Choice.GOOD,now);
            reviewed=store.cards(deckId,0).get(0);
            reviewBaseline=reviewRows();
            require(reviewed.rung>0&&reviewed.due>now&&reviewBaseline.size()==1,"destination contains actual reviewed duplicate");

            if(contextProbe){
                require(android.os.Environment.isExternalStorageManager(),"context QA requires explicit shared file manager access");
                phase="verify selected file context";
                String fixturePath=new java.io.File(android.os.Environment.getExternalStorageDirectory(),relative+positiveName).getAbsolutePath();
                require(StudyActivity.fromFile(app,fixturePath,null)==null,"Study context requires an exact identity");
                for(String disallowed:new String[]{".csv",".txt",".zip"}){
                    require(StudyActivity.fromFile(app,fixturePath+disallowed,"identity")==null,"ambiguous file type must not offer Study context");
                }
                ToolInputPicker.Selection exact=ToolInputPicker.capture(app,fixturePath,ToolInputPicker.Profile.ANKI_PACKAGE,null);
                Intent stale=StudyActivity.fromFile(app,fixturePath,exact.identity+":changed");
                require(stale!=null,"stale synthetic Anki requests checked at intake");
                screen=startActivitySync(stale.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                await(()->appText("This file changed. Choose it again.")&&!appText("Selected card file"),"changed context file not staged");
                runOnMainSync(screen::finish);waitForIdleSync();screen=null;
                Intent context=StudyActivity.fromFile(app,fixturePath,exact.identity);
                require(context!=null,"eligible Anki file has an internal Study entry");
                screen=startActivitySync(context.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                await(()->appText("Selected card file")&&appText(positiveName),"context stages the exact package before deck choice");
                verifyPreserved(false);
                await(()->appAction(deckName+"\n1 cards · 0 due",null),"choose destination deck for selected file");
                await(()->appText("Review selected cards")&&!appText("Import 1"),"context does not automatically preview or import");
                await(()->appAction("Review selected cards",null),"explicitly review context package");
                expectReview("2 records · 1 new · 1 exact duplicates skipped");
                await(()->appAction("Cancel","android:id/button2"),"cancel context package preview");
                verifyPreserved(false);
                runOnMainSync(screen::finish);waitForIdleSync();screen=null;
            }
            phase="open native Study deck";
            screen=startActivitySync(new Intent(app,StudyActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(()->appAction(deckName+"\n1 cards · 0 due",null),"open exact seeded deck from native list");
            await(()->appText("Import cards"),"real Study import button present");

            phase="cancel real Files";
            launchBuiltIn();
            await(()->appAction("Cancel",null),"cancel built-in Anki picker without importing");
            await(()->appText("No cards imported."),"built-in cancellation returned to Study");
            launch();
            require(inPackage(filesPackage),"stock Files foreground before cancellation");
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(()->inPackage(packageId)&&appText("No cards imported."),"Files cancellation returned to Study");
            verifyPreserved(false);

            phase="preview then cancel";
            launch();
            select(positiveName);
            expectReview("2 records · 1 new · 1 exact duplicates skipped");
            require(appText("Text only. New cards start fresh; Anki review history is not imported."),"limitations visible in native preview");
            require(appText("1. English prompt\nEnglish answer")
                    &&appText("2. "+NEW_BANGLA+"\n"+BACK_BANGLA),"both exact source cards visible, never placeholder");
            verifyPreserved(false);
            await(()->appAction("Cancel","android:id/button2"),"cancel the actual review dialog");
            await(()->appText("Canceled. No cards imported."),"Study explicitly confirms no write");
            verifyPreserved(false);

            phase="select and commit";
            launch();
            select(positiveName);
            expectReview("2 records · 1 new · 1 exact duplicates skipped");
            await(()->appAction("Import 1","android:id/button1"),"explicitly confirm one new card through native dialog");
            await(()->appText("1 added · 1 duplicates skipped.")&&appText(NEW_BANGLA),"production commit success and native list refresh");
            commits++;
            verifyPreserved(true);

            phase="repeat import";
            launch();
            select(positiveName);
            expectReview("2 records · 0 new · 2 exact duplicates skipped");
            await(()->appAction("Done","android:id/button1"),"duplicate-only preview closes without a commit");
            await(()->appText("No new cards. Existing cards stayed unchanged."),"deduplication reported by Study after complete reimport");
            verifyPreserved(true);

            if(modernLab){
                phase="compatible counterpart dedupes after modern commit";
                launch();select(compatName);
                expectReview("2 records · 0 new · 2 exact duplicates skipped");
                await(()->appAction("Done","android:id/button1"),"cross-format duplicates add nothing");
                verifyPreserved(true);
                phase="valid ZIP with a truncated modern Zstandard member";
                launch();select(malformedName);
                await(()->appText("Study could not read this modern Anki package. Try one plain Basic deck without media. No cards were imported."),
                        "isolated decoder rejects a corrupt modern member");
                require(!appText("Review import · "+deckName),"damaged compressed source cannot authorize preview or transaction");
                verifyPreserved(true);
            }else{
                phase="modern package rejected";
                launch();select(modernName);
                await(()->appText("Modern Anki packages are not supported here. In Anki, export with Support older Anki versions enabled, or choose Anki text export."),
                        "real callback rejects official modern format without fallback");
                require(!appText("Review import · "+deckName),"modern placeholder never enters a review dialog");
                verifyPreserved(true);
            }
            phase="source readback and fresh database reopen";
            require(Arrays.equals(compat,read(app.getContentResolver().openInputStream(compatUri)))
                            &&Arrays.equals(modern,read(app.getContentResolver().openInputStream(modernUri))),
                    "independently reopened original MediaStore fixture bytes are unchanged");
            if(modernLab)require(Arrays.equals(malformed,read(app.getContentResolver().openInputStream(malformedUri))),
                    "malformed source also remains untouched");
            require(pickerLaunches==(modernLab?6:5)&&realReturns==(modernLab?5:4)&&commits==1,"exact real picker/callback/commit count");
            store.close();store=new StudyStore(app);
            verifyPreserved(true);
            require(noPendingPackageSnapshot(),"no private Anki package snapshot left behind");
            outcome=Activity.RESULT_OK;
            report.putBoolean("isolatedModernLab",modernLab);
            report.putString("stream","PASS "+checks+" Study APKG stock Files assertions; "
                    +pickerLaunches+" real picker launches, "+realReturns+" exact selected files returned, "
                    +commits+" explicit import; existing review preserved and both fixtures unchanged.\n");
        }catch(Throwable error){
            StringWriter trace=new StringWriter();error.printStackTrace(new PrintWriter(trace));
            report.putString("stream","FAIL after "+checks+" Study APKG checks, phase="+phase
                    +", picker launches="+pickerLaunches+", returns="+realReturns+", commits="+commits
                    +", activation="+lastActivation+".\n"+trace);
        }finally{
            if(approved){
                if(screen!=null)try{runOnMainSync(screen::finish);}catch(RuntimeException ignored){}
                if(store!=null)store.close();
                ContentResolver resolver=app.getContentResolver();
                for(Uri uri:ownedFixtures)try{resolver.delete(uri,null,null);}catch(RuntimeException ignored){}
            }
        }
        finish(outcome,report);
    }
    private static byte[] truncateModernFrame(byte[] owned)throws IOException{
        // Only called on the exact SHA-pinned bundled synthetic fixture. The outer ZIP keeps a
        // valid length and CRC, so the actual parser must refuse the truncated Zstandard frame.
        ByteArrayOutputStream staged=new ByteArrayOutputStream();
        boolean truncated=false;
        try(java.util.zip.ZipInputStream original=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(owned));
            java.util.zip.ZipOutputStream repacked=new java.util.zip.ZipOutputStream(staged)){
            for(java.util.zip.ZipEntry e;(e=original.getNextEntry())!=null;){
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                byte[] piece=new byte[8192];
                for(int n;(n=original.read(piece))>=0;){
                    if(n==0||data.size()+n>MAX_SOURCE)throw new IOException("Anki fixture size");
                    data.write(piece,0,n);
                }
                byte[] member=data.toByteArray();
                if("collection.anki21b".equals(e.getName())){
                    if(member.length<10||truncated)throw new IOException("Missing exact modern fixture");
                    member=Arrays.copyOf(member,member.length-1);truncated=true;
                }
                java.util.zip.ZipEntry record=new java.util.zip.ZipEntry(e.getName());
                java.util.zip.CRC32 crc=new java.util.zip.CRC32();crc.update(member);
                record.setMethod(java.util.zip.ZipEntry.STORED);record.setSize(member.length);
                record.setCompressedSize(member.length);record.setCrc(crc.getValue());
                repacked.putNextEntry(record);repacked.write(member);repacked.closeEntry();
            }
        }
        if(!truncated||staged.size()>MAX_SOURCE)throw new IOException("Could not construct the synthetic rejected fixture");
        return staged.toByteArray();
    }
    private boolean noPendingPackageSnapshot(){
        String[] entries=app.getCacheDir().list((dir,name)->name.startsWith("anki-")&&name.endsWith(".tmp"));
        return entries!=null&&entries.length==0;
    }
    private List<String> reviewRows(){
        List<String> rows=new ArrayList<>();
        try(Cursor c=store.getReadableDatabase().rawQuery("SELECT id,card,event_time,rating,schedule_ver,rung_before,due_before,rung_after,due_after"
                +" FROM reviews WHERE card IN (SELECT id FROM cards WHERE deck=?) ORDER BY id",new String[]{Long.toString(deckId)})){
            while(c.moveToNext()){
                StringBuilder exact=new StringBuilder();
                for(int i=0;i<c.getColumnCount();i++)exact.append('|').append(c.getString(i));
                rows.add(exact.toString());
            }
        }
        return rows;
    }
    private void verifyPreserved(boolean imported)throws IOException{
        List<StudyStore.Card> rows=store.cards(deckId,0);
        require(rows.size()==(imported?2:1),"persisted card count matches explicit import state");
        StudyStore.Card unchanged=rows.get(0);
        require(unchanged.id==reviewed.id&&unchanged.deck==reviewed.deck&&unchanged.due==reviewed.due
                &&unchanged.rung==reviewed.rung&&unchanged.revision==reviewed.revision&&unchanged.text.equals(reviewed.text),
                "existing card identity, exact text, revision and review schedule preserved");
        require(reviewBaseline.equals(reviewRows()),"existing review event bytes unchanged, source reviews not copied");
        if(imported){
            StudyStore.Card added=rows.get(1);
            require(added.deck==deckId&&added.text.equals(new StudyText.Card(NEW_BANGLA,BACK_BANGLA))
                    &&added.rung==0&&added.revision==0&&added.due>=now,"exact Bengali card with fresh Study schedule");
        }
    }
    private void expectReview(String counts){
        await(()->appText("Review import · "+deckName)&&appText(counts),"expected actual preview counts: "+counts);
    }
    private void launchBuiltIn(){
        await(()->appAction("Import cards",null),"open Study file choices");
        await(()->appText("Import cards into "+deckName)&&appAction(importChoice,null),"choose Anki file profile");
        await(()->appText(explanation)&&appAction("Choose .apkg","android:id/button1"),"open built-in Anki package picker");
        await(()->appText("Choose Anki package")&&appText("Use file"),"built-in picker uses the Anki package filter");
    }
    private void launch(){
        lastActivation="not attempted";
        await(()->appAction("Import cards",null),"open Study picker menu");
        await(()->appText("Import cards into "+deckName)&&appAction(importChoice,null),"choose real APKG path");
        await(()->appText(explanation)&&appAction("Android Files","android:id/button3"),"confirm explanation then open local picker");
        await(()->inPackage(filesPackage),"stock Files foreground");
        pickerLaunches++;
    }
    private Uri stage(String name,byte[] data)throws IOException{
        ContentResolver r=app.getContentResolver();
        ContentValues values=new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME,name);values.put(MediaStore.Downloads.RELATIVE_PATH,relative);
        values.put(MediaStore.Downloads.MIME_TYPE,"application/octet-stream");values.put(MediaStore.Downloads.IS_PENDING,1);
        Uri id=r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        if(id==null)throw new IOException("Could not stage a unique synthetic Download.");
        ownedFixtures.add(id);
        try(OutputStream out=r.openOutputStream(id,"wt")){
            if(out==null)throw new IOException("Could not open the synthetic Download.");
            out.write(data);
        }
        values.clear();values.put(MediaStore.Downloads.IS_PENDING,0);
        require(r.update(id,values,null,null)==1,"published one app-owned synthetic fixture row");
        try(Cursor row=r.query(id,new String[]{MediaStore.Downloads.DISPLAY_NAME,MediaStore.Downloads.RELATIVE_PATH},null,null,null)){
            require(row!=null&&row.getCount()==1&&row.moveToFirst()&&name.equals(row.getString(0))&&relative.equals(row.getString(1)),
                    "only exact minted fixture name and folder are eligible");
        }
        require(Arrays.equals(data,read(r.openInputStream(id))),"app-owned synthetic fixture byte readback before use");
        return id;
    }
    private void select(String name){
        boolean downloadsReady=folderLoaded()||goFolder(false);
        if(!downloadsReady||!visitSelected(name)){
            require(inPackage(filesPackage),"fallback only from stock Files");
            require(goFolder(true),"verified fixture folder reachable through primary storage");
            require(visitSelected(name),"found and activated exact verified file in primary storage");
        }else require(true,"activated exact verified file in Downloads");
        realReturns++;
    }
    private boolean visitSelected(String name){
        if(!folderLoaded())return false;
        for(int dir:new int[]{AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD}){
            for(int scans=0;scans<=4;scans++){
                if(!inPackage(filesPackage))return inPackage(packageId);
                if(stockText(name)){
                    boolean tapped=tapFileTitle(name);
                    if(tapped&&eventuallyReturned())return true;
                    // A populated node must still match the exact title and enclosing verified folder
                    // before attempting a stock row accessibility click.
                    if(folderLoaded()&&stockAction(name,false)&&eventuallyReturned())return true;
                }
                if(scans==4||!scroll(dir))break;
                SystemClock.sleep(220);
            }
        }
        return false;
    }
    private boolean eventuallyReturned(){
        long stop=SystemClock.uptimeMillis()+1600;
        do{
            if(inPackage(packageId))return true;
            SystemClock.sleep(60);
        }while(SystemClock.uptimeMillis()<stop);
        return false;
    }
    private boolean goFolder(boolean primary){
        if(!primary&&folderLoaded())return true;
        if(!primary&&stockAction(folder,false))return within(this::folderLoaded,3600);
        if(!within(()->rootsVisible()||stockAction("Show roots",true)||stockAction("Open navigation drawer",true)
                ||stockAction("Show navigation drawer",true),4200))return false;
        if(primary){
            StorageManager manager=app.getSystemService(StorageManager.class);
            StorageVolume volume=manager==null?null:manager.getPrimaryStorageVolume();
            require(volume!=null&&volume.isEmulated()&&volume.isPrimary(),"exact primary emulated root known");
            String label=volume.getDescription(app);
            if(!within(()->primaryRoot(label),6200)||!within(()->stockAction("Download",false),6200))return false;
        }else if(!within(()->stockAction("Downloads",false),6000))return false;
        return within(()->stockAction(folder,false),6000)&&within(this::folderLoaded,3800);
    }
    private boolean rootsVisible(){
        return scoped(filesPackage,n->visible(n)&&id(n).endsWith(":id/roots_list"),null);
    }
    private boolean primaryRoot(String label){
        return scoped(filesPackage,n->visible(n)&&id(n).endsWith(":id/roots_list"),drawer->{
            Rect bound=new Rect();drawer.getBoundsInScreen(bound);
            return walk(drawer,n->visible(n)&&n.isEnabled()&&(text(n).equals(label)||text(n).equals(Build.MODEL)
                    ||text(n).equals("Android SDK built for x86_64")||text(n).equals("Internal storage")),n->{
                if(click(n))return true;
                Rect row=new Rect();n.getBoundsInScreen(row);
                return row.intersect(bound)&&row.width()>=8&&row.height()>=8&&tap(row);
            });
        });
    }
    private boolean folderLoaded(){
        return scoped(filesPackage,n->visible(n)&&text(n).equals(folder)
                &&(id(n).contains("breadcrumb")||id(n).endsWith(":id/toolbar_title")||id(n).endsWith(":id/header_title")),null)
                ||stockText(compatName)&&stockText(modernName);
    }
    private boolean stockText(String label){
        return scoped(filesPackage,n->visible(n)&&text(n).equals(label),null);
    }
    private boolean stockAction(String label,boolean alsoDescription){
        return scoped(filesPackage,n->visible(n)&&(text(n).equals(label)
                ||alsoDescription&&label.equalsIgnoreCase(String.valueOf(n.getContentDescription()))),StudyAnkiFilesProbe::click);
    }
    private boolean appText(String label){return scoped(packageId,n->visible(n)&&text(n).equals(label),null);}
    private boolean appAction(String label,String expectedId){
        return scoped(packageId,n->visible(n)&&n.isEnabled()&&text(n).equalsIgnoreCase(label)
                &&(expectedId==null||id(n).equals(expectedId)),StudyAnkiFilesProbe::click);
    }
    private boolean tapFileTitle(String name){
        return scoped(filesPackage,StudyAnkiFilesProbe::documentList,list->{
            Rect bounds=new Rect();list.getBoundsInScreen(bounds);bounds.inset(4,8);
            return walk(list,n->visible(n)&&n.isEnabled()&&text(n).equals(name),node->{
                Rect title=new Rect();node.getBoundsInScreen(title);
                if(!title.intersect(bounds)||title.width()<8||title.height()<8)return false;
                lastActivation=id(node)+" "+title.flattenToString();
                return tap(title);
            });
        });
    }
    private static boolean documentList(AccessibilityNodeInfo n){
        return visible(n)&&(id(n).endsWith(":id/dir_list")||id(n).endsWith(":id/list")
                ||"androidx.recyclerview.widget.RecyclerView".equals(String.valueOf(n.getClassName())));
    }
    private boolean scroll(int action){return scoped(filesPackage,n->documentList(n)&&n.isScrollable(),n->n.performAction(action));}
    private boolean tap(Rect hit){
        long now=SystemClock.uptimeMillis();
        MotionEvent.PointerProperties finger=new MotionEvent.PointerProperties();
        finger.id=0;finger.toolType=MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords point=new MotionEvent.PointerCoords();
        point.x=hit.exactCenterX();point.y=hit.exactCenterY();point.size=1;
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            point.pressure=action==MotionEvent.ACTION_DOWN?1:0;
            MotionEvent event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,1,
                    new MotionEvent.PointerProperties[]{finger},new MotionEvent.PointerCoords[]{point},
                    0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
            try{if(!automation.injectInputEvent(event,true))return false;}finally{event.recycle();}
        }
        return true;
    }
    private boolean inPackage(String expected){return scoped(expected,n->true,null);}
    private boolean scoped(String pkg,Node match,Node apply){
        AccessibilityNodeInfo root=automation.getRootInActiveWindow();
        if(root==null)return false;
        try{return pkg.equals(String.valueOf(root.getPackageName()))&&walk(root,match,apply);}
        finally{root.recycle();}
    }
    private interface Node{boolean test(AccessibilityNodeInfo n);}
    private static boolean walk(AccessibilityNodeInfo n,Node match,Node apply){
        if(match.test(n)&&(apply==null||apply.test(n)))return true;
        for(int i=0;i<n.getChildCount();i++){
            AccessibilityNodeInfo child=n.getChild(i);
            if(child==null)continue;
            try{if(walk(child,match,apply))return true;}finally{child.recycle();}
        }
        return false;
    }
    private static boolean click(AccessibilityNodeInfo n){
        if(n.isEnabled()&&n.isClickable()&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
        AccessibilityNodeInfo parent=n.getParent();
        for(int i=0;parent!=null&&i<3;i++){
            AccessibilityNodeInfo next=null;
            try{
                if(parent.isEnabled()&&parent.isClickable()&&parent.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
                if(i<2)next=parent.getParent();
            }finally{parent.recycle();}
            parent=next;
        }
        return false;
    }
    private static boolean visible(AccessibilityNodeInfo n){return n.isVisibleToUser();}
    private static String id(AccessibilityNodeInfo n){return String.valueOf(n.getViewIdResourceName());}
    private static String text(AccessibilityNodeInfo n){return String.valueOf(n.getText());}
    private void await(BooleanSupplier ready,String label){require(within(ready,11000),label);}
    private static boolean within(BooleanSupplier ready,long millis){
        long end=SystemClock.uptimeMillis()+millis;
        do{
            if(ready.getAsBoolean())return true;
            SystemClock.sleep(85);
        }while(SystemClock.uptimeMillis()<end);
        return false;
    }
    private void require(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
    private static byte[] read(InputStream input)throws IOException{
        if(input==null)throw new IOException("Synthetic source unavailable.");
        try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];
            for(int n;(n=in.read(buffer))>=0;){
                if(n==0||out.size()+n>MAX_SOURCE)throw new IOException("Oversized or truncated synthetic source.");
                out.write(buffer,0,n);
            }
            return out.toByteArray();
        }
    }
    private static String sha(byte[] bytes)throws Exception{
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder value=new StringBuilder(64);
        for(byte b:hash){value.append(Character.forDigit((b>>4)&15,16));value.append(Character.forDigit(b&15,16));}
        return value.toString();
    }
}
