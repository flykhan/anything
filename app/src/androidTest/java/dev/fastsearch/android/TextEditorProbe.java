package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.Os;
import android.system.StructStat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import dev.fastsearch.core.FileEntry;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Uses synthetic Unicode documents; opens the edit action from the actual viewer. */
public final class TextEditorProbe extends Instrumentation {
    private int checks;
    private Activity viewer, editor;
    private boolean withUi;

    @Override public void onCreate(Bundle settings){
        super.onCreate(settings);withUi=settings==null||!"true".equals(settings.getString("headless"));start();
    }

    @Override public void onStart(){
        Context app=getTargetContext();
        File folder=new File(app.getCacheDir(),"TextEditorProbe-"+SystemClock.elapsedRealtimeNanos());
        Bundle report=new Bundle();
        boolean passed=false;
        try{
            require(folder.mkdir(),"fixture folder");
            File original=new File(folder,"Notes.txt"),copy=new File(folder,"Copy.txt"),occupied=new File(folder,"Occupied.txt"),
                    empty=new File(folder,"Empty.txt");
            byte[] input=("\ufefffirst\r\nবাংলা\r\n").getBytes(StandardCharsets.UTF_8);
            Files.write(original.toPath(),input);
            Files.write(occupied.toPath(),"retain".getBytes(StandardCharsets.UTF_8));
            require(copy.createNewFile()&&empty.createNewFile(),"empty new files");
            TextEditDocument decoded=TextEditDocument.decode(input);
            require("first\nবাংলা\n".equals(decoded.text),"strict Unicode with normalized editor lines");
            require(Arrays.equals(input,decoded.encode(decoded.text)),"UTF-8 BOM, CRLF and final newline preserved exactly");
            for(java.nio.charset.Charset charSet:Arrays.asList(StandardCharsets.UTF_16LE,StandardCharsets.UTF_16BE)){
                byte[] utf16=("\ufeffa\r日本").getBytes(charSet);
                require(Arrays.equals(utf16,TextEditDocument.decode(utf16).encode("a\n日本")),"UTF-16 BOM and lone CR preserved");
            }
            require(rejected(()->TextEditDocument.decode(new byte[]{(byte)0xc0,(byte)0x80})),"malformed input refused");
            require(rejected(()->TextEditDocument.decode(new byte[]{'a',0,'b'})),"binary input refused");
            require(rejected(()->TextEditDocument.decode("x\r\ny\nz".getBytes(StandardCharsets.UTF_8))),"mixed newline input refused");
            require(rejected(()->TextEditDocument.decode(new byte[TextEditDocument.MAX_BYTES+1])),"oversized input refused");
            require(!TextEditDocument.supports("Report.pdf")&&!TextEditDocument.supports("Budget.xlsx")
                    &&TextEditDocument.supports("record.JSON")&&TextEditDocument.supports("index.html"),"only known text sources are offered");
            require("Report - edited.TXT".equals(TextEditDocument.suggestedName("Report.TXT"))
                    &&!TextEditDocument.validDestinationName("report.txt","REPORT.TXT")
                    &&!TextEditDocument.validDestinationName("report.txt","New.pdf"),"copy filename and extension guards");
            StructStat source=Os.stat(original.getPath());byte[] changed=decoded.encode("Edited\nবাংলা\n");
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(copy,ParcelFileDescriptor.MODE_READ_WRITE)){
                TextEditorActivity.writeCopy(fd,changed,source.st_dev,source.st_ino);
            }
            require(Arrays.equals(changed,Files.readAllBytes(copy.toPath())),"output exactly matches encoded edited bytes");
            require(Arrays.equals(input,Files.readAllBytes(original.toPath())),"original bytes unchanged");
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(occupied,ParcelFileDescriptor.MODE_READ_WRITE)){
                require(rejected(()->TextEditorActivity.writeCopy(fd,changed,source.st_dev,source.st_ino)),"existing nonempty output refused");
            }
            require("retain".equals(new String(Files.readAllBytes(occupied.toPath()),StandardCharsets.UTF_8)),"existing output retained");
            StructStat emptySource=Os.stat(empty.getPath());
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(empty,ParcelFileDescriptor.MODE_READ_WRITE)){
                require(rejected(()->TextEditorActivity.writeCopy(fd,changed,emptySource.st_dev,emptySource.st_ino)),"empty original still cannot be overwritten");
                TextEditorActivity.writeCopy(fd,new byte[0],source.st_dev,source.st_ino);
            }
            require(empty.length()==0,"saving valid empty text produces an empty copy");
            if(withUi)exerciseViewer(app,original);
            report.putString("stream","PASS "+checks+" editor assertions.\n");
            passed=true;
        }catch(Throwable failure){
            java.io.StringWriter trace=new java.io.StringWriter();failure.printStackTrace(new java.io.PrintWriter(trace));
            report.putString("stream","FAIL after "+checks+" assertions.\n"+trace);

        }finally{
            runOnMainSync(()->{if(editor!=null)editor.finish();if(viewer!=null)viewer.finish();});
            File[] children=folder.listFiles();if(children!=null)for(File child:children)child.delete();
            folder.delete();
        }
        report.putBoolean("passed",passed);finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,report);
    }

    private void exerciseViewer(Context app,File file)throws Exception{
        FileEntry entry=new FileEntry(file.getCanonicalPath(),false,file.length(),file.lastModified());
        PreviewSession session=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        viewer=startActivitySync(FileViewerActivity.intent(app,null,file.getName(),entry.path(),file.length())
                .putExtra(PreviewSession.EXTRA,session.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        require(await(()->onMain(()->{
            Object shown=field(viewer,FileViewerActivity.class,"shown");
            return shown!=null&&field(shown,shown.getClass(),"identity")!=null
                    &&named(viewer.getWindow().getDecorView(),"Notes.txt")!=null;
        })),"viewer loads the verified text fixture");
        ActivityMonitor monitor=addMonitor(TextEditorActivity.class.getName(),null,false);
        try{
            require(onMain(()->click(named(viewer.getWindow().getDecorView(),"More file actions"))),
                    "real viewer actions button");
            require(await(()->onMain(()->{
                Object actions=field(viewer,FileViewerActivity.class,"previewActions");
                return actions!=null&&named((View)field(actions,FileHoldActions.class,"card"),"Edit text")!=null;
            })),"real file-action popup contains Edit text");
            require(onMain(()->{
                Object actions=field(viewer,FileViewerActivity.class,"previewActions");
                return click(named((View)field(actions,FileHoldActions.class,"card"),"Edit text"));
            }),"tap Edit text in the popup");
            editor=waitForMonitorWithTimeout(monitor,12_000);
            require(editor instanceof TextEditorActivity,"viewer opens the native editor");
        }finally{removeMonitor(monitor);}
        require(await(()->onMain(()->{
            View decor=editor.getWindow().getDecorView();
            View contents=named(decor,"File contents"), save=named(decor,"Save copy");
            return contents instanceof EditText&&contents.isEnabled()&&save!=null&&save.isEnabled()
                    &&"first\nবাংলা\n".contentEquals(((EditText)contents).getText())
                    &&named(decor,"UTF-8  •  CRLF  •  Original stays unchanged")!=null;
        })),"editor loads exact Unicode characters and Save copy is available");
        runOnMainSync(()->((EditText)named(editor.getWindow().getDecorView(),"File contents")).setText("Edited\nবাংলা\n"));
        IntentFilter create=new IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);create.addDataType("application/octet-stream");
        ActivityMonitor cancelSave=addMonitor(create,new ActivityResult(Activity.RESULT_CANCELED,null),true);
        try{
            require(onMain(()->click(named(editor.getWindow().getDecorView(),"Save copy"))),
                    "tap the real Save copy button");
            if(SmaliDocumentExport.localPicker(app,"Notes - edited.txt")!=null){
                require(await(()->cancelSave.getHits()==1),"Save copy requests a local Create Document picker");
                require(await(()->onMain(()->named(editor.getWindow().getDecorView(),"Save copy").isEnabled())),
                        "canceling the picker returns to the draft");
            }else require(await(()->onMain(()->named(editor.getWindow().getDecorView(),
                    "A supported local Files or Downloads picker is not available.")!=null)),
                    "no trusted picker is reported instead of using another app");
        }finally{removeMonitor(cancelSave);}
        require(onMain(()->click(named(editor.getWindow().getDecorView(),"Back to preview"))),
                "tap Back in the edited file");
        require(onMain(()->!editor.isFinishing()),"dirty Back does not silently discard the session");
        require(Arrays.equals(("\ufefffirst\r\nবাংলা\r\n").getBytes(StandardCharsets.UTF_8),Files.readAllBytes(file.toPath())),
                "viewer and editor never modified the original");
    }

    private static boolean click(View view){return view!=null&&view.isEnabled()&&view.performClick();}
    private static View named(View root,String label){
        if(root==null||root.getVisibility()!=View.VISIBLE)return null;
        if(label.contentEquals(String.valueOf(root.getContentDescription()))
                ||(root instanceof TextView&&label.contentEquals(((TextView)root).getText())))return root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                View item=named(group.getChildAt(i),label);if(item!=null)return item;
            }
        }
        return null;
    }
    private static Object field(Object object,Class<?> type,String name){
        try{java.lang.reflect.Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(object);}
        catch(ReflectiveOperationException problem){throw new AssertionError(problem);}
    }
    private <T> T onMain(Supplier<T> read){
        AtomicReference<T> value=new AtomicReference<>();
        runOnMainSync(()->value.set(read.get()));return value.get();
    }
    private boolean await(BooleanSupplier ready){
        long deadline=SystemClock.elapsedRealtime()+30_000;
        do{if(ready.getAsBoolean())return true;SystemClock.sleep(125);}while(SystemClock.elapsedRealtime()<deadline);
        return false;
    }
    private interface Check {void run()throws Exception;}
    private boolean rejected(Check check)throws Exception{try{check.run();return false;}catch(IOException expected){return true;}}
    private void require(boolean value,String check){if(!value)throw new AssertionError(check);checks++;}
}
