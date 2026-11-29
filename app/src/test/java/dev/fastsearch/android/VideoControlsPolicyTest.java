package dev.fastsearch.android;

public final class VideoControlsPolicyTest {
    private static int count;
    public static void main(String[] args){
        check(VideoControlsPolicy.rate(Float.NaN)==100&&VideoControlsPolicy.rate(Float.POSITIVE_INFINITY)==100,"invalid speed restored to normal");
        check(VideoControlsPolicy.rate(.17f)==50&&VideoControlsPolicy.rate(3f)==200,"bounded speed");
        check(VideoControlsPolicy.rate(1.479f)==150&&VideoControlsPolicy.label(100).equals("1×")
                &&VideoControlsPolicy.label(155).equals("1.55×"),"smooth five-point steps and labels");
        check(VideoControlsPolicy.Aspect.read(-1)==VideoControlsPolicy.Aspect.FIT
                &&VideoControlsPolicy.Aspect.FIT.next().next().next()==VideoControlsPolicy.Aspect.FIT,"aspect cycle and restore");
        frame(400,225,false,VideoControlsPolicy.Aspect.FIT);
        frame(711.1111f,400,false,VideoControlsPolicy.Aspect.FILL);
        frame(400,400,false,VideoControlsPolicy.Aspect.STRETCH);
        frame(400,225,true,VideoControlsPolicy.Aspect.FIT);
        frame(711.1111f,400,true,VideoControlsPolicy.Aspect.FILL);
        VideoControlsPolicy.Frame stretched=VideoControlsPolicy.frame(360,720,1920,1080,true,VideoControlsPolicy.Aspect.STRETCH);
        check(stretched.width==720&&stretched.height==360,"rotated stretch covers original viewport exactly");
        check(VideoControlsPolicy.frame(0,4,16,9,false,VideoControlsPolicy.Aspect.FIT)==null,"do not transform unmeasured surface");
        check(VideoControlsPolicy.canHide(true,false,false,false,false),"playing without an interaction can hide");
        check(!VideoControlsPolicy.canHide(false,false,false,false,false),"paused stays visible");
        check(!VideoControlsPolicy.canHide(true,true,false,false,false),"screen reader stays visible");
        check(!VideoControlsPolicy.canHide(true,false,true,false,false),"keyboard focus stays visible");
        check(!VideoControlsPolicy.canHide(true,false,false,true,false),"scrub and button touches keep controls visible");
        check(!VideoControlsPolicy.canHide(true,false,false,false,true),"open sheet/gesture does not hide");
        VideoControlsPolicy.Gesture g=new VideoControlsPolicy.Gesture();
        down(g,90,true);
        check(g.move(93,199,true)==VideoControlsPolicy.Axis.WAITING,"tap movement below slop");
        check(g.move(99,170,true)==VideoControlsPolicy.Axis.BRIGHTNESS,"left starts brightness");
        check(g.move(261,100,true)==VideoControlsPolicy.Axis.BRIGHTNESS,"crossing halfway never changes chosen control");
        check(g.value(.5f,100)>.5f&&g.value(.95f,2)==1f&&g.value(.01f,550)==0f,"direction and clamping");
        check(g.move(260,90,false)==VideoControlsPolicy.Axis.BLOCKED,"multi-touch cancels even locked gesture");
        down(g,200,true);check(g.move(200,272,true)==VideoControlsPolicy.Axis.VOLUME,"right starts Android media volume");
        down(g,12,true);check(g.move(12,120,true)==VideoControlsPolicy.Axis.BLOCKED,"left system-back edge reserved");
        down(g,301,true);check(g.move(301,120,true)==VideoControlsPolicy.Axis.BLOCKED,"right system-back edge reserved");
        down(g,77,false);check(g.move(76,120,true)==VideoControlsPolicy.Axis.BLOCKED,"assistive gesture bypass");
        down(g,100,true);check(g.move(154,196,true)==VideoControlsPolicy.Axis.BLOCKED,"horizontal file navigation does not adjust volume");
        down(g,100,true);check(g.move(151,147,true)==VideoControlsPolicy.Axis.BLOCKED,"ambiguous diagonal move does not adjust levels");
        System.out.println("PASS "+count+" video speed, presentation, auto-hide and gesture checks");
    }
    private static void down(VideoControlsPolicy.Gesture g,float x,boolean enabled){g.down(x,200,320,460,24,24,8,enabled);}
    private static void frame(float w,float h,boolean turn,VideoControlsPolicy.Aspect mode){
        VideoControlsPolicy.Frame f=VideoControlsPolicy.frame(400,400,1920,1080,turn,mode);
        check(Math.abs(f.width-w)<.03f&&Math.abs(f.height-h)<.03f,"correct "+mode+" frame dimensions");
    }
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);count++;}
}
