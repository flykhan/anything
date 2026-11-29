package dev.fastsearch.android;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** A bounded, unauthenticated metadata lookup; no downloaded code, APKs, or redirected requests. */
final class GitHubReleaseLookup {
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;
    private static final int TIMEOUT_MS = 5_000;

    static final class Latest {
        final UpdateRoute.Release release;
        final boolean matchingApk;
        Latest(UpdateRoute.Release release, boolean matchingApk) {
            this.release = release;
            this.matchingApk = matchingApk;
        }
    }

    private GitHubReleaseLookup() {}

    static Latest fetch(UpdateRoute.Edition edition) throws IOException, JSONException {
        HttpsURLConnection request = (HttpsURLConnection) new URL(UpdateRoute.GITHUB_API).openConnection();
        request.setInstanceFollowRedirects(false);
        request.setUseCaches(false);
        request.setConnectTimeout(TIMEOUT_MS);
        request.setReadTimeout(TIMEOUT_MS);
        request.setRequestProperty("Accept", "application/vnd.github+json");
        request.setRequestProperty("User-Agent", "Anything-Android-Update-Check");
        request.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        try {
            if (request.getResponseCode() != HttpsURLConnection.HTTP_OK)
                throw new IOException("Release lookup is unavailable");
            try (InputStream body = request.getInputStream()) {
                return decode(new String(readBounded(body), StandardCharsets.UTF_8), edition);
            }
        } finally {
            request.disconnect();
        }
    }

    static byte[] readBounded(InputStream body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        long deadline = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) + TIMEOUT_MS;
        for (int read; (read = body.read(buffer)) != -1; ) {
            if (Thread.currentThread().isInterrupted()
                    || java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) > deadline)
                throw new InterruptedIOException("Release lookup timed out");
            if (read > MAX_RESPONSE_BYTES - bytes.size()) throw new IOException("Release metadata too large");
            bytes.write(buffer, 0, read);
        }
        return bytes.toByteArray();
    }

    static Latest decode(String json, UpdateRoute.Edition edition) throws IOException, JSONException {
        JSONObject response = new JSONObject(json);
        if (response.getBoolean("draft") || response.getBoolean("prerelease"))
            throw new IOException("Release is not public and stable");
        UpdateRoute.Release release = UpdateRoute.Release.parse(response.getString("tag_name"));
        if (release == null) throw new IOException("Unknown release version");
        String expected = release.download(edition);
        if (expected != null) {
            JSONArray assets = response.getJSONArray("assets");
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset != null && edition.asset.equals(asset.optString("name"))
                        && "uploaded".equals(asset.optString("state")) && asset.optLong("size") > 0
                        && expected.equals(asset.optString("browser_download_url")))
                    return new Latest(release, true);
            }
        }
        return new Latest(release, false);
    }
}