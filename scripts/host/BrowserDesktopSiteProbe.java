package dev.fastsearch.android;

final class BrowserDesktopSiteProbe {
    private static int checks;
    private static void require(boolean value,String reason){
        if(!value)throw new AssertionError(reason);checks++;
    }
    public static void main(String[] args){
        String engine=" AppleWebKit/537.36 (KHTML, like Gecko) ", build="Chrome/149.0.0.0";
        String safari=" Safari/537.36", desktop="Mozilla/5.0 (X11; Linux x86_64)"+engine+build+safari;
        String mobile="Mozilla/5.0 (Linux; Android 15; Pixel 9 Build/AB; wv)"+engine;
        require(desktop.equals(BrowserDesktopSite.userAgent(mobile+"Version/4.0 "+build+" Mobile"+safari)),"Android phone retains real Chromium version");
        require(desktop.equals(BrowserDesktopSite.userAgent(mobile+"Version/4.0 "+build+safari)),"Android tablet does not invent a Mobile token");
        require(desktop.equals(BrowserDesktopSite.userAgent(mobile+build+" Mobile"+safari)),"reduced newer WebView UA");
        require(BrowserDesktopSite.userAgent(null)==null,"no agent means no toggle");
        require(BrowserDesktopSite.userAgent("Mozilla/5.0 fictional") == null,"unknown engines are not impersonated");
        require(BrowserDesktopSite.userAgent("Mozilla/5.0 (Linux; Android 15; wv)"+engine+"Chrome/vNext"+safari)==null,"no invented engine version");
        require(BrowserDesktopSite.userAgent(mobile+build+safari+"\r\nX-Extra: token")==null,"do not pass header control characters");
        require(BrowserDesktopSite.userAgent(mobile.replace("537.36","537.36\n")+build+safari)==null,
                "reject an embedded control, even inside an otherwise discarded platform token");
        require(BrowserDesktopSite.userAgent(new String(new char[512])+mobile)==null,"bounded parse");
        System.out.println("PASS "+checks+" browser desktop agent policy checks");
    }
}
