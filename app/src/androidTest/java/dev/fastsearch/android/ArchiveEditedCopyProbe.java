package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Real local ZIP viewer to Edit to Save revised copy; owns and removes every fixture. */
public final class ArchiveEditedCopyProbe extends Instrumentation {
    private int assertions;
    private File fixture;
    private FileViewerActivity activity;

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    @Override public void onStart() {
        boolean passed = false;
        StringBuilder report = new StringBuilder();
        try {
            exercise();
            passed = true;
        } catch (Throwable failure) {
            java.io.StringWriter trace = new java.io.StringWriter();
            failure.printStackTrace(new java.io.PrintWriter(trace));
            report.append(trace);
        } finally {
            if (activity != null) runOnMainSync(activity::finish);
            if (fixture != null) {
                File[] owned = fixture.listFiles();
                if (owned != null) for (File item : owned) item.delete();
                fixture.delete();
            }
        }
        Bundle result = new Bundle();
        result.putBoolean("passed", passed);
        result.putInt("assertions", assertions);
        result.putString("stream", report.append(passed ? "PASS " : "FAIL ").append(assertions)
                .append(" ZIP archive edit UI assertions.\n").toString());
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void exercise() throws Exception {
        Context context = getTargetContext();
        fixture = new File(context.getCacheDir(), "ArchiveCopyProbe-" + SystemClock.elapsedRealtimeNanos()).getCanonicalFile();
        check(fixture.mkdir(), "create owned fixture folder");
        File source = new File(fixture, "Fixture.zip");
        File collision = new File(fixture, "Fixture - edited.zip");
        File saved = new File(fixture, "Fixture - edited (2).zip");
        byte[] collisionData = {77, 39, 10};
        Files.write(collision.toPath(), collisionData);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(source))) {
            zip.putNextEntry(new ZipEntry("note.txt"));
            zip.write("\uFEFFOriginal text\r\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        byte[] original = Files.readAllBytes(source.toPath());
        dev.fastsearch.core.FileEntry entry = new dev.fastsearch.core.FileEntry(source.getPath(), false, source.length(), source.lastModified());
        PreviewSession session = PreviewSession.create(java.util.Collections.singletonList(entry), entry.path(), false);
        Intent open = FileViewerActivity.intent(context, null, source.getName(), source.getPath(), source.length())
                .putExtra(PreviewSession.EXTRA, session.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = (FileViewerActivity) startActivitySync(open);
        await(() -> onMain(() -> {
            ListView list = (ListView) field("archiveList");
            return list != null && list.getCount() == 1 && list.getChildCount() > 0;
        }), "local ZIP listing loads");
        onMain(() -> {
            ListView list = (ListView) field("archiveList");
            check(list.performItemClick(list.getChildAt(0), 0, list.getAdapter().getItemId(0)), "open archive member");
            return true;
        });
        onMain(() -> {
            View action = find(sheet(), "Edit text in ZIP", true);
            check(action != null && action.performClick(), "use visible Edit text in ZIP action");
            return true;
        });
        await(() -> onMain(() -> {
            View field = find(sheet(), "ZIP text content", true);
            return field instanceof EditText && field.isShown();
        }), "editor loads UTF-8 text");
        onMain(() -> {
            View layout = sheet();
            EditText editor = (EditText) find(layout, "ZIP text content", true);
            check("Original text\n".contentEquals(editor.getText()), "original text made editable without BOM character");
            editor.setText("Updated text\nAnother line\n");
            View save = find(layout, "Save revised copy", false);
            check(save instanceof Button && save.isEnabled() && save.performClick(), "use visible Save revised copy action");
            return true;
        });
        await(() -> saved.isFile() && onMain(() -> sheet() == null), "confirmed edited ZIP copy written and verified");
        check(Arrays.equals(original, Files.readAllBytes(source.toPath())), "original archive remains byte-identical");
        check(Arrays.equals(collisionData, Files.readAllBytes(collision.toPath())), "existing destination is never overwritten");
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(saved)) {
            ZipEntry member = zip.getEntry("note.txt");
            byte[] expected = "\uFEFFUpdated text\r\nAnother line\r\n".getBytes(StandardCharsets.UTF_8);
            byte[] actual = new byte[expected.length];
            try (java.io.DataInputStream input = new java.io.DataInputStream(zip.getInputStream(member))) {
                input.readFully(actual);
                check(Arrays.equals(actual, expected) && input.read() == -1, "copy has exact edited text with BOM and CRLF");
            }
        }
        check(!new File(fixture, "note.txt").exists(), "does not extract the ZIP member to the folder");
    }

    private Object field(String name) throws Exception {
        java.lang.reflect.Field field = FileViewerActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(activity);
    }

    private View sheet() throws Exception {
        AppSheet current = (AppSheet) field("activeSheet");
        return current == null || !current.isShowing() || current.getWindow() == null ? null : current.getWindow().getDecorView();
    }

    private static View find(View root, String expected, boolean description) {
        if (root == null) return null;
        if (description ? expected.contentEquals(root.getContentDescription() == null ? "" : root.getContentDescription())
                : root instanceof TextView && expected.contentEquals(((TextView) root).getText())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = find(group.getChildAt(i), expected, description);
                if (child != null) return child;
            }
        }
        return null;
    }

    private interface Check { boolean call() throws Exception; }

    private boolean onMain(Check predicate) throws Exception {
        AtomicReference<Boolean> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        runOnMainSync(() -> {
            try { result.set(predicate.call()); }
            catch (Throwable failure) { error.set(failure); }
        });
        if (error.get() instanceof Exception) throw (Exception) error.get();
        if (error.get() != null) throw new AssertionError(error.get());
        return Boolean.TRUE.equals(result.get());
    }

    private void await(Check predicate, String detail) throws Exception {
        long until = SystemClock.elapsedRealtime() + 45_000;
        do {
            if (predicate.call()) { check(true, detail); return; }
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < until);
        check(false, detail);
    }

    private void check(boolean value, String detail) {
        if (!value) throw new AssertionError(detail);
        assertions++;
    }
}
