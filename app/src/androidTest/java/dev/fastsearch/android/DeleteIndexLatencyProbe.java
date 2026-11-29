package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import dev.fastsearch.core.FileEntry;
import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Measures removal and index visibility independently using only an isolated app-owned fixture. */
public final class DeleteIndexLatencyProbe extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Context context=getTargetContext();
        String id="IndexProbeDelete"+SystemClock.elapsedRealtimeNanos();
        File folder=new File(context.getCacheDir(),"IndexProbe-"+id);
        FileIndex index=null;
        boolean passed=false;
        StringBuilder output=new StringBuilder();
        try {
            require(folder.mkdir(),"create fixture");
            for(int i=0;i<1200;i++) require(new File(folder,"untouched-"+i).createNewFile(),"create neighbor");
            File[] files=new File[16];
            for(int i=0;i<files.length;i++){
                files[i]=new File(folder,"delete-"+i+(i%2==0?".txt":".jpg"));
                require(files[i].createNewFile(),"create delete target");
            }
            index=FileIndex.forProbe(context,folder,id);
            index.setProbeLiveWatching(false);
            index.startScan();
            long deadline=SystemClock.elapsedRealtime()+90_000;
            while(!index.getState().loaded||index.getState().lastScanMillis==0||index.getState().scanning){
                require(SystemClock.elapsedRealtime()<deadline,"isolated index ready");
                SystemClock.sleep(20);
            }
            long[] storage=new long[files.length],fast=new long[8],former=new long[8];
            for(int i=0;i<files.length;i++){
                File file=files[i];
                FileEntry entry=new FileEntry(file.getPath(),false,file.length(),file.lastModified());
                FileClipboard.Snapshot confirmed=FileClipboard.capture(context,Collections.singletonList(entry),true,false);
                long start=SystemClock.elapsedRealtimeNanos();
                JSONObject receipt=FileOperationWorker.runLocal(context,confirmed.deleteRequest(),()->false,null);
                long afterRemoval=SystemClock.elapsedRealtimeNanos();
                require(receipt.optBoolean("ok")&&receipt.getJSONArray("completedIndices").length()==1&&!file.exists(),"actual removal");
                String path=file.getCanonicalPath();
                boolean exact=i%4==0||i%4==3;
                JSONObject delta=(exact?index.reconcileDeletedFiles(Collections.singletonList(path))
                        :index.reconcilePaths(Collections.singletonList(path))).get(30,TimeUnit.SECONDS);
                long indexed=SystemClock.elapsedRealtimeNanos();
                storage[i]=(afterRemoval-start)/1000;
                (exact?fast:former)[i/2]=(indexed-afterRemoval)/1000;
                require(exact==delta.optBoolean("confirmedLeafDelta"),"correct update route");
                require(index.getState().entries.stream().noneMatch(e->e.pathEquals(path)),"removed from searchable snapshot");
            }
            require(index.getState().entries.stream().filter(e->!e.directory).count()==1200,"all unrelated entries remain");
            output.append("Storage worker (16) ").append(summary(storage)).append('\n');
            output.append("Original index route (8) ").append(summary(former)).append('\n');
            output.append("Exact index route (8) ").append(summary(fast)).append('\n');
            passed=true;
        } catch(Throwable failure){
            java.io.StringWriter trace=new java.io.StringWriter();
            failure.printStackTrace(new java.io.PrintWriter(trace));output.append(trace);
        } finally {
            try{
                if(index!=null){index.shutdown();index.awaitShutdown(15_000);}
                File[] children=folder.listFiles();if(children!=null)for(File child:children)child.delete();
                folder.delete();
                context.deleteDatabase(id+"-shared-filenames.db");
                context.deleteSharedPreferences(id+"-filename-index");
            }catch(Exception failure){passed=false;output.append(failure);}
        }
        Bundle result=new Bundle();
        result.putBoolean("passed",passed);
        result.putString("stream",output.toString());
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }

    private static void require(boolean okay,String reason){
        if(!okay)throw new AssertionError(reason);
    }
    private static String summary(long[] micros){
        long[] sorted=micros.clone();
        Arrays.sort(sorted);
        return "median="+(sorted[(sorted.length-1)/2]+sorted[sorted.length/2])/2+" us, max="+sorted[sorted.length-1]+" us; "+Arrays.toString(micros);
    }
}
