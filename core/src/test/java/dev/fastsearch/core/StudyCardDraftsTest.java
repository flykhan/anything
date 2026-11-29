package dev.fastsearch.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class StudyCardDraftsTest {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        if (args.length > 0) { System.out.println(StudyCardDrafts.OUTPUT_SCHEMA); return; }
        String first = "{\"front\":\"Cafe\\u0301\",\"back\":\"বাংলা\\nA/B\"}";
        String same = "{\"back\":\"বাংলা\\r\\nA/B\",\"front\":\"Café  \"}";
        String conflict = "{\"front\":\"Café\",\"back\":\"Different copy\"}";
        String reverse = "{\"front\":\"বাংলা\\nA/B\",\"back\":\"Café\"}";
        String actionText = "{\"front\":\"<script>not an action</script>\",\"back\":\"=1+1\"}";
        List<StudyCardDrafts.Draft> cards = parse("[ " + first + "," + same + "," + conflict + "," + reverse + "," + actionText + " ]");
        check(cards.size() == 5 && cards.get(0).back.equals("বাংলা\nA/B"));
        check(cards.get(1).front.equals("Café  ") && cards.get(4).back.equals("=1+1"));
        List<StudyCardDrafts.Review> reviewed = StudyCardDrafts.review(cards, Arrays.asList(
                new StudyCardDrafts.Existing("Café", "বাংলা\nA/B")));
        check(reviewed.get(0).finding == StudyCardDrafts.Finding.MATCHES_EXISTING);
        check(reviewed.get(1).finding == StudyCardDrafts.Finding.MATCHES_EXISTING);
        check(reviewed.get(2).finding == StudyCardDrafts.Finding.SAME_FRONT_REVIEW);
        check(reviewed.get(3).finding == StudyCardDrafts.Finding.NEW);
        check(reviewed.get(4).finding == StudyCardDrafts.Finding.NEW);
        check(StudyCardDrafts.review(cards, Collections.emptyList()).get(1).finding
                == StudyCardDrafts.Finding.REPEATED_DRAFT);
        check(StudyCardDrafts.review(parse("[{\"front\":\"US\",\"back\":\"Country\"}]"),
                Arrays.asList(new StudyCardDrafts.Existing("us", "Country"))).get(0).finding
                == StudyCardDrafts.Finding.NEW);
        check(parse("[]").isEmpty());
        check(parse("[{\"front\":\"\\uD83D\\uDE00\",\"back\":\"emoji\"}]").get(0).front.equals("😀"));
        check(parse("[{\"front\":\"\u0995\u09CD\u200D\u09B7\",\"back\":\"Bengali joiner\"}]").size() == 1);
        bad("{\"cards\":" + "[ " + first + " ],\"file\":\"x\"}");
        bad("{\"cards\":[ " + first + " ],\"cards\":[]}");
        bad("{\"cards\":[{\"front\":\"A\",\"\\u0066ront\":\"B\"}]}");
        bad("{\"cards\":[{\"front\":\"A\",\"back\":\"B\",\"export\":true}]}");
        bad("{\"cards\":[{\"front\":\"A\",\"back\":{\"command\":\"read\"}}]}");
        bad("{\"cards\":[{\"front\":\"A\",\"back\":null}]}");
        bad("{\"cards\":[{\"front\":\"A\"}]}");
        bad("{\"cards\":[{\"front\":\"\\u00a0\\u200b\",\"back\":\"B\"}]}");
        bad("{\"cards\":[{\"front\":\"\\u202EA\",\"back\":\"B\"}]}");
        bad("{\"cards\":[{\"front\":\"\\u0000A\",\"back\":\"B\"}]}");
        bad("{\"cards\":[{\"front\":\"\\uD800\",\"back\":\"B\"}]}");
        bad("{\"cards\":[{\"front\":\"\\u+001A\",\"back\":\"B\"}]}");
        bad("{\"cards\":[{\"front\":\"A\nB\",\"back\":\"B\"}]}");
        bad("{\"cards\":[ " + first + ",]}");
        bad("{\"cards\":[ " + first + " ]}{}");
        bad("Text before JSON: {\"cards\":[]}");
        bad("```json\n{\"cards\":[]}\n```");
        bad("\ufeff{\"cards\":[]}");
        check(parse("[{\"front\":\"" + repeated('a', 512) + "\",\"back\":\"" + repeated('b', 1024) + "\"}]")
                .get(0).back.length() == 1024);
        bad("{\"cards\":[{\"front\":\"" + repeated('a', 513) + "\",\"back\":\"foo\"}]}");
        bad("{\"cards\":[{\"front\":\"foo\",\"back\":\"" + repeated('a', 1025) + "\"}]}");
        String many = String.join(",", Collections.nCopies(12, first));
        check(parse("[" + many + "]").size() == 12);
        bad("{\"cards\":[" + many + "," + first + "]}");
        throwsInvalid(() -> StudyCardDrafts.parse(new byte[StudyCardDrafts.MAX_REPLY_BYTES + 1]));
        throwsInvalid(() -> StudyCardDrafts.parse(new byte[]{(byte) 0xc3, 0x20}));
        throwsInvalid(() -> StudyCardDrafts.review(cards, Collections.nCopies(2_001,
                new StudyCardDrafts.Existing("test", "card"))));
        try {
            reviewed.clear();
            throw new AssertionError("mutable review");
        } catch (UnsupportedOperationException ok) { assertions++; }
        System.out.println("PASS " + assertions + " study draft/privacy boundary shape and duplicate tests");
    }

    private static List<StudyCardDrafts.Draft> parse(String cardArray) throws IOException {
        return StudyCardDrafts.parse(("{\"cards\":" + cardArray + "}").getBytes(StandardCharsets.UTF_8));
    }
    private static void bad(String rawJson) throws Exception {
        throwsInvalid(() -> StudyCardDrafts.parse(rawJson.getBytes(StandardCharsets.UTF_8)));
    }
    private static void throwsInvalid(Call call) throws Exception {
        try { call.run(); } catch (IOException expected) { assertions++; return; }
        throw new AssertionError("invalid input accepted");
    }
    private interface Call { void run() throws Exception; }
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError(assertions + ": wrong draft validation");
        assertions++;
    }
    private static String repeated(char c, int n) {
        char[] chars = new char[n]; Arrays.fill(chars, c); return new String(chars);
    }
}
