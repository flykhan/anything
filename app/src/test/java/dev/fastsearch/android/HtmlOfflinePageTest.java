package dev.fastsearch.android;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

public final class HtmlOfflinePageTest {
    private static int count;
    public static void main(String[] ignored){
        String html="<!doctype html><html><head><link rel=\"stylesheet\" href=\"css/site.css\"></head>"
                +"<body><img src='images/pic.png'><img src='../outside.png'>"
                +"<!-- <img src='unused.png'> --><script>const fake=\"<img src='script.png'>\";</script>"
                +"<img src='HTTPS://remote.invalid/image.png'><img src='secret.json'>"
                +"<p style=\"color:red;background-image:url(/images/pic.png)\">Demo</p></body></html>";
        List<String> requests=new ArrayList<>();
        HtmlOfflinePage.Page page=HtmlOfflinePage.render(html,(path,limit)->{
            requests.add(path);
            if(path.equals("css/site.css"))return utf("@import \"nested/theme.css\"; body{background:url(../images/pic.png)}");
            if(path.equals("css/nested/theme.css"))return utf("@font-face{font-family:Project;src:url(../../font.woff2)}");
            if(path.equals("font.woff2"))return new byte[]{1,2,3,4};
            if(path.equals("images/pic.png"))return new byte[]{1,2,3};
            throw new AssertionError(path);
        },()->false);
        check(page.embedded==4&&!page.limited,"reference count");
        check(requests.size()==4&&requests.contains("images/pic.png")&&requests.contains("css/nested/theme.css"),"only allowed assets accessed");
        check(page.html.indexOf("Content-Security-Policy")<page.html.indexOf("<link"),"policy comes before source");
        check(page.html.contains("script-src 'none'")&&page.html.contains("img-src data:"),"script and scheme restrictions");
        check(page.html.contains("data:image/png;base64,AQID"),"image embedded");
        String css=data(page.html,"data:text/css;charset=utf-8;base64,");
        check(css.contains("data:image/png;base64,AQID"),"stylesheet-relative bitmap");
        String imported=data(css,"data:text/css;charset=utf-8;base64,");
        check(imported.contains("data:font/woff2;base64,AQIDBA=="),"stylesheet-relative import and font");
        String placeholder="data:text/html;charset=utf-8;base64,";
        check(HtmlOfflinePage.isInitialDocumentPlaceholder(placeholder,"GET",true,false),"allow exact empty Chromium navigation");
        check(HtmlOfflinePage.isInitialDocumentPlaceholder("data:text/html;base64,","GET",true,false),"allow legacy empty Chromium navigation");
        check(!HtmlOfflinePage.isInitialDocumentPlaceholder(placeholder+"AA==","GET",true,false),"never permit user data as navigation");
        check(!HtmlOfflinePage.isInitialDocumentPlaceholder(placeholder,"GET",true,true),"deny redirect to placeholder");
        check(!HtmlOfflinePage.isInitialDocumentPlaceholder(placeholder,"GET",false,false),"placeholder is not a subresource allowance");
        check(!HtmlOfflinePage.isInitialDocumentPlaceholder(placeholder,"POST",true,false),"placeholder is GET only");
        check(!HtmlOfflinePage.isInitialDocumentPlaceholder("https://preview.invalid/index.html","GET",true,false),"don't fall through on synthetic HTTPS index");
        String localData="data:image/png;base64,AQID";
        String mainCss=dataUrl(page.html,"data:text/css;charset=utf-8;base64,");
        String importCss=dataUrl(css,"data:text/css;charset=utf-8;base64,");
        check(page.permitsDataRequest(localData,"GET",false),"authorized image may render");
        check(page.permitsDataRequest(mainCss,"GET",false),"authorized top stylesheet may render");
        check(page.permitsDataRequest(importCss,"GET",false),"authorized nested stylesheet may render");
        check(page.permitsDataRequest("data:font/woff2;base64,AQIDBA==","GET",false),"authorized font may render");
        check(!page.permitsDataRequest(localData,"GET",true),"even verified asset may not be a document navigation");
        for(String verb:new String[]{"POST","HEAD",null})check(!page.permitsDataRequest(localData,verb,false),"reject "+verb);
        for(String path:new String[]{null,"data:text/html;base64,AQID","data:text/javascript;base64,AQID",
                "data:text/css;base64,AQID",localData+"#one",localData.replace("AQID","AQIE"),
                localData+"?other","https://local.invalid/a.png","file:///android_asset/file.png",
                "content://provider/image.png","blob:https://local.invalid/opaque"})
            check(!page.permitsDataRequest(path,"GET",false),"block unissued URL "+path);
        HtmlOfflinePage.Page ungranted=HtmlOfflinePage.render(html,null,()->false);
        check(ungranted.embedded==0,"initial render never reads files");
        check(!ungranted.permitsDataRequest(localData,"GET",false),"another render does not inherit a grant");
        HtmlOfflinePage.Page authored=HtmlOfflinePage.render("<img src='"+localData+"'>",(path,limit)->{
            throw new AssertionError("data must not request folder files");
        },()->false);
        check(!authored.permitsDataRequest(localData,"GET",false),"author-supplied data is not a granted payload");
        check("folder/logo a.svg".equals(HtmlOfflinePage.resolve("folder/style.css","logo%20a.svg?x=4")),"safe decoded asset");
        check("logo.png".equals(HtmlOfflinePage.resolve("folder/style.css","../logo.png")),"nested asset can reach project root");
        String[] blocked={"../logo.png","/../logo.png","%2e%2e/logo.png","//host/image.png","ftp://host/x.png",
                "file:///android_asset/logo.png","content://files/x.png","foo%2Fbar.png","%252e%252e/logo.png",
                "folder\\logo.png","hidden/.logo.png","x%00.png","data:image/png;base64,AA=="};
        for(String value:blocked)check(HtmlOfflinePage.resolve("",value)==null,"blocked "+value);
        HtmlOfflinePage.Page tooLarge=HtmlOfflinePage.render("<img src='big.png'>",
                (path,limit)->new byte[limit+1],()->false);
        check(tooLarge.limited&&!tooLarge.html.contains("data:image/png"),"individual asset ceiling");
        try {
            HtmlOfflinePage.render("<img src='a.png'>",(p,l)->new byte[0],()->true);
            throw new AssertionError("cancel not honored");
        } catch(java.util.concurrent.CancellationException cancelled){count++;}
        System.out.println("PASS "+count+" local HTML embedding assertions");
    }
    private static byte[] utf(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static String data(String value,String prefix){
        return new String(Base64.getDecoder().decode(dataUrl(value,prefix).substring(prefix.length())),StandardCharsets.UTF_8);
    }
    private static String dataUrl(String value,String prefix){
        int start=value.indexOf(prefix);
        if(start<0)throw new AssertionError("Missing "+prefix);
        int end=start+prefix.length();
        while(end<value.length()&&"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789/+=".indexOf(value.charAt(end))>=0)end++;
        return value.substring(start,end);
    }
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);count++;}
}
