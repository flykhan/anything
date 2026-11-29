package dev.fastsearch.android;

import android.os.Bundle;
import dev.fastsearch.core.FileEntry;

import java.util.ArrayList;
import java.util.List;

/** Small workspace recipe: pulling a view into Analysis does not parcel an index snapshot. */
final class AnalysisResults {
    static final String LABEL="Analysis";
    static final String ANALYZE_RESULTS="Analyze results";
    static final String ANALYZE_ITEM="Open in Analysis";
    static final String ANALYZE_SELECTION="Analyze selection";
    private static final String ENABLED="analysis", DIRECT="analysisDirect", ROOT="analysisRoot",
            PATHS="analysisPaths";

    final boolean directFolder, root;
    final AnalysisFence fence;

    private AnalysisResults(boolean directFolder,boolean root,AnalysisFence fence) {
        this.directFolder=directFolder;
        this.root=root;
        this.fence=fence;
    }

    static AnalysisResults source(boolean directFolder,boolean root,List<FileEntry> selection) {
        if(selection==null)return new AnalysisResults(directFolder,root,null);
        ArrayList<String> paths=new ArrayList<>(selection.size());
        for(FileEntry entry:selection)paths.add(entry.path());
        return new AnalysisResults(false,root,AnalysisFence.of(paths));
    }

    static boolean isAnalysis(Bundle workspace){return workspace!=null&&workspace.getBoolean(ENABLED);}

    static AnalysisResults read(Bundle workspace) {
        if(!isAnalysis(workspace))return null;
        ArrayList<String> paths=workspace.getStringArrayList(PATHS);
        return new AnalysisResults(workspace.getBoolean(DIRECT),workspace.getBoolean(ROOT),
                paths==null?null:AnalysisFence.restore(paths));
    }

    void write(Bundle workspace) {
        workspace.putBoolean(ENABLED,true);
        workspace.putBoolean(DIRECT,directFolder);
        workspace.putBoolean(ROOT,root);
        if(fence!=null)workspace.putStringArrayList(PATHS,fence.paths());
    }

    String directSource(String folder) {
        return fence!=null?fence.commonParent():directFolder?folder:null;
    }

    boolean matches(FileEntry entry){return fence==null||fence.contains(entry);}
}
