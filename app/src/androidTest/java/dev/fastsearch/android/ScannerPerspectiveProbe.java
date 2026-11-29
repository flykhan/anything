package dev.fastsearch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import java.io.File;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** A colored page independently projected onto a camera-like image; no camera or real document. */
public final class ScannerPerspectiveProbe extends Instrumentation {
    private static final int W=320,H=290;
    private static final int[] POINTS={190,130,800,210,940,875,95,810};
    private static final int[] COLORS={Color.GREEN,Color.RED,Color.BLUE,0xffbd6b16};
    private Activity scanner;
    private boolean emulatorShared;
    private int checks;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);emulatorShared="true".equals(args.getString("emulatorShared"));start();
    }
    @Override public void onStart(){
        Bundle result=new Bundle();Throwable error=null;File work=null;
        try{
            require(emulatorShared&&Build.VERSION.SDK_INT==35&&"ranchu".equals(Build.HARDWARE)
                    &&"Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys".equals(Build.FINGERPRINT)
                    &&"com.callcraftstudio.anything.scanner.fresh".equals(getTargetContext().getPackageName()),
                    "pinned disposable scanner app");
            work=Files.createTempDirectory(getTargetContext().getCacheDir().getCanonicalFile().toPath(),"perspective-probe-").toFile();
            File original=fixture(work);
            byte[] unchanged=Files.readAllBytes(original.toPath());
            ScanPdf.Page page=ScanPdf.openPage(original);
            ScanPerspective.Quad geometry=ScanPerspective.Quad.of(POINTS);
            require(geometry!=null,"chosen four corners are accepted");
            page.adjust(new ScanPageTuning.Recipe(ScanPageTuning.Mode.ORIGINAL,0,165,0,0,0,0,geometry));
            markers(page.displayThumbnail(),null,"preview");
            Bitmap ocr=ScanPdf.ocrImage(page);
            try{
                markers(ocr,null,"OCR input");
                require(near(ocr.getPixel(ocr.getWidth()/2,ocr.getHeight()/2),Color.WHITE),"crop excludes dark camera edges");
            }finally{ocr.recycle();}
            page.quarterTurns=1;
            Bitmap rotated=ScanPdf.ocrImage(page);
            try{markers(rotated,new int[]{2,0,3,1},"rotation after correction");}
            finally{rotated.recycle();page.quarterTurns=0;}
            File pdf=ScanPdf.stage(Collections.singletonList(page),work);
            try(PdfRenderer renderer=new PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY));
                PdfRenderer.Page resultPage=renderer.openPage(0)){
                Bitmap output=Bitmap.createBitmap(612,792,Bitmap.Config.ARGB_8888);
                try{
                    resultPage.render(output,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    ScanPerspective.Plan estimate=geometry.plan(W,H);float scale=Math.min(564f/estimate.width,744f/estimate.height);
                    float left=306-estimate.width*scale/2,top=396-estimate.height*scale/2;
                    for(int i=0;i<4;i++){
                        int x=Math.round(left+estimate.width*scale*((i&1)==0?.24f:.76f));
                        int y=Math.round(top+estimate.height*scale*(i<2?.24f:.76f));
                        require(near(output.getPixel(x,y),COLORS[i]),"exported PDF marker "+i);
                    }
                }finally{output.recycle();}
            }
            require(Arrays.equals(unchanged,Files.readAllBytes(original.toPath())),"source photo bytes preserved");
            checkEditor(page);
            checkSuggestedCorners(page);
            require(Arrays.equals(unchanged,Files.readAllBytes(original.toPath())),"Reset and Apply never change original bytes");
        }catch(Throwable failure){error=failure;}
        finally{
            if(scanner!=null)runOnMainSync(scanner::finish);
            if(work!=null){File[] files=work.listFiles();if(files!=null)for(File file:files)file.delete();work.delete();}
        }
        result.putInt("checks",checks);
        if(error==null)result.putString("stream","PASS "+checks+" synthetic scanner perspective checks\n");
        else{
            java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));
            result.putString("stream","FAIL after "+checks+" perspective checks\n"+trace);
        }
        finish(error==null?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }

    private void checkEditor(ScanPdf.Page page)throws Exception{
        scanner=startActivitySync(new Intent(getTargetContext(),DocumentScanActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        long deadline=SystemClock.uptimeMillis()+10_000;
        AtomicReference<Boolean> available=new AtomicReference<>(false);
        do{
            runOnMainSync(()->{View add=named(scanner.getWindow().getDecorView(),"Import images");available.set(add!=null&&add.isEnabled());});
            if(available.get())break;
            SystemClock.sleep(60);
        }while(SystemClock.uptimeMillis()<deadline);
        require(available.get(),"scanner mounted");
        AtomicReference<Throwable> issue=new AtomicReference<>();
        runOnMainSync(()->{
            try{
                Field pages=DocumentScanActivity.class.getDeclaredField("pages");pages.setAccessible(true);
                @SuppressWarnings("unchecked") List<ScanPdf.Page> entries=(List<ScanPdf.Page>)pages.get(scanner);
                entries.add(page);
                java.lang.reflect.Method update=DocumentScanActivity.class.getDeclaredMethod("render");update.setAccessible(true);update.invoke(scanner);
            }catch(Throwable failure){issue.set(failure);}
        });
        if(issue.get()!=null)throw new AssertionError("Could not seed synthetic perspective page",issue.get());
        waitForIdleSync();runOnMainSync(()->{
            try{
                View root=scanner.getWindow().getDecorView();
                require(named(root,"Page 1 · Original · straightened")!=null,"applied correction labeled in workspace");
                require(named(root,"Crop & cleanup").performClick(),"can reopen straightener");
                Field adjusting=DocumentScanActivity.class.getDeclaredField("adjustment");adjusting.setAccessible(true);
                Object adjustment=adjusting.get(scanner);
                Field window=ScanAdjustDialog.class.getDeclaredField("dialog");window.setAccessible(true);
                AlertDialog dialog=(AlertDialog)window.get(adjustment);
                View sheet=dialog.getWindow().getDecorView();
                require(named(sheet,"Use rectangular crop")!=null&&named(sheet,"Corner: Top left")!=null
                        &&named(sheet,"Horizontal position: 19.0%")!=null,"saved corner controls restored");
                View xCoordinate=described(sheet,"Horizontal position");
                Bundle move=new Bundle();move.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,18);
                require(xCoordinate!=null&&xCoordinate.performAccessibilityAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),move)
                        &&named(sheet,"Horizontal position: 18.0%")!=null,"accessible control changes the selected corner");
                require(page.tuning.corners.x(0)==190,"changing a draft does not prematurely alter the page");
                move.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,100);
                xCoordinate.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),move);
                require(named(sheet,"Horizontal position: 18.0%")!=null,"crossing is rejected without losing valid draft");
                require(named(sheet,"Reset").performClick()&&named(sheet,"Straighten corners")!=null,"Reset returns to ordinary crop");
                require(dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(),"Apply reset");
                require(page.tuning.unchanged()&&!page.tuning.straightened(),"applied reset restores full source");
            }catch(Throwable failure){issue.set(failure);}
        });
        if(issue.get()!=null)throw new AssertionError("Perspective controls",issue.get());
    }

    private void checkSuggestedCorners(ScanPdf.Page page)throws Exception{
        AtomicReference<AlertDialog> window=new AtomicReference<>();
        AtomicReference<Throwable> issue=new AtomicReference<>();
        runOnMainSync(()->{
            try{
                View root=scanner.getWindow().getDecorView();
                require(named(root,"Crop & cleanup").performClick(),"open scanner adjustment from workspace");
                Field adjusting=DocumentScanActivity.class.getDeclaredField("adjustment");adjusting.setAccessible(true);
                Field dialogField=ScanAdjustDialog.class.getDeclaredField("dialog");dialogField.setAccessible(true);
                AlertDialog dialog=(AlertDialog)dialogField.get(adjusting.get(scanner));window.set(dialog);
                require(named(dialog.getWindow().getDecorView(),"Suggest crop").performClick(),"request a crop suggestion");
            }catch(Throwable failure){issue.set(failure);}
        });
        if(issue.get()!=null)throw new AssertionError("Open crop suggestion",issue.get());
        AlertDialog dialog=window.get();
        long deadline=SystemClock.uptimeMillis()+8000;
        AtomicReference<Boolean> suggested=new AtomicReference<>(false);
        do{
            runOnMainSync(()->suggested.set(named(dialog.getWindow().getDecorView(),
                    "Suggested corners. Review the preview and adjust before applying.")!=null));
            if(suggested.get())break;
            SystemClock.sleep(60);
        }while(SystemClock.uptimeMillis()<deadline);
        require(suggested.get(),"perspective suggestion presented for tilted paper");
        runOnMainSync(()->{
            try{
                require(page.tuning.unchanged(),"suggested crop is draft-only");
                require(named(dialog.getWindow().getDecorView(),"Corner: Top left")!=null,"suggestion opens editable corner handles");
                require(dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(),"apply reviewed suggestion");
                require(page.tuning.straightened(),"applied suggestion becomes the scan recipe");
                markers(page.displayThumbnail(),null,"suggestion preview");
            }catch(Throwable failure){issue.set(failure);}
        });
        if(issue.get()!=null)throw new AssertionError("Review suggested corners",issue.get());
    }

    private static File fixture(File work)throws Exception{
        Bitmap page=Bitmap.createBitmap(180,200,Bitmap.Config.ARGB_8888),camera=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
        File image=new File(work,"tilted-page.png");
        try{
            Canvas source=new Canvas(page);source.drawColor(Color.WHITE);
            Paint mark=new Paint();
            for(int i=0;i<4;i++){
                float x=180*((i&1)==0?.24f:.76f),y=200*(i<2?.24f:.76f);
                mark.setColor(COLORS[i]);source.drawRect(x-12,y-12,x+12,y+12,mark);
            }
            Canvas view=new Canvas(camera);view.drawColor(0xff333333);
            float[] target=new float[8];for(int i=0;i<8;i++)target[i]=POINTS[i]*((i&1)==0?W:H)/1000f;
            Matrix project=new Matrix();
            if(!project.setPolyToPoly(new float[]{0,0,180,0,180,200,0,200},0,target,0,4))
                throw new AssertionError("synthetic projection");
            view.drawBitmap(page,project,new Paint(Paint.FILTER_BITMAP_FLAG));
            try(OutputStream output=Files.newOutputStream(image.toPath())){
                if(!camera.compress(Bitmap.CompressFormat.PNG,100,output))throw new AssertionError("synthetic PNG");
            }
        }finally{page.recycle();camera.recycle();}
        return image;
    }

    private void markers(Bitmap bitmap,int[] order,String label){
        for(int i=0;i<4;i++){
            int x=Math.round(bitmap.getWidth()*((i&1)==0?.24f:.76f)),y=Math.round(bitmap.getHeight()*(i<2?.24f:.76f));
            require(near(bitmap.getPixel(x,y),COLORS[order==null?i:order[i]]),label+" marker "+i);
        }
    }
    private static View named(View v,String label){return find(v,label,false);}
    private static View described(View v,String label){return find(v,label,true);}
    private static View find(View v,String text,boolean description){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(description&&v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))return v;
        if(!description&&v instanceof TextView&&text.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){
            View match=find(((ViewGroup)v).getChildAt(i),text,description);if(match!=null)return match;
        }
        return null;
    }
    private static boolean near(int a,int b){
        return Math.abs(Color.red(a)-Color.red(b))<=18&&Math.abs(Color.green(a)-Color.green(b))<=18
                &&Math.abs(Color.blue(a)-Color.blue(b))<=18;
    }
    private void require(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
}
