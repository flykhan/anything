package dev.fastsearch.android;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.Os;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** Real stock Files Save Copy acceptance; only the named fresh disposable AOSP emulator. */
public final class PdfWorkbookSaveCopyProbe extends Instrumentation {
    private static final String PACKAGE = "com.callcraftstudio.anything.pdfxlsx.fresh";
    private static final String PICKER = "com.android.documentsui";
    private static final String IMAGE = "Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final Pattern FOLDER = Pattern.compile("anything-xlsx-qa-[0-9a-f]{32}");
    private static final String CONFIRMATION = "confirmed-disposable-xlsx-files-guest";
    private static final String APP_SAVE = "Save XLSX copy";
    private static final int TIMEOUT = 24_000;
    private static final String ROW_TITLE="android:id/title";
    private static final String ITEM_ROOT="com.android.documentsui:id/item_root";
    private static final String CRUMB="com.android.documentsui:id/breadcrumb_text";

    private boolean confirmed;
    private String folder, storageTitle;
    private ActivityMonitor monitor;
    private volatile int requests;
    private volatile String observedIntent="none";
    private int checks;
    private UiAutomation ui;
    private Activity review;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        confirmed = args != null && CONFIRMATION.equals(args.getString("allowWorkbookSaveCopy"));
        folder = args == null ? null : args.getString("syntheticDownloadsFolder");
        start();
    }

    @Override public void onStart() {
        Bundle output = new Bundle();
        File dir = null;
        int result = Activity.RESULT_CANCELED;
        try {
            Context app = getTargetContext();
            check(confirmed && BuildConfig.DEBUG && Build.VERSION.SDK_INT == 35
                    && "ranchu".equals(Build.HARDWARE) && IMAGE.equals(Build.FINGERPRINT)
                    && PACKAGE.equals(app.getPackageName()) && (PACKAGE + ".test").equals(getContext().getPackageName())
                    && android.os.Process.myUid() > 0 && android.os.Process.myUid() == app.getApplicationInfo().uid
                    && folder != null && FOLDER.matcher(folder).matches(),
                    "explicitly confirmed, pinned fresh AOSP debug context and exact synthetic root folder");
            ApplicationInfo files = app.getPackageManager().getApplicationInfo(PICKER, 0);
            check((files.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0,
                    "picker is the AOSP system Files application");

            File privateDir = new File(app.getCacheDir().getCanonicalFile(), "xlsx-save-copy-" + UUID.randomUUID());
            check(privateDir.mkdir(), "created an app-private source folder");
            dir = privateDir;
            File source = new File(dir, folder + ".pdf");
            try (InputStream input = getContext().getAssets().open("pdf-workbook/05-two-pages.pdf")) {
                Files.copy(input, source.toPath());
            }
            byte[] before = Files.readAllBytes(source.toPath());
            String identity;
            try (ParcelFileDescriptor fd = SafeFileAccess.openLocal(source.getPath())) {
                identity = RootFileProvider.identity(Os.fstat(fd.getFileDescriptor()));
            }

            android.os.storage.StorageManager storage=app.getSystemService(android.os.storage.StorageManager.class);
            storageTitle=storage.getPrimaryStorageVolume().getDescription(app);
            monitor=new ActivityMonitor(){
                @Override public ActivityResult onStartActivity(Intent intent){
                    if(Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())){
                        observedIntent=intent.getAction()+":"+intent.getType()+":"+intent.getComponent();
                        if(PdfTableXlsx.MIME.equals(intent.getType())&&intent.getComponent()!=null
                                &&PICKER.equals(intent.getComponent().getPackageName())
                                &&intent.hasCategory(Intent.CATEGORY_OPENABLE)
                                &&intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false))requests++;
                    }
                    return null; // Observe only: only stock Files returns the actual result.
                }
            };
            addMonitor(monitor);
            ui=getUiAutomation();
            AccessibilityServiceInfo info=ui.getServiceInfo();
            info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            ui.setServiceInfo(info);
            review = startActivitySync(PdfWorkbookActivity.intent(app, source.getPath(), identity, 1)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await("page 2 of the reviewed PDF table", () -> hasPrefix(PACKAGE, "Page 2 of 2 · 4 rows"));
            await("reviewed leading zero text", () -> hasExact(PACKAGE, "0012"));
            await("reviewed formula-like string", () -> hasExact(PACKAGE, "=1+2"));
            String name = folder + " - page 2";

            openTargetFolder(name);
            cancelPicker();
            await("review screen restored after cancel", () -> hasPrefix(PACKAGE, "Page 2 of 2 · 4 rows"));
            openTargetFolder(name);
            // Never try the app's alternative resolver, a provider stub, or a coordinate click.
            check(rowPresent(name + ".xlsx"), "existing synthetic same-name file is visible before saving");
            await("stock Files save button in synthetic folder",
                    () -> breadcrumb(folder) && rowPresent(name + ".xlsx")
                            && hasSuggestedName(name) && click(PICKER, "Save", false));
            // Android's create flow chooses a collision-free numbered basename. No overwrite confirmation is accepted.
            await("app reports a verified, numbered XLSX copy",
                    () -> hasPrefix(PACKAGE, "Saved workbook: " + name + "(1).xlsx\n")
                            || hasPrefix(PACKAGE, "Saved workbook: " + name + " (1).xlsx\n"));
            check(Arrays.equals(before, Files.readAllBytes(source.toPath())), "source PDF bytes unchanged");
            output.putString("stream", "PASS " + checks + " stock Files assertions. Host must now verify the original sentinel"
                    + " and independently read the actual saved workbook bytes.\n");
            result = Activity.RESULT_OK;
        } catch (Throwable error) {
            java.io.StringWriter trace = new java.io.StringWriter();
            error.printStackTrace(new java.io.PrintWriter(trace));
            output.putString("stream", "FAIL after " + checks + " assertions.\n"
                    + "Observed Files request: "+observedIntent+"; requests="+requests
                    + "; exact folder="+(ui!=null&&breadcrumb(folder))
                    + "; visible synthetic destination row="+(ui!=null&&rowPresent(folder+" - page 2.xlsx"))
                    + "\n"+trace);
        } finally {
            if(monitor!=null)removeMonitor(monitor);
            if (review != null) runOnMainSync(review::finishAndRemoveTask);
            if (dir != null) {
                File[] children = dir.listFiles();
                if (children != null) for (File file : children) file.delete();
                dir.delete();
            }
        }
        finish(result, output);
    }

    private void openTargetFolder(String name) {
        int before=requests;
        await("Save XLSX copy action", () -> click(PACKAGE, APP_SAVE, false));
        await("actual system CREATE_DOCUMENT with XLSX MIME",()->requests==before+1);
        await("stock Files and app-suggested XLSX name", () -> hasSuggestedName(name));
        if(!breadcrumb(folder)){
            await("Files root drawer",()->click(PICKER,"Show roots",true));
            if(!waitWithin(this::hasDeviceRoot,1800)){
                await("close Files root drawer",()->click(PICKER,"Hide roots",true)
                        ||(hasExact(PICKER,"Downloads")&&backInPicker()));
                await("Files overflow for device root",()->click(PICKER,"More options",true));
                await("show internal storage option",()->click(PICKER,"Show internal storage",false));
                await("Files root drawer with device storage",()->click(PICKER,"Show roots",true));
            }
            await("real device storage root",()->clickDeviceRoot());
            await("activate nonce directory card from device root",()->clickCard(folder));
        }
        await("inside the verified nonce folder with visible existing XLSX",
                ()->breadcrumb(folder)&&rowPresent(name+".xlsx")&&hasSuggestedName(name));
    }

    private boolean breadcrumb(String label){
        return search(PICKER,n->CRUMB.equals(n.getViewIdResourceName())&&label.equals(text(n)));
    }
    private boolean rowPresent(String label){
        return search(PICKER,n->ROW_TITLE.equals(n.getViewIdResourceName())&&label.equals(text(n))&&n.isEnabled());
    }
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
    private boolean waitWithin(BooleanSupplier predicate,int ms){
        long until=SystemClock.uptimeMillis()+ms;
        do{
            if(predicate.getAsBoolean())return true;
            SystemClock.sleep(100);
        }while(SystemClock.uptimeMillis()<until);
        return false;
    }
    private boolean hasSuggestedName(String stem) {
        return search(PICKER, node -> node.isEditable()
                && (stem.equals(text(node)) || (stem + ".xlsx").equals(text(node))));
    }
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
    private void cancelPicker() {
        // BACK may first hide a keyboard or move up a directory. Never send it once review is active.
        for (int attempt = 0; attempt < 4; attempt++) {
            if (hasPrefix(PACKAGE, "Page 2 of 2 · 4 rows")) return;
            check(backInPicker(), "sent cancel/back only to the active stock Files window");
            long deadline = SystemClock.uptimeMillis() + 800;
            do {
                if (hasPrefix(PACKAGE, "Page 2 of 2 · 4 rows")) return;
                SystemClock.sleep(80);
            } while (SystemClock.uptimeMillis() < deadline);
        }
    }
    private boolean backInPicker() {
        if (!search(PICKER, node -> true)) return false;
        long now = SystemClock.uptimeMillis();
        return ui.injectInputEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0), true)
                && ui.injectInputEvent(new KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_BACK, 0), true);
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
