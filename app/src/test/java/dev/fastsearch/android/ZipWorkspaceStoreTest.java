package dev.fastsearch.android;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Runs the actual Android-independent workspace store against only synthetic temporary ZIPs. */
public final class ZipWorkspaceStoreTest {
    private static int assertions;
    private static final String NAME = "nested/notes.txt";
    private static final byte[] ORIGINAL_TEXT = "\ufeffবাংলা original\r\nsecond\r\n".getBytes(StandardCharsets.UTF_8);
    public static void main(String[] arg) throws Exception {
        Path test = Files.createTempDirectory("anything-synthetic-zip-");
        try {
            byte[] original = create(ORIGINAL_TEXT);
            ZipWorkspaceStore store = new ZipWorkspaceStore(test,ZipWorkspaceStoreTest::sync);
            check(store.projects().isEmpty(), "fresh workspace does not auto-import");
            refused(() -> store.importCopy(new ByteArrayInputStream(new byte[]{1,2,3}),"Not a zip"));
            check(store.projects().isEmpty(),"failed import leaves no visible project");
            refused(() -> store.importCopy(new ByteArrayInputStream(pathTraversal()),"Untrusted.zip"));
            check(store.projects().isEmpty(),"unsafe archive is rejected before private publication");
            ZipWorkspaceStore.Project project = store.importCopy(new ByteArrayInputStream(original),"Original বাংলা.zip");
            check(project.label.equals("Original বাংলা.zip"),"Unicode display label");
            check(store.projects().size()==1,"private import published one project");
            ZipWorkspaceStore.View before = store.open(project.id);
            check(before.members.equals(java.util.Collections.singletonList(NAME))&&before.backups.isEmpty(),
                    "only supported text shown and no fabricated history");
            equal(original,export(store,before),"read-only import preserves byte-for-byte ZIP");
            ZipWorkspaceStore.Draft draft = store.edit(project.id,NAME,before.revision);
            check(draft.text.equals("বাংলা original\nsecond\n")&&draft.bom&&draft.crlf,"UTF-8 BOM/CRLF editable normalization");
            refused(() -> store.save(draft,draft.text));
            check(store.open(project.id).backups.isEmpty(),"no-change operation creates no backup");
            ZipWorkspaceStore.Save edit = store.save(draft,"Changed বাংলা\nsecond\n");
            ZipWorkspaceStore.View changed = store.open(project.id);
            check(changed.revision.equals(edit.revision)&&changed.backups.size()==1
                    &&changed.backups.get(0).digest.equals(before.revision),"backup is persisted independently and records original revision");
            Path archive = test.resolve("managed-zip-v1").resolve(project.id);
            equal(original,Files.readAllBytes(archive.resolve(edit.backup.name)), "verified backup is byte exact");
            ByteArrayOutputStream backupCopy = new ByteArrayOutputStream();
            store.exportBackup(project.id,edit.backup.name,backupCopy);
            equal(original,backupCopy.toByteArray(),"direct backup export is byte exact without changing active revision");
            check(store.open(project.id).revision.equals(changed.revision),"exporting backup does not change active archive");
            byte[] revised = export(store,changed);
            equal("\ufeffChanged বাংলা\r\nsecond\r\n".getBytes(StandardCharsets.UTF_8),entry(revised,NAME),
                    "edited member preserves BOM and original newline convention");
            equal(entry(original,"media/payload.bin"),entry(revised,"media/payload.bin"),"untouched binary content");
            refused(() -> store.export(project.id,before.revision,new ByteArrayOutputStream()));
            refused(() -> store.save(draft,"late writer with stale revision"));
            refused(() -> store.restore(project.id,changed.revision,"../outside.zip"));
            check(store.open(project.id).backups.size()==1,"stale requests create no new backups");
            // New store instance proves it does not depend on Activity, process memory or backup objects.
            ZipWorkspaceStore reopened = new ZipWorkspaceStore(test,ZipWorkspaceStoreTest::sync);
            ZipWorkspaceStore.View persisted = reopened.open(project.id);
            check(persisted.revision.equals(changed.revision)&&persisted.backups.size()==1,"active and history reopen from disk");
            ZipWorkspaceStore.Save restored = reopened.restore(project.id,persisted.revision,persisted.backups.get(0).name);
            ZipWorkspaceStore.View after = reopened.open(project.id);
            equal(original,export(reopened,after),"explicit restore presents original byte-exact archive");
            equal(revised,Files.readAllBytes(archive.resolve(restored.backup.name)),"restore backs up the now previous edited version");
            check(after.backups.size()==2,"restore retained both immutable revisions");
            refused(() -> reopened.restore(project.id,after.revision,edit.backup.name));
            // Concurrent candidate writers using the actual same process-owned lock.
            ZipWorkspaceStore.Draft shared = reopened.edit(project.id,NAME,after.revision);
            CountDownLatch gate = new CountDownLatch(1);
            AtomicInteger winners = new AtomicInteger(), stale = new AtomicInteger();
            Thread[] threads = new Thread[2];
            for (int i=0;i<2;i++) {
                final int choice=i;
                threads[i]=new Thread(() -> {
                    try { gate.await(); reopened.save(shared,"writer "+choice); winners.incrementAndGet(); }
                    catch (IOException expected) { stale.incrementAndGet(); }
                    catch (InterruptedException impossible) { throw new AssertionError(impossible); }
                });
                threads[i].start();
            }
            gate.countDown();
            for (Thread thread : threads) thread.join();
            check(winners.get()==1&&stale.get()==1,"exactly one concurrent save wins; stale one refuses");
            ZipWorkspaceStore.View latest = reopened.open(project.id);
            Path oldest = archive.resolve(edit.backup.name);
            // This bypasses production deliberately, to test readback of a corrupt private backup.
            Files.write(oldest,new byte[]{99},StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING);
            refused(() -> reopened.restore(project.id,latest.revision,edit.backup.name));
            check(reopened.open(project.id).revision.equals(latest.revision),"corrupt backup cannot replace active");
            Path symlinkProject = (archive.getParent()).resolve("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
            Files.createSymbolicLink(symlinkProject,archive);
            refused(() -> reopened.open(symlinkProject.getFileName().toString()));
            check(reopened.projects().size()==1,"synthetic linked project is outside workspace scope");
            final int[] barriers = {0};
            ZipWorkspaceStore failsLate = new ZipWorkspaceStore(test,dir -> {
                if (++barriers[0]==3) throw new IOException("synthetic late sync error");
                sync(dir);
            });
            ZipWorkspaceStore.Draft finalDraft= failsLate.edit(project.id,NAME,latest.revision);
            try { failsLate.save(finalDraft,"last bytes"); throw new AssertionError("missing uncertainty"); }
            catch (ZipWorkspaceStore.CommitUncertain expected) {
                check(expected.backup!=null,"late failure reports exact verified backup");
                verifyDigest(latest.revision, archive.resolve(expected.backup.name));
            }
            check("last bytes".equals(reopened.edit(project.id,NAME,reopened.open(project.id).revision).text),
                    "late failure never auto-restores or claims no change");
            check(ZipWorkspaceStore.cleanLabel("../a?b:x.xx").equals(".._a_b_x.xx.zip"),"provider labels safely become display strings");
            System.out.println("PASS "+assertions+" actual ZIP workspace store checks");
        } finally {
            try (java.util.stream.Stream<Path> walk=Files.walk(test)) {
                for (Path path : (Iterable<Path>)walk.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
    }
    private static void sync(Path dir) throws IOException {
        try (FileChannel f=FileChannel.open(dir,StandardOpenOption.READ)) { f.force(true); }
    }
    private static byte[] export(ZipWorkspaceStore s,ZipWorkspaceStore.View v) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        s.export(v.project.id,v.revision,b); return b.toByteArray();
    }
    private static void verifyDigest(String expected,Path file) throws IOException {
        try (FileChannel f=FileChannel.open(file,StandardOpenOption.READ)) {
            check(expected.equals(ZipTextEditStage.sha256(f,f.size())),"late-failure backup digest matches previous active revision");
        }
    }
    private static byte[] create(byte[] text) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        try (ZipOutputStream z=new ZipOutputStream(b,StandardCharsets.UTF_8)) {
            z.putNextEntry(new ZipEntry(NAME)); z.write(text); z.closeEntry();
            z.putNextEntry(new ZipEntry("media/payload.bin")); z.write(new byte[]{-1,2,3,-4}); z.closeEntry();
        }
        return b.toByteArray();
    }
    private static byte[] pathTraversal() throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        try (ZipOutputStream z=new ZipOutputStream(b,StandardCharsets.UTF_8)) {
            z.putNextEntry(new ZipEntry("../outside.txt")); z.write(1); z.closeEntry();
        }
        return b.toByteArray();
    }
    private static byte[] entry(byte[] bytes,String name) throws IOException {
        try (ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(bytes),StandardCharsets.UTF_8)) {
            for (ZipEntry e;(e=z.getNextEntry())!=null;) if (e.getName().equals(name)) {
                ByteArrayOutputStream b=new ByteArrayOutputStream();
                byte[] chunk=new byte[128]; for(int n;(n=z.read(chunk))!=-1;) b.write(chunk,0,n);
                return b.toByteArray();
            }
        }
        throw new IOException("entry absent");
    }
    private interface Action { void run() throws IOException; }
    private static void refused(Action test) throws IOException {
        try { test.run(); throw new AssertionError("Unsafe operation unexpectedly succeeded"); }
        catch (IOException expected) { assertions++; }
    }
    private static void equal(byte[] a,byte[] b,String message) { check(Arrays.equals(a,b),message); }
    private static void check(boolean v,String message) { if(!v)throw new AssertionError(message); assertions++; }
}
