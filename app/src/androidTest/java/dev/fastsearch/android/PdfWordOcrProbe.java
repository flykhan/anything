package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Image-only PDF context → explicit OCR → editable review. Never mutates a user's files. */
public final class PdfWordOcrProbe extends Instrumentation {
    private static final String APP="com.callcraftstudio.anything.pdfwordocr.fresh";
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private UiAutomation automation;
    private boolean approved;
    private int checks;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);approved=args!=null&&"true".equals(args.getString("testPdfWordOcr"));start();
    }
    @Override public void onStart(){
        Bundle report=new Bundle();boolean passed=false;Activity activity=null;Uri owned=null;Context app=getTargetContext();
        try{
            require(approved&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&IMAGE.equals(Build.FINGERPRINT)
                    &&"ranchu".equals(Build.HARDWARE)&&APP.equals(app.getPackageName())
                    &&(APP+".test").equals(getContext().getPackageName())&&android.os.Process.myUid()==app.getApplicationInfo().uid
                    &&Environment.isExternalStorageManager()&&OfflineOcr.unavailable()==null,
                    "exact offline QA image, lab ids, opt-in, and prior shared file access required");
            automation=getUiAutomation();
            byte[] scan=fixture();
            String folder="Anything-OCR-"+UUID.randomUUID();
            String name="image-only.pdf",relative="Download/"+folder+"/";
            ContentValues values=new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
            values.put(MediaStore.MediaColumns.MIME_TYPE,"application/pdf");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,relative);
            values.put(MediaStore.MediaColumns.IS_PENDING,1);
            owned=app.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
            if(owned==null)throw new IOException("Could not prepare this test’s PDF.");
            try(OutputStream write=app.getContentResolver().openOutputStream(owned)){
                require(write!=null,"synthetic output available");write.write(scan);
            }
            values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);
            require(app.getContentResolver().update(owned,values,null,null)==1,"published only synthetic PDF");
            String path=new java.io.File(Environment.getExternalStorageDirectory(),relative+name).getPath();
            ToolInputPicker.Selection bind=ToolInputPicker.capture(app,path,ToolInputPicker.Profile.PDF,null);
            Intent entry=PdfToWordActivity.fromFile(app,path,bind.identity);
            require(entry!=null,"real identity-bound file context");entry.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity=startActivitySync(entry);
            await("scan selected without automatic conversion",()->find("Page range",false)&&find("Recognize scanned text",false)
                    &&!find("Save new Word copy",false),20_000);
            await("select existing text mode",()->find("Page range",true),5_000);
            await("image-only scan inspected as two pages",()->starts("This PDF has 2 pages."),5_000);
            await("try selectable text review",()->find("Review pages",true),5_000);
            await("no selectable text guidance and no output",()->starts("No selectable text in")
                    &&find("Recognize scanned text",false)&&!find("Save new Word copy",false),28_000);
            await("explicit offline OCR",()->find("Recognize scanned text",true),5_000);
            await("cancel mode dialog",()->find("Cancel",true),5_000);
            require(!find("Save new Word copy",false)&&!starts("Review the recognized text"),"no changes on cancel");
            await("open OCR again",()->find("Recognize scanned text",true),5_000);
            await("explicitly recognize page 1",()->find("Recognize pages",true),5_000);
            await("editable review contains recognized synthetic input",()->contains("Synthetic record number 12345")
                    &&find("Edit page text",false)&&find("Save new Word copy",false),93_000);
            try(InputStream saved=app.getContentResolver().openInputStream(owned)){
                require(saved!=null&&Arrays.equals(scan,read(saved)),"original scanned PDF stays byte-for-byte unchanged");
            }
            report.putString("stream","PASS "+checks+" scanned-PDF interactive OCR assertions. No file written except the owned test fixture.");
            passed=true;
        }catch(Throwable failure){
            report.putString("stream","FAIL after "+checks+": "+android.util.Log.getStackTraceString(failure));
        }finally{
            if(activity!=null){Activity screen=activity;runOnMainSync(screen::finish);}
            if(owned!=null)app.getContentResolver().delete(owned,null,null);
        }
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,report);
    }
    private byte[] fixture()throws IOException{
        PdfDocument document=new PdfDocument();
        try(InputStream artwork=getContext().getAssets().open("ocr-test/eng-fixture.png");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            Bitmap image=BitmapFactory.decodeStream(artwork);
            if(image==null)throw new IOException("Missing bundled synthetic scan.");
            try{
                PdfDocument.Page first=document.startPage(new PdfDocument.PageInfo.Builder(612,792,1).create());
                first.getCanvas().drawColor(Color.WHITE);
                int width=562,height=Math.min(640,Math.round((float)width*image.getHeight()/image.getWidth()));
                first.getCanvas().drawBitmap(image,null,new Rect(25,30,25+width,30+height),new Paint(Paint.FILTER_BITMAP_FLAG));
                document.finishPage(first);
                PdfDocument.Page second=document.startPage(new PdfDocument.PageInfo.Builder(612,792,2).create());
                second.getCanvas().drawColor(Color.WHITE);document.finishPage(second);
                document.writeTo(bytes);return bytes.toByteArray();
            }finally{image.recycle();}
        }finally{document.close();}
    }
    private static byte[] read(InputStream input)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[16_384];
        for(int n;(n=input.read(buffer))!=-1;){if(n==0||out.size()+n>PdfSelectableText.MAX_INPUT)throw new IOException("Test PDF exceeds budget.");out.write(buffer,0,n);}
        return out.toByteArray();
    }
    private void await(String why,BooleanSupplier condition,long max){
        long deadline=SystemClock.uptimeMillis()+max;
        do{if(condition.getAsBoolean()){checks++;return;}SystemClock.sleep(150);}while(SystemClock.uptimeMillis()<deadline);
        throw new AssertionError(why);
    }
    private void require(boolean truth,String note){if(!truth)throw new AssertionError(note);checks++;}
    private boolean find(String text,boolean click){return inspect(s->s.equals(text),click);}
    private boolean starts(String text){return inspect(s->s.startsWith(text),false);}
    private boolean contains(String text){return inspect(s->s.contains(text),false);}
    private boolean inspect(java.util.function.Predicate<String> match,boolean click){
        AccessibilityNodeInfo root=automation.getRootInActiveWindow();
        if(root==null)return false;
        try{return APP.contentEquals(root.getPackageName())&&match(root,match,click,0);}
        finally{root.recycle();}
    }
    private boolean match(AccessibilityNodeInfo node,java.util.function.Predicate<String> text,boolean click,int depth){
        if(depth>24)return false;
        CharSequence label=node.getText();
        if(node.isVisibleToUser()&&node.isEnabled()&&label!=null&&text.test(label.toString())
                &&(!click||node.performAction(AccessibilityNodeInfo.ACTION_CLICK)))return true;
        for(int i=0;i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i);
            if(child==null)continue;
            try{if(match(child,text,click,depth+1))return true;}finally{child.recycle();}
        }
        return false;
    }
}
