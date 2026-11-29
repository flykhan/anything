package dev.fastsearch.android;

final class BrowserClosedTabsProbe {
    private static int checks;
    private static void expect(boolean condition,String reason){
        if(!condition)throw new AssertionError(reason);checks++;
    }

    public static void main(String[] args){
        BrowserClosedTabs tabs=new BrowserClosedTabs();
        expect(tabs.latest()==null&&tabs.take(null)==null,"no state in a new browser session");
        String plain="https://example.com/guide%20name";
        tabs.remember(plain);
        BrowserClosedTabs.Entry first=tabs.latest();
        expect(first!=null&&plain.equals(first.url.toString()),"exact plain committed address remembered");
        for(String invalid:new String[]{null,"","unsubmitted draft","http://example.com","https://127.0.0.1",
                "https://user:password@example.com","https://x.internal/?value=1","https://example.com/?",
                "https://example.com/#","https://example.com?q=sensitive","https://example.com/#token",
                "https://example.com/page;jsessionid=abc","https://example.com/page%3Bsession",
                "https://example.com/\u202edraft","file:///sdcard/test","https://example.com/"+new String(new char[3000]).replace((char)0,'a')}){
            tabs.remember(invalid);
            expect(tabs.latest()==first,"ignored restricted address");
        }
        tabs.remember("https://example.com:8443/another");
        BrowserClosedTabs.Entry second=tabs.latest();
        expect(second!=first&&tabs.take(first)==null,"displayed stale entry cannot pop a newer closure");
        expect(second.url.equals(tabs.take(second))&&tabs.take(second)==null,"latest entry is taken only once");
        expect(tabs.latest()==first&&first.url.equals(tabs.take(first))&&tabs.latest()==null,"explicit newest-first restore");
        for(int i=0;i<BrowserClosedTabs.LIMIT+3;i++)tabs.remember("https://example.com/"+i);
        for(int i=BrowserClosedTabs.LIMIT+2;i>=3;i--){
            BrowserClosedTabs.Entry e=tabs.latest();
            expect(e!=null&&("/"+i).equals(tabs.take(e).getPath()),"bounded newest-first recovery");
        }
        expect(tabs.latest()==null,"no visited address kept beyond cap");
        tabs.remember(plain);
        BrowserClosedTabs.Entry cleared=tabs.latest();
        tabs.clear();
        expect(tabs.latest()==null&&tabs.take(cleared)==null,"clear invalidates open approval");
        expect(new BrowserClosedTabs().latest()==null,"new session has no restore state");
        System.out.println("PASS "+checks+" browser tab recovery privacy and bounds checks");
    }
}
