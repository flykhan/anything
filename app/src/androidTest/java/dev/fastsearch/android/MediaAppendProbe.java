package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;

/** Runs only with the disposable fresh debug package, and mutates only its synthetic cache. */
public final class MediaAppendProbe extends Instrumentation {
    private static final String PACKAGE="com.callcraftstudio.anything.mediaappend.fresh";
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private boolean disposable, syntheticPhysicalDevice;
    private int assertions;
    @Override public void onCreate(Bundle args){
        super.onCreate(args); disposable=args!=null&&"true".equals(args.getString("emulatorShared"));
        syntheticPhysicalDevice=args!=null&&"synthetic-physical-device".equals(args.getString("guard"));start();
    }
    @Override public void onStart(){
        Bundle output=new Bundle();int result=Activity.RESULT_CANCELED;File directory=null;
        try{
            Context app=getTargetContext();
            String pkg=app.getPackageName();
            boolean emulator=disposable&&"ranchu".equals(Build.HARDWARE)
                    &&IMAGE.equals(Build.FINGERPRINT)&&PACKAGE.equals(pkg);
            boolean physicalDevice=syntheticPhysicalDevice&&"RMX3741".equals(Build.MODEL)
                    &&"com.callcraftstudio.anything.stockfiles.fresh".equals(pkg);
            check(BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&(emulator||physicalDevice)
                    &&(pkg+".test").equals(getContext().getPackageName())
                    &&android.os.Process.myUid()==app.getApplicationInfo().uid,"isolated synthetic app required");
            File fresh=new File(app.getCacheDir().getCanonicalFile(),"MediaAppendProbe-"+UUID.randomUUID());
            check(fresh.mkdir(),"new isolated fixture folder");directory=fresh;
            File a=fixture(fresh,"ink-a.mp4"),b=fixture(fresh,"ink-b.mp4"),wrong=fixture(fresh,"incompatible.mp4");
            byte[] originalA=Files.readAllBytes(a.toPath()),originalB=Files.readAllBytes(b.toPath());
            check(MediaClipAppend.siblings(a.getPath()).size()==2,"folder picker shows only other candidate clips");
            check(rejected(()->MediaClipAppend.prepare(a.getPath(),null,wrong.getPath())),"mismatching coded width refused");
            check(rejected(()->MediaClipAppend.prepare(a.getPath(),null,a.getPath())),"same source rejected");
            MediaClipAppend.Plan plan=MediaClipAppend.prepare(a.getPath(),null,b.getPath());
            check(plan.left.count==12&&plan.right.count==12&&plan.duration()==960_000L,"exact planned synthetic join");
            File newCopy=new File(MediaLosslessTrim.exportAppend(app,plan));
            check(newCopy.equals(new File(fresh,"ink-a - joined.mp4"))&&newCopy.length()>0,"new sibling written");
            byte[] joined=Files.readAllBytes(newCopy.toPath());
            MediaLosslessTrim.Source info=MediaLosslessTrim.inspect(newCopy.getPath(),null);
            check(info.video&&info.tracks.size()==1&&info.duration==960_000L,"verified output video extent");
            check(rejected(()->MediaLosslessTrim.exportAppend(app,plan)),"existing joined copy refuses overwrite");
            check(Arrays.equals(joined,Files.readAllBytes(newCopy.toPath())),"existing output bytes retained");
            check(Arrays.equals(originalA,Files.readAllBytes(a.toPath())),"first source bytes retained");
            check(Arrays.equals(originalB,Files.readAllBytes(b.toPath())),"second source bytes retained");
            Files.delete(newCopy.toPath()); // Only this synthetic run's own verified copy.
            try(java.io.OutputStream changed=new java.io.FileOutputStream(b,true)){changed.write(1);}
            check(rejected(()->MediaLosslessTrim.exportAppend(app,plan))&&!newCopy.exists(),"stale source does not publish output");
            try(java.util.stream.Stream<java.nio.file.Path> files=Files.list(fresh.toPath())){
                check(files.noneMatch(path->path.getFileName().toString().startsWith(".anything-media-")),"no pending stages left");
            }
            output.putString("stream","PASS "+assertions+" encoded append and staged-save assertions.\n");
            result=Activity.RESULT_OK;
        }catch(Throwable error){
            java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));
            output.putString("stream","FAIL after "+assertions+" append assertions.\n"+trace);
        }finally{
            if(directory!=null){
                File[] entries=directory.listFiles();
                if(entries!=null)for(File entry:entries)entry.delete();
                directory.delete();
            }
        }
        finish(result,output);
    }
    private File fixture(File folder,String name)throws IOException{
        File output=new File(folder,name);
        try(InputStream in=getContext().getAssets().open("media-edit/"+name)){Files.copy(in,output.toPath());}
        return output;
    }
    private void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);assertions++;}
    private static boolean rejected(Task action)throws Exception{
        try{action.run();return false;}catch(IOException expected){return true;}
    }
    private interface Task {void run()throws Exception;}
}
