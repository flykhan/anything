package dev.fastsearch.android;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

import dev.fastsearch.core.FileEntry;
import dev.fastsearch.core.FileEntryTable;

public final class IndexDiscoveryDatesTest {
    public static void main(String[] args) {
        String camera = "/files/DCIM/Screenshots";
        String downloads = "/files/Download";
        FileEntry baseline = file(downloads + "/existing.pdf", 50);
        FileEntry old = file(downloads + "/existing-newer.pdf", 80).withDiscovery(20, 1);
        FileEntry sameOldLowerMtime = file(old.path(), 2);
        FileEntry screenshot = file(camera + "/scr.png", 500);
        FileEntry copied = file(downloads + "/archived.zip", 1);
        FileEntry recovered = file("/files/previously-denied/history.txt", 40);
        FileEntry unknown = file("/other/reconnected/a.pdf", 30);
        FileEntry nested = file(downloads + "/new-folder/content.txt", 4);
        FileEntry deniedRoot = file("/files/Download/private/node.txt", 51);
        FileEntry moved = file(downloads + "/renamed.pdf", old.modified);
        FileEntryTable previous = table(baseline, old);
        Set<String> readable = set("/files", camera, downloads, "/files/Download/private");
        Set<String> denied = set("/files/previously-denied");
        Set<String> observed = set(downloads + "/new-folder", "/files/previously-denied");
        FileEntryTable delta = table(baseline, sameOldLowerMtime, screenshot, copied, recovered, unknown, nested, deniedRoot, moved);
        IndexDiscoveryDates.apply(previous, readable, denied, delta, observed, 70, 2,
                entry -> entry != deniedRoot, () -> {});
        check(delta.get(baseline) == baseline, "baseline date is never backfilled");
        check(delta.get(sameOldLowerMtime).firstSeen() == 20 && delta.get(sameOldLowerMtime).modified == 2, "editing does not restamp history");
        check(delta.get(screenshot).firstSeen() == 70 && delta.get(copied).firstSeen() == 70
                && delta.get(copied).modified == 1, "discovery is independent of preserved source mtime");
        check(delta.get(nested).firstSeen() == 70, "new verified subtree below known parent");
        check(delta.get(recovered).firstSeen() == 0 && delta.get(unknown).firstSeen() == 0 && delta.get(deniedRoot).firstSeen() == 0,
                "denied and unverified scopes do not get dates");
        check(delta.get(moved).firstSeen() == 70 && previous.get(old).firstSeen() == 20, "rename is a newly observed path; no guessed identity mapping");
        FileEntryTable priorKnown = table(delta.get(copied));
        FileEntryTable noClock = table(copied, screenshot);
        IndexDiscoveryDates.apply(priorKnown, readable, denied, noClock, observed, 0, 3, entry -> true, () -> {});
        check(noClock.get(copied).firstSeen() == 70 && noClock.get(screenshot).firstSeen() == 0, "invalid or suspended clock preserves only recorded dates");
        FileEntryTable afterProvenDelete = table();
        FileEntryTable recreated = table(copied);
        IndexDiscoveryDates.apply(afterProvenDelete, readable, denied, recreated, observed, 10, 3, entry -> true, () -> {});
        check(recreated.get(copied).firstSeen() == 10, "reappearance following proven removal uses actual wall clock, no fabricated date");
        FileEntry recreatedRow = recreated.get(copied);
        List<FileEntry> rows = Arrays.asList(recreatedRow, baseline, delta.get(moved), delta.get(screenshot));
        check(RecentFiles.order(rows, true, () -> {}).equals(Arrays.asList(recreatedRow, delta.get(moved), delta.get(screenshot), baseline)),
                "newest observation first even when clock goes back; name-order ties, unknown last");
        check(RecentFiles.order(rows, false, () -> {}).equals(Arrays.asList(delta.get(moved), delta.get(screenshot), recreatedRow, baseline)),
                "reverse does not promote unknown; a backwards wall clock is not silently advanced");
        check(rows.stream().max(Comparator.comparingLong(e -> e.modified)).get() == delta.get(screenshot), "Modified remains file mtime");
        check(RecentFiles.order(Collections.singletonList(baseline), true, () -> {}).get(0) == baseline, "unmodified baseline reused");
        System.out.println("PASS 12 first-discovery and recent-sort assertions.");
    }

    private static FileEntry file(String path, long modified) { return new FileEntry(path, false, 10, modified); }
    private static FileEntryTable table(FileEntry... entries) {
        FileEntryTable table = new FileEntryTable();
        for (FileEntry entry : entries) table.put(entry);
        return table;
    }
    private static Set<String> set(String... folders) { return new HashSet<>(Arrays.asList(folders)); }
    private static void check(boolean valid, String reason) { if (!valid) throw new AssertionError(reason); }
}
