package dev.fastsearch.android;

public final class WidgetStorageModelTest {
    private static int checks;

    public static void main(String[] args){
        WidgetStorageModel normal=WidgetStorageModel.measure(1000,400,350);
        check(normal!=null&&normal.available==350&&normal.usedPercent==60,"available excludes system reservation; used does not count reserved as written");
        check(WidgetStorageModel.measure(1000,1000,900).usedPercent==0,"empty volume");
        check(WidgetStorageModel.measure(1000,0,0).usedPercent==100,"full volume");
        check(WidgetStorageModel.measure(1000,1,0).usedPercent==99,"not full until all free blocks are used");
        check(WidgetStorageModel.measure(1000,999,999).usedPercent==1,"small nonempty volume is not zero");
        check(WidgetStorageModel.measure(Long.MAX_VALUE,Long.MAX_VALUE/2,1).usedPercent==50,"large totals avoid overflow");
        check(WidgetStorageModel.measure(0,0,0)==null,"unmounted");
        check(WidgetStorageModel.measure(-1,0,0)==null,"negative total");
        check(WidgetStorageModel.measure(50,-1,0)==null,"negative free");
        check(WidgetStorageModel.measure(50,51,25)==null,"impossible free");
        check(WidgetStorageModel.measure(50,25,-1)==null,"negative availability");
        check(WidgetStorageModel.measure(50,25,26)==null,"impossible availability");
        check(!WidgetStorageModel.canMeasure(false,true),"opt-out never measures storage");
        check(!WidgetStorageModel.canMeasure(true,false),"non-home host must never measure");
        check(WidgetStorageModel.display(false,true,normal)==WidgetStorageModel.Display.HIDDEN,"old result hidden after opt-out");
        check(WidgetStorageModel.display(true,false,normal)==WidgetStorageModel.Display.HIDDEN,"old result hidden on non-home host");
        check(WidgetStorageModel.display(false,true,null)==WidgetStorageModel.Display.HIDDEN,"hidden does not show a failure");
        check(WidgetStorageModel.display(true,true,null)==WidgetStorageModel.Display.UNAVAILABLE,"no measurement is explicit");
        check(WidgetStorageModel.display(true,true,normal)==WidgetStorageModel.Display.SNAPSHOT,"home screen opt-in shows the reading");
        System.out.println("PASS "+checks+" widget storage assertions");
    }

    private static void check(boolean condition,String label){
        if(!condition)throw new AssertionError(label);
        checks++;
    }
}
