package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ListView;
import android.widget.ImageView;
import android.widget.TextView;

import dev.fastsearch.core.FileEntry;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Full-viewer EPUB flow; executes only on the exact disposable Study/EPUB Android 15 lab. */
public final class EpubReaderProbe extends Instrumentation {
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String PACKAGE="com.callcraftstudio.anything.study.fresh";
    private static final String EPUB_TITLE="Probe বাংলা EPUB";
    private static final String BENGALI="বাংলা বইয়ের প্রথম অধ্যায়";
    private static final String ARABIC="الفصل الثاني: نص عربي للاختبار";
    private static final String CH1="বাংলা অধ্যায়",CH2="الفصل الثاني";
    private static final String ART="Illustration of a blue sea",FALLBACK="Unavailable remote picture";
    private static final String[] UI_KEYS={"readerSize","epubFont","epubPalette"};
    private boolean optIn;
    private int count;
    private FileViewerActivity viewer;
    private File folder,file;
    private SharedPreferences uiPrefs,marks;
    private Map<String,?> savedUi;
    private String stateKey,markKey;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);optIn=args!=null&&"true".equals(args.getString("emulatorShared"));start();
    }
    @Override public void onStart(){
        Bundle outcome=new Bundle();int result=Activity.RESULT_CANCELED;
        try{
            Context app=getTargetContext();
            check(optIn&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&"ranchu".equals(Build.HARDWARE)
                    &&IMAGE.equals(Build.FINGERPRINT)&&PACKAGE.equals(app.getPackageName())
                    &&(PACKAGE+".test").equals(getContext().getPackageName())
                    &&android.os.Process.myUid()==app.getApplicationInfo().uid,
                    "Exact disposable Android 15 lab package and runner required");
            uiPrefs=app.getSharedPreferences("ui",Context.MODE_PRIVATE);savedUi=uiPrefs.getAll();
            marks=app.getSharedPreferences("epub-reading-marks",Context.MODE_PRIVATE);
            check(marks.getAll().size()<32,"Room for one isolated synthetic reading mark without eviction");
            uiPrefs.edit().putInt("readerSize",16).putInt("epubFont",0).putInt("epubPalette",0).commit();
            File target=new File(app.getCacheDir().getCanonicalFile(),"EpubReaderProbe-"+UUID.randomUUID());
            check(target.mkdir(),"Unique, ordinary app-cache fixture folder");
            folder=target;file=new File(folder,"synthetic-book.epub");
            writeBook(file);
            String digest=sha(file);
            viewer=open(app,file);
            waitChapter(1,BENGALI);
            onMain(()->{
                check(hasText(viewer.getWindow().getDecorView(),EPUB_TITLE),"Unicode title appears in the real reader");
                check(!button(panel(),"Previous").isEnabled()&&button(panel(),"Next").isEnabled(),"Chapter 1 boundary navigation");
                check(body().isTextSelectable()&&!body().getLinksClickable()&&body().getAutoLinkMask()==0,
                        "Native selectable text has no interactive links");
                check(!body().getText().toString().contains("Not rendered in Study/EPUB"),"Active script content is not shown");
                click(button(panel(),"Next"),"Next chapter");
                return null;
            });
            waitChapter(2,ARABIC);
            onMain(()->{
                check(body().getTextDirection()==View.TEXT_DIRECTION_FIRST_STRONG_RTL,"Chapter 2 requests RTL reading");
                View story=panel().scroll.getChildAt(0);
                check(story instanceof ViewGroup,"Mixed-content chapter has a native ordered layout");
                ViewGroup blocks=(ViewGroup)story;
                check(blocks.getChildCount()==3&&blocks.getChildAt(0)==body()
                        &&blocks.getChildAt(1) instanceof ImageView&&blocks.getChildAt(2) instanceof TextView,
                        "Native image is positioned between the two chapter text sections");
                ImageView art=(ImageView)blocks.getChildAt(1);
                Bitmap nativeRaster=art.getDrawable() instanceof android.graphics.drawable.BitmapDrawable
                        ?((android.graphics.drawable.BitmapDrawable)art.getDrawable()).getBitmap():null;
                check(ART.contentEquals(art.getContentDescription())&&nativeRaster!=null
                        &&nativeRaster.getWidth()==60&&nativeRaster.getHeight()==30,
                        "Declared PNG renders correct native pixels with accessible alternative");
                check(((TextView)blocks.getChildAt(2)).getText().toString().contains(FALLBACK),
                        "Remote and undeclared sources do not become drawables; the alt text remains");
                check(button(panel(),"Previous").isEnabled()&&!button(panel(),"Next").isEnabled(),"Chapter 2 boundary navigation");
                click(button(panel(),"Contents"),"Chapter contents");
                return null;
            });
            waitFor(()->onMain(()->tocRow(CH1)!=null&&tocRow(CH2)!=null),5000,"both localized TOC rows laid out");
            onMain(()->{
                check(tocRow(CH2).getContentDescription().toString().contains("current chapter"),"Accessible current chapter indication");
                return null;
            });
            // Real platform Back from the focused dialog, without navigating the activity.
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            waitFor(()->onMain(()->sheet()==null&&!viewer.isFinishing()&&announces(2,ARABIC)),5000,"Back only closes Contents");
            onMain(()->{click(button(panel(),"Contents"),"Reopen Contents");return null;});
            waitFor(()->onMain(()->tocRow(CH1)!=null),5000,"first chapter TOC selection laid out");
            onMain(()->{
                ListView list=first(sheet().content,ListView.class);
                View selected=tocRow(CH1);int row=list.getPositionForView(selected);
                check(row==0&&list.performItemClick(selected,row,list.getAdapter().getItemId(row)),"Select first displayed chapter row");
                return null;
            });
            waitChapter(1,BENGALI);
            onMain(()->{click(button(panel(),"Next"),"Next after Contents");return null;});
            waitChapter(2,ARABIC);
            onMain(()->{click(button(panel(),"Previous"),"Previous chapter");return null;});
            waitChapter(1,BENGALI);
            onMain(()->{click(button(panel(),"Next"),"Return to chapter 2 for reading mark");return null;});
            waitChapter(2,ARABIC);
            onMain(()->{
                click(button(panel(),"Reading appearance"),"Open appearance controls");
                float initial=body().getTextSize();
                click(button(sheet().content,"Larger text"),"Accessible larger text");
                check(body().getTextSize()>initial,"Reader text grows immediately");
                click(button(sheet().content,"Smaller text"),"Accessible smaller text");
                check(Math.abs(body().getTextSize()-initial)<.1f,"Reader text returns to original size");
                click(button(sheet().content,"Font: Serif"),"Serif selection");
                check(Typeface.SERIF.equals(body().getTypeface()),"Native paragraph uses serif font");
                click(button(sheet().content,"Contrast: Dark"),"Dark selection");
                check(panel().getBackground() instanceof ColorDrawable
                        &&((ColorDrawable)panel().getBackground()).getColor()==0xff171b22
                        &&body().getCurrentTextColor()==0xfff2f4f6,"Dark palette applies high-contrast colors");
                click(button(sheet().actions,"Done"),"Apply reading appearance");
                return null;
            });
            waitFor(()->onMain(()->sheet()==null&&panel()!=null&&panel().scroll.canScrollVertically(1)),5000,"long Arabic reading area scrolls");
            onMain(()->{
                EpubReaderPanel page=panel();
                check(page.scroll.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,null),
                        "Accessible native scroll action accepted");
                return null;
            });
            waitFor(()->onMain(()->panel().scroll.getScrollY()>120),5000,"long chapter scroll reaches a nonzero reading mark");
            SystemClock.sleep(450); // Let the native smooth scroll finish before freezing the mark.
            int scroll=onMain(()->panel().scroll.getScrollY());
            stateKey=onMain(()->(String)field(viewer,"stateKey"));
            check(stateKey!=null,"Viewer pinned an edition-scoped identity");
            markKey=hex(MessageDigest.getInstance("SHA-256").digest(stateKey.getBytes(StandardCharsets.UTF_8)));
            check(!marks.contains(markKey),"Fixture has no pre-existing local bookmark");
            FileViewerActivity firstViewer=viewer;
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            waitFor(()->onMain(firstViewer::isDestroyed),6000,"Back closes the viewer and saves its reading state");
            viewer=null;
            EpubBookmark.Mark saved=EpubBookmark.read(app,stateKey);
            check(saved!=null&&saved.chapter==1&&Math.abs(scroll-saved.scroll)<=8,"Local bookmark includes chapter and scrolled position");
            forgetOnlyViewerMemory(true);
            viewer=open(app,file);
            waitChapter(2,ARABIC);
            waitFor(()->onMain(()->Math.abs(panel().scroll.getScrollY()-saved.scroll)<=8),7000,
                    "Fresh activity restores saved EPUB scroll without the in-process viewer slot");
            onMain(()->{
                check(Typeface.SERIF.equals(body().getTypeface())
                        &&body().getCurrentTextColor()==0xfff2f4f6,"Appearance persists on reopening");
                return null;
            });
            check(sha(file).equals(digest),"Reader never mutates the source EPUB");
            outcome.putString("stream","PASS "+count+" EPUB reader UI, localized chapter, appearance and bookmark assertions.\n");
            result=Activity.RESULT_OK;
        }catch(Throwable error){
            StringWriter trace=new StringWriter();error.printStackTrace(new PrintWriter(trace));
            outcome.putString("stream","FAIL after "+count+" EPUB reader assertions.\n"+trace);
        }finally{
            try{if(viewer!=null){FileViewerActivity remaining=viewer;runOnMainSync(remaining::finish);
                long until=SystemClock.uptimeMillis()+5000;
                while(SystemClock.uptimeMillis()<until&&!onMain(remaining::isDestroyed))SystemClock.sleep(30);}}
            catch(Throwable ignored){}
            if(markKey!=null&&marks!=null){
                marks.edit().remove(markKey).commit();
                try{forgetOnlyViewerMemory(false);}catch(Throwable ignored){}
            }
            if(uiPrefs!=null&&savedUi!=null){
                SharedPreferences.Editor editor=uiPrefs.edit();
                for(String key:UI_KEYS){Object prior=savedUi.get(key);if(prior instanceof Integer)editor.putInt(key,(int)prior);else editor.remove(key);}
                editor.commit();
            }
            if(file!=null)file.delete();if(folder!=null)folder.delete();
        }
        finish(result,outcome);
    }
    private FileViewerActivity open(Context app,File source)throws IOException{
        FileEntry entry=new FileEntry(source.getCanonicalPath(),false,source.length(),source.lastModified());
        PreviewSession session=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        return (FileViewerActivity)startActivitySync(FileViewerActivity.intent(app,null,entry.name,entry.path(),entry.size)
                .putExtra(PreviewSession.EXTRA,session.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private void forgetOnlyViewerMemory(boolean verify){
        Map<?,?> cache=(Map<?,?>)field(null,"VIEW_STATES");
        synchronized(cache){
            Object removed=cache.remove(stateKey);
            if(verify)check(removed!=null&&!cache.containsKey(stateKey),"Removed only the fixture's in-process mark to exercise persisted restore");
        }
    }
    private static void writeBook(File file)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(file.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW))){
            add(zip,"mimetype","application/epub+zip",true);
            add(zip,"META-INF/container.xml","<container xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\" version=\"1.0\"><rootfiles>"
                    +"<rootfile full-path=\"EPUB/book.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>",false);
            add(zip,"EPUB/book.opf","<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"id\">"
                    +"<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"id\">urn:uuid:8dd013c4-7237-4e4c-8361-eb63c25598c7</dc:identifier>"
                    +"<dc:title>"+EPUB_TITLE+"</dc:title><dc:language>ar</dc:language><meta property=\"dcterms:modified\">2026-01-01T00:00:00Z</meta></metadata>"
                    +"<manifest><item id=\"toc\" href=\"contents.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>"
                    +"<item id=\"first\" href=\"first.xhtml\" media-type=\"application/xhtml+xml\" properties=\"scripted\"/>"
                    +"<item id=\"second\" href=\"second.xhtml\" media-type=\"application/xhtml+xml\"/>"
                    +"<item id=\"art\" href=\"art/blue.png\" media-type=\"image/png\"/></manifest>"
                    +"<spine><itemref idref=\"first\"/><itemref idref=\"second\"/></spine></package>",false);
            add(zip,"EPUB/contents.xhtml","<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><title>Contents</title></head>"
                    +"<body><nav epub:type=\"toc\"><ol><li><a href=\"first.xhtml\">"+CH1+"</a></li>"
                    +"<li><a href=\"second.xhtml\">"+CH2+"</a></li></ol></nav></body></html>",false);
            add(zip,"EPUB/first.xhtml","<html xmlns=\"http://www.w3.org/1999/xhtml\" xml:lang=\"bn\"><head><title>"+CH1+"</title></head><body>"
                    +"<h1>"+BENGALI+"</h1><p>এটি একটি কৃত্রিম পরীক্ষার বই।</p><p><a href=\"https://example.invalid/epub\">External link label</a></p>"
                    +"<script type=\"text/javascript\">/* Not rendered in Study/EPUB */</script></body></html>",false);
            StringBuilder chapter=new StringBuilder("<html xmlns=\"http://www.w3.org/1999/xhtml\" xml:lang=\"ar\" dir=\"rtl\"><head><title>"+CH2+"</title></head>"
                    +"<body><h1>"+ARABIC+"</h1>");
            chapter.append("<img src=\"art/blue.png\" alt=\"").append(ART).append("\" />")
                    .append("<img src=\"https://example.invalid/remote.png\" alt=\"").append(FALLBACK).append("\" />")
                    .append("<img src=\"art/undeclared.png\" alt=\"Unlisted picture\" />");
            for(int line=1;line<=72;line++)chapter.append("<p>").append(line).append(" سطر طويل لاختبار مكان القراءة عند فتح الكتاب مرة أخرى. </p>");
            add(zip,"EPUB/second.xhtml",chapter.append("</body></html>").toString(),false);
            Bitmap fixture=Bitmap.createBitmap(60,30,Bitmap.Config.ARGB_8888);
            java.io.ByteArrayOutputStream image=new java.io.ByteArrayOutputStream();
            try{fixture.eraseColor(0xff162a80);
                if(!fixture.compress(Bitmap.CompressFormat.PNG,100,image))throw new IOException("Synthetic PNG was not encoded");
            }finally{fixture.recycle();}
            for(String path:new String[]{"EPUB/art/blue.png","EPUB/art/undeclared.png"}){
                zip.putNextEntry(new ZipEntry(path));zip.write(image.toByteArray());zip.closeEntry();
            }
        }
    }
    private static void add(ZipOutputStream zip,String path,String text,boolean stored)throws IOException{
        byte[] data=text.getBytes(StandardCharsets.UTF_8);ZipEntry entry=new ZipEntry(path);
        if(stored){CRC32 crc=new CRC32();crc.update(data);entry.setMethod(ZipEntry.STORED);entry.setSize(data.length);entry.setCrc(crc.getValue());}
        zip.putNextEntry(entry);zip.write(data);zip.closeEntry();
    }
    private void waitChapter(int number,String expected){
        waitFor(()->onMain(()->announces(number,expected)),10500,"visible chapter "+number+" with expected Unicode body");
    }
    private boolean announces(int number,String expected){
        EpubReaderPanel page=panel();TextView paragraph=body();
        return page!=null&&paragraph!=null&&paragraph.isShown()&&paragraph.getText().toString().contains(expected)
                &&hasText(page,"Chapter "+number+" of 2 · Text view");
    }
    private EpubReaderPanel panel(){return viewer==null?null:first(viewer.getWindow().getDecorView(),EpubReaderPanel.class);}
    private TextView body(){EpubReaderPanel p=panel();return p!=null&&p.scroll.getChildCount()==1?first(p.scroll.getChildAt(0),TextView.class):null;}
    private AppSheet sheet(){return viewer==null?null:(AppSheet)field(viewer,"activeSheet");}
    private View tocRow(String expected){
        AppSheet active=sheet();if(active==null)return null;
        ListView list=first(active.content,ListView.class);if(list==null)return null;
        for(int i=0;i<list.getChildCount();i++){View row=list.getChildAt(i);
            if(row instanceof TextView&&((TextView)row).getText().toString().endsWith(expected))return row;}
        return null;
    }
    private void click(Button b,String label){
        check(b!=null&&b.isEnabled()&&b.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null),"Accessible click: "+label);
    }
    private static Button button(View container,String label){
        if(container instanceof Button&&label.contentEquals(((Button)container).getText()))return (Button)container;
        if(container instanceof ViewGroup){ViewGroup p=(ViewGroup)container;
            for(int i=0;i<p.getChildCount();i++){Button b=button(p.getChildAt(i),label);if(b!=null)return b;}}
        return null;
    }
    private static boolean hasText(View container,String label){
        if(container instanceof TextView&&label.contentEquals(((TextView)container).getText()))return true;
        if(container instanceof ViewGroup){ViewGroup p=(ViewGroup)container;
            for(int i=0;i<p.getChildCount();i++)if(hasText(p.getChildAt(i),label))return true;}
        return false;
    }
    private static <T extends View> T first(View subtree,Class<T> type){
        if(type.isInstance(subtree))return type.cast(subtree);
        if(subtree instanceof ViewGroup){ViewGroup group=(ViewGroup)subtree;
            for(int i=0;i<group.getChildCount();i++){T found=first(group.getChildAt(i),type);if(found!=null)return found;}}
        return null;
    }
    private static Object field(Object subject,String name){
        try{Field f=FileViewerActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(subject);}
        catch(ReflectiveOperationException failed){throw new AssertionError(name,failed);}
    }
    private <T> T onMain(Supplier<T> call){
        AtomicReference<T> value=new AtomicReference<>();AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{try{value.set(call.get());}catch(Throwable problem){failure.set(problem);}});
        if(failure.get()!=null)throw new AssertionError("Reader main-thread assertion",failure.get());
        return value.get();
    }
    private void waitFor(BooleanSupplier condition,long ms,String note){
        long until=SystemClock.uptimeMillis()+ms;
        do{if(condition.getAsBoolean()){count++;return;}SystemClock.sleep(70);}while(SystemClock.uptimeMillis()<until);
        throw new AssertionError("Timeout: "+note);
    }
    private void check(boolean ok,String note){if(!ok)throw new AssertionError(note);count++;}
    private static String sha(File source)throws Exception{return hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source.toPath())));}
    private static String hex(byte[] data){
        StringBuilder out=new StringBuilder(data.length*2);
        for(byte b:data){out.append(Character.forDigit((b&255)>>>4,16));out.append(Character.forDigit(b&15,16));}
        return out.toString();
    }
}
