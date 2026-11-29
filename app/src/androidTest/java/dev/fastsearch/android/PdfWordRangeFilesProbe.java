package dev.fastsearch.android;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Selected range, manual reading order, and stock Files; only the pinned disposable guest. */
public final class PdfWordRangeFilesProbe extends Instrumentation {
    private static final String PACKAGE="com.callcraftstudio.anything.pdfdocx.fresh";
    private static final String PICKER="com.android.documentsui";
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String CONFIRMATION="confirmed-disposable-docx-files-guest";
    private static final String ROW_TITLE="android:id/title";
    private static final String ITEM_ROOT="com.android.documentsui:id/item_root";
    private static final String CRUMB="com.android.documentsui:id/breadcrumb_text";
    private static final String DESTINATION="Converted PDF - pages 2-3.docx";
    private static final String BANGLA="বাবা বাংলা গান গায়।";
    private static final String[] MARKERS={"Q356","Q361","Q362","Q363","Q371","Q372","Q373","Q381"};
    private static final String REORDERED="SELECTED LAYOUT Q356\n\nLEFT ONE Q361\nLEFT TWO Q362\nLEFT THREE Q363"
            +"\n\nRIGHT ONE Q371\nRIGHT TWO Q372\nRIGHT THREE Q373\n\nSIDEBAR Q381\n\nCORRECTION Q399";
    private static final int TIMEOUT=24_000;
    private String folder,source,storageTitle,rawOrder="unobserved";
    private volatile int openRequests, saveRequests;
    private volatile String pickerRequest="none";
    private ActivityMonitor monitor;
    private boolean confirmed,contextProbe;
    private int checks;
    private UiAutomation ui;
    private Activity review;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        confirmed=args!=null&&CONFIRMATION.equals(args.getString("allowPdfWordRangeFiles"));
        contextProbe=args!=null&&"true".equals(args.getString("testToolContext"));
        folder=args==null?null:args.getString("syntheticDownloadsFolder");
        start();
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;
        try{
            Context app=getTargetContext();
            check(confirmed&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&IMAGE.equals(Build.FINGERPRINT)
                    &&"ranchu".equals(Build.HARDWARE)&&PACKAGE.equals(app.getPackageName())
                    &&(PACKAGE+".test").equals(getContext().getPackageName())&&android.os.Process.myUid()>0
                    &&android.os.Process.myUid()==app.getApplicationInfo().uid
                    &&folder!=null&&folder.matches("anything-docx-qa-[0-9a-f]{32}"),
                    "expected confirmed, pinned test guest and fresh package");
            ApplicationInfo files=app.getPackageManager().getApplicationInfo(PICKER,0);
            check((files.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0,
                    "stock Files is a system application");
            ui=getUiAutomation();
            source="sample-"+folder.substring(folder.length()-8)+".pdf";
            if(contextProbe){
                check(android.os.Environment.isExternalStorageManager(),"context QA requires explicit shared file manager access");
                String fixturePath=new java.io.File(android.os.Environment.getExternalStorageDirectory(),folder+"/"+source).getAbsolutePath();
                check(PdfToWordActivity.fromFile(app,fixturePath,null)==null,"context requires a previously selected file’s identity");
                check(PdfToWordActivity.fromFile(app,fixturePath+".txt","wrong")==null,"context cannot route a non-PDF");
                ToolInputPicker.Selection selected=ToolInputPicker.capture(app,fixturePath,ToolInputPicker.Profile.PDF,null);
                Intent stale=PdfToWordActivity.fromFile(app,fixturePath,selected.identity+":changed");
                check(stale!=null,"stale candidate reaches the activity’s intake recheck");
                Activity staleReview=startActivitySync(stale.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                try{await("changed context PDF rejected before review",()->hasExact(PACKAGE,"This file changed. Choose it again.")
                        &&!hasExact(PACKAGE,"Save new Word copy"));}
                finally{runOnMainSync(staleReview::finish);waitForIdleSync();}
                Intent exact=PdfToWordActivity.fromFile(app,fixturePath,selected.identity);
                check(exact!=null,"context factory recognized the exact local PDF");
                Activity directReview=startActivitySync(exact.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                try{
                    await("context prefilled without converting or opening another picker",()->hasExact(PACKAGE,"Page range")
                            &&hasPrefix(PACKAGE,source)&&!hasExact(PACKAGE,"Save new Word copy")
                            &&!hasPrefix(PACKAGE,"This PDF has 4 pages."));
                    await("context range opens only when requested",()->click(PACKAGE,"Page range",false));
                    await("shows exact four-page source",()->hasPrefix(PACKAGE,"This PDF has 4 pages."));
                    await("cancel context range",()->click(PACKAGE,"Cancel",false));
                    await("cancel did not create a draft",()->!hasExact(PACKAGE,"Save new Word copy"));
                }finally{runOnMainSync(directReview::finish);waitForIdleSync();}
            }
            android.os.storage.StorageManager storage=app.getSystemService(android.os.storage.StorageManager.class);
            storageTitle=storage.getPrimaryStorageVolume().getDescription(app);
            monitor=new ActivityMonitor(){
                @Override public ActivityResult onStartActivity(Intent intent){
                    String action=intent.getAction();
                    if(Intent.ACTION_OPEN_DOCUMENT.equals(action)||Intent.ACTION_CREATE_DOCUMENT.equals(action)){
                        pickerRequest=action+":"+intent.getType()+":"+intent.getComponent();
                        if(intent.getComponent()!=null&&PICKER.equals(intent.getComponent().getPackageName())
                                &&intent.hasCategory(Intent.CATEGORY_OPENABLE)
                                &&intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false)){
                            if(Intent.ACTION_OPEN_DOCUMENT.equals(action)&&"application/pdf".equals(intent.getType()))openRequests++;
                            if(Intent.ACTION_CREATE_DOCUMENT.equals(action)&&PdfTextDocx.MIME.equals(intent.getType()))saveRequests++;
                        }
                    }
                    return null; // Observe only. Android Files always supplies the actual result.
                }
            };
            addMonitor(monitor);
            ui=getUiAutomation();
            AccessibilityServiceInfo info=ui.getServiceInfo();
            info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            ui.setServiceInfo(info);
            review=startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("permissionProbe",true));
            await("Open sidebar",()->click(PACKAGE,"Open sidebar",true));
            await("Anything tools in sidebar",()->click(PACKAGE,"Anything tools",false));
            await("PDF to Word tool",()->click(PACKAGE,
                    "PDF to Word. Turn selectable PDF text into a new editable Word document.",true));
            await("open built-in PDF picker",()->click(PACKAGE,"Choose local PDF",false));
            await("PDF-specific picker initially has no selected file",()->hasExact(PACKAGE,"Choose PDF")
                    &&hasExact(PACKAGE,"Use file")&&openRequests==0);
            await("cancel built-in picker without losing the conversion screen",()->click(PACKAGE,"Cancel",false));
            await("no PDF selected or fallback launched",()->hasExact(PACKAGE,"No PDF was selected.")&&openRequests==0);
            await("open PDF options",()->click(PACKAGE,"PDF options",true));
            await("open Android Files PDF action",()->click(PACKAGE,"Choose from Android Files",false));
            await("actual system OPEN_DOCUMENT request with PDF MIME",()->openRequests==1);
            enterFixtureFolder(false);
            await("exact enabled synthetic PDF document row",()->tapRow(source));
            await("source has four physical pages",()->hasPrefix(PACKAGE,"This PDF has 4 pages."));
            await("set inclusive range 2–3",()->setText("Page or range","2-3"));
            await("Review pages action",()->click(PACKAGE,"Review pages",false));
            await("page 2 of 4 with unchanged English and Bangla",()->hasExact(PACKAGE,"PDF page 2 of 4")
                    &&preview().contains("The book is on the table.")&&preview().contains(nfc(BANGLA)));
            check(!preview().contains("Q179")&&!preview().contains("Q487"),"preview excludes cover/end");
            await("next PDF page",()->click(PACKAGE,"Next",false));
            await("PDF page 3 of 4 with selectable fixture tokens",()->hasExact(PACKAGE,"PDF page 3 of 4")
                    &&preview().contains("Q356")&&preview().contains("Q381"));
            String raw=preview();
            check(!raw.contains("Q179")&&!raw.contains("Q487"),"page 3 also excludes cover/end");
            List<String> observed=new ArrayList<>();
            Matcher m=Pattern.compile("Q[0-9]{3}").matcher(raw);
            while(m.find())observed.add(m.group());
            check(observed.size()==MARKERS.length&&observed.containsAll(java.util.Arrays.asList(MARKERS)),
                    "source reading-order evidence contains each page 3 token once");
            rawOrder=String.join(",",observed);
            await("edit page 3",()->click(PACKAGE,"Edit page text",false));
            await("apply ordered page text by editing actual draft",()->setText("Word page text",REORDERED));
            await("cancel proposed correction",()->click(PACKAGE,"Cancel",false));
            await("canceled draft kept the extracted text",()->preview().equals(raw));
            applyCorrection();
            await("edit page 3 again",()->click(PACKAGE,"Edit page text",false));
            await("Restore extracted",()->click(PACKAGE,"Restore extracted",false));
            await("restored the original extracted text",()->preview().equals(raw));
            applyCorrection();
            await("page 2 retained",()->click(PACKAGE,"Previous",false));
            await("page 2 in English and Bangla still unchanged",()->hasExact(PACKAGE,"PDF page 2 of 4")
                    &&preview().contains(nfc(BANGLA)));
            await("page 3 again",()->click(PACKAGE,"Next",false));
            await("corrected page still present",()->preview().equals(REORDERED));
            await("try leaving edited Word draft",()->click(PACKAGE,"Back",true));
            await("warn before discarding corrections",()->hasExact(PACKAGE,"Leave this Word draft?"));
            await("keep editing",()->click(PACKAGE,"Keep editing",false));
            await("edited PDF text survives canceled exit",()->preview().equals(REORDERED));
            await("try choosing another PDF",()->click(PACKAGE,"Choose another PDF",false));
            await("distinguish replace-source action from direct exit",()->hasExact(PACKAGE,"Choose a different PDF?"));
            await("confirm picker without deleting draft yet",()->click(PACKAGE,"Choose PDF",false));
            await("built-in PDF picker ready",()->hasExact(PACKAGE,"Choose PDF")&&hasExact(PACKAGE,"Use file"));
            await("cancel replacement PDF picker",()->click(PACKAGE,"Cancel",false));
            await("edited PDF text survives canceled replacement",()->preview().equals(REORDERED));

            openTargetFolder();
            cancelSave();
            await("no save after cancel; corrected draft retained",()->hasExact(PACKAGE,"No Word copy was saved.")
                    &&preview().equals(REORDERED));
            openTargetFolder();
            await("Save new copy to the synthetic folder only",()->breadcrumb(folder)
                    &&suggestedName()&&click(PICKER,"Save",false));
            await("app verified saved DOCX",()->hasExact(PACKAGE,"Saved and verified: "+DESTINATION));
            out.putString("stream","PASS "+checks+" stock DOCX Files assertions. RAW_ORDER="+rawOrder+"\n");
            result=Activity.RESULT_OK;
        }catch(Throwable failure){
            java.io.StringWriter trace=new java.io.StringWriter();
            failure.printStackTrace(new java.io.PrintWriter(trace));
            out.putString("stream","FAIL after "+checks+" assertions; RAW_ORDER="+rawOrder
                    +"\nPicker request: "+pickerRequest+"\n"+stateSummary()+"\n"+trace);
        }finally{
            if(monitor!=null)removeMonitor(monitor);
            if(review!=null)runOnMainSync(review::finishAndRemoveTask);
        }
        finish(result,out);
    }
    private void applyCorrection(){
        await("edit page 3",()->click(PACKAGE,"Edit page text",false));
        await("apply ordered page text by editing actual draft",()->setText("Word page text",REORDERED));
        await("Apply to draft",()->click(PACKAGE,"Apply to draft",false));
        await("ordered page visible",()->preview().equals(REORDERED));
    }
    private void openTargetFolder(){
        int before=saveRequests;
        await("open save through stock Files",()->click(PACKAGE,"Save new Word copy",false));
        await("actual system CREATE_DOCUMENT request with Word MIME",()->saveRequests==before+1);
        enterFixtureFolder(true);
    }
    private void cancelSave(){
        // Back first hides the IME or moves up one level on some Files builds.
        for(int i=0;i<4;i++){
            if(hasExact(PACKAGE,"No Word copy was saved."))return;
            check(search(PICKER,n->true),"send cancel only to the active system File picker");
            long now=SystemClock.uptimeMillis();
            check(ui.injectInputEvent(new KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK,0),true)
                    &&ui.injectInputEvent(new KeyEvent(now,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK,0),true),
                    "sent Back to cancel document creation");
            long end=SystemClock.uptimeMillis()+900;
            do{
                if(hasExact(PACKAGE,"No Word copy was saved."))return;
                SystemClock.sleep(80);
            }while(SystemClock.uptimeMillis()<end);
        }
    }
    private void enterFixtureFolder(boolean save){
        await("fresh stock Files only",()->search(PICKER,n->true));
        if(!breadcrumb(folder)){
            await("Files root drawer",()->click(PICKER,"Show roots",true));
            if(!waitWithin(this::hasDeviceRoot,1800)){
                await("close Files root drawer",()->click(PICKER,"Hide roots",true)
                        ||(hasExact(PICKER,"Downloads")&&backInFiles()));
                await("Files overflow for device root",()->click(PICKER,"More options",true));
                await("show internal storage option",()->click(PICKER,"Show internal storage",false));
                await("Files root drawer with device storage",()->click(PICKER,"Show roots",true));
            }
            await("real device storage root",()->clickDeviceRoot());
            await("activate nonce directory card from device root",()->clickCard(folder));
        }
        await("exact nonce folder breadcrumb",()->breadcrumb(folder));
        // CREATE_DOCUMENT advertises DOCX, so the input PDF's row need not be visible.
        if(save)await("Word output filename in create flow",this::suggestedName);
        else await("input PDF row from the exact nonce folder",()->rowPresent(source));
    }
    private boolean breadcrumb(String label){
        return search(PICKER,n->CRUMB.equals(n.getViewIdResourceName())&&label.equals(text(n)));
    }
    private boolean rowPresent(String label){
        return search(PICKER,n->ROW_TITLE.equals(n.getViewIdResourceName())&&label.equals(text(n))&&n.isEnabled());
    }
    private boolean tapRow(String label){return tapText(PICKER,label,ROW_TITLE);}
    private boolean clickCard(String label){
        return search(PICKER,n->{
            if(!ROW_TITLE.equals(n.getViewIdResourceName())||!label.equals(text(n))||!n.isEnabled())return false;
            return activateMatchingCard(n,0);
        });
    }
    private boolean activateMatchingCard(AccessibilityNodeInfo n,int depth){
        if(!PICKER.contentEquals(n.getPackageName())||depth>5)return false;
        if(ITEM_ROOT.equals(n.getViewIdResourceName()))
            return n.isEnabled()&&n.isVisibleToUser()&&n.isClickable()
                    &&n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        AccessibilityNodeInfo p=n.getParent();
        if(p==null)return false;
        try{return activateMatchingCard(p,depth+1);}
        finally{p.recycle();}
    }
    private String[] deviceLabels(){return new String[]{storageTitle,Build.MODEL,"Internal shared storage","Internal storage"};}
    private boolean rootLabel(AccessibilityNodeInfo node,String label){
        String id=node.getViewIdResourceName();
        return label!=null&&!label.isEmpty()&&label.equals(text(node))
                &&!CRUMB.equals(id)&&!"com.android.documentsui:id/toolbar".equals(id)
                &&!node.isEditable()&&node.isEnabled();
    }
    private boolean hasDeviceRoot(){
        for(String label:deviceLabels())if(search(PICKER,n->rootLabel(n,label)))return true;
        return false;
    }
    private boolean clickDeviceRoot(){
        for(String label:deviceLabels())
            if(search(PICKER,n->rootLabel(n,label)&&clickAncestor(PICKER,n,0)))return true;
        return false;
    }
    private boolean backInFiles(){
        if(!search(PICKER,n->true))return false;
        long now=SystemClock.uptimeMillis();
        return ui.injectInputEvent(new KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK,0),true)
                &&ui.injectInputEvent(new KeyEvent(now,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK,0),true);
    }
    private boolean waitWithin(BooleanSupplier predicate,int ms){
        long until=SystemClock.uptimeMillis()+ms;
        do{
            if(predicate.getAsBoolean())return true;
            SystemClock.sleep(100);
        }while(SystemClock.uptimeMillis()<until);
        return false;
    }
    private String stateSummary(){
        if(ui==null)return "No accessibility window";
        AccessibilityNodeInfo root=ui.getRootInActiveWindow();
        if(root==null)return "No active accessibility window";
        try{
            String owner=String.valueOf(root.getPackageName());
            return "Focused: "+owner+"; nonce breadcrumb="+breadcrumb(folder)
                    +"; enabled PDF row="+rowPresent(source)+"; nonce row in device root="+rowPresent(folder)
                    +"; Word name field="+suggestedName()+"; observed "+openRequests+" PDF and "+saveRequests+" Word intents";
        }finally{root.recycle();}
    }
    private boolean suggestedName(){
        return search(PICKER,n->n.isEditable()&&(DESTINATION.equals(text(n))||
                DESTINATION.substring(0,DESTINATION.length()-5).equals(text(n))));
    }
    private String preview(){
        String[] hit={""};
        search(PACKAGE,n->{String t=text(n);
            if(!n.isEditable()&&(t.contains("SELECTED LANGUAGE Q248")||t.contains("SELECTED LAYOUT Q356"))){
                hit[0]=nfc(t);return true;
            }
            return false;
        });
        return hit[0];
    }
    private boolean setText(String label,String replacement){
        return search(PACKAGE,n->{
            if(!n.isEditable()||!label.contentEquals(n.getContentDescription()==null?"":n.getContentDescription()))return false;
            Bundle value=new Bundle();value.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,replacement);
            return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,value);
        });
    }
    private boolean tapText(String owner,String target,String rowId){
        return search(owner,n->{
            if(n.isEditable()||!n.isEnabled()||!rowId.equals(n.getViewIdResourceName())||!target.equals(text(n)))return false;
            Rect bounds=new Rect();n.getBoundsInScreen(bounds);
            if(bounds.isEmpty())return false;
            MotionEvent.PointerProperties finger=new MotionEvent.PointerProperties();
            finger.id=0;finger.toolType=MotionEvent.TOOL_TYPE_FINGER;
            MotionEvent.PointerCoords point=new MotionEvent.PointerCoords();
            point.x=bounds.centerX();point.y=bounds.centerY();point.pressure=1;point.size=1;
            MotionEvent.PointerProperties[] properties={finger};
            MotionEvent.PointerCoords[] coords={point};
            long now=SystemClock.uptimeMillis();
            if(!injectFinger(now,MotionEvent.ACTION_DOWN,properties,coords))return false;
            SystemClock.sleep(65);
            return injectFinger(now,MotionEvent.ACTION_UP,properties,coords);
        });
    }
    private boolean injectFinger(long downAt,int action,MotionEvent.PointerProperties[] properties,
                                 MotionEvent.PointerCoords[] coords){
        MotionEvent event=MotionEvent.obtain(downAt,SystemClock.uptimeMillis(),action,1,properties,coords,
                0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        try{return ui.injectInputEvent(event,true);}
        finally{event.recycle();}
    }
    private static String nfc(String text){return Normalizer.normalize(text,Normalizer.Form.NFC);}
    private boolean hasExact(String owner, String wanted) {
        return search(owner, node -> !node.isEditable() && wanted.equals(text(node)));
    }
    private boolean hasPrefix(String owner, String prefix) {
        return search(owner, node -> text(node).startsWith(prefix));
    }
    private boolean click(String owner, String label, boolean description) {
        return search(owner, node -> {
            CharSequence actual = description ? node.getContentDescription() : node.getText();
            if (node.isEditable() || actual == null || !label.equalsIgnoreCase(actual.toString())) return false;
            return clickAncestor(owner, node, 0);
        });
    }
    private boolean clickAncestor(String owner, AccessibilityNodeInfo node, int depth) {
        if (!owner.contentEquals(node.getPackageName())) return false;
        if (node.isVisibleToUser() && node.isEnabled() && node.isClickable())
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        if (depth == 4) return false;
        AccessibilityNodeInfo parent = node.getParent();
        if (parent == null) return false;
        try { return clickAncestor(owner, parent, depth + 1); }
        finally { parent.recycle(); }
    }
    private interface Test { boolean matches(AccessibilityNodeInfo node); }
    private boolean search(String owner, Test test) {
        AccessibilityNodeInfo root = ui.getRootInActiveWindow();
        if (root == null) return false;
        try {
            return owner.contentEquals(root.getPackageName()) && scan(root, test, new int[]{450}, 0);
        } finally { root.recycle(); }
    }
    private boolean scan(AccessibilityNodeInfo node, Test test, int[] budget, int depth) {
        if (--budget[0] < 0 || depth > 24) return false;
        if (node.isVisibleToUser() && test.matches(node)) return true;
        for (int i = 0; i < node.getChildCount() && budget[0] > 0; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { if (scan(child, test, budget, depth + 1)) return true; }
            finally { child.recycle(); }
        }
        return false;
    }
    private static String text(AccessibilityNodeInfo node) {
        CharSequence value = node.getText();
        return value == null ? "" : value.toString();
    }
    private void await(String message, BooleanSupplier ready) {
        long end = SystemClock.uptimeMillis() + TIMEOUT;
        do {
            if (ready.getAsBoolean()) { checks++; return; }
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < end);
        check(false, "Timed out waiting for " + message);
    }
    private void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
        checks++;
    }
}
