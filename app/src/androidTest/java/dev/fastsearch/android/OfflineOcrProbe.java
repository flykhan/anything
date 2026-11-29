package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.Arrays;

/** Real-device check with bundled synthetic images only; never touches a user document. */
public final class OfflineOcrProbe extends Instrumentation {
    private static final String[] EN={"Anything Document Test","Please submit this form by Friday.","Synthetic record number 12345"};
    private static final String[] BN={"বাংলা ভাষা আমাদের গর্ব।","আজকের কাজ সময়মতো শেষ করুন।","পরীক্ষার নথি নম্বর ১২৩৪৫"};
    private boolean requireOcr;
    private int assertions;

    @Override public void onCreate(Bundle args){super.onCreate(args);requireOcr=args!=null&&"true".equals(args.getString("requireOcr"));start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Context target=getTargetContext();
            check(target.getPackageName().endsWith(".fresh"),"use the independent lab APK");
            if(!requireOcr){
                check(OfflineOcr.unavailable()!=null,"explicitly excluded build or 32-bit process has a truthful status");
            }else{
                check(OfflineOcr.unavailable()==null,"offline OCR is packaged for this 64-bit process");
                OfflineOcr.Session engine=OfflineOcr.load(target);
                try{
                    verify(engine,"eng",OfflineOcr.Language.ENGLISH,EN);
                    verify(engine,"ben",OfflineOcr.Language.BENGALI,BN);
                    verifyTilt(engine);
                    verifySearchableScanner(target,engine);
                }finally{engine.close();}
                verifyScannerPreview(target);
            }
            verifyLocalExport(target);
            result.putBoolean("passed",true);
            result.putString("stream","PASS "+assertions+" isolated offline OCR checks.");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable error){result.putBoolean("passed",false);
            result.putString("stream",android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED,result);}
    }

    private void verify(OfflineOcr.Session entry,String file,OfflineOcr.Language language,String[] expected)throws Exception{
        File dir=Files.createTempDirectory(getTargetContext().getCacheDir().toPath(),"ocr-probe-").toFile();
        ScanPdf.Page page=null;
        try(InputStream fixture=getContext().getAssets().open("ocr-test/"+file+"-fixture.png")){
            page=ScanDocuments.snapshot(fixture,dir);
            Bitmap image=ScanPdf.ocrImage(page);
            try{
                String got=Normalizer.normalize(entry.read(image,language),Normalizer.Form.NFC);
                for(String line:expected)check(got.contains(Normalizer.normalize(line,Normalizer.Form.NFC)),
                        "recognize each synthetic "+file+" line with "+language.code);
            }finally{image.recycle();}
        }finally{
            if(page!=null){page.thumbnail.recycle();page.source.delete();}
            dir.delete();
        }
    }

    private void verifyTilt(OfflineOcr.Session engine)throws Exception{
        File dir=Files.createTempDirectory(getTargetContext().getCacheDir().toPath(),"ocr-tilt-").toFile();
        ScanPdf.Page page=null;
        try(InputStream fixture=getContext().getAssets().open("ocr-test/ben-fixture.png")){
            page=ScanDocuments.snapshot(fixture,dir);
            byte[] snapshot=Files.readAllBytes(page.source.toPath());
            Bitmap source=ScanPdf.ocrImage(page);
            Bitmap tilted=null;
            try{
                int w=source.getWidth(),h=source.getHeight();
                tilted=Bitmap.createBitmap(w+60,h+60,Bitmap.Config.ARGB_8888);
                Canvas canvas=new Canvas(tilted);
                canvas.drawColor(Color.WHITE);
                canvas.translate(tilted.getWidth()/2f,tilted.getHeight()/2f);
                canvas.rotate(-2);
                canvas.drawBitmap(source,null,new RectF(-w/2f,-h/2f,w/2f,h/2f),new Paint(Paint.FILTER_BITMAP_FLAG));
                byte[] pixelHash=pixelHash(tilted);
                String got=Normalizer.normalize(engine.read(tilted,OfflineOcr.Language.BENGALI),Normalizer.Form.NFC);
                check(got.contains(Normalizer.normalize(BN[1],Normalizer.Form.NFC)),
                        "read the middle Bengali line in a tilted OCR copy");
                check(got.contains(Normalizer.normalize(BN[2],Normalizer.Form.NFC)),
                        "retain the bottom Bengali line in a tilted OCR copy");
                check(Arrays.equals(pixelHash,pixelHash(tilted)),"reading does not change input pixels");
                check(Arrays.equals(snapshot,Files.readAllBytes(page.source.toPath())),
                        "deskew leaves the original scan snapshot byte-identical");
            }finally{
                if(tilted!=null)tilted.recycle();
                source.recycle();
            }
        }finally{
            if(page!=null){page.thumbnail.recycle();page.source.delete();}
            dir.delete();
        }
    }

    // Native pixel locks may advance the generation counter even on a read.
    private static byte[] pixelHash(Bitmap bitmap)throws java.security.NoSuchAlgorithmException{
        java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
        int width=bitmap.getWidth();
        int[] row=new int[width];
        java.nio.ByteBuffer bytes=java.nio.ByteBuffer.allocate(width*Integer.BYTES);
        for(int y=0;y<bitmap.getHeight();y++){
            bitmap.getPixels(row,0,width,0,y,width,1);
            bytes.clear();
            bytes.asIntBuffer().put(row);
            digest.update(bytes.array());
        }
        return digest.digest();
    }

    private void verifySearchableScanner(Context app,OfflineOcr.Session engine)throws Exception{
        File work=Files.createTempDirectory(app.getCacheDir().toPath(),"searchable-scan-probe-").toFile();
        ScanPdf.Page source=null;
        File plain=null,searchable=null;
        try(InputStream fixture=getContext().getAssets().open("ocr-test/ben-fixture.png")){
            source=ScanDocuments.snapshot(fixture,work);
            byte[] before=Files.readAllBytes(source.source.toPath());
            ScanExportPlan plan=ScanExportPlan.create("",1,ScanExportPlan.Paper.A4,ScanExportPlan.Quality.DETAIL,true);
            plain=ScanPdf.stage(java.util.Collections.singletonList(source),work,plan);
            ScanPdf.Staged staged=ScanPdf.stage(java.util.Collections.singletonList(source),work,plan,engine,
                    OfflineOcr.Language.BENGALI);
            searchable=staged.file;
            check(staged.pagesWithText==1,"the synthetic Bengali page received positioned native OCR");
            check(Arrays.equals(before,Files.readAllBytes(source.source.toPath())),"scanner source bytes unchanged");
            try(android.graphics.pdf.PdfRenderer a=new android.graphics.pdf.PdfRenderer(
                        ParcelFileDescriptor.open(plain,ParcelFileDescriptor.MODE_READ_ONLY));
                android.graphics.pdf.PdfRenderer b=new android.graphics.pdf.PdfRenderer(
                        ParcelFileDescriptor.open(searchable,ParcelFileDescriptor.MODE_READ_ONLY));
                android.graphics.pdf.PdfRenderer.Page first=a.openPage(0);
                android.graphics.pdf.PdfRenderer.Page second=b.openPage(0)){
                Bitmap x=Bitmap.createBitmap(first.getWidth(),first.getHeight(),Bitmap.Config.ARGB_8888);
                Bitmap y=Bitmap.createBitmap(second.getWidth(),second.getHeight(),Bitmap.Config.ARGB_8888);
                try{
                    first.render(x,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    second.render(y,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    check(x.sameAs(y),"same scanner render with and without text");
                }finally{x.recycle();y.recycle();}
                if(android.os.Build.VERSION.SDK_INT>=35)check(!second.searchText("পরীক্ষার").isEmpty(),"PDF finds embedded Bengali text");
            }
        }finally{
            if(plain!=null)plain.delete();
            if(searchable!=null)searchable.delete();
            if(source!=null){source.thumbnail.recycle();source.source.delete();}
            work.delete();
        }
    }

    private void verifyScannerPreview(Context app)throws Exception{
        File fixture=File.createTempFile("ocr-preview-", ".png",app.getCacheDir().getCanonicalFile());
        try{
            try(InputStream input=getContext().getAssets().open("ocr-test/ben-fixture.png")){
                Files.copy(input,fixture.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            byte[] original=Files.readAllBytes(fixture.toPath());
            String identity;
            try(ParcelFileDescriptor fd=SafeFileAccess.openLocal(fixture.getPath())){
                identity=RootFileProvider.identity(android.system.Os.fstat(fd.getFileDescriptor()));
            }
            Activity scanner=startActivitySync(DocumentScanActivity.extractPreview(app,fixture.getPath(),identity)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            try{
                awaitUi("language choice opened after verified preview import",()->hasLabel("Text language for page 1",false));
                check(!hasLabel("Bengali + English (experimental)",false),"does not show unverified bilingual option");
                awaitUi("pick Bengali",()->hasLabel("Bengali (বাংলা)",true));
                awaitUi("review actual Bengali scan from preview",()->hasLabel(BN[1],false));
                check(Arrays.equals(original,Files.readAllBytes(fixture.toPath())),"preview OCR leaves the original unchanged");
            }finally{runOnMainSync(scanner::finish);}
        }finally{fixture.delete();}
    }

    private boolean hasLabel(String label,boolean press){
        android.view.accessibility.AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
        if(root==null)return false;
        try{return getTargetContext().getPackageName().contentEquals(root.getPackageName())
                &&find(root,label,press,new int[]{390});}
        finally{root.recycle();}
    }
    private boolean find(android.view.accessibility.AccessibilityNodeInfo node,String wanted,boolean press,int[] budget){
        if(--budget[0]<0)return false;
        CharSequence text=node.getText();
        if(node.isVisibleToUser()&&text!=null&&Normalizer.normalize(text,Normalizer.Form.NFC)
                .contains(Normalizer.normalize(wanted,Normalizer.Form.NFC))){
            if(!press)return true;
            if(node.isEnabled()&&Normalizer.normalize(text,Normalizer.Form.NFC)
                    .contentEquals(Normalizer.normalize(wanted,Normalizer.Form.NFC))){
                if(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))return true;
                // Some devices expose single-choice dialog rows as non-clickable text nodes.
                // Tap the observed label inside the already-verified test app window.
                android.graphics.Rect bounds=new android.graphics.Rect();
                node.getBoundsInScreen(bounds);
                if(!bounds.isEmpty()&&bounds.left>=0&&bounds.top>=0){
                    long now=android.os.SystemClock.uptimeMillis();
                    android.view.MotionEvent down=android.view.MotionEvent.obtain(now,now,
                            android.view.MotionEvent.ACTION_DOWN,bounds.exactCenterX(),bounds.exactCenterY(),0);
                    android.view.MotionEvent up=android.view.MotionEvent.obtain(now,now,
                            android.view.MotionEvent.ACTION_UP,bounds.exactCenterX(),bounds.exactCenterY(),0);
                    try{
                        down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                        up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                        return getUiAutomation().injectInputEvent(down,true)
                                & getUiAutomation().injectInputEvent(up,true);
                    }finally{down.recycle();up.recycle();}
                }
            }
        }
        for(int i=0;i<node.getChildCount()&&budget[0]>0;i++){
            android.view.accessibility.AccessibilityNodeInfo child=node.getChild(i);
            if(child==null)continue;
            try{if(find(child,wanted,press,budget))return true;}finally{child.recycle();}
        }
        return false;
    }
    private void awaitUi(String step,java.util.function.BooleanSupplier result){
        long until=android.os.SystemClock.uptimeMillis()+25_000;
        do{
            if(result.getAsBoolean()){assertions++;return;}
            android.os.SystemClock.sleep(100);
        }while(android.os.SystemClock.uptimeMillis()<until);
        throw new AssertionError(step);
    }

    private void verifyLocalExport(Context target)throws Exception{
        byte[] text=(EN[0]+"\n"+BN[0]+"\n").getBytes(StandardCharsets.UTF_8);
        File scratch=File.createTempFile("ocr-export-probe-",".txt",target.getCacheDir());
        try{
            try(ParcelFileDescriptor descriptor=ParcelFileDescriptor.open(scratch,ParcelFileDescriptor.MODE_READ_WRITE)){
                ScanDocuments.publishTextCopy(descriptor,text);
            }
            check(Arrays.equals(Files.readAllBytes(scratch.toPath()),text),"new local TXT bytes round-trip exactly");
            boolean rejected=false;
            try(ParcelFileDescriptor descriptor=ParcelFileDescriptor.open(scratch,ParcelFileDescriptor.MODE_READ_WRITE)){
                try{ScanDocuments.publishTextCopy(descriptor,new byte[]{1,2,3});}
                catch(IOException expected){rejected=true;}
            }
            check(rejected&&Arrays.equals(Files.readAllBytes(scratch.toPath()),text),"existing text is not overwritten");
        }finally{scratch.delete();}
    }

    private void check(boolean yes,String label){if(!yes)throw new AssertionError(label);assertions++;}
}
