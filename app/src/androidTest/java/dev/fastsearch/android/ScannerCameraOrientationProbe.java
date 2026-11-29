package dev.fastsearch.android;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Real platform JPEG, EXIF and PDF rendering fixtures, plus a synthetic camera return with no camera app. */
public final class ScannerCameraOrientationProbe extends Instrumentation {
    private static final int W=144,H=96;
    private static final String LAB="com.callcraftstudio.anything.scanner.fresh";
    private static final int[] COLORS={Color.RED,Color.GREEN,Color.BLUE,Color.YELLOW};
    // Displayed TL, TR, BL, BR for each standardized EXIF orientation (1 through 8).
    private static final int[][] EXPECT={
            {0,1,2,3},{1,0,3,2},{3,2,1,0},{2,3,0,1},
            {0,2,1,3},{2,0,3,1},{3,1,2,0},{1,3,0,2}
    };
    private final List<Uri> owned=new ArrayList<>();
    private final List<ScanPdf.Page> snapshots=new ArrayList<>();
    private boolean emulatorShared;
    private int checks;
    private Activity scanner;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);emulatorShared="true".equals(args.getString("emulatorShared"));start();
    }

    @Override public void onStart(){
        Bundle result=new Bundle();Throwable error=null;
        File work=null;Context context=getTargetContext();
        try{
            require(emulatorShared&&Build.VERSION.SDK_INT==35&&"ranchu".equals(Build.HARDWARE)
                    &&"Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys".equals(Build.FINGERPRINT)
                    &&LAB.equals(context.getPackageName()),"pinned disposable scanner app");
            File cache=context.getCacheDir().getCanonicalFile();
            work=Files.createTempDirectory(cache.toPath(),"orientation-probe-").toFile();
            List<File> originals=new ArrayList<>();
            List<byte[]> originalBytes=new ArrayList<>();
            for(int code=1;code<=8;code++){
                File file=fixture(work,code);originals.add(file);
                byte[] bytes=Files.readAllBytes(file.toPath());originalBytes.add(bytes);
                ScanPdf.Page page;
                try(FileInputStream image=new FileInputStream(file)){page=ScanDocuments.snapshot(image,work);}
                snapshots.add(page);
                require(page.orientation==code,"EXIF "+code+" is recorded");
                require(Arrays.equals(bytes,Files.readAllBytes(page.source.toPath())),"EXIF "+code+" snapshot stores untouched original bytes");
                bitmap(page.thumbnail,code,EXPECT[code-1],"thumbnail EXIF "+code);
                Bitmap ocr=ScanPdf.ocrImage(page);
                try{bitmap(ocr,code,EXPECT[code-1],"OCR EXIF "+code);}
                finally{ocr.recycle();}
            }
            File pdf=ScanPdf.stage(snapshots,work);
            try(PdfRenderer renderer=new PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY))){
                require(renderer.getPageCount()==8,"all EXIF fixtures exported in order");
                for(int code=1;code<=8;code++)pdfCornerOrder(renderer,code);
            }

            ScanPdf.Page cameraRotated=snapshots.get(5);
            cameraRotated.quarterTurns=1;Bitmap twice=ScanPdf.ocrImage(cameraRotated);
            try{bitmap(twice,3,EXPECT[2],"manual turn occurs after EXIF turn");}
            finally{twice.recycle();cameraRotated.quarterTurns=0;}
            verifyEarlyCameraReturn(context,originals.get(5),originalBytes.get(5));
            for(int i=0;i<8;i++)require(Arrays.equals(originalBytes.get(i),Files.readAllBytes(originals.get(i).toPath())),
                    "source orientation fixture "+(i+1)+" unchanged");
        }catch(Throwable failure){error=failure;}
        finally{
            if(scanner!=null)runOnMainSync(scanner::finish);
            for(Uri slot:owned)try{ScanCaptureProvider.slot(context,slot).delete();}catch(Exception ignored){}
            for(ScanPdf.Page page:snapshots)page.thumbnail.recycle();
            if(work!=null){File[] children=work.listFiles();if(children!=null)for(File child:children)child.delete();work.delete();}
        }
        result.putInt("checks",checks);
        if(error==null)result.putString("stream","PASS "+checks+" synthetic scanner orientation and camera-return checks\n");
        else{
            java.io.StringWriter output=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(output));
            result.putString("stream","FAIL after "+checks+" scanner checks\n"+output);
        }
        finish(error==null?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }

    private void verifyEarlyCameraReturn(Context context,File original,byte[] jpeg)throws Exception{
        Uri uri=reserve(context,jpeg);
        File slot=ScanCaptureProvider.slot(context,uri);
        Field photo=field("photo"),state=field("cameraReturn"),pages=field("pages"),capture=field("CAPTURE");
        Application application=(Application)context.getApplicationContext();
        AtomicReference<Throwable> injectionFailure=new AtomicReference<>();
        AtomicReference<Boolean> injected=new AtomicReference<>(false);
        Application.ActivityLifecycleCallbacks callback=new Application.ActivityLifecycleCallbacks(){
            @Override public void onActivityPostCreated(Activity activity,Bundle saved){
                if(!(activity instanceof DocumentScanActivity))return;
                DocumentScanActivity scan=(DocumentScanActivity)activity;
                try{
                    ScanCameraReturn latch=(ScanCameraReturn)state.get(scan);
                    require(!latch.ready(),"Activity receives a result before main-thread workspace readiness");
                    photo.set(scan,uri);
                    Intent unrelatedResult=new Intent().setData(Uri.fromFile(original));
                    scan.onActivityResult(capture.getInt(null),Activity.RESULT_OK,unrelatedResult);
                    require(latch.confirmed()&&!latch.reading()&&slot.isFile(),"valid early result queues without deleting owned slot");
                    scan.onActivityResult(capture.getInt(null),Activity.RESULT_OK,unrelatedResult);
                    require(slot.isFile()&&!latch.reading(),"early replay neither starts a read nor deletes");
                    injected.set(true);
                }catch(Throwable failure){injectionFailure.set(failure);}
            }
            @Override public void onActivityCreated(Activity activity,Bundle saved){}
            @Override public void onActivityStarted(Activity activity){}
            @Override public void onActivityResumed(Activity activity){}
            @Override public void onActivityPaused(Activity activity){}
            @Override public void onActivityStopped(Activity activity){}
            @Override public void onActivitySaveInstanceState(Activity activity,Bundle state){}
            @Override public void onActivityDestroyed(Activity activity){}
        };
        runOnMainSync(()->application.registerActivityLifecycleCallbacks(callback));
        try{scanner=startActivitySync(new Intent(context,DocumentScanActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
        finally{runOnMainSync(()->application.unregisterActivityLifecycleCallbacks(callback));}
        if(injectionFailure.get()!=null)throw new AssertionError("Synthetic early result",injectionFailure.get());
        require(injected.get(),"synthetic result used the actual Activity callback");
        awaitText("Photo added.");
        AtomicReference<ScanPdf.Page> accepted=new AtomicReference<>();
        runOnMainSync(()->{
            try{
                @SuppressWarnings("unchecked") List<ScanPdf.Page> list=(List<ScanPdf.Page>)pages.get(scanner);
                require(list.size()==1&&photo.get(scanner)==null,"only one captured page is accepted and token released");
                accepted.set(list.get(0));
            }catch(ReflectiveOperationException error){throw new AssertionError(error);}
        });
        require(!slot.exists()&&Arrays.equals(jpeg,Files.readAllBytes(accepted.get().source.toPath())),
                "private camera slot removed only after snapshot acceptance; original bytes preserved");
        bitmap(accepted.get().displayThumbnail(),6,EXPECT[5],"captured portrait orientation");
        Uri canceled=reserve(context,jpeg);File canceledPath=ScanCaptureProvider.slot(context,canceled);
        runOnMainSync(()->{
            try{
                photo.set(scanner,canceled);
                ((DocumentScanActivity)scanner).onActivityResult(capture.getInt(null),Activity.RESULT_CANCELED,null);
            }catch(ReflectiveOperationException error){throw new AssertionError(error);}
        });
        require(!canceledPath.exists(),"canceled camera result cleans its own temporary slot");
        require(Arrays.equals(jpeg,Files.readAllBytes(original.toPath())),"foreign result URI and original file never used or deleted");
    }

    private Uri reserve(Context context,byte[] jpeg)throws Exception{
        Uri result=ScanCaptureProvider.create(context);owned.add(result);
        try(OutputStream out=context.getContentResolver().openOutputStream(result,"w")){
            if(out==null)throw new AssertionError("could not open bounded capture fixture");
            out.write(jpeg);
        }
        return result;
    }

    private void awaitText(String expected){
        long deadline=SystemClock.uptimeMillis()+10_000;
        AtomicReference<Boolean> seen=new AtomicReference<>(false);
        do{
            runOnMainSync(()->seen.set(named(scanner.getWindow().getDecorView(),expected)));
            if(seen.get())return;
            SystemClock.sleep(65);
        }while(SystemClock.uptimeMillis()<deadline);
        throw new AssertionError("Timed out waiting for scanner state: "+expected);
    }
    private static boolean named(View node,String label){
        if(node instanceof TextView&&label.contentEquals(((TextView)node).getText()))return true;
        if(node instanceof ViewGroup)for(int i=0;i<((ViewGroup)node).getChildCount();i++)
            if(named(((ViewGroup)node).getChildAt(i),label))return true;
        return false;
    }

    private static File fixture(File workspace,int orientation)throws Exception{
        File image=new File(workspace,"orientation-"+orientation+".jpg");
        Bitmap bitmap=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
        int[] pixels=new int[W*H];for(int y=0;y<H;y++)for(int x=0;x<W;x++)pixels[y*W+x]=COLORS[(y>=H/2?2:0)+(x>=W/2?1:0)];
        try(OutputStream output=Files.newOutputStream(image.toPath())){
            bitmap.setPixels(pixels,0,W,0,0,W,H);
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,98,output))throw new AssertionError("fixture JPEG");
        }finally{bitmap.recycle();}
        ExifInterface exif=new ExifInterface(image.getPath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION,Integer.toString(orientation));exif.saveAttributes();
        return image;
    }
    private void bitmap(Bitmap value,int orientation,int[] expected,String label){
        boolean cross=orientation>=5;
        int w=cross?H:W,h=cross?W:H;
        require(value.getWidth()==w&&value.getHeight()==h,label+" swaps dimensions only when needed");
        for(int i=0;i<4;i++){
            int x=(i&1)==0?w/4:w*3/4,y=i<2?h/4:h*3/4;
            require(near(value.getPixel(x,y),COLORS[expected[i]]),label+" corner "+i);
        }
    }
    private void pdfCornerOrder(PdfRenderer renderer,int orientation)throws Exception{
        boolean cross=orientation>=5;int dw=cross?H:W,dh=cross?W:H;
        float scale=Math.min(564f/dw,744f/dh),w=dw*scale,h=dh*scale;
        try(PdfRenderer.Page page=renderer.openPage(orientation-1)){
            Bitmap rendered=Bitmap.createBitmap(612,792,Bitmap.Config.ARGB_8888);
            try{
                page.render(rendered,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                for(int i=0;i<4;i++){
                    int x=Math.round(306+((i&1)==0?-w:w)/4),y=Math.round(396+(i<2?-h:h)/4);
                    require(near(rendered.getPixel(x,y),COLORS[EXPECT[orientation-1][i]]),"PDF EXIF "+orientation+" corner "+i);
                }
            }finally{rendered.recycle();}
        }
    }
    private static Field field(String name)throws Exception{Field field=DocumentScanActivity.class.getDeclaredField(name);field.setAccessible(true);return field;}
    private static boolean near(int a,int b){
        return Math.abs(Color.red(a)-Color.red(b))<=20&&Math.abs(Color.green(a)-Color.green(b))<=20
                &&Math.abs(Color.blue(a)-Color.blue(b))<=20;
    }
    private void require(boolean pass,String label){if(!pass)throw new AssertionError(label);checks++;}
}
