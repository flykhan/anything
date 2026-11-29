package dev.fastsearch.android;

public final class ViewerAutoHidePolicyTest {
    private static int checks;
    public static void main(String[] ignored){
        check(ViewerAutoHidePolicy.delayMillis(ViewerAutoHidePolicy.DEFAULT_SECONDS)==3000,"three-second default");
        check(ViewerAutoHidePolicy.delayMillis(5)==5000,"five seconds");
        check(ViewerAutoHidePolicy.delayMillis(10)==10000,"ten seconds");
        check(ViewerAutoHidePolicy.delayMillis(30)==30000,"thirty seconds");
        check(ViewerAutoHidePolicy.delayMillis(0)==0,"Never has no automatic timer");
        check(ViewerAutoHidePolicy.delayMillis(-100)==3000,"unsupported saved value falls back to the default");
        check(ViewerAutoHidePolicy.choice(99)==3,"out-of-range option falls back safely");
        for(int i=0;i<5;i++)check(ViewerAutoHidePolicy.indexOf(ViewerAutoHidePolicy.choice(i))==i,"choice round trip");
        check(ViewerAutoHidePolicy.canHide(true,false,false,false,false),"displayed photo or playing video may hide");
        check(!ViewerAutoHidePolicy.canHide(false,false,false,false,false),"loading or paused video keeps controls");
        check(!ViewerAutoHidePolicy.canHide(true,true,false,false,false),"accessibility service keeps controls");
        check(!ViewerAutoHidePolicy.canHide(true,false,true,false,false),"keyboard navigation keeps controls");
        check(!ViewerAutoHidePolicy.canHide(true,false,false,true,false),"ongoing gesture keeps controls");
        check(!ViewerAutoHidePolicy.canHide(true,false,false,false,true),"busy viewer keeps controls");
        System.out.println(checks+" viewer auto-hide policy checks passed.");
    }
    private static void check(boolean condition,String label){
        checks++;
        if(!condition)throw new AssertionError(label);
    }
}
