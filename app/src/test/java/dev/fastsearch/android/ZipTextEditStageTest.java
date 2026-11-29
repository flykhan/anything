package dev.fastsearch.android;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class ZipTextEditStageTest {
    private static final String SOURCE = "docs/notes.txt";
    private static final byte[] ORIGINAL = "\ufeffThe old text.\r\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] REPLACEMENT = "\ufeffLonger text with café, and 日本語.\r\nAnother line.\r\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] RAW = new byte[32_801];
    private static int passed;

    public static void main(String[] args) throws Exception {
        new Random(9120).nextBytes(RAW);
        Path home = Files.createTempDirectory("anything-zip-edit-stage-");
        try {
            roundTrip(home, false, REPLACEMENT);
            roundTrip(home, true, REPLACEMENT);
            roundTrip(home, false, new byte[0]);
            verifiedBackup(home);
            negativeCases(home);
            System.out.println("PASS " + passed + " ZIP text-edit staging checks");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(home)) {
                Path[] entries = paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
                for (Path path : entries) Files.delete(path);
            }
        }
    }

    private static void roundTrip(Path home, boolean stored, byte[] replacement) throws Exception {
        Path source = Files.createTempFile(home, "original-", ".zip");
        fixture(source, stored);
        byte[] original = Files.readAllBytes(source);
        Path stage = Files.createTempFile(home, "candidate-", ".zip");
        try (FileChannel input = FileChannel.open(source, StandardOpenOption.READ);
                FileChannel output = FileChannel.open(stage, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            check(Arrays.equals(ZipTextEditStage.readText(input, SOURCE), ORIGINAL), "read original UTF-8 text verbatim");
            ZipTextEditStage.write(input, output, SOURCE, replacement);
            check(Arrays.equals(ZipTextEditStage.readText(output, SOURCE), replacement), "candidate reads exact edited bytes");
            List<ZipDirectory.Entry> before = ZipDirectory.readForIntegrity(input).entries;
            List<ZipDirectory.Entry> after = ZipDirectory.readForIntegrity(output).entries;
            check(before.size() == 4 && after.size() == 4, "preserve complete directory");
            for (int i = 0; i < before.size(); i++) {
                ZipDirectory.Entry a = before.get(i), b = after.get(i);
                check(a.rawName.equals(b.rawName) && a.method == b.method && a.flags == b.flags, "preserve order, method and flags");
                if (a.rawName.equals(SOURCE)) continue;
                // Positive check at the compressed-record level, not just decoded equality.
                check(Arrays.equals(span(input, before, i), span(output, after, i)), "keep untouched local bytes " + a.rawName);
            }
        }
        try (ZipFile old = new ZipFile(source.toFile()); ZipFile changed = new ZipFile(stage.toFile())) {
            check(old.getComment().equals(changed.getComment()), "archive comment is preserved");
            ZipEntry before = old.getEntry("image.bin"), after = changed.getEntry("image.bin");
            check(before.getComment().equals(after.getComment()) && before.getTime() == after.getTime()
                    && Arrays.equals(before.getExtra(), after.getExtra()), "preserve untouched member metadata");
            check(Arrays.equals(Files.readAllBytes(source), original), "never write to original");
            try (java.io.InputStream input = changed.getInputStream(after)) {
                byte[] content = new byte[RAW.length];
                new java.io.DataInputStream(input).readFully(content);
                check(Arrays.equals(content, RAW) && input.read() == -1, "external ZIP reader agrees about unchanged bytes");
            }
        }
    }

    private static byte[] span(FileChannel file, List<ZipDirectory.Entry> records, int i) throws Exception {
        ZipDirectory.Entry entry = records.get(i);
        long end = i + 1 == records.size() ? entry.boundary : records.get(i + 1).offset;
        ByteBuffer raw = ByteBuffer.allocate((int) (end - entry.offset));
        while (raw.hasRemaining()) {
            int n = file.read(raw, entry.offset + raw.position());
            if (n <= 0) throw new IOException("fixture truncated");
        }
        return raw.array();
    }

    private static void verifiedBackup(Path home) throws Exception {
        Path source = Files.createTempFile(home, "baseline-", ".zip");
        Path backup = Files.createTempFile(home, "backup-", ".zip");
        Path stage = Files.createTempFile(home, "edit-", ".zip");
        fixture(source, false);
        byte[] bytes = Files.readAllBytes(source);
        try (FileChannel input = FileChannel.open(source, StandardOpenOption.READ);
                FileChannel backupChannel = FileChannel.open(backup, StandardOpenOption.READ, StandardOpenOption.WRITE);
                FileChannel stageChannel = FileChannel.open(stage, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            ZipTextEditStage.Receipt receipt = ZipTextEditStage.prepare(input, backupChannel, stageChannel, SOURCE, REPLACEMENT);
            check(receipt.originalSha256.matches("[0-9a-f]{64}") && receipt.editedSha256.matches("[0-9a-f]{64}")
                    && !receipt.originalSha256.equals(receipt.editedSha256), "prepare returns separate cryptographic receipts");
            check(Arrays.equals(bytes, Files.readAllBytes(source)), "preparation never mutates the original");
            check(Arrays.equals(bytes, Files.readAllBytes(backup)), "verified backup is byte-identical to the original");
            check(Arrays.equals(REPLACEMENT, ZipTextEditStage.readText(stageChannel, SOURCE)), "verified edited stage contains new text");
            boolean refused = false;
            try { ZipTextEditStage.prepare(input, backupChannel, stageChannel, SOURCE, REPLACEMENT); }
            catch (IOException expected) { refused = true; }
            check(refused && Arrays.equals(bytes, Files.readAllBytes(backup)), "never reuses or overwrites a populated backup");
        }
    }

    private static void negativeCases(Path home) throws Exception {
        Path source = Files.createTempFile(home, "fixture-", ".zip");
        fixture(source, false);
        byte[] original = Files.readAllBytes(source);
        reject(home, original, SOURCE, new byte[] {0, 1, 2}, "invalid replacement cannot be staged");
        reject(home, original, "image.bin", REPLACEMENT, "binary member is not a text editor target");
        reject(home, original, "docs/missing.txt", REPLACEMENT, "entry must still exist");
        reject(home, original, "docs/", REPLACEMENT, "directory cannot be edited");
        reject(home, original, SOURCE, new byte[ZipTextEditStage.MAX_TEXT_BYTES + 1], "reject oversized replacement");
        byte[] split = original.clone();
        int ending = signature(split, 0x06054b50);
        split[ending + 4] = 1;
        reject(home, split, SOURCE, REPLACEMENT, "reject multi-volume archive");
        byte[] protectedZip = original.clone();
        protectedZip[signature(protectedZip, 0x02014b50) + 8] |= 1;
        reject(home, protectedZip, SOURCE, REPLACEMENT, "reject encrypted archive");
        byte[] damaged = original.clone();
        try (FileChannel input = FileChannel.open(source, StandardOpenOption.READ)) {
            ZipDirectory.Entry oldImage = ZipDirectory.readForIntegrity(input).entries.get(2);
            int start = (int) oldImage.offset + 30 + "image.bin".length();
            damaged[start + 400] ^= 8;
        }
        reject(home, damaged, SOURCE, REPLACEMENT, "reject source with a damaged unrelated entry");
        Path signed = Files.createTempFile(home, "signature-marker-", ".zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(signed))) {
            add(out, SOURCE, ORIGINAL, false, "notes");
            add(out, "META-INF/FIXTURE.SF", new byte[0], true, "synthetic signature marker");
        }
        reject(home, Files.readAllBytes(signed), SOURCE, REPLACEMENT, "do not invalidate a JAR-style signature");

    }

    private static int signature(byte[] data, int signature) {
        for (int i = 0; i < data.length - 4; i++) {
            if (data[i] == (byte) signature && data[i + 1] == (byte) (signature >>> 8)
                    && data[i + 2] == (byte) (signature >>> 16) && data[i + 3] == (byte) (signature >>> 24))
                return i;
        }
        throw new AssertionError("missing fixture signature");
    }

    private static void reject(Path home, byte[] bytes, String name, byte[] data, String what) throws Exception {
        Path source = Files.createTempFile(home, "reject-", ".zip"), stage = Files.createTempFile(home, "unused-", ".zip");
        Files.write(source, bytes);
        boolean rejected = false;
        try (FileChannel input = FileChannel.open(source, StandardOpenOption.READ);
                FileChannel output = FileChannel.open(stage, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            try { ZipTextEditStage.write(input, output, name, data); }
            catch (IOException expected) { rejected = true; }
        }
        check(rejected && Files.size(stage) == 0 && Arrays.equals(Files.readAllBytes(source), bytes), what);
    }

    private static void fixture(Path source, boolean stored) throws IOException {
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(source))) {
            output.setComment("Fixture author’s archive note");
            add(output, "docs/", new byte[0], false, "folder");
            add(output, SOURCE, ORIGINAL, stored, "notes");
            add(output, "image.bin", RAW, true, "to be preserved without recompression");
            add(output, "salute.txt", "Hello, world.".getBytes(StandardCharsets.UTF_8), false, "hello");
        }
    }

    private static void add(ZipOutputStream zip, String name, byte[] data, boolean stored, String comment) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setComment(comment);
        entry.setLastModifiedTime(java.nio.file.attribute.FileTime.fromMillis(1_606_710_300_000L));
        if (stored) {
            CRC32 crc = new CRC32();
            crc.update(data);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(data.length);
            entry.setCrc(crc.getValue());
        }
        zip.putNextEntry(entry);
        zip.write(data);
        zip.closeEntry();
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        passed++;
    }
}
