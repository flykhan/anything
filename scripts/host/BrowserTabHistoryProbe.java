package dev.fastsearch.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class BrowserTabHistoryProbe {
    private static int checks;
    public static void main(String[] args){
        List<String> urls=new ArrayList<>(Arrays.asList(
                "https://docs.example.com/old",
                "file:///sdcard/private",
                "https://www.example.com:8443/start?search=needle#token",
                "https://www.example.com/current",
                "http://www.example.com/unsafe",
                "https://u:p@www.example.com/unsafe",
                "https://www.example.com/later",
                "https://host.internal/private",
                null));
        List<BrowserTabHistory.Entry> rows=BrowserTabHistory.snapshot(3,urls.size(),urls::get);
        check(rows.size()==3,"safe HTTPS only");
        check(rows.get(0).offset(3,urls.size(),urls::get)==-1,"back one");
        check(rows.get(1).offset(3,urls.size(),urls::get)==-3,"skip invalid entries");
        check(rows.get(2).offset(3,urls.size(),urls::get)==3,"forward");
        check(rows.get(0).label.equals("www.example.com:8443/start"),"query and fragment hidden");
        check(rows.get(0).offset(4,urls.size(),urls::get)==0,"different current index is stale");
        check(rows.get(2).offset(3,6,urls::get)==0,"truncated history is stale");
        urls.set(6,"https://www.example.com/other");
        check(rows.get(2).offset(3,urls.size(),urls::get)==0,"replaced history entry is stale");
        check(BrowserTabHistory.snapshot(-1,urls.size(),urls::get).isEmpty(),"negative index");
        check(BrowserTabHistory.snapshot(1,1,i->null).isEmpty(),"unavailable stack");
        List<BrowserTabHistory.Entry> bounded=BrowserTabHistory.snapshot(1000,2000,
                i->"https://www.example.com/item/"+i);
        check(bounded.size()==2*BrowserTabHistory.LIMIT_PER_DIRECTION,"bounded in both directions");
        check(bounded.get(0).to==999&&bounded.get(1).to==1001,"nearby entries appear first");
        check(bounded.get(15).to==1008,"last entry at limit");
        check(BrowserTabHistory.snapshot(Integer.MAX_VALUE-2,Integer.MAX_VALUE,
                i->"https://www.example.com/item/"+i).size()==9,"index math can't overflow");
        check(BrowserRules.publicFileLink("https://www.example.com/read")!=null,"eligible link unchanged");
        check(BrowserRules.publicFileLink("https://www.example.com/read?token=1")==null,"no query link expansion");
        check(BrowserRules.publicFileLink("https://www.example.com/read#token")==null,"no fragment link expansion");
        check(BrowserRules.publicFileLink("https://www.example.com:8443/read")==null,"no port expansion");
        check(BrowserRules.publicFileLink("javascript:alert(1)")==null,"web scripting not promoted to link");
        System.out.println("PASS "+checks+" Browser tab navigation history and link policy checks");
    }
    private static void check(boolean result,String name){
        if(!result)throw new AssertionError(name);
        checks++;
    }
}
