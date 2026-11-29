package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Uses a separate debug app and never launches email or a browser. */
public final class HelpProbe extends Instrumentation {
    private int assertions;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        MainActivity activity = null;
        boolean passed = false;
        try {
            check(BuildConfig.DEBUG && getTargetContext().getPackageName().endsWith(".fresh"), "isolated debug app");
            activity = (MainActivity) startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("permissionProbe", true));
            MainActivity host = activity;
            onMain(() -> { exercise(host); return null; });
            appUpdates(host);
            passed = true;
        } catch (Throwable error) {
            result.putString("stream", "\n" + android.util.Log.getStackTraceString(error));
        } finally {
            if (activity != null) {
                MainActivity host = activity;
                runOnMainSync(host::finish);
            }
        }
        result.putBoolean("passed", passed);
        result.putInt("assertions", assertions);
        if (passed) result.putString("stream", "\nPASS " + assertions + " Help assertions.\n");
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void exercise(MainActivity host) {
        HelpSheet help = new HelpSheet(host, FileIndex.get(host));
        AppSheet sheet = help.dialog();
        sheet.show();
        try {
            View root = sheet.getWindow().getDecorView();
            check(findText(root, "Search by name") != null, "search visible by default");
            click(root, "FAQ");
            check(findText(root, "Files missing?") != null, "FAQ finds file-access help");
            click(root, "How do I update?");
            check(findPrefix(root, "Open the three-dot menu → Check for updates.") != null, "FAQ points to the main update command");
            check(findText(root, "Check for updates") == null, "no duplicated update action");
            click(root, "How do I update?");
            check(findPrefix(root, "Open the three-dot menu → Check for updates.") == null, "FAQ can collapse an answer");
            click(root, "Report");
            CheckBox optional = (CheckBox) findText(root, "Include optional diagnostics");
            check(optional != null && !optional.isChecked(), "diagnostics off by default");
            EditText description = findEdit(root);
            check(description != null, "report field");
            click(root, "Copy report");
            check(description.getError() != null, "blank report must not send or copy");
            description.setText("Sample steps: search for fixture.txt and check the first result.");
            SupportLog.record(SupportLog.Event.ROOT_SCAN_FINISHED, true, 12, 2);
            optional.performClick();
            TextView preview = (TextView) findPrefix(root, "Anything " + BuildConfig.VERSION_NAME);
            check(preview != null, "diagnostics preview");
            check(preview.getText().toString().contains("ROOT_SCAN_FINISHED [root]: accessErrors=12, traversalErrors=2"),
                    "root diagnostics expose only structured counters");
            click(root, "Search");
            click(root, "Report");
            check(optional.isChecked() && description.getText().toString().contains("fixture.txt"),
                    "report and toggle survive tab changes");
            optional.performClick();
            check(findPrefix(root, "Anything " + BuildConfig.VERSION_NAME) == null, "turning diagnostics off hides preview");
            check(!help.checkedReport().contains("Optional diagnostics"), "plain report excludes diagnostics");
            optional.performClick();
            check(help.checkedReport().contains("--- Optional diagnostics ---"), "opted-in report includes diagnostics");
            String sample = "Find a & b? #1\nExpected a match.";
            Intent email = HelpSheet.emailIntent(sample);
            check(Intent.ACTION_SENDTO.equals(email.getAction()), "email opens a draft");
            String destination = email.getDataString();
            check(destination.startsWith("mailto:shamrat@callcraftstudio.com?subject="), "addressed to CallCraft support");
            check(Uri.decode(destination.split("&body=", 2)[1]).equals(sample), "report punctuation encoded as body text");
        } finally {
            sheet.dismiss();
        }
    }

    private void appUpdates(MainActivity host) throws Exception {
        // Drive MainActivity's actual overflow action. An isolated preview never checks for a production APK.
        onMain(() -> {
            java.lang.reflect.Method dispatch = MainActivity.class.getDeclaredMethod("action",String.class);
            dispatch.setAccessible(true);
            dispatch.invoke(host,"Check for updates");
            java.lang.reflect.Field active = MainActivity.class.getDeclaredField("activeSheet");
            active.setAccessible(true);
            AppSheet actual = (AppSheet) active.get(host);
            check(actual!=null&&actual.isShowing(),"main overflow opens the update sheet");
            try {
                View root = actual.getWindow().getDecorView();
                check(findText(root,"Installed version "+BuildConfig.VERSION_NAME+" · build "+BuildConfig.VERSION_CODE)!=null,
                        "shows the installed version and build");
                check(findText(root,"Preview build")!=null,"separate package displays preview edition");
                check(findText(root,AppUpdates.RELEASE_PAGE)!=null&&findText(root,AppUpdates.GET_APK)==null
                        &&findText(root,"Open Google Play")==null,
                        "preview can read release notes without installing a public APK");
            } finally { actual.dismiss(); }
            return null;
        });

        UpdateRoute.Release latest = UpdateRoute.Release.parse("v1.0.3-build.5");
        for (UpdateRoute.Edition edition : new UpdateRoute.Edition[]{UpdateRoute.Edition.STANDARD,UpdateRoute.Edition.SMS}) {
            List<Intent> sent = new ArrayList<>();
            withReleaseSheet(() -> AppUpdates.dialog(host,edition,sent::add,"1.0.2",4,
                    ignored -> GitHubReleaseLookup.decode(releaseJson(latest,edition,false,false,true),edition),Runnable::run),
                    "Update available: 1.0.3 · build 5", (sheet,root) -> {
                check(sent.isEmpty(),"showing the sheet never launches an external app");
                check(findText(root,edition.label)!=null,"shows the correct GitHub edition");
                check(findPrefix(root,"Update available: 1.0.3 · build 5")!=null,"detects live-release-shaped upgrade");
                click(root,AppUpdates.RELEASE_PAGE);
                check(sent.size()==1&&latest.page().equals(sent.get(0).getDataString()),"release page is the checked tag");
                click(root,AppUpdates.GET_APK);
                check(sent.size()==2&&Intent.ACTION_VIEW.equals(sent.get(1).getAction())
                                &&sent.get(1).hasCategory(Intent.CATEGORY_BROWSABLE)
                                &&latest.download(edition).equals(sent.get(1).getDataString())
                                &&sent.get(1).getPackage()==null&&sent.get(1).getFlags()==0,
                        "explicit download opens checked HTTPS APK in a browser, not an installer");
            });
        }

        UpdateRoute.Edition standard = UpdateRoute.Edition.STANDARD;
        UpdateRoute.Edition sms = UpdateRoute.Edition.SMS;
        verifyReleaseState(host,standard,"1.0.3",5,
                ignored -> GitHubReleaseLookup.decode(releaseJson(latest,standard,false,false,true),standard),
                "No newer update from GitHub.",latest.page());
        verifyReleaseState(host,sms,"1.0.3",4,
                ignored -> GitHubReleaseLookup.decode(releaseJson(latest,standard,false,false,true),sms),
                "New release: 1.0.3 · build 5. No APK is listed for this edition.",latest.page());
        verifyReleaseState(host,standard,"1.0.2",4,ignored -> { throw new java.io.IOException("offline"); },
                "Couldn’t check GitHub.",UpdateRoute.GITHUB_RELEASE);
        verifyReleaseState(host,standard,"1.0.2",4,
                ignored -> GitHubReleaseLookup.decode(releaseJson(latest,standard,true,false,true),standard),
                "Couldn’t check GitHub.",UpdateRoute.GITHUB_RELEASE);
        verifyReleaseState(host,standard,"1.0.2",4,
                ignored -> GitHubReleaseLookup.decode(releaseJson(latest,standard,false,true,true),standard),
                "Couldn’t check GitHub.",UpdateRoute.GITHUB_RELEASE);
        verifyReleaseState(host,standard,"1.0.2",4,
                ignored -> GitHubReleaseLookup.decode(releaseJson(latest,standard,false,false,false),standard),
                "New release: 1.0.3 · build 5. No APK is listed for this edition.",latest.page());
        verifyReleaseState(host,standard,"1.0.2",4,
                ignored -> GitHubReleaseLookup.decode("not JSON",standard),
                "Couldn’t check GitHub.",UpdateRoute.GITHUB_RELEASE);
        byte[] oversized=new byte[512*1024+1];
        try { GitHubReleaseLookup.readBounded(new java.io.ByteArrayInputStream(oversized));
            check(false,"oversize response is rejected");
        } catch (java.io.IOException expected) { check(true,"oversize response is rejected"); }

        List<Intent> opened = new ArrayList<>();
        withReleaseSheet(() -> AppUpdates.dialog(host,UpdateRoute.Edition.PLAY,intent->{
            opened.add(intent);
            if(intent.getPackage()!=null)throw new ActivityNotFoundException("synthetic missing store");
        }, "1.0.3", 5, ignored -> { throw new AssertionError("Play must not query a GitHub APK"); }, Runnable::run),
                null, (play,root) -> {
            check(findText(root,AppUpdates.GET_APK)==null,"Play edition offers no GitHub APK");
            click(root,"Open Google Play");
            check(opened.size()==2&&UpdateRoute.PLAY_PACKAGE.equals(opened.get(0).getPackage())
                    &&opened.get(1).getPackage()==null
                    &&opened.stream().allMatch(intent->UpdateRoute.PLAY_LISTING.equals(intent.getDataString())),
                    "missing Google Play app falls back only to its exact HTTPS listing");
            click(root,AppUpdates.RELEASE_PAGE);
            check(opened.size()==3&&UpdateRoute.GITHUB_RELEASE.equals(opened.get(2).getDataString()),
                    "Play has a separate GitHub release notes action");
        });
        List<Intent> store = new ArrayList<>();
        check(AppUpdates.openPlay(store::add)&&store.size()==1
                &&UpdateRoute.PLAY_PACKAGE.equals(store.get(0).getPackage()),
                "available store is addressed directly without launching a fallback");

        withReleaseSheet(() -> AppUpdates.dialog(host,standard,intent->{
            throw new ActivityNotFoundException("synthetic missing browser");
        }, "1.0.2", 4, ignored -> new GitHubReleaseLookup.Latest(latest,true), Runnable::run),
                "Update available:", (unavailable,root) -> {
            click(root,AppUpdates.GET_APK);
            check(findPrefix(root,"Couldn’t open the same-edition download.")!=null
                    &&unavailable.isShowing(),"no browser shows a readable error instead of switching editions");
        });
    }

    private void verifyReleaseState(MainActivity host, UpdateRoute.Edition edition, String version, int build,
            AppUpdates.ReleaseLookup lookup, String prefix, String page) throws Exception {
        List<Intent> sent = new ArrayList<>();
        withReleaseSheet(() -> AppUpdates.dialog(host,edition,sent::add,version,build,lookup,Runnable::run),
                prefix, (sheet,root) -> {
            check(findPrefix(root,prefix)!=null,"expected release result: "+prefix);
            check(findText(root,AppUpdates.GET_APK)==null,"non-update state has no download");
            click(root,AppUpdates.RELEASE_PAGE);
            check(sent.size()==1&&page.equals(sent.get(0).getDataString()),"release page remains available: "+prefix);
        });
    }

    private void withReleaseSheet(ProbeAction<AppSheet> factory, String ready, SheetCheck assertions) throws Exception {
        AppSheet sheet = onMain(() -> {
            AppSheet created = factory.run();
            created.show();
            return created;
        });
        try {
            // Dialog.show() queues the view attachment for a later traversal. Let that and the
            // lookup's result happen before asserting the state; never block the UI thread.
            if (ready != null) {
                long deadline = android.os.SystemClock.uptimeMillis() + 3_000L;
                while (!onMain(() -> findPrefix(sheet.getWindow().getDecorView(),ready)!=null)) {
                    if (android.os.SystemClock.uptimeMillis() >= deadline)
                        throw new AssertionError("Timed out waiting for release state: " + ready);
                    android.os.SystemClock.sleep(25L);
                }
            }
            onMain(() -> { assertions.run(sheet,sheet.getWindow().getDecorView()); return null; });
        } finally {
            onMain(() -> { sheet.dismiss(); return null; });
        }
    }

    private <T> T onMain(ProbeAction<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        runOnMainSync(() -> {
            try { result.set(action.run()); }
            catch (Throwable error) { failure.set(error); }
        });
        if (failure.get() instanceof Error) throw (Error) failure.get();
        if (failure.get() instanceof Exception) throw (Exception) failure.get();
        if (failure.get() != null) throw new AssertionError(failure.get());
        return result.get();
    }

    private interface ProbeAction<T> { T run() throws Exception; }
    private interface SheetCheck { void run(AppSheet sheet, View root); }

    private static String releaseJson(UpdateRoute.Release release, UpdateRoute.Edition edition,
            boolean draft, boolean prerelease, boolean official) throws org.json.JSONException {
        org.json.JSONObject asset = new org.json.JSONObject().put("name",edition.asset).put("size",1234)
                .put("state","uploaded").put("browser_download_url",
                        official ? release.download(edition) : "https://untrusted.invalid/"+edition.asset);
        return new org.json.JSONObject().put("draft",draft).put("prerelease",prerelease).put("tag_name",release.tag)
                .put("assets",new org.json.JSONArray().put(asset)).toString();
    }
    private void click(View root, String text) {
        View button = findText(root, text);
        if (button == null || !button.performClick()) throw new AssertionError("Could not click " + text);
    }

    private View findText(View view, String label) { return find(view, label, false); }
    private View findPrefix(View view, String label) { return find(view, label, true); }

    private View find(View view, String label, boolean prefix) {
        if (view instanceof TextView && view.getVisibility() == View.VISIBLE) {
            String text = ((TextView) view).getText().toString();
            if (prefix ? text.startsWith(label) : text.equals(label)) return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = find(group.getChildAt(i), label, prefix);
                if (match != null) return match;
            }
        }
        return null;
    }

    private EditText findEdit(View view) {
        if (view instanceof EditText) return (EditText) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText match = findEdit(group.getChildAt(i));
                if (match != null) return match;
            }
        }
        return null;
    }

    private void check(boolean pass, String label) {
        if (!pass) throw new AssertionError(label);
        assertions++;
    }
}
