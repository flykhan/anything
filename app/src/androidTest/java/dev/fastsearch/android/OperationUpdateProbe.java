package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.os.SystemClock;
import dev.fastsearch.core.FileEntry;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Actual foreground service operations against isolated indexes, with unrelated rows as a sweep sentinel. */
public final class OperationUpdateProbe extends Instrumentation {
    private Context target;
    private File fixture;
    private FileIndex index;
    private MainActivity activity;
    private String id;
    private int assertions, builds, checks;
    private boolean includeRoot=true;
    private long scanTime;
    private final StringBuilder report=new StringBuilder();
    private final AtomicBoolean scanning=new AtomicBoolean();
    @Override public void onCreate(Bundle args){super.onCreate(args);includeRoot=args==null||!"false".equals(args.getString("root"));start();}
    @Override public void onStart(){boolean passed=false;
        try{target=getTargetContext();
            check(BuildConfig.DEBUG&&target.getPackageName().endsWith(".fresh"),"isolated debug package only");
            storageScopeRefresh();confirmedDeleteKeepsDiscoveryWatermark();recentDates();exercise(false);if(includeRoot)exercise(true);passed=true;}
        catch(Throwable error){java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));report.append(trace);}
        finally{try{cleanup();}catch(Exception error){passed=false;report.append(error);}}
        Bundle result=new Bundle();result.putBoolean("passed",passed);result.putInt("assertions",assertions);
        result.putString("stream",report.append(passed?"PASS ":"FAIL ").append(assertions).append(" operation-index assertions.\n").toString());
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private void storageScopeRefresh() throws Exception {
        id="IndexProbeScope"+SystemClock.elapsedRealtimeNanos();
        fixture=new File(target.getCacheDir(),"IndexProbe-Scope-"+SystemClock.elapsedRealtimeNanos()).getCanonicalFile();
        check(fixture.mkdir(),"owned synthetic scope fixture");
        File downloads=directory(fixture,"Download");
        File sentinel=new File(downloads,"scope-existing.txt");
        write(sentinel,"initial");
        index=FileIndex.forProbe(target,fixture,id);
        index.setProbeLiveWatching(false);
        index.setRootEnabled(false);
        index.refreshStorageScope();
        await(()->!index.hasPendingWork()&&index.getState().lastScanMillis>0&&find(sentinel)!=null,
                "uninitialized shared scope takes the existing cold build");
        check(index.fullScanStartsForProbe()==1,"cold storage switch starts one build");
        FileIndex.State shared=index.getState();
        long savedScan=shared.lastScanMillis;
        check(index.isCurrentStorage(shared),"published shared snapshot matches selected scope");

        // Open the separate probe database without running or requesting root access.
        index.setRootEnabled(true);
        check(!index.isCurrentStorage(shared),"previous published shared rows fail closed immediately");
        await(()->index.isCurrentStorage(index.getState())&&index.getState().status.startsWith("Root index is empty"),
                "load only the separate empty probe root database");
        FileIndex.State rootState=index.getState();
        File incoming=new File(downloads,"arrived-screenshot.png");
        write(incoming,"synthetic payload copied in with old mtime");
        check(incoming.setLastModified(978_307_200_000L)&&downloads.setLastModified(System.currentTimeMillis()+5_000),
                "known older file mtime and changed parent watermark");
        long sourceModified=incoming.lastModified();
        index.setRootEnabled(false);
        check(!index.isCurrentStorage(rootState),"old root callback cannot populate the Shared view");
        index.refreshStorageScope();
        await(()->index.isCurrentStorage(index.getState())&&!index.hasPendingWork()&&find(incoming)!=null,
                "warm shared selection discovers the new local screenshot");
        check(index.fullScanStartsForProbe()==1&&index.getState().lastScanMillis>=savedScan,
                "warm scope never starts a replacement build");
        check(index.wholeReconcileStartsForProbe()==1&&index.folderCatchUpRowsForProbe()>0
                &&index.folderCatchUpRowsForProbe()<index.getState().entries.size(),
                "warm selection performs one directory-only catch-up, not full leaf verification");
        long warmScan=index.getState().lastScanMillis;
        check(find(incoming).modified==sourceModified&&find(sentinel)!=null,
                "warm catch-up keeps prior coverage and source modification time");

        index.shutdown();
        check(index.awaitShutdown(15_000),"close synthetic scope before simulating a failed cache read");
        index=FileIndex.forProbe(target,fixture,id);
        index.setProbeLiveWatching(false);
        index.setRootEnabled(false);
        index.setCacheLoadProbe(()->{throw new IllegalStateException("isolated unreadable scope");});
        index.refreshStorageScope();
        await(()->index.isCurrentStorage(index.getState())&&index.getState().loaded&&!index.hasPendingWork(),
                "failed read reports current-scope error");
        check(!index.getState().error.isEmpty()&&index.fullScanStartsForProbe()==0
                &&index.wholeReconcileStartsForProbe()==0,"failed read does not rebuild or reconcile");
        index.shutdown();
        check(index.awaitShutdown(15_000),"close failed read before reopening preserved saved scope");
        index=FileIndex.forProbe(target,fixture,id);
        index.setProbeLiveWatching(false);
        index.setRootEnabled(false);
        index.load();
        await(()->find(incoming)!=null&&!index.hasPendingWork(),"failed read did not replace saved store");
        check(find(sentinel)!=null&&index.getState().lastScanMillis==warmScan,"preserved saved generation reopens");
        cleanup();
    }
    private void confirmedDeleteKeepsDiscoveryWatermark()throws Exception{
        id="IndexProbeWatermark"+SystemClock.elapsedRealtimeNanos();
        fixture=new File(target.getCacheDir(),"IndexProbe-Watermark-"+SystemClock.elapsedRealtimeNanos()).getCanonicalFile();
        check(fixture.mkdir(),"owned freshness fixture");
        File downloads=directory(fixture,"Download");
        File removed=new File(downloads,"just-deleted.txt"),incoming=new File(downloads,"arriving-screenshot.png");
        write(removed,"synthetic");
        check(downloads.setLastModified(1_500_000_000_000L), "known older directory listing watermark");
        index=FileIndex.forProbe(target,fixture,id);
        index.setProbeLiveWatching(false);
        index.setRootEnabled(false);
        index.startScan();
        await(()->index.getState().lastScanMillis>0&&!index.getState().scanning,"shared isolated baseline");
        long baseline=find(downloads).modified;
        check(find(incoming)==null&&find(removed)!=null,"new arrival absent from original baseline");
        check(removed.delete(),"remove only the owned test leaf to simulate an acknowledged delete");
        write(incoming,"synthetic earlier-mtime download");
        check(incoming.setLastModified(978_307_200_000L)&&downloads.setLastModified(1_500_000_005_000L),
                "new file preserves old source modification while parent listing changes");
        JSONObject proof=index.reconcileDeletedFiles(Collections.singletonList(removed.getPath())).get(30,TimeUnit.SECONDS);
        check(proof.optBoolean("confirmedLeafDelta")&&proof.getInt("checkedRows")==1&&proof.getInt("listedDirectories")==0,
                "mutation checks just the confirmed leaf and does not list its siblings");
        check(find(removed)==null&&find(incoming)==null&&find(downloads).modified==baseline,
                "unlisted siblings do not gain a false discovery watermark");
        index.shutdown();
        check(index.awaitShutdown(15_000),"close isolated deletion DB before foreground discovery");
        index=FileIndex.forProbe(target,fixture,id);
        index.setProbeLiveWatching(false);
        index.setRootEnabled(false);
        index.load();
        await(()->index.getState().loaded&&find(downloads)!=null,"reopen saved deletion delta");
        check(find(removed)==null&&find(incoming)==null&&find(downloads).modified==baseline,"correct watermark and deletion persist on disk");
        index.probeForegroundChanges(downloads.getPath());
        await(()->!index.hasPendingWork()&&find(incoming)!=null,"normal foreground probe discovers concurrent sibling after restart");
        check(find(incoming).modified==incoming.lastModified()&&find(downloads).modified>baseline,
                "actual file mtime is retained; only completed listing advances the directory watermark");
        FileEntry firstArrival = find(incoming);
        check(firstArrival.firstSeen()>0&&firstArrival.discoverySequence()>0,
                "bounded foreground discovery dates the old-mtime arrival without changing Modified");

        check(incoming.delete(),"remove only a now-dated synthetic file");
        index.setTransactionProbe(()->{throw new IllegalStateException("isolated discovery delete rollback");});
        try {
            index.reconcileDeletedFiles(Collections.singletonList(incoming.getPath())).get(30,TimeUnit.SECONDS);
            throw new AssertionError("Injected transaction failure must prevent deletion publication");
        } catch(java.util.concurrent.ExecutionException expected) {
            check(find(incoming)==firstArrival,"failed exact delete keeps published file and date intact");
        } finally { index.setTransactionProbe(null); }

        stopRecentProbe();
        openRecentProbe();
        index.load();
        await(()->index.getState().loaded&&find(incoming)!=null,"warm SQLite reopen after failed exact delete");
        check(find(incoming).firstSeen()==firstArrival.firstSeen()
                &&find(incoming).discoverySequence()==firstArrival.discoverySequence()
                &&find(incoming).modified==firstArrival.modified,"leaf and discovery date survive rollback and restore together");
        JSONObject deleted=index.reconcileDeletedFiles(Collections.singletonList(incoming.getPath())).get(30,TimeUnit.SECONDS);
        check(deleted.optBoolean("confirmedLeafDelta")&&deleted.getInt("listedDirectories")==0&&find(incoming)==null,
                "acknowledged exact delete removes dated row without listing siblings");
        File saved=target.getDatabasePath(id+"-shared-filenames.db");
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(saved.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor date=db.rawQuery("SELECT first_seen FROM path_discovery WHERE path=?",new String[]{incoming.getPath()})){
            check(!date.moveToFirst(),"deletion also removes the private discovery receipt");
        }
        write(incoming,"new synthetic file at the same path");
        check(incoming.setLastModified(firstArrival.modified)&&downloads.setLastModified(1_500_000_011_000L),
                "reappeared path can carry the same older own mtime");
        index.probeForegroundChanges(downloads.getPath());
        await(()->!index.hasPendingWork()&&find(incoming)!=null,"foreground finds the recreated same path");
        check(find(incoming).modified==firstArrival.modified
                &&find(incoming).discoverySequence()>firstArrival.discoverySequence(),"reappearance gets a new ordinal without changing Modified");
        check(index.fullScanStartsForProbe()==0&&index.wholeReconcileStartsForProbe()==0,
                "no rescans or whole-index verification were triggered");
        cleanup();
    }
    private void recentDates() throws Exception {
        id="IndexProbeFirstSeen"+SystemClock.elapsedRealtimeNanos();
        fixture=new File(target.getCacheDir(),"IndexProbe-FirstSeen-"+SystemClock.elapsedRealtimeNanos()).getCanonicalFile();
        check(fixture.mkdir(),"owned discovery fixture");
        File baseline=new File(fixture,"baseline.txt");
        write(baseline,"baseline");
        File dbFile=target.getDatabasePath(id+"-shared-filenames.db");
        File dbDir=dbFile.getParentFile();
        check(dbDir.isDirectory()||dbDir.mkdirs(),"isolated SQLite parent");
        long priorScan=System.currentTimeMillis()-60000;
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(dbFile,null)) {
            db.execSQL("CREATE TABLE entries(path TEXT PRIMARY KEY COLLATE BINARY,directory INTEGER NOT NULL,size INTEGER NOT NULL,modified INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE directories(path TEXT PRIMARY KEY COLLATE BINARY,readable INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE metadata(name TEXT PRIMARY KEY,value INTEGER NOT NULL)");
            db.execSQL("INSERT INTO entries VALUES(?,?,?,?)",new Object[]{fixture.getPath(),1,0,fixture.lastModified()});
            db.execSQL("INSERT INTO entries VALUES(?,?,?,?)",new Object[]{baseline.getPath(),0,baseline.length(),baseline.lastModified()});
            db.execSQL("INSERT INTO directories VALUES(?,?)",new Object[]{fixture.getPath(),1});
            db.execSQL("INSERT INTO metadata VALUES('last_scan',?)",new Object[]{priorScan});
            db.setVersion(1);
        }
        openRecentProbe();
        index.load();
        await(()->index.getState().loaded&&find(baseline)!=null,"migrate v1 without rebuilding");
        check(find(baseline).firstSeen()==0&&index.getState().lastScanMillis==priorScan
                &&index.fullScanStartsForProbe()==0&&index.wholeReconcileStartsForProbe()==0,"v1 upgrade retains exact baseline and completion");
        File oldDownload=new File(fixture,"saved-with-old-mtime.zip");
        write(oldDownload,"download");
        check(oldDownload.setLastModified(978307200000L),"give new download a years-old modification stamp");
        long lower=System.currentTimeMillis();
        index.reconcilePaths(Collections.singletonList(oldDownload.getPath())).get(30,TimeUnit.SECONDS);
        long first=find(oldDownload).firstSeen(), fileMtime=find(oldDownload).modified;
        check(first>=lower&&first<=System.currentTimeMillis()&&fileMtime==oldDownload.lastModified()
                &&fileMtime<find(baseline).modified,"new path KEEPS the file's old modification time");
        check(RecentFiles.order(index.getState().entries,true,()->{}).get(0).pathEquals(oldDownload.getPath()),"indexed recent sort promotes older-mtime new download");
        index.reconcilePaths(Collections.singletonList(oldDownload.getPath())).get(30,TimeUnit.SECONDS);
        check(find(oldDownload).firstSeen()==first,"unchanged verification does not restamp");
        stopRecentProbe();
        openRecentProbe();
        index.setCacheLoadProbe(()->{throw new IllegalStateException("isolated failed index read");});
        index.load();
        await(()->index.getState().loaded&&!index.getState().error.isEmpty(),"inject failed cache read");
        File duringFailure=new File(fixture,"recovered-unknown.pdf");write(duringFailure,"recovered");
        try {
            index.reconcilePaths(Collections.singletonList(duringFailure.getPath())).get(30,TimeUnit.SECONDS);
            throw new AssertionError("unavailable store must not accept dates");
        } catch(java.util.concurrent.ExecutionException expected) {
            check(find(duringFailure)==null,"failed open does not publish fabricated discovery");
        }
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(dbFile.getPath(),null,SQLiteDatabase.OPEN_READONLY);
             Cursor rows=db.rawQuery("SELECT p.first_seen,e.modified FROM path_discovery p JOIN entries e ON e.path=p.path WHERE p.path=?",new String[]{oldDownload.getPath()})){
            check(db.getVersion()==2&&rows.moveToFirst()&&rows.getLong(0)==first&&rows.getLong(1)==fileMtime,
                    "migrated SQLite retains real timestamps after the read failure");
        }
        index.setCacheLoadProbe(null);
        index.reconcile(true);
        await(()->!index.getState().scanning&&find(duringFailure)!=null,"recover and explicitly verify without dating old inventory");
        check(find(oldDownload).firstSeen()==first&&find(duringFailure).firstSeen()==0&&find(baseline).firstSeen()==0,
                "warm restart restores verified dates without stamping recovered baseline");
        File later=new File(fixture,"later.png");write(later,"new after verification");
        index.reconcilePaths(Collections.singletonList(later.getPath())).get(30,TimeUnit.SECONDS);
        check(find(later).firstSeen()>0,"new verified discovery resumes after recovery");
        long scanned=index.getState().lastScanMillis;
        index.startScan();
        await(()->!index.getState().scanning&&index.fullScanStartsForProbe()>0
                &&index.getState().lastScanMillis>=scanned,"explicit rebuild preserves discovery metadata");
        check(find(oldDownload).firstSeen()==first&&find(duringFailure).firstSeen()==0&&find(later).firstSeen()>0,
                "full rebuild keeps recorded dates and leaves other dates unknown");
        cleanup();
    }
    private void openRecentProbe() throws Exception {
        index=FileIndex.forProbe(target,fixture,id);
        index.setProbeLiveWatching(false);
        index.setRootEnabled(false);
    }
    private void stopRecentProbe() throws Exception {
        index.shutdown();check(index.awaitShutdown(15_000),"discovery fixture closes");index=null;
    }
    private void exercise(boolean root)throws Exception{
        id="IndexProbeOperation"+SystemClock.elapsedRealtimeNanos();
        fixture=new File(target.getCacheDir(),"IndexProbe-Operation-"+SystemClock.elapsedRealtimeNanos()).getCanonicalFile();
        check(fixture.mkdir(),"owned operation fixture");
        File source=directory(fixture,"source"),destination=directory(fixture,"destination"),other=directory(fixture,"unrelated");
        File item=new File(source,"item.txt"),collision=new File(source,"collision.txt");write(item,"owned bytes");write(collision,"source bytes");
        File existing=new File(destination,"collision.txt");write(existing,"keep existing");
        File folder=directory(source,"tree");for(int i=0;i<6;i++)write(new File(folder,"part-"+i+".txt"),"part");
        File sentinel=new File(other,"sentinel.txt");write(sentinel,"old");for(int i=0;i<240;i++)write(new File(other,"unchanged-"+i+".txt"),"unchanged");
        if(!root)for(int i=0;i<1200;i++)write(new File(destination,"sibling-"+i+".txt"),"sibling");
        index=FileIndex.forProbe(target,fixture,id);index.setProbeLiveWatching(false);index.setRootEnabled(root);
        index.startScan();await(()->index.getState().lastScanMillis>0&&!index.getState().scanning,"initial fixture index");
        FileIndex.installForProbe(index);MainActivity.setProbeIndex(index);
        activity=(MainActivity)startActivitySync(new Intent(target,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
        index.addListener(state->{if(state.scanning)scanning.set(true);});waitForIdleSync();scanning.set(false);
        builds=index.fullScanStartsForProbe();checks=index.wholeReconcileStartsForProbe();scanTime=index.getState().lastScanMillis;
        long sentinelSize=find(sentinel).size;write(sentinel,"unrelated change must not be verified by this operation");
        List<FileEntry> before=index.getState().entries;
        FileClipboard.save(target,Collections.singletonList(entry(item)),false,root);
        // Freeze a legitimate foreground sample just before a real copy requests its
        // exact index delta. Animation/window timing can no longer hide the interference.
        CountDownLatch discoveryEntered=new CountDownLatch(1), continueDiscovery=new CountDownLatch(1);
        if(!root)index.setForegroundDiscoveryProbe(()->{
            discoveryEntered.countDown();
            try {
                if(!continueDiscovery.await(25,TimeUnit.SECONDS))throw new IllegalStateException("Foreground overlap probe timed out.");
            } catch(InterruptedException stopped) { Thread.currentThread().interrupt(); }
        });
        try {
            if(!root){
                index.discoverOnOpen(destination.getPath());
                check(discoveryEntered.await(20,TimeUnit.SECONDS),"bounded foreground sample is in flight before real copy");
            }
            runOnMainSync(()->{try{FileOperationService.start(activity,destination.getPath());}catch(Exception e){throw new RuntimeException(e);}});
            if(!root)await(index::hasPendingOperationForProbe,"copy requests its named index delta during foreground sample");
        } finally {
            index.setForegroundDiscoveryProbe(null);
            continueDiscovery.countDown();
        }
        finished(false);
        if(!root)await(()->!index.hasPendingWork(),"index drains forced real-copy overlap");
        File copied=new File(destination,item.getName());
        check(copied.isFile()&&find(copied)!=null,"real copy service commits destination delta before completion");
        if(!root)check(find(copied).firstSeen()>0&&find(sentinel).firstSeen()==0,
                "the interrupted foreground sample does not prevent exact copy discovery or backfill unrelated baseline");
        check(before.stream().noneMatch(e->e.path().equals(copied.getPath())),"previous published snapshot remains immutable");unchanged(sentinel,sentinelSize);
        FileClipboard.Snapshot deletion=FileClipboard.capture(target,Collections.singletonList(entry(copied)),true,root);
        long start=SystemClock.elapsedRealtime();runOnMainSync(()->{try{FileOperationService.delete(activity,deletion);}catch(Exception e){throw new RuntimeException(e);}});
        finished(false);check(!copied.exists()&&find(copied)==null,"real delete service removes the file from disk and index");unchanged(sentinel,sentinelSize);
        report.append(root?"Root":"Shared").append(" service delete through index commit: ").append(SystemClock.elapsedRealtime()-start).append(" ms.\n");
        if(!root) {
            File recreated=new File(destination,"recreated.txt");write(recreated,"old");
            index.reconcilePaths(Collections.singletonList(recreated.getPath())).get(30,TimeUnit.SECONDS);
            check(recreated.delete(),"remove the previous fixture file");
            write(recreated,"new content at the same path");
            JSONObject kept=index.reconcileDeletedFiles(Collections.singletonList(recreated.getPath())).get(30,TimeUnit.SECONDS);
            check(!kept.optBoolean("confirmedLeafDelta")&&find(recreated).size==recreated.length(),
                    "a recreated file takes normal reconciliation and remains searchable");
            check(recreated.delete(),"remove the replacement fixture file");
            long deltaStart=SystemClock.elapsedRealtimeNanos();
            JSONObject delta=index.reconcileDeletedFiles(Collections.singletonList(recreated.getPath())).get(30,TimeUnit.SECONDS);
            long deltaMicros=(SystemClock.elapsedRealtimeNanos()-deltaStart)/1000;
            check(delta.getBoolean("confirmedLeafDelta")&&delta.getInt("listedDirectories")==0
                    &&delta.getInt("checkedRows")==1&&find(recreated)==null,"confirmed deletion checks one name, lists no siblings, and updates search");
            check(find(new File(destination,"sibling-1199.txt"))!=null,"unrelated neighboring files remain searchable");
            report.append("Confirmed file index update with 1,200 neighbors: ").append(deltaMicros).append(" μs.\n");
            File scoped=new File(destination,"scope-cancelled-leaf.txt");write(scoped,"isolated staged file");
            index.reconcilePaths(Collections.singletonList(scoped.getPath())).get(30,TimeUnit.SECONDS);
            List<FileEntry> frozen=index.getState().entries;
            check(scoped.delete(),"remove isolated file before cancellation of its index edit");
            CountDownLatch leafCommit=new CountDownLatch(1),continueCommit=new CountDownLatch(1);
            index.setTransactionProbe(()->{leafCommit.countDown();try{continueCommit.await(10,TimeUnit.SECONDS);}
                catch(InterruptedException e){Thread.currentThread().interrupt();}});
            CompletableFuture<JSONObject> staged=index.reconcileDeletedFiles(Collections.singletonList(scoped.getPath()));
            check(leafCommit.await(20,TimeUnit.SECONDS),"known-leaf edit reaches transaction with a replacement generation prepared");
            index.setRootEnabled(true);continueCommit.countDown();
            try{staged.get(30,TimeUnit.SECONDS);throw new AssertionError("old scope must not commit");}
            catch(java.util.concurrent.ExecutionException expected){check(expected.getCause() instanceof java.util.concurrent.CancellationException,
                    "switching the isolated index scope cancels the stale leaf commit");}
            catch(java.util.concurrent.CancellationException expected){check(true,"stale leaf future was cancelled");}
            check(frozen.stream().anyMatch(e->e.pathEquals(scoped.getPath())),"the published previous generation is immutable");
            await(()->index.getState().loaded&&index.getState().status.startsWith("Root index is empty"),"load the other isolated database only");
            index.setTransactionProbe(null);index.setRootEnabled(false);
            await(()->index.getState().loaded&&find(scoped)!=null,"old scope reloads the unchanged saved row");
            index.reconcileDeletedFiles(Collections.singletonList(scoped.getPath())).get(30,TimeUnit.SECONDS);
            check(find(scoped)==null,"new in-scope confirmed edit proceeds");
        }
        FileClipboard.save(target,Collections.singletonList(entry(item)),true,root);
        runOnMainSync(()->{try{FileOperationService.start(activity,destination.getPath());}catch(Exception e){throw new RuntimeException(e);}});
        finished(false);check(!item.exists()&&find(item)==null&&find(copied)!=null,"real move service updates both source and destination");unchanged(sentinel,sentinelSize);
        check(FileClipboard.count(target)==0,"acknowledged move clipboard is cleared");
        FileClipboard.save(target,Collections.singletonList(entry(collision)),false,root);
        runOnMainSync(()->{try{FileOperationService.start(activity,destination.getPath());}catch(Exception e){throw new RuntimeException(e);}});
        finished(true);check(existing.length()=="keep existing".length()&&collision.exists(),"failed preflight preserves collision and source");unchanged(sentinel,sentinelSize);
        String clipboardBefore=FileClipboard.read(target).id;
        File dual=new File(source,"dual-pane.txt");write(dual,"pane bytes");
        FileClipboard.Snapshot directCopy=FileClipboard.capture(target,Collections.singletonList(entry(dual)),false,root);
        runOnMainSync(()->{try{FileOperationService.transfer(activity,destination.getPath(),directCopy);}catch(Exception e){throw new RuntimeException(e);}});
        finished(false);File directTarget=new File(destination,dual.getName());
        check(dual.isFile()&&directTarget.isFile()&&find(directTarget)!=null,"direct pane copy preserves source and commits index changes");
        check(clipboardBefore.equals(FileClipboard.read(target).id),"direct transfer does not replace the user's clipboard");
        FileClipboard.Snapshot conflictingMove=FileClipboard.capture(target,Collections.singletonList(entry(dual)),true,root);
        write(directTarget,"keep pane target");
        runOnMainSync(()->{try{FileOperationService.transfer(activity,destination.getPath(),conflictingMove);}catch(Exception e){throw new RuntimeException(e);}});
        finished(true);
        check(dual.isFile()&&directTarget.length()=="keep pane target".length(),"direct move refuses to replace an existing file");
        runOnMainSync(()->{try{FileOperationService.transfer(activity,other.getPath(),conflictingMove);}catch(Exception e){throw new RuntimeException(e);}});
        finished(false);
        check(!dual.exists()&&new File(other,dual.getName()).isFile(),"direct pane move commits after a safe confirmation");
        check(clipboardBefore.equals(FileClipboard.read(target).id),"direct move does not clear unrelated clipboard data");
        unchanged(sentinel,sentinelSize);
        File part=new File(folder,"part-0.txt");check(part.delete(),"simulate a deletion interrupted within a selected directory");
        File added=new File(folder,"new-after-partial.txt");write(added,"new");
        JSONObject partial=index.reconcilePaths(Arrays.asList(folder.getPath(),added.getPath())).get(30,TimeUnit.SECONDS);
        check(find(part)==null&&find(added)!=null&&find(new File(folder,"part-1.txt"))!=null,"partial-tree recovery removes missing entries and retains surviving files");
        check(partial.getInt("snapshotRows")<=8&&partial.getInt("checkedRows")<20,"partial recovery payload and metadata work stay within the selected tree");unchanged(sentinel,sentinelSize);
        File renameSource=new File(source,"rename.txt");write(renameSource,"rename bytes");index.reconcilePaths(Collections.singletonList(renameSource.getPath())).get(30,TimeUnit.SECONDS);
        FileClipboard.Snapshot renameSnapshot=FileClipboard.capture(target,Collections.singletonList(entry(renameSource)),true,root);
        runOnMainSync(()->{try{FileOperationService.rename(activity,renameSnapshot,Collections.singletonMap(renameSource.getPath(),"renamed.txt"));}catch(Exception e){throw new RuntimeException(e);}});
        finished(false);File renameTarget=new File(source,"renamed.txt");check(!renameSource.exists()&&find(renameSource)==null&&renameTarget.exists()&&find(renameTarget)!=null,"real rename service updates old and new paths");unchanged(sentinel,sentinelSize);
        FileClipboard.Snapshot tree=FileClipboard.capture(target,Collections.singletonList(entry(folder)),true,root);
        runOnMainSync(()->{try{FileOperationService.delete(activity,tree);}catch(Exception e){throw new RuntimeException(e);}});
        finished(false);check(!folder.exists()&&index.getState().entries.stream().noneMatch(e->e.path().equals(folder.getPath())||e.path().startsWith(folder.getPath()+"/")),"real recursive delete removes cached descendants");unchanged(sentinel,sentinelSize);
        File cancel=new File(source,"cancel.txt");write(cancel,"before");index.reconcilePaths(Collections.singletonList(cancel.getPath())).get(30,TimeUnit.SECONDS);
        List<FileEntry> saved=index.getState().entries;write(cancel,"changed but cancelled");
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        index.setTransactionProbe(()->{entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
        CompletableFuture<JSONObject> pending=index.reconcilePaths(Collections.singletonList(cancel.getPath()));
        check(entered.await(20,TimeUnit.SECONDS),"targeted update reaches real SQLite transaction");index.cancelScan();release.countDown();
        boolean cancelled=false;try{pending.get(30,TimeUnit.SECONDS);}catch(java.util.concurrent.ExecutionException expected){cancelled=true;}
        check(cancelled&&index.getState().entries==saved&&find(cancel).size=="before".length(),"cancelled targeted transaction retains the exact snapshot");index.setTransactionProbe(null);
        closeActivity();index.shutdown();check(index.awaitShutdown(15_000),"operation index workers close");index=null;
        index=FileIndex.forProbe(target,fixture,id);index.setProbeLiveWatching(false);index.setRootEnabled(root);index.load();await(()->index.getState().loaded,"reload operation deltas");
        check(find(item)==null&&find(copied)!=null&&find(folder)==null&&find(new File(destination,"recreated.txt"))==null&&find(cancel).size=="before".length(),"targeted changes persist and cancelled data stays rolled back");
        check(index.fullScanStartsForProbe()==0&&index.wholeReconcileStartsForProbe()==0,"cache reopen alone performs no rebuild or metadata sweep");
        cleanup();
    }
    private void unchanged(File sentinel,long size){
        check(index.fullScanStartsForProbe()==builds,"operation starts no full build");
        check(index.wholeReconcileStartsForProbe()==checks,
                "operation starts no whole-cache verification (before="+checks+", now="+index.wholeReconcileStartsForProbe()+")");
        check(index.getState().lastScanMillis==scanTime,"operation does not advance whole-index verification timestamp");
        check(!scanning.get()&&!index.getState().scanning,"operation never publishes whole-index loading state");
        check(find(sentinel).size==size,"unrelated changed file is not visited or refreshed");
    }
    private void finished(boolean failure){await(()->!FileOperationService.getState().running&&!busy(),"real operation service finishes after index commit");waitForIdleSync();
        check(FileOperationService.getState().error.isEmpty()!=failure,"operation outcome matches expected success or preflight failure: "+FileOperationService.getState().error);}
    private boolean busy(){try{java.lang.reflect.Field f=FileOperationService.class.getDeclaredField("BUSY");f.setAccessible(true);return ((AtomicBoolean)f.get(null)).get();}catch(Exception e){throw new AssertionError(e);}}
    private FileEntry find(File file){for(FileEntry e:index.getState().entries)if(e.path().equals(file.getPath()))return e;return null;}
    private static FileEntry entry(File file){return new FileEntry(file.getPath(),file.isDirectory(),file.length(),file.lastModified());}
    private File directory(File parent,String name){File dir=new File(parent,name);check(dir.mkdir(),"create fixture directory");return dir;}
    private static void write(File file,String text)throws Exception{try(FileOutputStream out=new FileOutputStream(file)){out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));}}
    private void await(BooleanSupplier ready,String label){long deadline=SystemClock.elapsedRealtime()+40_000;while(SystemClock.elapsedRealtime()<deadline){if(ready.getAsBoolean())return;SystemClock.sleep(30);}throw new AssertionError(label+"; operation="+FileOperationService.getState().status+"; index="+index.getState().error);}
    private void check(boolean value,String label){assertions++;if(!value)throw new AssertionError(label);}
    private void closeActivity(){if(activity!=null){runOnMainSync(activity::finish);waitForIdleSync();activity=null;}MainActivity.setProbeIndex(null);}
    private void cleanup()throws Exception{closeActivity();if(index!=null){index.setTransactionProbe(null);index.shutdown();index.awaitShutdown(15_000);index=null;}
        if(fixture!=null&&fixture.exists())remove(fixture);fixture=null;
        if(id!=null&&target!=null){target.deleteDatabase(id+"-root-filenames.db");target.deleteDatabase(id+"-shared-filenames.db");target.deleteSharedPreferences(id+"-filename-index");FileClipboard.clear(target);}id=null;}
    private static void remove(File path)throws Exception{if(!java.nio.file.Files.isSymbolicLink(path.toPath())){File[] children=path.listFiles();if(children!=null)for(File child:children)remove(child);}if(!path.delete())throw new java.io.IOException("Owned fixture cleanup failed.");}
}
