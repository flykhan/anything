package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Arrays;
import java.util.List;

/** Verifies that unsupported timelines fail before any output can be published. */
public final class MediaTimingGuardProbe extends Instrumentation {
    int checks;
    @Override public void onCreate(Bundle options){super.onCreate(options);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();Path folder=null;boolean passed=false;StringBuilder log=new StringBuilder();
        try{
            Context target=getTargetContext();
            folder=Files.createTempDirectory(target.getCacheDir().toPath(),"media-timing-guard-");
            File edited=fixture(folder,"fixture.mp4");
            byte[] original=Files.readAllBytes(edited.toPath());
            try{
                MediaLosslessTrim.inspect(edited.getCanonicalPath(),null);
                throw new AssertionError("Input edit list was accepted");
            }catch(IOException expected){check(expected.getMessage().contains("edit list"),"explicit unsupported-timeline error");}
            check(Arrays.equals(original,Files.readAllBytes(edited.toPath())),"unsupported source unchanged");
            check(folder.toFile().list().length==1,"refusal created no output");

            MediaCopyValidation.Timing correct=new MediaCopyValidation.Timing(2);
            correct.record(0,0);correct.record(1,5_333);correct.compare(0,0,500);correct.compare(1,0,5_833);
            check(true,"common timestamp translation preserves A/V sync");
            MediaCopyValidation.Timing drift=new MediaCopyValidation.Timing(2);
            drift.record(0,0);drift.record(1,5_333);drift.compare(0,0,0);
            try{drift.compare(1,0,0);throw new AssertionError("Drift was accepted");}
            catch(IOException expected){check(expected.getMessage().contains("shifted"),"measured Android 8 drift rejected");}

            File video=fixture(folder,"plain-video.mp4");
            MediaLosslessTrim.Source source=MediaLosslessTrim.inspect(video.getCanonicalPath(),null);
            MediaLosslessTrim.Plan cut=MediaLosslessTrim.plan(source,1_150_000,3_275_000,false);
            check(source.video&&source.tracks.size()==1&&cut.bounds[0]==2_000_000,"compatible video boundary verified");
            List<String> safe=MediaLosslessTrim.export(target,cut);
            check(safe.size()==1&&new File(safe.get(0)).isFile(),"unambiguous video exports as a new file");

            File av=fixture(folder,"plain-av.mp4");
            MediaLosslessTrim.Source paired=MediaLosslessTrim.inspect(av.getCanonicalPath(),null);
            MediaLosslessTrim.Plan pairCut=MediaLosslessTrim.plan(paired,1_150_000,3_275_000,false);
            try{
                List<String> saved=MediaLosslessTrim.export(target,pairCut);
                check(Build.VERSION.SDK_INT!=26&&saved.size()==1,"Android 8 shifted A/V but export was published");
            }catch(MediaLosslessTrim.ExportException guarded){
                check(guarded.saved.isEmpty()&&(guarded.getMessage().contains("timing")||guarded.getMessage().contains("edit list")),
                        "unverifiable paired export published nothing");
            }
            check(Arrays.stream(folder.toFile().list()).noneMatch(p->p.startsWith(".anything-media-")),"no staged file leaked");
            passed=true;
        }catch(Throwable error){
            java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));log.append(trace);
        }finally{
            if(folder!=null)try(java.util.stream.Stream<Path> tree=Files.walk(folder)){
                for(Path item:(Iterable<Path>)tree.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(item);
            }catch(IOException cleanup){passed=false;log.append(cleanup);}
        }
        result.putBoolean("passed",passed);
        result.putString("stream",log.append(passed?"PASS ":"FAIL ").append(checks).append(" media timing guard assertions.\n").toString());
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private File fixture(Path folder,String name)throws IOException{
        File file=folder.resolve(name).toFile();
        try(InputStream in=getContext().getAssets().open("media-edit/"+name)){Files.copy(in,file.toPath());}
        return file;
    }
    private void check(boolean condition,String why){if(!condition)throw new AssertionError(why);checks++;}
}
