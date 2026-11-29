package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import dev.fastsearch.core.FileEntry;

/** Stock sort popup and actual rendered rows, using only a private synthetic filesystem/index. */
public final class RecentSortProbe extends Instrumentation {
    private static final String BASELINE = "recentfixture-baseline.txt";
    private static final String FIRST = "recentfixture-first.txt";
    private static final String SECOND = "recentfixture-second.txt";
    private static final long BASELINE_MTIME = 1_262_304_000_000L;
    private static final long FIRST_MTIME = 1_577_836_800_000L;
    private static final long SECOND_MTIME = 978_307_200_000L;
    private Context target;
    private SharedPreferences prefs;
    private Map<String, ?> saved;
    private File fixture;
    private FileIndex index;
    private MainActivity activity;
    private String id;
    private int assertions;
    private final StringBuilder report = new StringBuilder();

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override public void onStart() {
        boolean passed = false;
        try {
            target = getTargetContext();
            check(BuildConfig.DEBUG && target.getPackageName().endsWith(".fresh"), "isolated debug only");
            exercise();
            passed = true;
        } catch (Throwable failure) {
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            report.append(trace);
        } finally {
            try { cleanup(); } catch (Throwable failure) {
                passed = false;
                report.append("Cleanup: ").append(failure).append('\n');
            }
        }
        Bundle result = new Bundle();
        result.putBoolean("passed", passed);
        result.putInt("assertions", assertions);
        result.putString("stream", report.append(passed ? "PASS " : "FAIL ").append(assertions)
                .append(" Recently added sort UI assertions.\n").toString());
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void exercise() throws Exception {
        prefs = target.getSharedPreferences("ui", Context.MODE_PRIVATE);
        saved = prefs.getAll();
        check(prefs.edit().clear().putInt("view", 1).putInt("sort", 3).putBoolean("descending", true)
                .putBoolean("descendingDefault4", true).putBoolean("fileAccessIntroShown", true).commit(),
                "isolated initial Modified descending setting");
        String nonce = Long.toUnsignedString(SystemClock.elapsedRealtimeNanos());
        id = "IndexProbeRecentSortUi" + nonce;
        fixture = new File(target.getCacheDir(), "IndexProbe-RecentSortUi-" + nonce).getCanonicalFile();
        check(fixture.mkdir(), "owned fixture directory");
        File baseline = write(BASELINE, BASELINE_MTIME);
        File database = target.getDatabasePath(id + "-shared-filenames.db");
        File directory = database.getParentFile();
        check(directory.isDirectory() || directory.mkdirs(), "owned database directory");
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(database, null)) {
            db.execSQL("CREATE TABLE entries(path TEXT PRIMARY KEY COLLATE BINARY,directory INTEGER NOT NULL,size INTEGER NOT NULL,modified INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE directories(path TEXT PRIMARY KEY COLLATE BINARY,readable INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE metadata(name TEXT PRIMARY KEY,value INTEGER NOT NULL)");
            insertEntry(db, fixture, 1, 0);
            insertEntry(db, baseline, 0, baseline.length());
            db.execSQL("INSERT INTO directories VALUES(?,1)", new Object[]{fixture.getPath()});
            db.execSQL("INSERT INTO metadata VALUES('last_scan',?)", new Object[]{System.currentTimeMillis() - 60_000L});
            db.setVersion(1);
        }
        index = FileIndex.forProbe(target, fixture, id);
        index.setProbeLiveWatching(false);
        index.setRootEnabled(false);
        index.load();
        await(() -> index.getState().loaded && entry(BASELINE) != null, "synthetic migrated baseline");
        File firstPath = write(FIRST, FIRST_MTIME);
        index.reconcilePaths(Collections.singletonList(firstPath.getPath())).get(30, TimeUnit.SECONDS);
        File secondPath = write(SECOND, SECOND_MTIME);
        index.reconcilePaths(Collections.singletonList(secondPath.getPath())).get(30, TimeUnit.SECONDS);
        FileEntry first = entry(FIRST), second = entry(SECOND);
        check(first != null && second != null && first.modified > entry(BASELINE).modified
                && entry(BASELINE).modified > second.modified, "modified order is deliberately different from discovery order");
        check(first.firstSeen() > 0 && second.discoverySequence() > first.discoverySequence()
                && entry(BASELINE).firstSeen() == 0, "two distinct observations and one unknown migrated row");

        runOnMainSync(() -> MainActivity.setProbeIndex(index));
        launch();
        expectOrder(FIRST, BASELINE, SECOND);
        expectRow(SECOND, format(SECOND_MTIME), null);

        openSort();
        expectChecked("Modified", true);
        expectChecked("Recently added", false);
        tapMenu("Recently added");
        expectOrder(SECOND, FIRST, BASELINE);
        expectRow(SECOND, format(second.firstSeen()), "Added " + format(second.firstSeen()));
        expectRow(BASELINE, "Unknown", "Added date unknown");

        openSort();
        expectChecked("Recently added", true);
        expectChecked("Modified", false);
        expectChecked("Descending", true);
        tapMenu("Descending");
        expectOrder(FIRST, SECOND, BASELINE);
        expectRow(BASELINE, "Unknown", "Added date unknown");

        closeActivity();
        launch();
        expectOrder(FIRST, SECOND, BASELINE);
        openSort();
        expectChecked("Recently added", true);
        expectChecked("Descending", false);
        tapMenu("Modified");
        expectOrder(SECOND, BASELINE, FIRST);
        expectRow(SECOND, format(SECOND_MTIME), null);
        expectRow(BASELINE, format(BASELINE_MTIME), null);
        check(index.fullScanStartsForProbe() == 0 && index.wholeReconcileStartsForProbe() == 0,
                "sort switches leave the index untouched");
    }

    private File write(String name, long modified) throws Exception {
        File file = new File(fixture, name);
        try (FileOutputStream output = new FileOutputStream(file)) { output.write(65); }
        check(file.setLastModified(modified) && file.lastModified() == modified, "set exact synthetic mtime: " + name);
        return file;
    }

    private static void insertEntry(SQLiteDatabase db, File file, int folder, long size) {
        db.execSQL("INSERT INTO entries VALUES(?,?,?,?)",
                new Object[]{file.getPath(), folder, size, file.lastModified()});
    }

    private FileEntry entry(String name) {
        for (FileEntry entry : index.getState().entries) if (entry.name.equals(name)) return entry;
        return null;
    }

    private static String format(long time) {
        return new SimpleDateFormat("dd MMM yy", Locale.getDefault()).format(new Date(time));
    }

    private void launch() {
        activity = (MainActivity) startActivitySync(new Intent(target, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(() -> onMain(activity::hasWindowFocus), "foreground Anything test activity");
        runOnMainSync(() -> {
            EditText query = activity.findViewById(R.id.query);
            query.setText("file: recentfixture");
            query.clearFocus();
            target.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(), 0);
        });
    }

    private void closeActivity() {
        MainActivity previous = activity;
        runOnMainSync(previous::finish);
        await(() -> onMain(previous::isDestroyed), "activity stopped and saved its sort");
        activity = null;
    }

    private void expectOrder(String... expected) {
        await(() -> onMain(() -> {
            AbsListView results = activity.findViewById(R.id.results);
            List<String> rows = new ArrayList<>();
            for (int i = 0; i < results.getCount(); i++) {
                Object item = results.getItemAtPosition(i);
                if (item instanceof FileEntry) rows.add(((FileEntry) item).name);
            }
            return rows.equals(Arrays.asList(expected));
        }), "native results order " + Arrays.toString(expected));
        check(true, "native results order " + Arrays.toString(expected));
    }

    private void expectRow(String name, String date, String addedDescription) {
        await(() -> onMain(() -> {
            AbsListView results = activity.findViewById(R.id.results);
            for (int i = 0; i < results.getChildCount(); i++) {
                View row = results.getChildAt(i);
                CharSequence info = row.getContentDescription();
                if (info != null && info.toString().startsWith(name + ",")
                        && (addedDescription == null ? !info.toString().contains(", Added ")
                        : info.toString().contains(", " + addedDescription))
                        && containsText(row, date)) return true;
            }
            return false;
        }), "visible row date for " + name + " is " + date);
        check(true, "visible row date for " + name + " is " + date);
    }

    private static boolean containsText(View view, String label) {
        if (view instanceof TextView && label.contentEquals(((TextView) view).getText())) return true;
        if (view instanceof ViewGroup) {
            ViewGroup children = (ViewGroup) view;
            for (int i = 0; i < children.getChildCount(); i++) {
                if (containsText(children.getChildAt(i), label)) return true;
            }
        }
        return false;
    }

    private void openSort() {
        check(onMain(() -> {
            View button = activity.findViewById(R.id.sort);
            return button.isShown() && button.isEnabled() && button.performClick();
        }), "native sort button accepted click");
        await(() -> onMain(() -> {
            MenuDialog popup = menu();
            if (popup == null || !popup.isShowing()) return false;
            TextView title = popup.findViewById(R.id.menu_title);
            return title != null && "Sort".contentEquals(title.getText());
        }), "native Sort popup opened");
        check(true, "native Sort popup opened");
    }

    private void expectChecked(String label, boolean checked) {
        check(onMain(() -> {
            AbsListView rows = menuRows();
            int index = optionIndex(rows, label);
            return index >= 0 && ((MenuItem) rows.getItemAtPosition(index)).isCheckable()
                    && ((MenuItem) rows.getItemAtPosition(index)).isChecked() == checked;
        }), "native sort option " + label + " checked=" + checked);
    }

    private void tapMenu(String label) {
        await(() -> onMain(() -> {
            AbsListView rows = menuRows();
            int index = optionIndex(rows, label);
            return index >= 0 && rows.getChildAt(index - rows.getFirstVisiblePosition()) != null;
        }), "visible popup option " + label);
        check(onMain(() -> {
            AbsListView rows = menuRows();
            int index = optionIndex(rows, label);
            View row = index < 0 ? null : rows.getChildAt(index - rows.getFirstVisiblePosition());
            return row != null && row.isShown() && rows.performItemClick(row, index, rows.getItemIdAtPosition(index));
        }), "native popup row accepted click: " + label);
        await(() -> onMain(() -> menu() == null && activity.hasWindowFocus()), "popup closes after " + label);
    }

    private MenuDialog menu() {
        try {
            java.lang.reflect.Field field = MainActivity.class.getDeclaredField("navigationMenu");
            field.setAccessible(true);
            return (MenuDialog) field.get(activity);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private AbsListView menuRows() {
        MenuDialog popup = menu();
        return popup == null || !popup.isShowing() ? null
                : findMenuRows(popup.getWindow().getDecorView());
    }

    private static AbsListView findMenuRows(View view) {
        if (view instanceof AbsListView) return (AbsListView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                AbsListView rows = findMenuRows(group.getChildAt(i));
                if (rows != null) return rows;
            }
        }
        return null;
    }

    private static int optionIndex(AbsListView rows, String label) {
        if (rows == null) return -1;
        for (int i = 0; i < rows.getCount(); i++) {
            Object item = rows.getItemAtPosition(i);
            if (item instanceof MenuItem && label.contentEquals(((MenuItem) item).getTitle())) return i;
        }
        return -1;
    }

    private <T> T onMain(Callable<T> task) {
        AtomicReference<T> value = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        runOnMainSync(() -> {
            try { value.set(task.call()); } catch (Throwable error) { failure.set(error); }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
        return value.get();
    }

    private void await(BooleanSupplier condition, String label) {
        long deadline = SystemClock.elapsedRealtime() + 15_000L;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition.getAsBoolean()) return;
            SystemClock.sleep(75);
        }
        throw new AssertionError("Timed out: " + label);
    }

    private void check(boolean ok, String label) {
        assertions++;
        if (!ok) throw new AssertionError(label);
        report.append("ok: ").append(label).append('\n');
    }

    private void cleanup() throws Exception {
        if (activity != null) closeActivity();
        if (index != null) {
            runOnMainSync(() -> MainActivity.setProbeIndex(null));
            index.shutdown();
            if (!index.awaitShutdown(15_000L)) throw new IllegalStateException("test index did not stop");
        }
        if (id != null) {
            target.deleteDatabase(id + "-shared-filenames.db");
            target.deleteDatabase(id + "-root-filenames.db");
            target.deleteSharedPreferences(id + "-filename-index");
        }
        if (fixture != null) {
            for (String child : new String[]{BASELINE, FIRST, SECOND}) {
                File file = new File(fixture, child);
                if (file.isFile() && !file.delete()) throw new IllegalStateException("cannot remove fixture " + child);
            }
            if (fixture.isDirectory() && !fixture.delete()) throw new IllegalStateException("fixture directory not empty");
        }
        if (saved != null) {
            SharedPreferences.Editor edit = prefs.edit().clear();
            for (Map.Entry<String, ?> e : saved.entrySet()) {
                String key = e.getKey(); Object value = e.getValue();
                if (value instanceof Boolean) edit.putBoolean(key, (Boolean) value);
                else if (value instanceof Integer) edit.putInt(key, (Integer) value);
                else if (value instanceof Long) edit.putLong(key, (Long) value);
                else if (value instanceof Float) edit.putFloat(key, (Float) value);
                else if (value instanceof String) edit.putString(key, (String) value);
                else if (value instanceof Set) {
                    @SuppressWarnings("unchecked") Set<String> strings = (Set<String>) value;
                    edit.putStringSet(key, strings);
                }
            }
            if (!edit.commit()) throw new IllegalStateException("cannot restore isolated UI preferences");
        }
    }
}
