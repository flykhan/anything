package dev.fastsearch.android;

import java.util.Arrays;

public final class ImageEditPlanTest {
    private static int passed;
    public static void main(String[] args){
        check(ImageEditPlan.maxEdge(100,50)==100,"no upscaling");
        check(ImageEditPlan.maxEdge(8000,8000)==2449,"large squares obey pixel budget");
        check(ImageEditPlan.maxEdge(10000,500)==4096,"panoramas obey longest edge budget");
        check(Arrays.equals(ImageEditPlan.dimensions(100,50,45,0),new int[]{45,23}),"ratio rounded to valid raster");
        check(Arrays.equals(ImageEditPlan.dimensions(100,50,45,1),new int[]{23,45}),"quarter turn flips ratio");
        check(Arrays.equals(ImageEditPlan.dimensions(100,50,45,2),new int[]{45,23}),"half turn keeps ratio");
        check(Arrays.equals(ImageEditPlan.dimensions(16384,1,1,1),new int[]{1,1}),"thin targets are never zero");
        check(ImageEditPlan.sample(8000,6000,1000)==8,"sufficient decoded detail");
        check(ImageEditPlan.sample(8000,8000,2449)==4,"decode bounded when full resolution is larger");
        check(ImageEditPlan.sample(16384,512,4000)==4,"decoded edge bounded for panoramas");
        check(ImageEditPlan.sample(8,4,8)==1,"small unchanged sources decode at original resolution");
        ImageEditPlan.Edit base=ImageEditPlan.Edit.ORIGINAL;
        ImageEditPlan.Crop left=new ImageEditPlan.Crop(0,0,500,1000);
        check(left.rotate().equals(new ImageEditPlan.Crop(0,0,1000,500)),"rotating keeps the selected subject");
        check(left.flip(true).equals(new ImageEditPlan.Crop(500,0,1000,1000)),"horizontal flip keeps the selected subject");
        check(left.flip(false).equals(left),"vertical mirror retains horizontal framing");
        check(base.crop(left).rotate().rotate().rotate().rotate().equals(base.crop(left)),"four turns restore the recipe");
        ImageEditPlan.Edit tilted=base.crop(left).straighten(15);
        check(tilted.mirror(true).straighten==-15&&tilted.mirror(true).mirror(true).equals(tilted),"mirror adjusts straightening direction; double mirror restores");
        check(Arrays.equals(ImageEditPlan.oriented(3000,1000,6,0),new int[]{1000,3000}),"EXIF normalized before editing");
        check(Arrays.equals(ImageEditPlan.oriented(3000,1000,6,1),new int[]{3000,1000}),"manual rotation applies after EXIF");
        check(new ImageEditPlan.Crop(250,0,750,1000).equals(ImageEditPlan.centered(8,4,1)),"square preset centers on landscape");
        check(new ImageEditPlan.Crop(0,250,1000,750).equals(ImageEditPlan.centered(4,8,1)),"square preset centers on portrait");
        check(ImageEditPlan.centered(16384,10,1)==null,"impractically thin aspect refused, not misrepresented");
        check(Arrays.equals(ImageEditPlan.output(800,400,base.crop(left),false),new int[]{400,400}),"crop changes real dimensions");
        check(Arrays.equals(ImageEditPlan.output(800,400,base.crop(left).export(900,92),false),new int[]{400,400}),"cropped output never upscaled");
        check(Arrays.equals(ImageEditPlan.output(800,400,base.crop(left).export(90,70),false),new int[]{90,90}),"resize is applied after crop");
        check(Arrays.equals(ImageEditPlan.output(1200,800,base,true),new int[]{640,427}),"live preview remains bounded");
        int[] panoramic=ImageEditPlan.output(16000,12000,base.crop(new ImageEditPlan.Crop(20,30,850,980)),false);
        check((long)panoramic[0]*panoramic[1]<=ImageEditPlan.MAX_PIXELS&&Math.max(panoramic[0],panoramic[1])<=ImageEditPlan.MAX_EDGE,"large crops honor export allocation limits");
        check(ImageEditPlan.decodeEdge(new int[]{800,400},new int[]{400,400},left)==800,"crop requests adequate whole-source detail");
        check(ImageEditPlan.decodeEdge(new int[]{16000,12000},new int[]{4096,4096},left)==ImageEditPlan.MAX_EDGE,"crop decode request remains bounded");
        check(near(ImageEditPlan.straightenScale(800,400,0),1),"zero straightening changes no scale");
        for(int w:new int[]{1,300,800})for(int h:new int[]{1,300,800})for(int angle=-25;angle<=25;angle++)
            check(covers(w,h,angle),"straightening covers both output corner axes");
        float[] exact=ImageEditPlan.tone(base);
        check(near(exact[0],1)&&near(exact[6],1)&&near(exact[12],1)&&near(exact[18],1)
                &&near(exact[4],0)&&near(exact[7],0),"default tone is identity");
        float[] cool=ImageEditPlan.tone(base.tone(15,25,-100,-20));
        check(near(cool[0],cool[5])&&near(cool[5],cool[10])&&cool[4]<cool[9]&&cool[9]<cool[14]
                &&near(cool[18],1)&&near(cool[19],0),"monochrome luma, warmth and alpha preservation");
        boolean refused=false;
        try{new ImageEditPlan.Crop(1,1,10,1000);}catch(IllegalArgumentException expected){refused=true;}
        check(refused,"invalid near-zero crop rejected");
        System.out.println("PASS "+passed+" image edit geometry/allocation checks");
    }

    private static boolean near(double a,double b){return Math.abs(a-b)<1e-5;}
    private static boolean covers(int width,int height,int angle){
        double scale=ImageEditPlan.straightenScale(width,height,angle);
        double r=Math.toRadians(Math.abs(angle)),c=Math.cos(r),s=Math.sin(r);
        return (width*c+height*s)/scale<=width+.0000001&&(width*s+height*c)/scale<=height+.0000001;
    }

    private static void check(boolean value,String context){
        if(!value)throw new AssertionError(context);
        passed++;
    }
}
