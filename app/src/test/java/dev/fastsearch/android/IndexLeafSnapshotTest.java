package dev.fastsearch.android;

import dev.fastsearch.core.FileEntry;
import dev.fastsearch.core.FileEntryTable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

/** Host regression checks for the immutable, position-based leaf delta. */
public final class IndexLeafSnapshotTest {
    private static final Comparator<FileEntry> ORDER = (a, b) -> {
        int byName = a.name.compareToIgnoreCase(b.name);
        return byName == 0 ? a.comparePath(b) : byName;
    };
    private static int checks;

    public static void main(String[] args) throws Exception {
        FileEntry folder = new FileEntry("/x", true, 0, 1);
        FileEntry stamp = new FileEntry("/x", true, 0, 17);
        // These two literal paths collide under FileEntry's current path hash.
        FileEntry collisionA = leaf("/x/xDATo2LlI"), collisionB = leaf("/x/WbNeOvQ5F");
        FileEntry upper = leaf("/x/photo.JPG"), lower = leaf("/x/photo.jpg");
        FileEntry otherParent = leaf("/other/photo.jpg"), literal = leaf("/x/literal%_😀");
        List<FileEntry> original = sorted(folder, collisionA, collisionB, upper, lower, otherParent, literal);
        FileEntryTable updates = changes(stamp);
        check(IndexLeafSnapshot.rewrite(original, Collections.emptyList(), changes(), ORDER) == original,
                "no-op retains identical generation");
        List<FileEntry> first = rewrite(original, Arrays.asList(collisionA, lower, literal), updates);
        check(first.contains(collisionB) && first.contains(upper) && first.contains(otherParent), "literal/case/hash matches do not remove other paths");
        check(first.contains(stamp) && !first.contains(folder) && original.contains(folder), "metadata is replaced only in the new generation");
        List<FileEntry> second = rewrite(first, Arrays.asList(upper, collisionB), changes());
        check(second.size() == 2 && second.contains(stamp), "rewrite one optimized generation into another");
        check(rewrite(first, Collections.emptyList(), changes(folder)).contains(folder), "metadata-only change");
        check(rewrite(sorted(collisionA), Collections.singletonList(collisionA), changes()).isEmpty(), "final row can be removed");

        check(IndexLeafSnapshot.rewrite(original, Collections.singletonList(leaf("/x/missing")), changes(), ORDER) == null,
                "unknown deleted key falls back");
        check(IndexLeafSnapshot.rewrite(original, Arrays.asList(lower, lower), changes(), ORDER) == null,
                "duplicate deletion position falls back");
        check(IndexLeafSnapshot.rewrite(original, Collections.singletonList(folder), changes(), ORDER) == null,
                "directory deletion is never a leaf edit");
        check(IndexLeafSnapshot.rewrite(original, Collections.singletonList(lower), changes(lower), ORDER) == null,
                "simultaneous delete/add on the same key falls back");
        check(IndexLeafSnapshot.rewrite(original, Collections.emptyList(), changes(leaf("/x")), ORDER) == null,
                "type change falls back");
        check(IndexLeafSnapshot.rewrite(original, Collections.emptyList(), changes(leaf("/x/missing")), ORDER) == null,
                "new insertion is never represented as an in-place replacement");
        try { first.set(0, literal); throw new AssertionError("mutable published generation"); }
        catch (UnsupportedOperationException expected) { checks++; }

        CompletableFuture<List<FileEntry>> a = CompletableFuture.supplyAsync(() -> IndexLeafSnapshot.rewrite(original,
                Collections.singletonList(lower), changes(), ORDER));
        CompletableFuture<List<FileEntry>> b = CompletableFuture.supplyAsync(() -> IndexLeafSnapshot.rewrite(original,
                Collections.singletonList(upper), changes(stamp), ORDER));
        check(a.get().contains(upper) && !a.get().contains(lower) && b.get().contains(lower)
                && !b.get().contains(upper) && original.contains(upper) && original.contains(lower),
                "concurrent readers and candidate generations never alter their shared old snapshot");

        Random random = new Random(42);
        for (int run = 0; run < 100; run++) {
            List<FileEntry> source = new ArrayList<>();
            List<FileEntry> removals = new ArrayList<>();
            FileEntryTable metadata = new FileEntryTable();
            for (int i = 0; i < 257; i++) {
                FileEntry row = leaf("/owned/" + (i % 2 == 0 ? "Test-" : "test-") + (i / 2));
                source.add(row);
                if (random.nextInt(5) == 0) removals.add(row);
                else if (random.nextInt(8) == 0) metadata.put(new FileEntry(row.path(), false, 9, run));
            }
            source.sort(ORDER);
            Collections.shuffle(removals, random);
            rewrite(source, removals, metadata);
        }
        verifySparsePatches(folder, original, upper, lower, literal);
        System.out.println("PASS " + checks + " immutable index leaf/sparse delta assertions.");
        if (args.length > 0 && "--benchmark".equals(args[0])) benchmark();
    }

    private static void verifySparsePatches(FileEntry folder,List<FileEntry> original,FileEntry upper,
            FileEntry lower,FileEntry literal) {
        FileEntry early=leaf("/x/a"), late=leaf("/x/ZZZ");
        FileEntry other=leaf("/other/photo.JPG");
        FileEntry modified=new FileEntry(upper.path(),false,0,88).withDiscovery(42, 7);
        List<FileEntry> result=assertPatch(original, Arrays.asList(lower,literal), changes(early,late,other,modified));
        check(result.get(0)==early && result.get(result.size()-1)==late, "insert before first and after last");
        check(result.stream().anyMatch(row->row==modified&&row.discoverySequence()==7), "preserve replacement discovery metadata");
        check(original.contains(lower)&&original.contains(literal)&&original.contains(upper), "prior snapshot fixed");
        assertPatch(result, Collections.singletonList(early), changes(leaf("/aux/b"),leaf("/aux/c"),leaf("/aux/d")));
        assertPatch(Collections.emptyList(), Collections.emptyList(), changes(early,late));
        assertPatch(Collections.singletonList(early), Collections.singletonList(early), changes());
        check(IndexLeafSnapshot.patch(original,Collections.emptyList(),changes(),ORDER)==original,"noop shares generation");
        check(IndexLeafSnapshot.patch(original,Collections.singletonList(folder),changes(),ORDER)==null,"subtree falls back");
        check(IndexLeafSnapshot.patch(original,Collections.singletonList(early),changes(),ORDER)==null,"unknown delete falls back");
        check(IndexLeafSnapshot.patch(original,Arrays.asList(lower,lower),changes(),ORDER)==null,"duplicate removal falls back");
        check(IndexLeafSnapshot.patch(original,Collections.singletonList(lower),changes(lower),ORDER)==null,"reinsert falls back");
        check(IndexLeafSnapshot.patch(original,Collections.emptyList(),changes(leaf(folder.path())),ORDER)==null,"type change falls back");
        FileEntryTable bulk=new FileEntryTable();
        for(int i=0;i<=IndexLeafSnapshot.MAX_SPARSE_EDITS;i++)bulk.put(leaf("/bulk/row-"+i));
        check(IndexLeafSnapshot.patch(original,Collections.emptyList(),bulk,ORDER)==null,"oversized edit falls back");

        Random random=new Random(1289);
        List<FileEntry> old=Collections.emptyList();
        int unique=0;
        for(int round=0;round<300;round++){
            List<FileEntry> removed=new ArrayList<>();
            FileEntryTable additions=new FileEntryTable();
            for(FileEntry row:old){
                if(random.nextInt(11)==0)removed.add(row);
                else if(random.nextInt(9)==0)additions.put(new FileEntry(row.path(),false,7,round));
            }
            for(int i=random.nextInt(8);i>0;i--)additions.put(leaf("/p"+random.nextInt(6)+"/name-"+unique++));
            Collections.shuffle(removed,random);
            old=assertPatch(old,removed,additions);
        }
    }

    private static List<FileEntry> assertPatch(List<FileEntry> old,List<FileEntry> removed,FileEntryTable additions){
        List<FileEntry> patched=IndexLeafSnapshot.patch(old,removed,additions,ORDER);
        List<FileEntry> expected=linearExactMerge(old,removed,additions);
        check(patched!=null&&patched.size()==expected.size(),"same-size exact leaf patch");
        for(int i=0;i<expected.size();i++)if(expected.get(i)!=patched.get(i))
            throw new AssertionError("snapshot references/order differ at "+i);
        checks++;
        return patched;
    }

    /** Old whole-list Java merge specialized only for leaf removals, no subtree risk in inputs. */
    private static List<FileEntry> linearExactMerge(List<FileEntry> previous,List<FileEntry> removals,
            FileEntryTable additions) {
        java.util.Map<String,java.util.Set<String>> removedNames=new java.util.HashMap<>();
        for(FileEntry row:removals)removedNames.computeIfAbsent(row.parent,key->new java.util.HashSet<>()).add(row.name);
        List<FileEntry> changed=new ArrayList<>(additions.values());changed.sort(ORDER);
        List<FileEntry> merged=new ArrayList<>(previous.size()+changed.size());
        int index=0;
        String lastParent=null;
        java.util.Set<String> names=null;
        for(FileEntry row:previous){
            if(additions.contains(row))continue;
            if(!removedNames.isEmpty()&&!row.parent.equals(lastParent)){
                lastParent=row.parent;names=removedNames.get(lastParent);
            }
            if(names!=null&&names.contains(row.name))continue;
            while(index<changed.size()&&ORDER.compare(changed.get(index),row)<0)merged.add(changed.get(index++));
            merged.add(row);
        }
        while(index<changed.size())merged.add(changed.get(index++));
        return Collections.unmodifiableList(merged);
    }

    private static void benchmark() {
        for(int size:new int[]{100_000,500_000,1_000_000}){
            String[] parents=new String[25];
            for(int i=0;i<parents.length;i++)parents[i]="/fixture/folder-"+i;
            List<FileEntry> generation=new ArrayList<>(size);
            for(int i=0;i<size;i++)generation.add(leaf(parents[i%parents.length]+"/capture-"+(10_000_000+i)));
            generation=Collections.unmodifiableList(generation);
            FileEntry one=generation.get(size/4), two=generation.get(size/2);
            List<FileEntry> removed=Collections.singletonList(one);
            FileEntryTable additions=changes(new FileEntry(two.path(),false,20,111),leaf(parents[1]+"/added.txt"));
            assertPatch(generation,removed,additions);
            List<FileEntry> established=IndexLeafSnapshot.patch(generation,Collections.emptyList(),
                    changes(leaf("/fixture/first-update")),ORDER);
            long[] old=new long[25], firstCopy=new long[25], patched=new long[25];
            for(int i=-8;i<old.length;i++){
                long begin=System.nanoTime();
                List<FileEntry> linear=linearExactMerge(generation,removed,additions);
                long middle=System.nanoTime();
                List<FileEntry> first=IndexLeafSnapshot.patch(generation,removed,additions,ORDER);
                long later=System.nanoTime();
                List<FileEntry> repeat=IndexLeafSnapshot.patch(established,removed,additions,ORDER);
                long end=System.nanoTime();
                if(linear.size()!=size||first.size()!=size||repeat.size()!=size+1)throw new AssertionError("benchmark delta");
                if(i>=0){old[i]=middle-begin;firstCopy[i]=later-middle;patched[i]=end-later;}
            }
            System.out.printf(java.util.Locale.ROOT,"%,d preloaded rows, 3 synthetic edits: former Java merge %.2f ms, "
                    +"first sparse %.2f ms, subsequent sparse %.2f ms (host medians, 25 trials)%n",
                    size,medianMillis(old),medianMillis(firstCopy),medianMillis(patched));
        }
    }

    private static double medianMillis(long[] nanos){Arrays.sort(nanos);return nanos[nanos.length/2]/1_000_000.0;}

    private static List<FileEntry> rewrite(List<FileEntry> source, List<FileEntry> removed, FileEntryTable replacements) {
        List<FileEntry> actual = IndexLeafSnapshot.rewrite(source, removed, replacements, ORDER);
        List<FileEntry> expected = new ArrayList<>();
        for (FileEntry entry : source) {
            if (removed.stream().anyMatch(leaf -> leaf.pathEquals(entry.path()))) continue;
            FileEntry replacement = replacements.get(entry.path());
            expected.add(replacement == null ? entry : replacement);
        }
        expected.sort(ORDER);
        check(expected.equals(actual), "matches literal and ordered full-list reference");
        return actual;
    }
    private static FileEntryTable changes(FileEntry... rows) {
        FileEntryTable table = new FileEntryTable();
        for (FileEntry row : rows) table.put(row);
        return table;
    }
    private static FileEntry leaf(String path) { return new FileEntry(path, false, 3, 5); }
    private static List<FileEntry> sorted(FileEntry... entries) {
        List<FileEntry> rows = new ArrayList<>(Arrays.asList(entries));
        rows.sort(ORDER);
        return Collections.unmodifiableList(rows);
    }
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
}
