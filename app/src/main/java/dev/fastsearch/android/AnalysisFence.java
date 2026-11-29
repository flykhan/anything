package dev.fastsearch.android;

import dev.fastsearch.core.FileEntry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Exact path membership for selection handoffs. A missing or malformed selection fails closed. */
final class AnalysisFence {
    private static final int MAX_ITEMS=512,MAX_CODE_UNITS=12_000;
    private final Map<String,Set<String>> byParent=new HashMap<>();
    private final LinkedHashSet<String> paths=new LinkedHashSet<>();

    private AnalysisFence(){}

    static AnalysisFence of(List<String> input){
        if(input==null||input.isEmpty()||input.size()>MAX_ITEMS)
            throw new IllegalArgumentException("Choose up to 512 items to analyze.");
        AnalysisFence fence=new AnalysisFence();
        int size=0;
        for(String path:input){
            if(path==null||path.length()<2||path.charAt(0)!='/'||path.indexOf(0)>=0
                    ||path.endsWith("/")||path.contains("//")||path.contains("/../")
                    ||path.endsWith("/..")||path.contains("/./")||path.endsWith("/."))
                throw new IllegalArgumentException("A selected item has no regular local path.");
            if(!fence.paths.add(path))continue;
            size+=path.length();
            if(size>MAX_CODE_UNITS)throw new IllegalArgumentException("Select fewer items with long paths.");
            int slash=path.lastIndexOf('/');
            String parent=slash==0?"/":path.substring(0,slash);
            fence.byParent.computeIfAbsent(parent,key->new HashSet<>()).add(path.substring(slash+1));
        }
        return fence;
    }

    static AnalysisFence restore(List<String> paths){
        try{return of(paths);}catch(IllegalArgumentException unavailable){return new AnalysisFence();}
    }

    String commonParent(){return byParent.size()==1?byParent.keySet().iterator().next():null;}

    boolean contains(FileEntry entry){
        Set<String> names=byParent.get(entry.parent);
        return names!=null&&names.contains(entry.name);
    }

    ArrayList<String> paths(){return new ArrayList<>(paths);}
}
