package dev.fastsearch.android;

import dev.fastsearch.core.FileEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

public final class FolderScopeSizesTest {
    private static int checks;
    private static void expect(boolean result,String what){
        checks++;
        if(!result)throw new AssertionError(what);
    }
    public static void main(String[] args){
        Map<String,String> roots=new LinkedHashMap<>();
        roots.put("/storage/emulated/0","/data/media/0");
        roots.put("/storage/USB","/storage/USB");
        List<FileEntry> rows=Arrays.asList(
                file("/data/media/0/Alpha/Nested/movie",400),file("/data/media/0/Alpha/clip",100),
                folder("/data/media/0/Alpha"),file("/data/media/0/Zulu/photo",25),
                folder("/data/media/0/Empty"),folder("/data/media/0/Unknown"),
                file("/data/media/0/Unknown/missing-size",-1),file("/data/media/0/Zulu/missing-size",-1),
                file("/data/media/0/Android/data/secret",999_999),file("/data/media/10/Sibling/other",999_999),
                file("/system/private/item",999_999),file("/storage/USB/Music/track",50));
        FolderScopeSizes sizes=FolderScopeSizes.calculate(rows,roots,p->!p.contains("/Android/data"),()->{});
        String base="/storage/emulated/0";
        expect(sizes.bytes(base)==525,"root total includes nested regular files once");
        expect(sizes.bytes(base+"/Alpha")==500,"folder sums nested and direct files");
        expect(sizes.bytes(base+"/Alpha/Nested")==400,"nested total");
        expect(sizes.bytes(base+"/Empty")==0,"indexed empty record is distinct from a missing folder");
        expect(sizes.bytes(base+"/Unknown")==FolderScopeSizes.UNKNOWN,"unknown-only metadata is not zero");
        expect(sizes.bytes(base+"/Missing")==FolderScopeSizes.UNKNOWN,"unindexed paths remain unknown");
        expect(sizes.bytes(base+"/Zulu")==25&&sizes.partial(base+"/Zulu"),"unknown bytes are labeled partial");
        expect(!sizes.partial(base+"/Alpha"),"known index totals do not imply missing metadata");
        expect(sizes.bytes(base+"/Android/data")==FolderScopeSizes.UNKNOWN,"protected subtree never enters picker totals");
        expect(sizes.bytes("/storage/USB/Music")==50,"independent storage roots");
        expect(sizes.bytes("/data/media/0/Alpha")==FolderScopeSizes.UNKNOWN,"backing paths are not display roots");
        expect(FolderScopeSizes.compareSize(0,25,false)<0&&FolderScopeSizes.compareSize(0,25,true)>0,"size order flips");
        expect(FolderScopeSizes.compareSize(-1,0,false)>0&&FolderScopeSizes.compareSize(-1,0,true)>0,"unknown follows known in either order");
        expect(FolderScopeSizes.barFraction(0,100)==0&&FolderScopeSizes.barFraction(-1,100)==0,"zero and unknown draw track only");
        expect(FolderScopeSizes.barFraction(25,100)==.5f&&FolderScopeSizes.barFraction(100,100)==1f,"bars grow to the largest sibling");

        List<FileEntry> many=new ArrayList<>();
        for(int i=0;i<10_000;i++)many.add(file("/storage/USB/F"+(i%250)+"/track"+i,1));
        int[] checked={0};boolean canceled=false;
        try{FolderScopeSizes.calculate(many,roots,p->true,()->{
            if(++checked[0]==3)throw new CancellationException();
        });}catch(CancellationException expected){canceled=true;}
        expect(canceled,"a replaced index stops its projection promptly");
        FolderScopeSizes large=FolderScopeSizes.calculate(many,roots,p->true,()->{});
        expect(large.bytes("/storage/USB")==10_000&&large.bytes("/storage/USB/F33")==40,"indexed projection counts all synthetic files");
        FileEntry outside=file("/system/outside",999_999);
        FileEntry first=file("/data/media/0/Late/one",12);
        FileEntry afterOldCutoff=file("/data/media/0/Late/two",38);
        List<FileEntry> rootSized=new java.util.AbstractList<FileEntry>() {
            @Override public int size(){return 1_233_516;}
            @Override public FileEntry get(int index){
                return index==0?first:index==size()-1?afterOldCutoff:outside;
            }
        };
        FolderScopeSizes full=FolderScopeSizes.calculate(rootSized,roots,p->true,()->{});
        expect(full.bytes(base+"/Late")==50,"allowed files after a million unrelated index rows contribute exactly");
        expect(!full.partial(base+"/Late"),"unrelated root rows do not exhaust the folder-allocation limit");
        System.out.println(checks+" folder scope size, ranking, and cancellation checks passed.");
    }
    private static FileEntry folder(String path){return new FileEntry(path,true,0,0);}
    private static FileEntry file(String path,long bytes){return new FileEntry(path,false,bytes,0);}
}
