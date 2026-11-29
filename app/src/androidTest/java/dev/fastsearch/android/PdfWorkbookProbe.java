package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Source and review-grid acceptance for a fresh disposable Android 15 emulator only. */
public final class PdfWorkbookProbe extends Instrumentation {
    private static final String PACKAGE="com.callcraftstudio.anything.pdfxlsx.fresh";
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private boolean isolated;
    private int checks;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);isolated=args!=null&&"true".equals(args.getString("emulatorShared"));start();
    }
    @Override public void onStart(){
        Bundle output=new Bundle();File dir=null;Activity review=null;int result=Activity.RESULT_CANCELED;
        try{
            Context app=getTargetContext();
            check(isolated&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&"ranchu".equals(Build.HARDWARE)
                    &&IMAGE.equals(Build.FINGERPRINT)&&PACKAGE.equals(app.getPackageName())
                    &&(PACKAGE+".test").equals(getContext().getPackageName())
                    &&android.os.Process.myUid()==app.getApplicationInfo().uid,"fresh Android 15 test context");
            File chosen=new File(app.getCacheDir().getCanonicalFile(),"PdfWorkbookProbe-"+UUID.randomUUID());
            check(chosen.mkdir(),"isolated work folder");dir=chosen;
            File good=fixture(dir,"02-ruled-table.pdf"),ambiguous=fixture(dir,"03-uncertain-table.pdf"),image=fixture(dir,"04-raster-scan.pdf");
            byte[] before=Files.readAllBytes(good.toPath());
            String identity;
            List<List<String>> expected=Arrays.asList(Arrays.asList("Item ID","Description","Amount"),
                    Arrays.asList("0012","Paper, 100 sheets","1,025.30"),
                    Arrays.asList("0007","=1+2","−12.50"),Arrays.asList("0099","@quoted","N/A"));
            {
                identity=identity(good);
                PdfTableIsolatedService.Result isolatedSource=read(good,0,false);
                check(isolatedSource.pages==1,"isolated source PDF has one page");
                PdfTableReconstruction.Table table=PdfTableReconstruction.reconstruct(isolatedSource.page);
                check(table.evidence==PdfTableReconstruction.Evidence.ALIGNED_SELECTABLE_TEXT&&table.rows.equals(expected),
                        "native text offsets and measured geometry reconstruct exact strings and positions");
                String xml=worksheet(PdfTableXlsx.write(table));
                check(xml.contains("A1:C4")&&xml.contains("A2\" t=\"inlineStr\"")&&xml.contains(">0012</t>")
                        &&xml.contains(">−12.50</t>")&&xml.contains(">=1+2</t>")&&!xml.contains("<f"),
                        "actual native geometry became editable XLSX strings, not formulas");
            }
            check(refused(ambiguous),"ambiguous sparse layout refused instead of shifting cells");
            check(refused(image),"raster scan refused instead of inventing OCR");
            boolean writableRefused=false;
            try{read(good,0,true);}catch(IOException rejected){writableRefused=rejected.getMessage().contains("read-only");}
            check(writableRefused,"writable descriptor cannot enter isolated native PDF parsing");
            File multipage=fixture(dir,"05-two-pages.pdf");
            byte[] beforeMulti=Files.readAllBytes(multipage.toPath());
            {
                identity=identity(multipage);
                PdfTableIsolatedService.Result isolatedSource=read(multipage,1,false);
                check(isolatedSource.pages==2&&PdfTableReconstruction.reconstruct(isolatedSource.page).rows.equals(expected),
                        "selected table page exported independently of the prose page");
            }
            check(refused(multipage),"opening the other page does not consolidate or substitute a different page");
            Intent launch=PdfWorkbookActivity.intent(app,multipage.getPath(),identity,1).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            review=startActivitySync(launch);
            Activity view=review;
            long until=SystemClock.uptimeMillis()+12_000;AtomicBoolean shown=new AtomicBoolean();
            do{
                runOnMainSync(()->{
                    View root=view.getWindow().getDecorView();
                    View save=find(root,"Save XLSX copy");
                    shown.set(save instanceof Button&&save.isEnabled()&&find(root,"0012")!=null
                            &&find(root,"=1+2")!=null&&find(root,"−12.50")!=null
                            &&contains(root,"Page 2 of 2")&&contains(root,"Only this page is included."));
                });
                if(shown.get())break;
                SystemClock.sleep(80);
            }while(SystemClock.uptimeMillis()<until);
            check(shown.get(),"native screen shows verified grid before enabling Save Copy");
            check(Arrays.equals(before,Files.readAllBytes(good.toPath()))
                    &&Arrays.equals(beforeMulti,Files.readAllBytes(multipage.toPath())),"source PDF bytes unchanged");
            output.putString("stream","PASS "+checks+" Android PDF geometry and review assertions; document picker not invoked.\n");
            result=Activity.RESULT_OK;
        }catch(Throwable error){
            java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));
            output.putString("stream","FAIL after "+checks+" assertions.\n"+trace);
        }finally{
            if(review!=null)runOnMainSync(review::finish);
            if(dir!=null){File[] children=dir.listFiles();if(children!=null)for(File file:children)file.delete();dir.delete();}
        }
        finish(result,output);
    }
    private boolean refused(File file)throws Exception{
        try{PdfTableReconstruction.reconstruct(read(file,0,false).page);return false;}
        catch(IOException expected){return true;}
    }
    private String identity(File source)throws Exception{
        try(android.os.ParcelFileDescriptor fd=SafeFileAccess.openLocal(source.getPath())){
            return RootFileProvider.identity(android.system.Os.fstat(fd.getFileDescriptor()));
        }
    }
    private PdfTableIsolatedService.Result read(File input,int page,boolean write)throws Exception{
        java.util.concurrent.CountDownLatch arrived=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<PdfTableIsolatedService.Result> result=new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<String> notice=new java.util.concurrent.atomic.AtomicReference<>();
        PdfTableClient reader=new PdfTableClient(getTargetContext());
        android.os.ParcelFileDescriptor descriptor=android.os.ParcelFileDescriptor.open(input,
                write?android.os.ParcelFileDescriptor.MODE_READ_WRITE:android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        try{
            runOnMainSync(()->reader.read(descriptor,page,(data,error)->{
                result.set(data);notice.set(error);arrived.countDown();
            }));
            if(!arrived.await(15,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("isolated reader failed to return");
            if(result.get()==null)throw new IOException(notice.get());
            return result.get();
        }finally{runOnMainSync(reader::close);}
    }

    private File fixture(File dir,String name)throws IOException{
        File output=new File(dir,name);
        try(InputStream input=getContext().getAssets().open("pdf-workbook/"+name)){Files.copy(input,output.toPath());}
        return output;
    }
    private static String worksheet(byte[] file)throws IOException{
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(file))){
            for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                if(!entry.getName().equals("xl/worksheets/sheet1.xml"))continue;
                java.io.ByteArrayOutputStream buffer=new java.io.ByteArrayOutputStream();
                byte[] b=new byte[1024];for(int n;(n=zip.read(b))!=-1;)buffer.write(b,0,n);
                return new String(buffer.toByteArray(),StandardCharsets.UTF_8);
            }
        }
        throw new IOException("Worksheet missing in generated workbook.");
    }
    private static View find(View v,String value){
        if(v instanceof TextView&&value.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){View next=find(group.getChildAt(i),value);if(next!=null)return next;}
        }
        return null;
    }
    private static boolean contains(View v,String value){
        if(v instanceof TextView&&((TextView)v).getText().toString().contains(value))return true;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)if(contains(group.getChildAt(i),value))return true;
        }
        return false;
    }
    private void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
}
