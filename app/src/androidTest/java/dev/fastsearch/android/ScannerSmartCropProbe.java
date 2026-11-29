package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Uses only private generated fixtures and Scanner's actual review/apply/undo controls. */
public final class ScannerSmartCropProbe extends Instrumentation {
    private final CountDownLatch release=new CountDownLatch(1);
    private boolean confirmed;
    private int checks;
    private Activity scanner;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);confirmed=args!=null&&"synthetic-scanner-smart-crop".equals(args.getString("guard"));start();
    }
    @Override public void onStart(){
        Bundle result=new Bundle();File work=null;int outcome=Activity.RESULT_CANCELED;
        try{
            Context app=getTargetContext();String name=app.getPackageName();
            check(confirmed&&BuildConfig.DEBUG&&(name.equals("com.callcraftstudio.anything.stockfiles.fresh")
                    ||name.equals("com.callcraftstudio.anything.nativeqa.fresh")
                    ||name.equals("com.callcraftstudio.anything.scannerpicker.fresh"))
                    &&(name+".test").equals(getContext().getPackageName()),"isolated debug fixture package");
            work=Files.createTempDirectory(app.getCacheDir().toPath(),"smart-crop-probe-").toFile();
            File fileA=fixture(work,"a.png",18,20,164,139),fileB=fixture(work,"b.png",40,28,197,153);
            File blank=fixture(work,"ambiguous.png",0,0,0,0),fileManual=fixture(work,"manual.png",18,20,164,139);
            List<File> files=Arrays.asList(fileA,fileB,blank,fileManual);
            byte[][] originals=new byte[files.size()][];
            for(int i=0;i<files.size();i++)originals[i]=Files.readAllBytes(files.get(i).toPath());
            ScanPdf.Page a=ScanPdf.openPage(fileA),b=ScanPdf.openPage(fileB),unclear=ScanPdf.openPage(blank),
                    manual=ScanPdf.openPage(fileManual);
            ScanPageTuning.Recipe userEdit=new ScanPageTuning.Recipe(ScanPageTuning.Mode.GRAY,19,165,30,20,10,30);
            manual.adjust(userEdit);a.quarterTurns=1;
            scanner=startActivitySync(new Intent(app,DocumentScanActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitText("1 · Add pages");
            deliverAcceptedImages(a,b,unclear,manual);
            waitText("Review 2 crops");
            check(a.tuning==ScanPageTuning.ORIGINAL&&b.tuning==ScanPageTuning.ORIGINAL,
                    "automatic private import callback suggests without applying");
            clickScanner("Review 2 crops");
            clickReview("Cancel");
            check(a.tuning==ScanPageTuning.ORIGINAL&&b.tuning==ScanPageTuning.ORIGINAL,"closing review makes no changes");

            CountDownLatch held=new CountDownLatch(1);
            ((ExecutorService)field("worker").get(scanner)).submit(()->{
                held.countDown();try{release.await(5,TimeUnit.SECONDS);}
                catch(InterruptedException canceled){Thread.currentThread().interrupt();}
            });
            check(held.await(2,TimeUnit.SECONDS),"preparation worker paused for deterministic cancellation");
            clickScanner("Review 2 crops");clickReview("Apply 2 crops");
            clickScanner("Cancel smart crop");release.countDown();
            waitText("Smart crop canceled. Your draft is unchanged.");
            check(a.tuning==ScanPageTuning.ORIGINAL&&b.tuning==ScanPageTuning.ORIGINAL,"cancel keeps entire pending batch unchanged");

            clickScanner("Review 2 crops");clickReview("Apply 2 crops");
            waitText("Applied crops to 2 pages.");
            check(a.tuning.cropped()&&b.tuning.cropped()&&a.tuning!=b.tuning,"group action applies two separate recipes");
            check(unclear.tuning==ScanPageTuning.ORIGINAL&&manual.tuning==userEdit&&a.quarterTurns==1,
                    "unclear and already edited pages unchanged; user rotation kept");
            onUi(()->b.adjust(userEdit)); // Simulates a manual edit after the latest smart batch.
            clickScanner("Undo crops");
            waitText("Restored 1 page.");
            check(a.tuning==ScanPageTuning.ORIGINAL&&b.tuning==userEdit&&a.quarterTurns==1,
                    "undo only restores the pages whose latest recipe still matches the batch");
            for(int i=0;i<files.size();i++)check(Arrays.equals(originals[i],Files.readAllBytes(files.get(i).toPath())),
                    "original fixture "+i+" remains byte-identical");
            result.putString("stream","PASS "+checks+" automatic group crop, cancel, protected edits and undo checks\n");
            outcome=Activity.RESULT_OK;
        }catch(Throwable error){
            java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));
            result.putString("stream","FAIL after "+checks+" smart crop checks\n"+trace);
        }finally{
            release.countDown();
            if(scanner!=null)runOnMainSync(scanner::finishAndRemoveTask);
            if(work!=null){File[] products=work.listFiles();if(products!=null)for(File file:products)file.delete();work.delete();}
        }
        finish(outcome,result);
    }
    @SuppressWarnings("unchecked")
    private void deliverAcceptedImages(ScanPdf.Page... pages)throws Exception{
        Class<?> box=Class.forName(DocumentScanActivity.class.getName()+"$ImageBatch");
        Constructor<?> create=box.getDeclaredConstructor();create.setAccessible(true);
        Object batch=create.newInstance();
        Field images=box.getDeclaredField("pages");images.setAccessible(true);
        ((List<ScanPdf.Page>)images.get(batch)).addAll(Arrays.asList(pages));
        Method receive=DocumentScanActivity.class.getDeclaredMethod("acceptBatch",box,int.class);receive.setAccessible(true);
        onUi(()->((Runnable)receive.invoke(scanner,batch,pages.length)).run());
    }
    private static File fixture(File dir,String name,int left,int top,int right,int bottom)throws Exception{
        File source=new File(dir,name);
        Bitmap bitmap=Bitmap.createBitmap(220,172,Bitmap.Config.ARGB_8888);
        try(FileOutputStream out=new FileOutputStream(source)){
            bitmap.eraseColor(left==right?0xfff6f6e9:0xff213047);
            if(left!=right){
                Canvas canvas=new Canvas(bitmap);Paint ink=new Paint();ink.setColor(0xfff6f6e9);
                canvas.drawRect(left,top,right,bottom,ink);
                ink.setColor(0xff324054);for(int y=61;y<117;y+=12)canvas.drawRect(63,y,138,y+1,ink);
            }
            if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,out))throw new java.io.IOException("No synthetic fixture");
        }finally{bitmap.recycle();}
        return source;
    }
    private void clickReview(String text)throws Exception{
        onUi(()->{
            AppSheet sheet=(AppSheet)field("smartReview").get(scanner);
            View button=sheet==null?null:find(sheet.getWindow().getDecorView(),text);
            check(button!=null&&button.isEnabled()&&button.performClick(),"Review action "+text);
        });
    }
    private void clickScanner(String text)throws Exception{
        onUi(()->{
            View button=find(scanner.getWindow().getDecorView(),text);
            check(button!=null&&button.isEnabled()&&button.performClick(),"Scanner action "+text);
        });
    }
    private void waitText(String text)throws Exception{
        long deadline=SystemClock.uptimeMillis()+10_000;
        do{
            AtomicReference<View> found=new AtomicReference<>();
            onUi(()->found.set(find(scanner.getWindow().getDecorView(),text)));
            if(found.get()!=null){checks++;return;}
            SystemClock.sleep(50);
        }while(SystemClock.uptimeMillis()<deadline);
        throw new AssertionError("No visible "+text);
    }
    private void onUi(Checked block)throws Exception{
        AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{try{block.run();}catch(Throwable error){failure.set(error);}});
        if(failure.get()!=null)throw new AssertionError("Scanner UI",failure.get());
    }
    private static Field field(String name)throws Exception{
        Field field=DocumentScanActivity.class.getDeclaredField(name);field.setAccessible(true);return field;
    }
    private static View find(View view,String label){
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView&&label.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){View match=find(group.getChildAt(i),label);if(match!=null)return match;}
        }
        return null;
    }
    private void check(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
    private interface Checked{void run()throws Exception;}
}
