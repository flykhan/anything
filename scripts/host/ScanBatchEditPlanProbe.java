package dev.fastsearch.android;

final class ScanBatchEditPlanProbe {
    private static int checks;
    public static void main(String[] args){
        ScanPageTuning.Recipe prior=new ScanPageTuning.Recipe(ScanPageTuning.Mode.BW,32,174,20,35,75,100);
        ScanBatchEditPlan keep=ScanBatchEditPlan.of(prior,0,null,0);
        require(keep.recipe==prior&&!keep.changes(prior,0),"no-op retains exact recipe");
        ScanBatchEditPlan left=ScanBatchEditPlan.of(prior,0,null,-1);
        require(left.recipe==prior&&left.turns==3&&left.changes(prior,0),"negative quarter turn wraps");
        require(!ScanBatchEditPlan.of(prior,3,null,4).changes(prior,3),"full turn is a no-op");
        require(ScanBatchEditPlan.of(prior,3,null,1).turns==0,"right quarter turn wraps");
        require(ScanBatchEditPlan.of(prior,0,null,2).turns==2,"half turn");
        ScanBatchEditPlan clean=ScanBatchEditPlan.of(prior,2,ScanPageTuning.Mode.COLOR,1);
        require(clean.turns==3&&clean.recipe.mode==ScanPageTuning.Mode.COLOR,"filter plus rotate");
        require(clean.recipe.contrast==20&&clean.recipe.threshold==ScanPageTuning.DEFAULT_THRESHOLD,"stable filter defaults");
        require(clean.recipe.left==20&&clean.recipe.top==35&&clean.recipe.right==75&&clean.recipe.bottom==100,"preserves rectangular crop");
        require(prior.mode==ScanPageTuning.Mode.BW&&prior.contrast==32&&prior.threshold==174,"original immutable");
        require(ScanBatchEditPlan.of(clean.recipe,clean.turns,ScanPageTuning.Mode.COLOR,0).recipe==clean.recipe,"same defaults preserve identity");
        ScanPageTuning.Recipe colorCustom=new ScanPageTuning.Recipe(ScanPageTuning.Mode.COLOR,40,165,0,0,0,0);
        require(ScanBatchEditPlan.of(colorCustom,0,ScanPageTuning.Mode.COLOR,0).recipe.contrast==20,"explicit preset replaces custom color settings");
        ScanPerspective.Quad q=ScanPerspective.Quad.of(20,50,900,70,890,930,40,950);
        ScanPageTuning.Recipe perspective=new ScanPageTuning.Recipe(ScanPageTuning.Mode.COLOR,15,165,0,0,0,0,q);
        ScanBatchEditPlan original=ScanBatchEditPlan.of(perspective,1,ScanPageTuning.Mode.ORIGINAL,0);
        require(original.recipe.corners==q&&original.recipe.straightened()&&original.recipe.mode==ScanPageTuning.Mode.ORIGINAL,"original filter still preserves perspective");
        require(ScanBatchEditPlan.of(prior,0,ScanPageTuning.Mode.GRAY,0).recipe.mode==ScanPageTuning.Mode.GRAY,"grayscale mode");
        ScanBatchEditPlan bw=ScanBatchEditPlan.of(prior,0,ScanPageTuning.Mode.BW,0);
        require(ScanPageTuning.apply(0xffa4a4a4,bw.recipe)==0xff000000&&ScanPageTuning.apply(0xffa5a5a5,bw.recipe)==0xffffffff,"BW cutoff effective");
        System.out.println("PASS "+checks+" scanner batch plan checks: cleanup, quarter turns, no-op, and crop preservation");
    }
    private static void require(boolean success,String label){if(!success)throw new AssertionError(label);checks++;}
}
