package dev.fastsearch.android;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class BrowserBookmarksTest {
    private static int checks;

    public static void main(String[] args) {
        URI start = url("https://example.com/a");
        URI next = url("https://example.com/b?q=1#part");
        List<URI> input = new ArrayList<>(Arrays.asList(start, next));
        same(BrowserBookmarks.add(input, next), next, start);
        same(input, start, next);
        same(BrowserBookmarks.remove(input, next), start);
        same(BrowserBookmarks.add(input, null), start, next);
        same(BrowserBookmarks.remove(input, null), start, next);
        same(BrowserBookmarks.decode(null));
        same(BrowserBookmarks.decode(""));
        check(BrowserBookmarks.encode(null).isEmpty(), "null list encoded empty");

        URI canonical = url("https://example.com/");
        URI alternative = url("HTTPS://EXAMPLE.COM:443");
        same(BrowserBookmarks.add(Collections.singletonList(canonical), alternative), alternative);
        same(BrowserBookmarks.remove(Collections.singletonList(alternative), canonical));
        same(BrowserBookmarks.decode(canonical+"\n"+alternative), canonical);
        same(BrowserBookmarks.decode(alternative+"\n"+canonical), alternative);
        URI differentPort = url("https://example.com:8443/");
        URI caseSensitive = url("https://example.com/B");
        URI fragment = url("https://example.com/#anchor");
        URI query = url("https://example.com/?q=1");
        URI anotherQuery = url("https://example.com/?q=2");
        same(BrowserBookmarks.decode(String.join("\n", canonical.toString(), differentPort.toString(),
                caseSensitive.toString(), fragment.toString(), query.toString(), anotherQuery.toString())),
                canonical, differentPort, caseSensitive, fragment, query, anotherQuery);
        same(BrowserBookmarks.decode("https://example.com/a%2f\nhttps://example.com/a%2F"),
                url("https://example.com/a%2f"), url("https://example.com/a%2F"));

        String corrupted = String.join("\n", "", "not a URI", "http://example.com/a", "file:///sdcard/a",
                "content://example.com/a", "https://username:password@example.com/",
                "https://localhost/", "https://127.0.0.1/", "https://[::1]/", "https://example.com:123/",
                "https://example.com/ A", "https://example.com/\u202e", "https://example.com/\u0000",
                "https://example.com:bad/", start.toString(), "", next.toString(), "");
        same(BrowserBookmarks.decode(corrupted), start, next);
        same(BrowserBookmarks.add(Arrays.asList(null, url("http://example.com"), start), url("file:///tmp/owned")), start);
        same(BrowserBookmarks.remove(Arrays.asList(url("https://bad.local/"), start), url("https://bad.local/")), start);
        check(BrowserBookmarks.encode(Arrays.asList(null, url("https://bad.local/"), start)).equals(start.toString()),
                "encode sanitizes input and inserts no trailing delimiters");

        URI bengali = url("https://example.com/নথি?q=বাংলা#পাতা");
        URI ascii = url(bengali.toASCIIString());
        check(BrowserBookmarks.encode(Collections.singletonList(bengali)).equals(ascii.toString()),
                "persists ASCII safely without changing the WebView destination");
        same(BrowserBookmarks.decode(BrowserBookmarks.encode(Collections.singletonList(bengali))), ascii);
        same(BrowserBookmarks.remove(Arrays.asList(ascii, next), bengali), next);
        same(BrowserBookmarks.decode("https://example.com/" + repeat("x", 8200) + "\n" + start), start);
        same(BrowserBookmarks.decode(repeat("x", 64 * 8193 + 1)));
        same(BrowserBookmarks.decode(repeat("\n", 64 * 4) + start));

        List<URI> many = new ArrayList<>();
        for (int i = 0; i < 80; i++) many.add(url("https://example.com/page/"+i));
        List<URI> limited = BrowserBookmarks.add(many, next);
        check(limited.size()==BrowserBookmarks.MAX_BOOKMARKS && limited.get(0).equals(next)
                && limited.get(limited.size()-1).equals(many.get(BrowserBookmarks.MAX_BOOKMARKS-2)),
                "new page is prepended with tail eviction and original ordering retained");
        check(BrowserBookmarks.decode(BrowserBookmarks.encode(many)).equals(many.subList(0,BrowserBookmarks.MAX_BOOKMARKS)),
                "encoding and decoding agree at the limit");
        check(BrowserBookmarks.decode(BrowserBookmarks.encode(limited)).equals(limited), "bound round trip");
        check(many.size()==80, "input is not truncated in place");
        for (List<URI> list : Arrays.asList(limited, BrowserBookmarks.remove(many, next),
                BrowserBookmarks.decode(start.toString()))) {
            try {
                list.add(next);
                throw new AssertionError("mutable result");
            } catch (UnsupportedOperationException expected) {
                checks++;
            }
        }
        System.out.println("PASS "+checks+" browser bookmark validation, ordering, corruption, round-trip and bound checks");
    }

    private static URI url(String text) { return URI.create(text); }

    private static String repeat(String text, int times) {
        StringBuilder result = new StringBuilder();
        for (int n=0;n<times;n++) result.append(text);
        return result.toString();
    }

    private static void same(List<URI> actual, URI... expected) {
        // URI.equals normalizes percent escape hex, while bookmark identity intentionally does not.
        check(Arrays.equals(actual.stream().map(URI::toString).toArray(),Arrays.stream(expected).map(URI::toString).toArray()),
                "unexpected bookmark list "+actual+" != "+Arrays.toString(expected));
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        checks++;
    }
}
