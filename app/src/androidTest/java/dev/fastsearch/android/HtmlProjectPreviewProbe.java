package dev.fastsearch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.TextView;

import dev.fastsearch.core.FileEntry;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Visual DOM/CSS assertions through the real file viewer, with exclusively synthetic local assets. */
public final class HtmlProjectPreviewProbe extends Instrumentation {
    private int assertions;
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        Path temporary=null;
        Activity viewer=null;
        Throwable failure=null;
        try{
            Context context=getTargetContext();
            temporary=Files.createTempDirectory(context.getCacheDir().getCanonicalFile().toPath(),"html-preview-probe");
            Path site=Files.createDirectory(temporary.resolve("site"));
            Files.createDirectory(site.resolve("assets"));
            Path index=site.resolve("index.html");
            write(index,"<!doctype html><html><head><meta name='viewport' content='width=device-width'>"
                    +"<link href='style.css' rel='stylesheet'></head><body>"
                    +"<div style='position:fixed;left:0;top:0;width:80px;height:80px;background:rgb(36,85,202)'></div>"
                    +"<div id='matrix'></div><img alt='' style='position:fixed;right:0;top:0;width:80px;height:80px' src='assets/marker.png'>"
                    +"<script>document.body.style.background='red';</script></body></html>");
            writeMarker(site.resolve("assets/marker.png"));
            write(site.resolve("style.css"),"@import 'assets/colors.css'; #matrix{position:fixed;left:0;top:0;width:80px;height:80px;}");
            write(site.resolve("assets/colors.css"),"#matrix{background:rgb(20,210,150)}"
                    +"@media (min-width:800px){#matrix{background:rgb(102,47,196)}}");
            Path sibling=temporary.resolve("private.css");
            write(sibling,"#matrix{background:red}");
            Files.createSymbolicLink(site.resolve("alias.css"),sibling);
            File file=index.toFile();
            String identity;
            try(android.os.ParcelFileDescriptor fd=SafeFileAccess.openLocal(file.getPath())){
                identity=RootFileProvider.identity(android.system.Os.fstat(fd.getFileDescriptor()));
            }
            HtmlProjectAssets assets=HtmlProjectAssets.open(file.getPath(),identity);
            check(assets!=null,"User's exact HTML source binds to one project folder");
            check(assets.read("../private.css",10_000)==null,"Parent traversal refused");
            boolean denied=false;
            try {denied=assets.read("alias.css",10_000)==null;}
            catch(Exception expected){denied=true;}
            check(denied,"Symlink refused, even when target is a valid stylesheet");
            FileEntry entry=new FileEntry(file.getPath(),false,file.length(),file.lastModified());
            viewer=startActivitySync(FileViewerActivity.intent(context,RootFileProvider.issue(context,entry,false),
                    file.getName(),file.getPath(),file.length()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final View screen=viewer.getWindow().getDecorView();
            HtmlPreviewPanel panel=await(()->findType(screen,HtmlPreviewPanel.class),"HTML viewer controls");
            WebView web=await(()->findType(panel,WebView.class),"Static WebView");
            await(()->{
                View pv=described(panel,"Show HTML preview"),code=described(panel,"Show HTML code"),opt=described(panel,"HTML preview options");
                return pv!=null&&code!=null&&opt!=null&&pv.getHeight()>0&&code.getHeight()>0&&opt.getWidth()>0?pv:null;
            },"Compact mode toolbar measured");
            runOnMainSync(()->{
                View pv=described(panel,"Show HTML preview"),code=described(panel,"Show HTML code"),opt=described(panel,"HTML preview options");
                float density=panel.getResources().getDisplayMetrics().density;
                int tap=Math.round(48*density);
                check(pv.getHeight()>=tap&&code.getHeight()>=tap&&opt.getHeight()>=tap&&opt.getWidth()>=tap,
                        "Compact visuals retain full 48 dp touch targets");
                check(opt instanceof android.widget.ImageButton && pv.getWidth()+code.getWidth()<panel.getWidth()*.60f,
                        "Mode buttons no longer stretch and options uses a compact icon");
            });
            runOnMainSync(()->{
                WebSettings w=web.getSettings();
                check(!w.getJavaScriptEnabled()&&w.getBlockNetworkLoads()&&!w.getAllowFileAccess()
                        &&!w.getAllowContentAccess()&&!w.getDomStorageEnabled(),"Isolated WebView settings");
            });
            awaitPixel(web,Color.rgb(36,85,202),"Main HTML committed; source inline styling works without opt-in");
            awaitPixel(web,Color.WHITE,"Local image unavailable before opt-in",true);
            pressOptions(panel,"Choose whether preview can use assets from this folder");
            AlertDialog prompt=await(()-> {
                try{
                    java.lang.reflect.Field field=HtmlPreviewPanel.class.getDeclaredField("consent");
                    field.setAccessible(true);
                    AlertDialog dialog=(AlertDialog)field.get(panel);
                    return dialog!=null&&dialog.isShowing()?dialog:null;
                }catch(ReflectiveOperationException e){throw new AssertionError(e);}
            },"Explicit folder consent");
            runOnMainSync(()->prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            await(()->find(panel,"3 folder assets loaded"),"Sibling and nested CSS and image staged");
            WebView styled=await(()->findType(panel,WebView.class),"Rendered folder assets");
            awaitPixel(styled,Color.rgb(20,210,150),"Mobile layout reads real local CSS and @import");
            awaitPixel(styled,Color.rgb(246,133,33),"Authorized local PNG renders",true);
            pressOptions(panel,"Desktop HTML layout");
            awaitPixel(styled,Color.rgb(102,47,196),"Desktop changes actual CSS media-query width");
            press(panel,"Show HTML code");
            await(()->find(panel,"<script>document.body"),"Selectable original HTML code");
            press(panel,"Show HTML preview");
            WebView again=await(()->findType(panel,WebView.class),"Preview restored");
            awaitPixel(again,Color.rgb(102,47,196),"Switching Code to Preview preserves viewport and granted assets");
        }catch(Throwable t){failure=t;}
        finally{
            if(viewer!=null){Activity activity=viewer;runOnMainSync(activity::finish);}
            if(temporary!=null)try(java.util.stream.Stream<Path> files=Files.walk(temporary)){
                files.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(Exception ignored){}});
            }catch(Exception ignored){}
        }
        if(failure!=null){
            java.io.StringWriter trace=new java.io.StringWriter();failure.printStackTrace(new java.io.PrintWriter(trace));
            result.putString("stream",trace+"\nFAIL "+assertions+" HTML UI assertions\n");
        }else result.putString("stream","\nPASS "+assertions+" HTML UI assertions\n");
        result.putInt("assertions",assertions);result.putBoolean("passed",failure==null);
        finish(failure==null?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }

    private static void write(Path path,String value)throws Exception{Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void writeMarker(Path path)throws Exception{
        Bitmap icon=Bitmap.createBitmap(12,12,Bitmap.Config.ARGB_8888);
        try(java.io.OutputStream out=Files.newOutputStream(path)){
            icon.eraseColor(Color.rgb(246,133,33));
            if(!icon.compress(Bitmap.CompressFormat.PNG,100,out))throw new AssertionError("Fixture PNG encoding");
        }finally{icon.recycle();}
    }
    private void pressOptions(HtmlPreviewPanel panel,String description){
        press(panel,"HTML preview options");
        AppSheet sheet=await(()->{
            try{
                java.lang.reflect.Field field=HtmlPreviewPanel.class.getDeclaredField("previewOptions");
                field.setAccessible(true);AppSheet options=(AppSheet)field.get(panel);
                return options!=null&&options.isShowing()?options:null;
            }catch(ReflectiveOperationException error){throw new AssertionError(error);}
        },"Compact HTML preview options");
        press(sheet.content,description);
    }
    private void press(View root,String desc){
        View control=await(()->described(root,desc),desc);
        runOnMainSync(control::performClick);
    }
    private void awaitPixel(WebView web,int expected,String label){awaitPixel(web,expected,label,false);}
    private void awaitPixel(WebView web,int expected,String label,boolean atRight){
        long end=SystemClock.uptimeMillis()+15_000;
        AtomicReference<int[]> where=new AtomicReference<>();
        int observed=0;
        while(SystemClock.uptimeMillis()<end){
            runOnMainSync(()->{
                int[] pos=new int[2];
                if(!web.isAttachedToWindow()||web.getWidth()<30||web.getHeight()<30){where.set(null);return;}
                web.getLocationOnScreen(pos);pos[0]+=atRight?web.getWidth()-18:18;pos[1]+=18;where.set(pos);
            });
            int[] pos=where.get();
            Bitmap screenshot=pos==null?null:getUiAutomation().takeScreenshot();
            if(screenshot!=null){
                try{
                    if(pos[0]>=0&&pos[1]>=0&&pos[0]<screenshot.getWidth()&&pos[1]<screenshot.getHeight()){
                        observed=screenshot.getPixel(pos[0],pos[1]);
                        if(near(observed,expected)){check(true,label);return;}
                    }
                }finally {screenshot.recycle();}
            }
            SystemClock.sleep(200);
        }
        AtomicReference<String> webState=new AtomicReference<>();
        runOnMainSync(()->{
            String raw=web.getUrl();
            String category=raw==null?"none":raw.equals("about:blank")?"about:blank"
                    :raw.startsWith("https://preview-")?"preview":raw.startsWith("data:")?"data":"other";
            android.content.pm.PackageInfo provider=WebView.getCurrentWebViewPackage();
            webState.set("document="+category+", progress="+web.getProgress()+", WebView="
                    +(provider==null?"unavailable":provider.versionName));
        });
        throw new AssertionError(label+" expected #"+Integer.toHexString(expected)+", saw #"+Integer.toHexString(observed)
                +" ("+webState.get()+")");
    }
    private static boolean near(int a,int b){
        return Math.abs(Color.red(a)-Color.red(b))<8&&Math.abs(Color.green(a)-Color.green(b))<8
                &&Math.abs(Color.blue(a)-Color.blue(b))<8;
    }
    private <T> T await(Supplier<T> query,String label){
        long deadline=SystemClock.uptimeMillis()+15_000;AtomicReference<T> result=new AtomicReference<>();
        while(SystemClock.uptimeMillis()<deadline){
            runOnMainSync(()->result.set(query.get()));
            if(result.get()!=null){check(true,label);return result.get();}
            SystemClock.sleep(75);
        }
        throw new AssertionError(label);
    }
    private void check(boolean value,String label){if(!value)throw new AssertionError(label);assertions++;}
    private static TextView find(View view,String text){
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView&&((TextView)view).getText().toString().contains(text))return (TextView)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            TextView value=find(((ViewGroup)view).getChildAt(i),text);if(value!=null)return value;
        }
        return null;
    }
    private static <T extends View> T findType(View view,Class<T> type){
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(type.isInstance(view))return type.cast(view);
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            T found=findType(((ViewGroup)view).getChildAt(i),type);if(found!=null)return found;
        }
        return null;
    }
    private static View described(View view,String name){
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(view.getContentDescription()!=null&&name.contentEquals(view.getContentDescription()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            View found=described(((ViewGroup)view).getChildAt(i),name);if(found!=null)return found;
        }
        return null;
    }
}
