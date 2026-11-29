package dev.fastsearch.android;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Starts the target from the distinct test APK package/UID, like a file manager or gallery. */
public final class IncomingFileSyntheticSender extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        try{
            String target=getIntent().getStringExtra("testTarget"),mode=getIntent().getStringExtra("testMode");
            if(target==null||mode==null||!getPackageName().equals(target+".test"))return;
            Files.write(new File(getCacheDir(),"incoming-route-proof.txt").toPath(),
                    IncomingFileSyntheticProvider.BODY.getBytes(StandardCharsets.UTF_8));
            Uri uri=new Uri.Builder().scheme("content").authority(target+".syntheticincoming").appendPath(mode).build();
            Intent incoming;
            if("share".equals(mode)||"clip".equals(mode)){
                incoming=new Intent(Intent.ACTION_SEND).setType("text/plain");
                if(!"clip".equals(mode))incoming.putExtra(Intent.EXTRA_STREAM,uri);
                incoming.setClipData(ClipData.newRawUri("Synthetic file",uri));
            }else incoming=new Intent(Intent.ACTION_VIEW).setDataAndType(
                    "web".equals(mode)?Uri.parse("https://example.invalid/not-opened"):uri,
                    "unsupported".equals(mode)?"application/octet-stream":"text/plain");
            if(!"noGrant".equals(mode))incoming.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            incoming.putExtra("path","/storage/emulated/0/Download/UntrustedPath.txt");
            incoming.setClassName(target,"dev.fastsearch.android.IncomingFileActivity");
            startActivity(incoming);
        }catch(Exception failure){setResult(RESULT_CANCELED);}
        finally{finish();}
    }
}
