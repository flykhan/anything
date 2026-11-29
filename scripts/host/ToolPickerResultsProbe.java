package dev.fastsearch.android;
import dev.fastsearch.core.FileEntry;
import dev.fastsearch.core.SearchQuery;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

final class ToolPickerResultsProbe {
    private static int checks;
    static void check(boolean result){if(!result)throw new AssertionError("case "+(checks+1));checks++;}
    static final String ROOT="/storage/emulated/0/";
    static FileEntry file(String path,long size,long modified){return new FileEntry(path,false,size,modified);}
    static SearchQuery query(String text){return SearchQuery.compile(text,new SearchQuery.Options());}
    public static void main(String[] args){
        FileEntry red=file(ROOT+"Download/Receipt.png",20,2), blue=file(ROOT+"Pictures/Receipt.png",30,8),
                redJpg=file(ROOT+"Pictures/Receipt.jpg",11,3), unrelated=file(ROOT+"Download/Other.pdf",80,9),
                hidden=file(ROOT+".hidden/Receipt.png",60,50), privateFile=file("/data/user/0/a/Receipt.png",100,10);
        List<FileEntry> all=Arrays.asList(red,blue,redJpg,unrelated,hidden,privateFile);
        java.util.function.Predicate<FileEntry> onlyLocalFotos=e->e.path().startsWith(ROOT)&&
                (e.name.endsWith(".png")||e.name.endsWith(".jpg"));
        ToolPickerResults rich=ToolPickerResults.indexed(all,onlyLocalFotos,query("Receipt ext:png size:>10"),ToolPickerResults.Sort.LARGEST,10,100,()->false);
        check(rich.rows.equals(Arrays.asList(blue,red))&&!rich.partial&&!rich.typos&&rich.examined==6);
        ToolPickerResults newest=ToolPickerResults.indexed(all,onlyLocalFotos,query("receipt"),ToolPickerResults.Sort.MODIFIED,2,100,()->false);
        check(newest.rows.equals(Arrays.asList(blue,redJpg))&&newest.partial);
        ToolPickerResults verify=newest.verified(e->e==redJpg,()->false,false);
        check(verify.rows.equals(Arrays.asList(redJpg))&&verify.partial);
        check(rich.verified(e->true,()->true,false).rows.isEmpty());
        check(rich.verified(e->true,()->false,true).partial);
        check(ToolPickerResults.indexed(all,onlyLocalFotos,query("receipt"),ToolPickerResults.Sort.NAME,10,2,()->false).partial);
        AtomicInteger visits=new AtomicInteger();
        ToolPickerResults stopped=ToolPickerResults.indexed(all,onlyLocalFotos,query(""),ToolPickerResults.Sort.NAME,10,100,
                ()->visits.incrementAndGet()>2);
        check(stopped.examined==2&&stopped.rows.size()==2&&stopped.partial);
        ToolPickerResults one=ToolPickerResults.indexed(all,onlyLocalFotos,query("Reciept.png"),ToolPickerResults.Sort.NAME,10,100,()->false);
        check(one.typos&&one.rows.equals(Arrays.asList(red,blue)));
        FileEntry exact=file(ROOT+"Download/Reciept.png",12,1);
        ToolPickerResults priority=ToolPickerResults.indexed(Arrays.asList(red,blue,exact),onlyLocalFotos,query("Reciept.png"),
                ToolPickerResults.Sort.NAME,10,100,()->false);
        check(!priority.typos&&priority.rows.equals(Arrays.asList(exact)));
        FileEntry dir=new FileEntry(ROOT+"Download/Folders",true,-1,1);
        ToolPickerResults.Collector folder=new ToolPickerResults.Collector(query(""),ToolPickerResults.Sort.LARGEST,3,true);
        folder.offer(red);folder.offer(dir);folder.offer(blue);
        check(folder.finish(false,3).rows.equals(Arrays.asList(dir,blue,red)));
        ToolPickerResults.Collector duplicate=new ToolPickerResults.Collector(query(""),ToolPickerResults.Sort.NAME,1,true);
        duplicate.offer(red);duplicate.offer(red);check(!duplicate.finish(false,2).partial);
        SearchQuery.Options caseSensitive=new SearchQuery.Options();caseSensitive.matchCase=true;
        check(ToolPickerResults.indexed(all,onlyLocalFotos,SearchQuery.compile("receipt",caseSensitive),ToolPickerResults.Sort.NAME,
                5,100,()->false).rows.isEmpty());
        check(ToolPickerResults.indexed(Arrays.asList(dir,unrelated),onlyLocalFotos,query(""),ToolPickerResults.Sort.NAME,
                5,100,()->false).rows.isEmpty());
        System.out.println("PASS "+checks+" actual query/qualifier, ranking, scope, stale-path filter, and bounded cancellation cases");
    }
}
