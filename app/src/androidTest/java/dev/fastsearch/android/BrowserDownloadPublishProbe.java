package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Stock MediaStore publication proof; only exact lab rows, no network or real downloads. */
public final class BrowserDownloadPublishProbe extends Instrumentation {
    private int checks;
    private boolean disposable;
    private final List<Uri> owned=new ArrayList<>();
    @Override public void onCreate(Bundle args){
        super.onCreate(args);disposable="true".equals(args.getString("emulatorShared"));start();
    }
    @Override public void onStart(){
        Context context=getTargetContext();Bundle result=new Bundle();File input=null;Throwable failure=null;
        try{
            require(disposable&&Build.VERSION.SDK_INT==35&&"ranchu".equals(Build.HARDWARE)
                    &&"Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys".equals(Build.FINGERPRINT)
                    &&"com.callcraftstudio.anything.downloads.fresh".equals(context.getPackageName()),"disposable lab guard");
            String label="Anything-resume-fixture-"+UUID.randomUUID()+".bin";
            byte[] bytes=new byte[150*1024];new Random(119).nextBytes(bytes);
            byte[] alternate=bytes.clone();alternate[0]^=5;
            input=File.createTempFile("owned-download-fixture", ".bin",context.getCacheDir());Files.write(input.toPath(),bytes);
            Uri original,other;
            String first;
            try(BrowserDownloadDestination one=reserve(context,label)){
                original=one.uri();first=one.displayName();one.verifyCopy(input,bytes.length,()->{});
                require(one.publish(),"exact pending row returns a successful published receipt");
            }
            require(Arrays.equals(bytes,read(context,original,bytes.length)),"public receipt bytes match stage");
            Files.write(input.toPath(),alternate);
            try(BrowserDownloadDestination two=reserve(context,label)){
                other=two.uri();
                require(!other.equals(original)&&!first.equals(two.displayName()),"stock Android gives a distinct collision name/row");
                two.verifyCopy(input,alternate.length,()->{});
                require(two.publish(),"second verified copy also publishes");
            }
            require(Arrays.equals(bytes,read(context,original,bytes.length))&&Arrays.equals(alternate,read(context,other,alternate.length)),
                    "publication collision did not overwrite original bytes");

            Uri canceled;
            try(BrowserDownloadDestination stopped=reserve(context,label+"-cancel")){
                canceled=stopped.uri();
                final int[] ticks={0};
                try{
                    stopped.verifyCopy(input,alternate.length,()->{
                        if(++ticks[0]>=3)throw new java.io.InterruptedIOException();
                    });
                    throw new AssertionError("Cancellation ignored");
                }catch(java.io.InterruptedIOException expected){checks++;}
            }
            try(ParcelFileDescriptor check=context.getContentResolver().openFileDescriptor(canceled,"r")){
                require(check==null,"canceled partial row cannot be read");
            }catch(java.io.FileNotFoundException gone){checks++;}

            Uri occupied;
            byte[] marker={42,17,33};
            try(BrowserDownloadDestination nonempty=reserve(context,label+"-occupied")){
                occupied=nonempty.uri();
                try(OutputStream out=context.getContentResolver().openOutputStream(occupied,"w")){out.write(marker);}
                try{nonempty.verifyCopy(input,alternate.length,()->{});throw new AssertionError("Occupied pending inode accepted");}
                catch(java.io.IOException expected){checks++;}
            }
            require(Arrays.equals(marker,read(context,occupied,marker.length)),"nonempty pending file never truncated or deleted by helper");
            require(Arrays.equals(alternate,Files.readAllBytes(input.toPath())),"stage was read only");
        }catch(Throwable error){failure=error;}
        finally{
            if(input!=null)input.delete();
            for(Uri item:owned)try{context.getContentResolver().delete(item,null,null);}catch(RuntimeException ignored){}
        }
        result.putInt("checks",checks);
        if(failure==null)result.putString("stream","PASS "+checks+" stock Android Downloads checks (no network)\n");
        else{
            java.io.StringWriter trace=new java.io.StringWriter();failure.printStackTrace(new java.io.PrintWriter(trace));
            result.putString("stream","FAIL after "+checks+" Android Downloads checks\n"+trace);
        }
        finish(failure==null?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private BrowserDownloadDestination reserve(Context context,String name)throws Exception{
        BrowserDownloadDestination result=BrowserDownloadDestination.reserve(context,name);owned.add(result.uri());return result;
    }
    private static byte[] read(Context context,Uri item,int size)throws Exception{
        byte[] data=new byte[size];
        try(java.io.DataInputStream in=new java.io.DataInputStream(context.getContentResolver().openInputStream(item))){
            in.readFully(data);
            if(in.read()!=-1)throw new AssertionError("The published row contains extra bytes");
        }
        return data;
    }
    private void require(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
}
