package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.system.Os;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import dev.fastsearch.core.FileEntry;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Synthetic local pictures; exercises the actual viewer toolbar and public copy flow. */
public final class ImageEditorProbe extends Instrumentation {
    private int checks;
    private Activity viewer;
    private String stem;
    private boolean publish;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);publish=args!=null&&"true".equals(args.getString("downloads"));start();
    }

    @Override public void onStart(){
        Context app=getTargetContext();
        stem="AnythingImageProbe"+SystemClock.elapsedRealtimeNanos();
        File source=new File(app.getCacheDir(),stem+".png");
        File animated=new File(app.getCacheDir(),stem+"-animated.webp");
        Bundle report=new Bundle();boolean passed=false;
        try{
            Bitmap original=Bitmap.createBitmap(8,4,Bitmap.Config.ARGB_8888);
            original.setHasAlpha(true);
            for(int y=0;y<4;y++)for(int x=0;x<8;x++)original.setPixel(x,y,
                    x<4?Color.RED:y<2?Color.GREEN:Color.TRANSPARENT);
            try(FileOutputStream out=new FileOutputStream(source)){check(original.compress(Bitmap.CompressFormat.PNG,90,out),"synthetic fixture written");}
            finally{original.recycle();}
            byte[] before=Files.readAllBytes(source.toPath());
            source=source.getCanonicalFile();android.system.StructStat stat=Os.stat(source.getPath());
            ImageEditCopy.Source local=new ImageEditCopy.Source(source.getPath(),RootFileProvider.identity(stat),source.getName(),false);
            ImageEditCopy.Info info=ImageEditCopy.inspect(app,local);
            check(info.width==8&&info.height==4&&info.maxEdge==8,"source dimensions, no upscale");
            check(Arrays.equals(new int[]{2,4},info.dimensions(4,1)),"aspect ratio and quarter turn");
            check(rejected(()->ImageEditCopy.render(app,local,9,0,ImageEditCopy.Format.PNG,false)),"oversized target refused");
            Bitmap rotated=ImageEditCopy.render(app,local,8,1,ImageEditCopy.Format.PNG,false);
            try{
                check(rotated.getWidth()==4&&rotated.getHeight()==8,"native transform gives exact rotated bounds");
                check(rotated.getPixel(0,0)==Color.RED&&rotated.getPixel(3,7)==Color.GREEN
                        &&Color.alpha(rotated.getPixel(0,7))==0,"clockwise orientation and transparency");
            }finally{rotated.recycle();}
            ImageEditPlan.Edit left=ImageEditPlan.Edit.ORIGINAL.crop(new ImageEditPlan.Crop(0,0,500,1000));
            Bitmap cropped=ImageEditCopy.render(app,local,left,ImageEditCopy.Format.PNG,false);
            try{
                check(cropped.getWidth()==4&&cropped.getHeight()==4&&cropped.getPixel(0,0)==Color.RED
                        &&cropped.getPixel(3,3)==Color.RED,"non-centered crop changes native pixel output");
            }finally{cropped.recycle();}
            Bitmap mirrored=ImageEditCopy.render(app,local,ImageEditPlan.Edit.ORIGINAL.mirror(true),ImageEditCopy.Format.PNG,false);
            try{
                check(mirrored.getPixel(0,0)==Color.GREEN&&mirrored.getPixel(7,0)==Color.RED
                        &&Color.alpha(mirrored.getPixel(0,3))==0,"horizontal mirror moves pixels and preserves transparency");
            }finally{mirrored.recycle();}
            Bitmap leveled=ImageEditCopy.render(app,local,left.straighten(10),ImageEditCopy.Format.PNG,false);
            try{check(leveled.getWidth()==4&&leveled.getHeight()==4
                        &&leveled.getPixel(1,0)!=Color.TRANSPARENT,"straighten keeps filled image frame");}
            finally{leveled.recycle();}
            Bitmap monochrome=ImageEditCopy.render(app,local,ImageEditPlan.Edit.ORIGINAL.tone(0,0,-100,0),
                    ImageEditCopy.Format.PNG,false);
            try{
                int pixel=monochrome.getPixel(1,1);
                check(Color.red(pixel)==Color.blue(pixel)&&Color.red(pixel)==Color.green(pixel)
                        &&pixel!=Color.RED&&Color.alpha(monochrome.getPixel(7,3))==0,"tone changes rendered colors but not alpha");
            }finally{monochrome.recycle();}
            for(ImageEditCopy.Format format:ImageEditCopy.Format.values()){
                Bitmap candidate=ImageEditCopy.render(app,local,4,0,format,false);
                try{
                    if(format==ImageEditCopy.Format.JPEG)check(candidate.getPixel(3,1)==Color.WHITE,"JPEG matte white before encoding");
                    else check(Color.alpha(candidate.getPixel(3,1))==0,"alpha before encoding "+format);
                    ByteArrayOutputStream encoded=new ByteArrayOutputStream();
                    check(candidate.compress(format.encoder(),ImageEditCopy.QUALITY,encoded),"native encoder "+format);
                    byte[] bytes=encoded.toByteArray();
                    BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                    BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
                    check(bounds.outWidth==4&&bounds.outHeight==2&&format.mime.equals(bounds.outMimeType),
                            "encoded signature, dimensions and MIME "+format);
                }finally{candidate.recycle();}
            }
            byte[] webp=Arrays.copyOf("RIFFxxxxWEBPVP8Xxxxx".getBytes(StandardCharsets.US_ASCII),24);
            webp[20]=2;
            Files.write(animated.toPath(),webp);
            File webpFile=animated.getCanonicalFile();
            String expected=RootFileProvider.identity(Os.stat(webpFile.getPath()));
            check(rejected(()->ImageEditCopy.inspect(app,
                    new ImageEditCopy.Source(webpFile.getPath(),expected,webpFile.getName(),false))),"animated container refused");
            exerciseViewer(app,source,before);
            if(publish){
                String first=ImageEditCopy.save(app,local,7,0,ImageEditCopy.Format.JPEG);
                String second=ImageEditCopy.save(app,local,7,0,ImageEditCopy.Format.JPEG);
                check(!first.equals(second)&&first.startsWith(stem)&&second.startsWith(stem),"repeat save never replaces a prior output");
                check(Arrays.equals(before,Files.readAllBytes(source.toPath())),"source bytes unchanged after all saves");
            }
            report.putString("stream","PASS "+checks+" image editor assertions (Downloads branch "+(publish?"on":"off")+").\n");
            passed=true;
        }catch(Throwable problem){
            java.io.StringWriter trace=new java.io.StringWriter();problem.printStackTrace(new java.io.PrintWriter(trace));
            report.putString("stream","FAIL after "+checks+" image editor assertions.\n"+trace);
        }finally{
            runOnMainSync(()->{if(viewer!=null)viewer.finish();});
            if(publish)try{cleanup(app);}catch(RuntimeException ignored){}
            source.delete();animated.delete();
        }
        report.putBoolean("passed",passed);finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,report);
    }

    private void exerciseViewer(Context app,File source,byte[] before)throws Exception{
        FileEntry entry=new FileEntry(source.getPath(),false,source.length(),source.lastModified());
        PreviewSession session=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        viewer=startActivitySync(FileViewerActivity.intent(app,null,entry.name,entry.path(),entry.size)
                .putExtra(PreviewSession.EXTRA,session.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        check(await(()->main(()->named(viewer.getWindow().getDecorView(),"Edit image")!=null)),"real viewer offers Edit image");
        check(main(()->named(viewer.getWindow().getDecorView(),"Edit image").performClick()),"open actual native editor");
        check(await(()->main(()->{View save=named(sheet(),"Save copy");return save!=null&&save.isEnabled();})),
                "initial preview appears before save is enabled");
        check(click("Crop"),"open the crop workspace from the actual editor");
        check(await(()->main(()->named(sheet(),"Drag to frame the crop.")!=null)),"crop frame shows a fresh whole-image preview");
        check(click("1:1"),"square crop applies a centered draft");
        check(main(()->named(sheet(),"Crop · 4 × 4 px")!=null&&named(sheet(),"Save copy")==null),
                "unsaved crop framing is not published");
        check(click("Apply crop"),"apply crop to the edit recipe");
        check(await(()->main(()->named(sheet(),"Copy · 4 × 4 px")!=null&&named(sheet(),"Save copy").isEnabled())),
                "live preview uses real crop dimensions without an update button");
        check(click("Undo"),"undo restores the full source raster");
        check(await(()->main(()->named(sheet(),"Copy · 8 × 4 px")!=null&&named(sheet(),"Save copy").isEnabled())),
                "undo is reflected in the live preview");
        check(click("Redo"),"redo reinstates the crop");
        check(click("Rotate 90°"),"rotate the crop");
        check(click("Show original picture"),"show original");
        check(await(()->main(()->named(sheet(),"Original is unchanged.")!=null&&named(sheet(),"Original · 8 × 4 px")!=null
                &&!named(sheet(),"Save copy").isEnabled())),"before comparison retains original full raster and blocks export");
        check(click("Show edited picture"),"return to the edited preview");
        check(await(()->main(()->named(sheet(),"Copy · 4 × 4 px")!=null&&named(sheet(),"Save copy").isEnabled())),
                "edited view comes back with its crop intact");
        check(Arrays.equals(before,Files.readAllBytes(source.toPath())),"previewing alone never writes source");
        if(publish){
            check(main(()->named(sheet(),"Save copy").performClick()),"real Save copy button");
            check(await(()->main(()->named(sheet(),"Saved in Downloads: "+stem+" - edited.png")!=null)),
                    "native sheet reports completed Downloads copy");
            Bitmap output=readPng(app);
            check(output!=null,"published PNG can be opened from Downloads");
            try{
                check(output.getWidth()==4&&output.getHeight()==4,"written output has promised exact crop dimensions");
                check(output.getPixel(0,0)==Color.RED&&output.getPixel(3,3)==Color.GREEN
                        &&Color.alpha(output.getPixel(0,3))==0,"copy contains the independently expected rotated crop colors");
            }
            finally{output.recycle();}
        }
    }

    private View sheet(){
        try{
            java.lang.reflect.Field field=FileViewerActivity.class.getDeclaredField("activeSheet");field.setAccessible(true);
            AppSheet live=(AppSheet)field.get(viewer);return live==null?null:live.getWindow().getDecorView();
        }catch(ReflectiveOperationException failed){throw new AssertionError(failed);}
    }

    private Bitmap readPng(Context app)throws Exception{
        String name=stem+" - edited.png";
        if(Build.VERSION.SDK_INT>=29){
            Uri collection=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            try(Cursor c=app.getContentResolver().query(collection,new String[]{"_id"},"_display_name=?",new String[]{name},null)){
                if(c==null||!c.moveToFirst())return null;
                Uri uri=android.content.ContentUris.withAppendedId(collection,c.getLong(0));
                try(InputStream input=app.getContentResolver().openInputStream(uri)){return BitmapFactory.decodeStream(input);}
            }
        }
        return BitmapFactory.decodeFile(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),name).toString());
    }

    private void cleanup(Context app){
        if(Build.VERSION.SDK_INT>=29){
            Uri collection=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            try(Cursor c=app.getContentResolver().query(collection,new String[]{"_id"},"_display_name LIKE ?",new String[]{stem+" - edited%"},null)){
                while(c!=null&&c.moveToNext())app.getContentResolver().delete(android.content.ContentUris.withAppendedId(collection,c.getLong(0)),null,null);
            }
        }else{
            File[] files=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).listFiles();
            if(files!=null)for(File file:files)if(file.getName().startsWith(stem+" - edited"))file.delete();
        }
    }

    private static View named(View view,String label){
        if(view==null||view.getVisibility()!=View.VISIBLE)return null;
        if(label.contentEquals(view.getContentDescription()==null?"":view.getContentDescription())
                ||view instanceof TextView&&label.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){View found=named(group.getChildAt(i),label);if(found!=null)return found;}}
        return null;
    }

    private boolean click(String label){
        return main(()->{View view=named(sheet(),label);return view!=null&&view.isEnabled()&&view.performClick();});
    }

    private <T>T main(Supplier<T> read){
        AtomicReference<T> value=new AtomicReference<>();runOnMainSync(()->value.set(read.get()));return value.get();
    }

    private boolean await(BooleanSupplier predicate){
        long deadline=SystemClock.elapsedRealtime()+12_000;
        do{if(predicate.getAsBoolean())return true;SystemClock.sleep(90);}while(SystemClock.elapsedRealtime()<deadline);
        return false;
    }
    private void check(boolean success,String name){if(!success)throw new AssertionError(name);checks++;}
    private interface Throws{void run()throws Exception;}
    private static boolean rejected(Throws code)throws Exception{
        try{code.run();return false;}catch(java.io.IOException expected){return true;}
    }
}
