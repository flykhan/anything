package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import dev.fastsearch.core.FileEntry;

/** Tests the real scanner UI and routes; restricted to an explicit synthetic Android 15 guest fixture. */
public final class ToolInputPickerProbe extends Instrumentation {
    private static final String PACKAGE="com.callcraftstudio.anything.scannerpicker.fresh";
    private static final String FINGERPRINT="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private final AtomicInteger externalOpens=new AtomicInteger(), internalOpens=new AtomicInteger();
    private String fixture;
    private boolean confirmed,homeSearch;
    private volatile boolean scopedAndroidFiles;
    private int checks;
    private UiAutomation ui;
    private Activity scanner;
    private MainActivity files;
    private FileIndex bounded;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);confirmed=args!=null&&"disposable-scanner-picker".equals(args.getString("guard"));
        fixture=args==null?null:args.getString("fixture");
        homeSearch=args!=null&&"true".equals(args.getString("homeSearch"));start();
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;
        Context app=getTargetContext();
        ActivityMonitor monitor=null, scannerMonitor=null;
        File cacheFolder=null;
        try{
            check(confirmed&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&FINGERPRINT.equals(Build.FINGERPRINT)
                    &&"ranchu".equals(Build.HARDWARE)&&PACKAGE.equals(app.getPackageName())
                    &&(PACKAGE+".test").equals(getContext().getPackageName())&&android.os.Process.myUid()>0
                    &&android.os.Process.myUid()==app.getApplicationInfo().uid
                    &&fixture!=null&&fixture.matches("anything-scanner-qa-[0-9a-f]{16}"),"exact disposable app and fixture");
            File folder=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),fixture).getCanonicalFile();
            File jpeg=new File(folder,"page-red.jpg"),png=new File(folder,"page-blue.png"),broken=new File(folder,"broken.png");
            for(File file:new File[]{jpeg,png,broken,new File(folder,"not-a-page.txt")})check(file.isFile(),"expected fixture "+file.getName());
            byte[] originalJpg=Files.readAllBytes(jpeg.toPath()),originalPng=Files.readAllBytes(png.toPath());
            check(ToolInputPicker.Profile.JPEG_PNG.matches("A.JPG")&&!ToolInputPicker.Profile.JPEG_PNG.matches(".png")
                    &&!ToolInputPicker.Profile.JPEG_PNG.matches("a.gif")&&ToolInputPicker.Profile.ANKI_PACKAGE.matches("a.apkg")
                    &&!ToolInputPicker.Profile.PDF.matches("a.pdf.exe"),"strict lowercase-folded file profiles");
            reject(()->ToolInputPicker.capture(app,"/data/local/tmp/unrelated.png",ToolInputPicker.Profile.JPEG_PNG,null));
            reject(()->ToolInputPicker.capture(app,new File(folder,"../bad.png").getPath(),ToolInputPicker.Profile.JPEG_PNG,null));
            reject(()->ToolInputPicker.capture(app,jpeg.getPath(),ToolInputPicker.Profile.JPEG_PNG,"0:0:0:0:0"));
            monitor=new ActivityMonitor(){
                @Override public ActivityResult onStartActivity(Intent intent){
                    if(Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction())){
                        externalOpens.incrementAndGet();
                        if(homeSearch){
                            String target=intent.getComponent()==null?"":intent.getComponent().getPackageName();
                            scopedAndroidFiles=(target.equals("com.android.documentsui")||target.equals("com.google.android.documentsui"))
                                    &&intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false)&&intent.hasCategory(Intent.CATEGORY_OPENABLE)
                                    &&intent.getData()==null&&intent.getClipData()==null;
                            return new ActivityResult(Activity.RESULT_CANCELED,null);
                        }
                    }
                    if(intent.getComponent()!=null&&ToolInputPicker.class.getName().equals(intent.getComponent().getClassName()))
                        internalOpens.incrementAndGet();
                    return null;
                }
            }; addMonitor(monitor);
            scannerMonitor=addMonitor(DocumentScanActivity.class.getName(),null,false);
            ui=getUiAutomation();
            String id="IndexProbeScanner"+Long.toHexString(SystemClock.elapsedRealtimeNanos());
            cacheFolder=new File(app.getCacheDir(),"IndexProbe-"+id);
            check(cacheFolder.mkdir(),"owned empty test index folder");
            bounded=FileIndex.forProbe(app,cacheFolder,id);
            runOnMainSync(()->MainActivity.setProbeIndex(bounded));
            files=(MainActivity)startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("permissionProbe",true));
            await("open sidebar",()->click("Open sidebar",false));
            await("Anything tools",()->click("Anything tools",false));
            await("Scan documents",()->click("Scan documents. Capture or import pages and save a PDF copy.",false));
            scanner=scannerMonitor.waitForActivityWithTimeout(16_000);
            check(scanner!=null,"real scanner tool entered from Anything sidebar");
            await("empty scanner",()->has("0 of "+ScanDocuments.MAX_PAGES+" pages")&&has("Take a photo or choose images to make a PDF."));
            await("default import action",()->click("Import images",false));
            await("in-app chooser and Download fixture",()->has("Choose JPEG or PNG")&&has(fixture));
            check(internalOpens.get()==1&&externalOpens.get()==0,"default picker requests no external OPEN_DOCUMENT");
            await("synthetic folder",()->click(fixture,false));
            if(homeSearch){
                verifyHomeSearch(folder);
                out.putString("stream","PASS "+checks+" scanner picker search, identity-order, and trusted handoff checks\n");
                result=Activity.RESULT_OK;
            }else{
                await("two compatible images",()->has("page-red.jpg")&&has("page-blue.png"));
                check(!has("not-a-page.txt"),"non-image input omitted");
                await("pick red page",()->click("page-red.jpg",false));await("one selected",()->has("Use 1 file"));
                await("pick blue page",()->click("page-blue.png",false));await("two selected",()->has("Use 2 files"));
                await("pick invalid input disguised by name",()->click("broken.png",false));
                await("use the three selected files",()->click("Use 3 files",false));
                await("invalid file skipped and two pages present",()->has("2 of "+ScanDocuments.MAX_PAGES+" pages")
                        &&has("2 pages added. 1 skipped: changed, unreadable, or not a supported JPEG or PNG."));
                await("import again",()->click("Import images",false));
                await("last location reused",()->has("Choose JPEG or PNG")&&has("page-blue.png"));
                await("cancel follow-up import",()->click("Cancel",false));
                await("old draft retained",()->has("No images added. The draft is unchanged.")&&has("2 of "+ScanDocuments.MAX_PAGES+" pages"));
                check(externalOpens.get()==0,"no Android Files hop after two native picker entries");
                runOnMainSync(scanner::finish);
                await("return to original Anything Files screen",()->has("Open sidebar"));
                openFileContext(jpeg);
                await("tap newly connected action from actual context UI",()->click("Scan to PDF",true));
                scanner=scannerMonitor.waitForActivityWithTimeout(16_000);
                check(scanner!=null,"file context really launched scanner");
                await("exactly one image loaded",()->has("1 of "+ScanDocuments.MAX_PAGES+" pages")&&has("1 page added."));
                check(Arrays.equals(originalJpg,Files.readAllBytes(jpeg.toPath()))
                        &&Arrays.equals(originalPng,Files.readAllBytes(png.toPath())),"originals unchanged byte-for-byte");
                out.putString("stream","PASS "+checks+" in-app scanner picker and file context checks\n");result=Activity.RESULT_OK;
            }
        }catch(Throwable error){
            java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));
            out.putString("stream","FAIL after "+checks+" scanner picker checks\n"+trace);
        }finally{
            if(monitor!=null)removeMonitor(monitor);if(scannerMonitor!=null)removeMonitor(scannerMonitor);
            runOnMainSync(()->{if(scanner!=null)scanner.finish();if(files!=null)files.finishAndRemoveTask();MainActivity.setProbeIndex(null);});
            if(bounded!=null)bounded.shutdown();
            if(cacheFolder!=null)cacheFolder.delete();
        }
        finish(result,out);
    }
    @SuppressWarnings("unchecked")
    private void verifyHomeSearch(File folder)throws Exception{
        File one=new File(folder,"Alpha/same-page.png"),two=new File(folder,"Beta/same-page.png"),
                pdf=new File(folder,"Alpha/same-page.pdf");
        check(one.isFile()&&two.isFile()&&pdf.isFile(),"two same-named local photos and incompatible PDF");
        byte[] alpha=Files.readAllBytes(one.toPath()),beta=Files.readAllBytes(two.toPath());
        check(!Arrays.equals(alpha,beta),"same display names have different source bytes");
        await("local folder scope",()->has("Search scope: this folder"));
        await("all accessible shared storage scope",()->click("Search scope: this folder",false)
                ||has("Search scope: all accessible shared storage"));
        await("home query parser applied",()->setSearch(ui.getRootInActiveWindow(),"same-page ext:png"));
        String prefix="same-page.png, Internal storage / Download/"+fixture;
        await("same name distinguished by Alpha path",()->has(prefix+"/Alpha"));
        await("same name distinguished by Beta path",()->has(prefix+"/Beta"));
        check(!has("same-page.pdf"),"PDF excluded by scanner input profile");
        await("select Alpha",()->click(prefix+"/Alpha",false));await("first selection",()->has("Use 1 file"));
        await("open sort menu",()->click("Sort: Name A–Z",false));
        await("sort by timestamp",()->click("Modified newest",false));
        await("kept Alpha while changing sort",()->has("Use 1 file")&&has(prefix+"/Beta"));
        await("select distinct Beta",()->click(prefix+"/Beta",false));
        await("two selected",()->has("Use 2 files"));
        await("return to this folder while keeping rest of selection",
                ()->click("Search scope: all accessible shared storage",false)||has("Search scope: this folder"));
        await("filter menu",()->click("Search filters",false));
        await("file type action",()->click("Compatible file type",false));
        await("apply PNG filter",()->click("PNG",false));
        await("both selected through scope, sort and filter",()->has("Use 2 files")&&has("Search filters: PNG"));
        await("confirm both picked identities",()->click("Use 2 files",false));
        await("actual Scanner loaded both selected files",()->has("2 of "+ScanDocuments.MAX_PAGES+" pages")&&has("2 pages added."));
        java.lang.reflect.Field source=DocumentScanActivity.class.getDeclaredField("pages");source.setAccessible(true);
        java.util.List<ScanPdf.Page> pages=new java.util.ArrayList<>();
        runOnMainSync(()->{
            try{pages.addAll((java.util.List<ScanPdf.Page>)source.get(scanner));}
            catch(IllegalAccessException trouble){throw new AssertionError(trouble);}
        });
        check(pages.size()==2&&Arrays.equals(alpha,Files.readAllBytes(pages.get(0).source.toPath()))
                &&Arrays.equals(beta,Files.readAllBytes(pages.get(1).source.toPath())),"both verified identities transferred in tap order, not sorted order");
        await("return to picker",()->click("Import images",false));
        await("missing query",()->setSearch(ui.getRootInActiveWindow(),"unmatched-synthetic-qa-7812.png"));
        await("fallback remains reachable with zero related files",()->has("Choose from Android Files")
                &&has("No matching files. If a file is missing, choose it from Android Files below."));
        await("tap accessible trusted fallback",()->click("Choose from Android Files",false));
        await("Android Files request scoped and chooser cancellation preserved the draft",
                ()->scopedAndroidFiles&&externalOpens.get()==1&&has("2 of "+ScanDocuments.MAX_PAGES+" pages"));
        check(Arrays.equals(alpha,Files.readAllBytes(one.toPath()))
                &&Arrays.equals(beta,Files.readAllBytes(two.toPath())),"both original images unchanged");
    }
    private boolean setSearch(AccessibilityNodeInfo node,String words){
        if(node==null)return false;
        if(PACKAGE.contentEquals(node.getPackageName()==null?"":node.getPackageName())
                &&"android.widget.EditText".contentEquals(node.getClassName()==null?"":node.getClassName())&&node.isVisibleToUser()){
            Bundle input=new Bundle();input.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,words);
            if(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,input))return true;
        }
        for(int i=0;i<node.getChildCount();i++)if(setSearch(node.getChild(i),words))return true;
        return false;
    }
    private void openFileContext(File file)throws Exception{
        java.lang.reflect.Method create=MainActivity.class.getDeclaredMethod("fileTarget",View.class,FileEntry.class);
        create.setAccessible(true);
        java.lang.reflect.Field actions=MainActivity.class.getDeclaredField("itemActions");actions.setAccessible(true);
        FileEntry entry=new FileEntry(file.getCanonicalPath(),false,file.length(),file.lastModified());
        runOnMainSync(()->{
            try{
                FileHoldActions.Target target=(FileHoldActions.Target)create.invoke(files,files.findViewById(R.id.browse_locations),entry);
                ((FileHoldActions)actions.get(files)).begin(target);
            }catch(ReflectiveOperationException problem){throw new AssertionError(problem);}
        });
    }
    private interface Checked{void run()throws Exception;}
    private void reject(Checked request)throws Exception{
        try{request.run();}catch(IOException refused){checks++;return;}throw new AssertionError("unexpected capture");
    }
    private void check(boolean pass,String why){if(!pass)throw new AssertionError(why);checks++;}
    private void await(String target,BooleanSupplier retry){
        long end=SystemClock.uptimeMillis()+16_000;
        do{if(retry.getAsBoolean()){checks++;return;}SystemClock.sleep(100);}while(SystemClock.uptimeMillis()<end);
        throw new AssertionError("Timed out: "+target);
    }
    private boolean has(String exact){return find(ui.getRootInActiveWindow(),exact,n->true);}
    private boolean click(String exact,boolean scroll){
        if(find(ui.getRootInActiveWindow(),exact,n->{
            for(int i=0;n!=null&&i<4;i++,n=n.getParent()){
                if(n.isEnabled()&&n.isClickable()&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
            }
            return false;
        }))return true;
        if(scroll)scroll(ui.getRootInActiveWindow());
        return false;
    }
    private boolean scroll(AccessibilityNodeInfo node){
        if(node==null)return false;
        if(node.isScrollable()&&node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))return true;
        for(int i=0;i<node.getChildCount();i++)if(scroll(node.getChild(i)))return true;
        return false;
    }
    private boolean find(AccessibilityNodeInfo n,String target,Predicate<AccessibilityNodeInfo> op){
        if(n==null)return false;
        if(PACKAGE.contentEquals(n.getPackageName()==null?"":n.getPackageName())&&n.isVisibleToUser()){
            String title=n.getText()==null?"":n.getText().toString();
            String desc=n.getContentDescription()==null?"":n.getContentDescription().toString();
            if((target.equals(title)||target.equals(desc)||desc.equals(target+", folder"))&&op.test(n))return true;
        }
        for(int i=0;i<n.getChildCount();i++)if(find(n.getChild(i),target,op))return true;
        return false;
    }
}
