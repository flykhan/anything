package dev.fastsearch.android;

import dev.fastsearch.core.FileEntry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/** Exact selection identity for Analysis; malformed/restored data cannot become the whole index. */
public final class AnalysisFenceTest {
    private static int checks;
    private static void expect(boolean valid,String why){
        checks++;
        if(!valid)throw new AssertionError(why);
    }
    public static void main(String[] args){
        AnalysisFence selected=AnalysisFence.of(Arrays.asList("/Download/same.pdf","/Download/same.pdf","/Download/বাংলা.txt"));
        expect(selected.paths().size()==2,"duplicate picks do not produce duplicate rows");
        expect("/Download".equals(selected.commonParent()),"same directory uses a direct fresh listing");
        expect(selected.contains(file("/Download/same.pdf")),"returns exactly the selected item");
        expect(selected.contains(file("/Download/বাংলা.txt")),"supports Unicode names");
        expect(!selected.contains(file("/Pictures/same.pdf")),"identical names in other folders remain outside selection");
        expect(!selected.contains(file("/Download/child/same.pdf")),"nested names remain outside selection");
        expect(!selected.contains(file("/Download/SAME.pdf")),"path identity remains case-sensitive");
        expect(!selected.contains(file("/Download/replaced.pdf")),"filters cannot widen a selected result set");
        AnalysisFence mixed=AnalysisFence.of(Arrays.asList("/a/report.txt","/b/report.txt"));
        expect(mixed.commonParent()==null&&mixed.contains(file("/b/report.txt")),"cross-folder selection uses the index without merging names");
        expect(mixed.paths().size()==2,"same filenames in separate folders are independent");
        expect(!AnalysisFence.restore(Collections.<String>emptyList()).contains(file("/a/report.txt")),
                "a malformed restored selection never yields an all-files scope");
        for(String invalid:Arrays.asList("/", "relative", "/a/../b", "/a//b", "/a/./b","/a/b/","/a/\0")){
            AnalysisFence malformed=AnalysisFence.restore(Collections.singletonList(invalid));
            expect(malformed.paths().isEmpty()&&!malformed.contains(file("/a/report.txt")),"malformed path fails closed");
        }
        ArrayList<String> massive=new ArrayList<>();
        for(int i=0;i<513;i++)massive.add("/a/"+i);
        expect(AnalysisFence.restore(massive).paths().isEmpty(),"oversized bundle is not broadened");
        System.out.println(checks+" Analysis selection safety checks passed.");
    }
    private static FileEntry file(String path){return new FileEntry(path,false,10,0);}
}
