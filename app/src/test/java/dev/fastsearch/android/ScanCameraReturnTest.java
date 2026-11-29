package dev.fastsearch.android;

public final class ScanCameraReturnTest {
    private static int count;
    public static void main(String[] args){
        ScanCameraReturn restored=new ScanCameraReturn();
        require(!restored.ready()&&!restored.confirmed()&&!restored.begin(true),"no result or workspace");
        restored.returned();
        require(restored.confirmed()&&!restored.begin(true),"early camera result waits, stays confirmed");
        restored.workspaceReady();
        require(!restored.begin(false),"no fallback to a path without an owned slot");
        require(restored.begin(true)&&restored.reading(),"reads exactly once when preparation completes");
        restored.returned();
        require(!restored.begin(true),"duplicate result cannot reschedule in flight");

        ScanCameraReturn replacement=new ScanCameraReturn();
        if(restored.confirmed())replacement.returned();
        require(!replacement.reading()&&!replacement.begin(true),"after recreation waits for new private workspace");
        replacement.workspaceReady();
        require(replacement.begin(true),"confirmed slot may be re-read after recreation, not lost");
        replacement.clear();
        require(!replacement.confirmed()&&!replacement.reading()&&!replacement.begin(true),"completed slot cannot replay");
        replacement.returned();
        require(replacement.begin(true),"new capture can be processed in the same workspace");

        ScanCameraReturn canceled=new ScanCameraReturn();
        canceled.returned();canceled.clear();canceled.workspaceReady();
        require(!canceled.confirmed()&&!canceled.begin(true),"abandoned capture never comes back after preparation");
        System.out.println("PASS "+count+" scanner camera return assertions");
    }
    private static void require(boolean yes,String label){if(!yes)throw new AssertionError(label);count++;}
}
