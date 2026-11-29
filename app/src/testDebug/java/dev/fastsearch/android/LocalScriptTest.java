package dev.fastsearch.android;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public final class LocalScriptTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        String source = "\uFEFF#!/system/bin/sh\r\n# comment\r\nNAME='World of Files'\r\nprintf 'Hi, %s!\\n' \"\u0024{NAME}\"\r\n";
        String decoded = read(source.getBytes(StandardCharsets.UTF_8));
        check(decoded.startsWith("#!") && !decoded.contains("\r"), "normalize UTF-8 BOM and CRLF to previewed source");
        LocalScript.Result hello = run(decoded);
        check(hello.status == LocalScript.Status.EXITED && hello.exitCode == 0
                && "Hi, World of Files!\n".equals(hello.output), "quote and variable expansion");
        check("hello 3%\tworld 4%\t".equals(run("printf '%s %d%%\\t' hello 3 world 4").output), "numeric and repeated printf template");
        check("a #b#c #literal!\n".equals(run("echo a '#b#c' \\#literal! # not printed").output), "quotes, escapes and inline comments");
        check("前🗂後\n".equals(run("printf '%s\\n' '前🗂後'").output), "ordinary Unicode and valid supplementary codepoints");
        check("literal \u0024HOME \u0060backtick\u0060\n".equals(run("echo 'literal \u0024HOME \u0060backtick\u0060'").output), "single quotes are inert");
        check("1\n".equals(run("false\necho \u0024?").output), "last exit code");
        check(run("set -e\nfalse\necho hidden").output.isEmpty()
                && run("set -e\nfalse\necho hidden").exitCode == 1, "errexit subset");
        check("visible\n".equals(run("set -e\nset +e\nfalse\necho visible").output), "clear errexit");
        check(run("exit 23\necho hidden").exitCode == 23, "explicit exit code");
        check(run("exit 999").status == LocalScript.Status.SCRIPT_ERROR, "exit range");
        check(run("sleep 2.001").status == LocalScript.Status.SCRIPT_ERROR, "sleep duration cap");
        check(run("printf '%b' abc").status == LocalScript.Status.SCRIPT_ERROR, "unsupported format rejected");
        check("app-controlled literal\n".equals(run("VAR='app-controlled literal'\necho \u0024{VAR}").output),
                "variables do not perform shell field splitting");
        check(run("A=''\nB=\nprintf '<%s><%s>' \"\u0024A\" \"\u0024B\"").output.equals("<><>"), "empty values remain literal");

        String[] unsupported = {
                "sh script.sh", "/system/bin/sh script.sh", "su", "busybox echo hi", "pwd", "cat private.txt",
                "chmod 600 file", "cp a b", "curl sample.test", "ping sample.test", "cd x",
                "while true\ntrue", "if true\ntrue", "echo hi; true", "echo hi|echo yes", "echo hi &",
                "echo hi >file", "echo from <file", "echo *", "echo ~/file", "echo [wild]", "echo x?",
                "echo \u0024(SOMETHING)", "echo \"\u0060SOMETHING\u0060\"", "\u0024COMMAND hi", "echo \u0024{VAR:-x}",
                "echo \u0024{VAR", "echo \u00241", "source file.sh", ". file.sh", "eval echo unsafe", "exec echo hi",
                "echo unclosed'quote", "echo ends \\", "echo a\u202Eb", "echo x\u0000y", "echo first\rsecond",
                "export KEY=x", "A=one two", "set -x", "exit a b", "false extra"
        };
        for (String input : unsupported) rejects(input);
        rejects("echo harmless\n" + unsupported[0]);    // Full preflight rejects even after a supported earlier command.
        rejects("exit 0\n" + unsupported[0]);          // Unreachable text still receives full validation.
        StringBuilder commands = new StringBuilder();
        for (int i = 0; i <= LocalScript.COMMAND_LIMIT; i++) commands.append("true\n");
        rejects(commands.toString());

        try { read(new byte[]{(byte)0xc0, (byte)0xa0}); throw new AssertionError("malformed UTF-8"); }
        catch (IOException expected) { check(true, "fail closed on invalid encoding"); }
        byte[] atLimit = new byte[LocalScript.SOURCE_LIMIT];
        Arrays.fill(atLimit, (byte) 'a');
        check(read(atLimit).length() == LocalScript.SOURCE_LIMIT, "exact source cap is allowed");
        try { read(Arrays.copyOf(atLimit, atLimit.length + 1)); throw new AssertionError("oversized read"); }
        catch (IOException expected) { check(true, "full input required, never run truncated preview"); }
        try { LocalScript.read(new ByteArrayInputStream(atLimit), () -> true); throw new AssertionError("cancelled source accepted"); }
        catch (IOException expected) { check(true, "read cancellation"); }
        check(LocalScript.localScriptId("primary:Downloads/Local.sh") && LocalScript.localScriptId("A1B2-C3D4:Owned/x.SH"),
                "bounded ordinary local DocumentsProvider IDs");
        for (String id : new String[]{"primary:../private.sh","primary:folder/../private.sh", "primary:/x.sh", "primary:x.sh.txt",
                "virtual:export.sh","raw:/download.sh","primary:x:split.sh","primary:.","primary:folder//x.sh",
                "primary:folder\\x.sh","cloud:foo.sh", "primary:bad\nname.sh", "primary:foo\u202E.sh"})
            check(!LocalScript.localScriptId(id), "invalid or nonlocal document ID");

        StringBuilder largeText = new StringBuilder();
        for (int i = 0; i < 4_000; i++) largeText.append('x');
        String a = "A='" + largeText + "'\n";
        LocalScript.Result limited = run(a + "echo \u0024A \u0024A \u0024A \u0024A \u0024A");
        check(limited.status == LocalScript.Status.OUTPUT_LIMIT && limited.output.length() == LocalScript.OUTPUT_LIMIT, "output bound");
        check(run(a + "echo \"\u0024A\u0024A\"").status == LocalScript.Status.SCRIPT_ERROR, "combined variable expansion bound");
        LocalScript.Result timeout = run("sleep 2\nsleep 2\nsleep 2\necho too-late");
        check(timeout.status == LocalScript.Status.TIMED_OUT && timeout.output.isEmpty(), "global timeout");
        AtomicBoolean cancel = new AtomicBoolean();
        AtomicReference<LocalScript.Result> cancelled = new AtomicReference<>();
        LocalScript.Program waiting = LocalScript.compile("echo started\nsleep 2\necho ignored");
        Thread thread = new Thread(() -> cancelled.set(waiting.run(cancel::get)));
        thread.start();
        Thread.sleep(60);
        cancel.set(true);
        thread.join(1_000);
        check(!thread.isAlive() && cancelled.get() != null && cancelled.get().status == LocalScript.Status.CANCELLED
                && !cancelled.get().output.contains("ignored"), "fast cooperative cancellation");
        System.out.println("PASS " + checks + " bounded local script assertions.");
    }

    private static LocalScript.Result run(String source) throws LocalScript.Unsupported {
        return LocalScript.compile(source).run(() -> false);
    }
    private static void rejects(String source) throws Exception {
        try { LocalScript.compile(source); throw new AssertionError("Unexpected script accepted: " + source); }
        catch (LocalScript.Unsupported expected) { check(expected.line > 0, "provide exact unsupported line"); }
    }
    private static String read(byte[] source) throws Exception {
        return LocalScript.read(new ByteArrayInputStream(source), () -> false);
    }
    private static void check(boolean valid, String message) { checks++; if (!valid) throw new AssertionError(message); }
}
