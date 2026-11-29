package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.stream.Stream;

/** Tests the production pinned-descriptor backend on disposable Android-owned fixtures. */
public final class FolderComparisonProbe extends Instrumentation {
    private int checks;

    private boolean syntheticPhysicalDevice;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        syntheticPhysicalDevice=args!=null&&"synthetic-physical-device".equals(args.getString("guard"));start();
    }

    @Override public void onStart(){
        Bundle report=new Bundle();
        boolean ok=false;Path root=null;
        try{
            String pkg=getTargetContext().getPackageName();
            check(BuildConfig.DEBUG&&(pkg.endsWith(".dircompare.fresh")||(syntheticPhysicalDevice
                    &&"RMX3741".equals(android.os.Build.MODEL)
                    &&"com.callcraftstudio.anything.stockfiles.fresh".equals(pkg)))
                    &&(pkg+".test").equals(getContext().getPackageName())
                    &&android.os.Process.myUid()==getTargetContext().getApplicationInfo().uid,
                    "isolated fixture package required");
            root=Files.createTempDirectory(getTargetContext().getCacheDir().getCanonicalFile().toPath(),"folder-compare-");
            run(root);ok=true;
            report.putString("stream","PASS "+checks+" local descriptor assertions.\n");
        }catch(Exception|AssertionError failure){
            report.putString("stream","FAIL after "+checks+" checks: "+failure+"\n");
        }finally{
            if(root!=null)try(Stream<Path> walk=Files.walk(root)){
                Path[] children=walk.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
                for(Path child:children)Files.deleteIfExists(child);
            }catch(IOException cleanup){
                ok=false;report.putString("stream","Could not remove the probe fixture.\n");
            }
        }
        finish(ok?Activity.RESULT_OK:Activity.RESULT_CANCELED,report);
    }

    private void run(Path root)throws Exception{
        Path a=Files.createDirectory(root.resolve("before")),b=Files.createDirectory(root.resolve("after"));
        Path subA=Files.createDirectory(a.resolve("folder")),subB=Files.createDirectory(b.resolve("folder"));
        Path outside=Files.createDirectory(root.resolve("outside"));
        Path secret=write(outside.resolve("unselected"),"Outside fixture");
        Path earlier=write(subA.resolve("same-length"),"A");
        Path later=write(subB.resolve("same-length"),"B");
        write(a.resolve("removed"),"old");write(b.resolve("added"),"new");
        Files.createSymbolicLink(a.resolve("linked"),outside);
        Files.createSymbolicLink(b.resolve("linked"),secret);
        FolderComparison.Result result=LocalFolderComparison.compare(a.toString(),b.toString(),
                Collections.singletonList(root.toString()),()->false);
        check(result.added==1&&result.removed==1&&result.changed==1,"equal-size bytes, one added and one removed");
        check(result.excluded==2&&result.rows.stream().noneMatch(row->row.path.contains("linked")),"link names are excluded without following either target");
        check(result.rows.stream().anyMatch(row->row.path.equals("folder/same-length")),"nested content difference returned");
        check("A".equals(text(earlier))&&"B".equals(text(later))&&"Outside fixture".equals(text(secret)),
                "inputs and unrelated outside file unchanged");
        Path selectedLink=Files.createSymbolicLink(root.resolve("linkRoot"),a);
        try{
            LocalFolderComparison.compare(selectedLink.toString(),b.toString(),Collections.singletonList(root.toString()),()->false);
            throw new AssertionError("symlink root accepted");
        }catch(FolderComparison.Refused refused){check(refused.reason==FolderComparison.Reason.SCOPE,"symlink input refused");}
        try{
            LocalFolderComparison.compare(root.toString(),a.toString(),Collections.singletonList(root.toString()),()->false);
            throw new AssertionError("whole root accepted");
        }catch(FolderComparison.Refused refused){check(refused.reason==FolderComparison.Reason.SCOPE,"whole root refused");}
        try{
            LocalFolderComparison.compare(a.toString(),subA.toString(),Collections.singletonList(root.toString()),()->false);
            throw new AssertionError("overlap accepted");
        }catch(FolderComparison.Refused refused){check(refused.reason==FolderComparison.Reason.SAME_FOLDER,"overlap refused");}
    }

    private static Path write(Path path,String value)throws IOException{return Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static String text(Path path)throws IOException{return new String(Files.readAllBytes(path),StandardCharsets.UTF_8);}
    private void check(boolean passed,String label){if(!passed)throw new AssertionError(label);checks++;}
}
