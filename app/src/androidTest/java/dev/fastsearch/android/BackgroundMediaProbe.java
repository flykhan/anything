package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.system.Os;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

/** Fixture-scoped debug instrument: never inspects files or notifications from another package. */
public final class BackgroundMediaProbe extends Instrumentation {
    private Activity activity;
    private File fixture;
    private Context target;
    private int assertions;

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        boolean passed = false;
        try {
            runChecks();
            passed = true;
            result.putString("stream", "PASS " + assertions + " background playback assertions.\n");
        } catch (Throwable failure) {
            java.io.StringWriter trace = new java.io.StringWriter();
            failure.printStackTrace(new java.io.PrintWriter(trace));
            result.putString("stream", trace.toString());
        } finally {
            if (target != null) runOnMainSync(() -> {
                BackgroundMediaService.stop(target);
                if (activity != null) activity.finish();
            });
            if (fixture != null) fixture.delete();
        }
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void runChecks() throws Exception {
        target = getTargetContext();
        check(BuildConfig.DEBUG && target.getPackageName().endsWith(".fresh"), "isolated debug package only");
        fixture = File.createTempFile("Background-private-", ".wav", target.getCacheDir()).getCanonicalFile();
        writeWav(fixture);
        String identity = RootFileProvider.identity(Os.stat(fixture.getAbsolutePath()));
        try {
            BackgroundMediaService.Source.openLocal(target, fixture.getPath(), "Different identity").close();
            throw new AssertionError("Source must reject mismatched identity");
        } catch (java.io.IOException expected) { check(true, "stale preview identity rejected"); }
        activity = startActivitySync(new Intent(target, ProbeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(() -> main(() -> activity.hasWindowFocus()), "focused activity");
        try (BackgroundMediaService.Source source = BackgroundMediaService.Source.openLocal(target, fixture.getPath(), identity)) {
            check(main(() -> BackgroundMediaService.start(activity, source, 4_000, 1f, false)), "visible explicit handoff queues");
        }
        // Closing the caller's handle immediately cannot close the transferred descriptor.
        await(() -> state(controller()) == PlaybackState.STATE_PLAYING, "service session starts");
        final MediaController controller = controller();
        check(controller != null, "one service-owned controller");
        check(controller.getPlaybackState().getPosition() >= 3500, "continues near the starting position");
        MediaMetadata metadata = controller.getMetadata();
        check(metadata != null && "Local audio".equals(metadata.getString(MediaMetadata.METADATA_KEY_TITLE))
                && !metadata.getString(MediaMetadata.METADATA_KEY_TITLE).contains(fixture.getName()), "system title contains no file name");
        runOnMainSync(activity::finish);
        waitForIdleSync();
        check(main(BackgroundMediaService::isActive) && state(controller) == PlaybackState.STATE_PLAYING,
                "finishing the viewer does not stop an explicitly transferred session");
        controller.getTransportControls().pause();
        await(() -> state(controller) == PlaybackState.STATE_PAUSED, "system media pause");
        controller.getTransportControls().play();
        await(() -> state(controller) == PlaybackState.STATE_PLAYING, "system media play");
        controller.getTransportControls().stop();
        await(() -> !main(BackgroundMediaService::isActive) && controller() == null, "stop releases the service notification and player");
    }

    private static void writeWav(File output) throws java.io.IOException {
        int dataSize = 16_000 * 2 * 40;
        byte[] header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + dataSize)
                .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(16_000).putInt(32_000)
                .putShort((short) 2).putShort((short) 16)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(dataSize).array();
        try (FileOutputStream stream = new FileOutputStream(output)) {
            stream.write(header);
            byte[] zeros = new byte[16_000];
            for (int bytes = dataSize; bytes > 0; bytes -= zeros.length) stream.write(zeros);
        }
    }

    private MediaController controller() {
        NotificationManager manager = target.getSystemService(NotificationManager.class);
        for (StatusBarNotification item : manager.getActiveNotifications()) {
            if (!"background-playback".equals(item.getNotification().getChannelId())) continue;
            MediaSession.Token token = item.getNotification().extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
            if (token != null) return new MediaController(target, token);
        }
        return null;
    }

    private static int state(MediaController controller) {
        if (controller == null) return 0;
        PlaybackState state = controller.getPlaybackState();
        return state == null ? 0 : state.getState();
    }

    private boolean main(BooleanSupplier action) {
        boolean[] result = {false};
        runOnMainSync(() -> result[0] = action.getAsBoolean());
        return result[0];
    }

    private void await(BooleanSupplier condition, String label) {
        long end = SystemClock.elapsedRealtime() + 20_000;
        while (SystemClock.elapsedRealtime() < end) {
            if (condition.getAsBoolean()) { check(true, label); return; }
            SystemClock.sleep(60);
        }
        throw new AssertionError("Timed out: " + label);
    }

    private void check(boolean condition, String label) {
        assertions++;
        if (!condition) throw new AssertionError(label);
    }
}
