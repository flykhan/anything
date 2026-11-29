package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class PdfToWordProbe extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();boolean ok=false;
        File work=null;
        try{
            Context app=getTargetContext();
            if(!PdfNativeText.available()){
                result.putString("stream","SKIP: this Android build has no native PDF text API.\n");
                finish(Activity.RESULT_CANCELED,result);return;
            }
            work=Files.createTempDirectory(app.getCacheDir().toPath(),"pdf-word-probe-").toFile();
            File source=fixture(work,"text.pdf",true),blank=fixture(work,"blank.pdf",false);
            byte[] original=Files.readAllBytes(source.toPath());
            require(inspect(app,source)==2,"count-only isolated preflight");
            List<PdfSelectableText.Page> pages=read(app,source,PdfWordRange.of(1,2,2));
            require(pages.size()==2,"isolated client received two pages");
            PdfTextDocx.Draft draft=PdfTextDocx.reflow(pages);
            require(draft.pages.get(0).get(0).text.contains("First editable page")
                    &&draft.pages.get(1).get(0).text.contains("Second editable page"),"page order and selectable text match");
            PdfTextDocx.Draft styled=PdfTextDocx.withFirstLinesAsHeadings(draft,new boolean[]{true,false});
            require(styled.pages.get(0).get(0).heading,"manual headings are Word styles");
            byte[] zip=PdfTextDocx.encode(styled);
            File newFile=new File(work,"New copy.docx");
            require(newFile.createNewFile(),"new output slot");
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(newFile,ParcelFileDescriptor.MODE_READ_WRITE)){
                PdfWordFiles.writeNew(fd,zip);
                try{PdfWordFiles.writeNew(fd,zip);throw new AssertionError("overwrote existing output");}
                catch(IOException expected){checks++;}
            }
            require(Arrays.equals(zip,Files.readAllBytes(newFile.toPath())),"new output readback matches target");
            require(Arrays.equals(original,Files.readAllBytes(source.toPath())),"original PDF unchanged");
            try{PdfTextDocx.reflow(read(app,blank,PdfWordRange.of(1,1,1)));throw new AssertionError("non-selectable PDF was accepted");}
            catch(IOException expected){
                require(expected.getMessage().contains("No selectable text"),"clear no-text rejection");
            }
            File longPdf=longFixture(work);
            byte[] longOriginal=Files.readAllBytes(longPdf.toPath());
            require(inspect(app,longPdf)==35,"source page count may exceed the 30-page output limit");
            List<PdfSelectableText.Page> selected=read(app,longPdf,PdfWordRange.of(32,34,35));
            PdfTextDocx.Draft slice=PdfTextDocx.reflow(selected);
            require(slice.pages.size()==3&&slice.blank==1&&slice.pages.get(1).isEmpty()
                    &&slice.pages.get(0).get(0).text.contains("Fixture page 32")
                    &&slice.pages.get(2).get(0).text.contains("Fixture page 34"),"selected physical page numbers, blank slot and order match");
            try{read(app,longPdf,PdfWordRange.of(32,34,34));throw new AssertionError("changed total accepted");}
            catch(IOException expected){require(expected.getMessage().contains("page count changed"),"mismatched preflight is refused");}
            try{PdfTextDocx.reflow(read(app,longPdf,PdfWordRange.of(33,33,35)));throw new AssertionError("image-only range accepted");}
            catch(IOException expected){require(expected.getMessage().contains("No selectable text"),"no selectable text only within selected range");}
            require(Arrays.equals(longOriginal,Files.readAllBytes(longPdf.toPath())),"long source remains unchanged");
            result.putString("stream","PASS "+checks+" PDF to Word checks. System Files UI was not automated.\n");ok=true;
        }catch(Throwable error){
            java.io.StringWriter details=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(details));
            result.putString("stream","FAIL after "+checks+" PDF to Word checks.\n"+details);
        }finally{
            if(work!=null){File[] files=work.listFiles();if(files!=null)for(File f:files)f.delete();work.delete();}
        }
        finish(ok?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private int inspect(Context app,File source)throws Exception{
        return request(app,source,(client,fd,done)->client.inspect(fd,done));
    }
    private List<PdfSelectableText.Page> read(Context app,File source,PdfWordRange range)throws Exception{
        return request(app,source,(client,fd,done)->client.extract(fd,range,done));
    }
    private interface SourceRequest<T>{
        void run(PdfTextClient client,ParcelFileDescriptor fd,java.util.function.BiConsumer<T,String> done);
    }
    private <T> T request(Context app,File source,SourceRequest<T> request)throws Exception{
        PdfTextClient client=new PdfTextClient(app);CountDownLatch latch=new CountDownLatch(1);
        AtomicReference<T> result=new AtomicReference<>();
        AtomicReference<String> error=new AtomicReference<>();
        ParcelFileDescriptor descriptor=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
        try{
            runOnMainSync(()->request.run(client,descriptor,(content,problem)->{result.set(content);error.set(problem);latch.countDown();}));
            if(!latch.await(26,TimeUnit.SECONDS))throw new AssertionError("isolated reader timed out");
            if(error.get()!=null)throw new IOException(error.get());
            return result.get();
        }finally{runOnMainSync(client::close);}
    }

    private static File longFixture(File work)throws IOException{
        File file=new File(work,"range.pdf");
        PdfDocument doc=new PdfDocument();
        try(FileOutputStream output=new FileOutputStream(file)){
            Paint paint=new Paint();paint.setTextSize(14);
            for(int i=1;i<=35;i++){
                PdfDocument.Page page=doc.startPage(new PdfDocument.PageInfo.Builder(612,792,i).create());
                if(i==33)page.getCanvas().drawRect(48,40,150,110,paint);
                else page.getCanvas().drawText("Fixture page "+i,48,56,paint);
                doc.finishPage(page);
            }
            doc.writeTo(output);
        }finally{doc.close();}
        return file;
    }
    private static File fixture(File work,String name,boolean containsText)throws IOException{
        File file=new File(work,name);
        PdfDocument doc=new PdfDocument();
        try(FileOutputStream output=new FileOutputStream(file)){
            Paint paint=new Paint();paint.setTextSize(14);
            for(int i=1;i<=(containsText?2:1);i++){
                PdfDocument.Page page=doc.startPage(new PdfDocument.PageInfo.Builder(612,792,i).create());
                if(containsText){
                    page.getCanvas().drawText((i==1?"First":"Second")+" editable page",48,56,paint);
                    page.getCanvas().drawText("This copy uses real text.",48,92,paint);
                }else page.getCanvas().drawRect(48,40,150,110,paint);
                doc.finishPage(page);
            }
            doc.writeTo(output);
        }finally{doc.close();}
        return file;
    }
    private void require(boolean good,String label){if(!good)throw new AssertionError(label);checks++;}
}
