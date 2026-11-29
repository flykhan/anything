package dev.fastsearch.android;

public final class HoldEdgeMotionTest {
    public static void main(String[] args){
        check(v(199,100)==0f&&v(199,300)==0f,"center and outside are inactive");
        check(v(30,100)==0f&&v(20,49)==0f&&v(20,250)==0f,"horizontal and clipped vertical bounds");
        check(v(20,50)==-960f&&v(20,249)>900f,"bounded and opposite edge velocities");
        check(v(20,66)<v(20,93)&&v(20,234)>v(20,207)&&v(20,93)<0f&&v(20,207)>0f,
                "approaching either edge increases the speed");
        check(v(20,110)==0f&&v(20,190)==0f,"move away stops immediately");
        check(HoldEdgeMotion.velocity(20,51,10,50,30,60,2f)<0f
                &&HoldEdgeMotion.velocity(20,55,10,50,30,60,2f)==0f,"near bands never overlap in short panes");
        check(HoldEdgeMotion.movement(960f,16)==15.36f
                &&HoldEdgeMotion.movement(-960f,1000)==-30.72f
                &&HoldEdgeMotion.movement(960f,-1)==0f,"animation is continuous but clamped after stalls");
        float travelled=0;
        for(int i=0;i<10;i++)travelled+=HoldEdgeMotion.movement(v(20,240),16);
        check(travelled>100f,"stationary coordinate keeps scrolling on consecutive frames");
        System.out.println("PASS held-edge acceleration, bounds, direction and stationary motion");
    }
    private static float v(float x,float y){return HoldEdgeMotion.velocity(x,y,10,50,30,250,1f);}
    private static void check(boolean pass,String name){if(!pass)throw new AssertionError(name);}
}
