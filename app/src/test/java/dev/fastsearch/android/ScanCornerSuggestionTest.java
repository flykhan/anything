package dev.fastsearch.android;

import java.util.Arrays;

final class ScanCornerSuggestionTest {
    private static final int W=180,H=220,PAPER=0xffeee9da, BG=0xff373735;
    private static int checks;
    public static void main(String[] args){
        verify(new int[]{24,23,153,37,163,190,28,203},true);
        verify(new int[]{26,36,157,20,145,198,35,184},true);
        verify(new int[]{24,28,155,28,155,195,24,195},false);
        int[] wrong=make(new int[]{24,0,153,0,163,190,28,203},false);
        check(ScanCornerSuggestion.find(wrong,W,H)==null,"partly out-of-frame");
        int[] flat=new int[W*H];
        Arrays.fill(flat,PAPER);
        check(ScanCornerSuggestion.find(flat,W,H)==null,"full-frame");
        Arrays.fill(flat,0xffb3b3b3);
        check(ScanCornerSuggestion.find(flat,W,H)==null,"flat");
        Arrays.fill(flat,BG);
        for(int y=23;y<190;y++)for(int x=26;x<155;x++)
            if((x>=55&&x<125)||(y>=52&&y<171))flat[y*W+x]=PAPER;
        check(ScanCornerSuggestion.find(flat,W,H)==null,"cross not a sheet");
        Arrays.fill(flat,BG);
        for(int y=33;y<190;y++)for(int x=26;x<155;x++)
            if((x-90)*(x-90)/(64.0*64)+(y-112)*(y-112)/(78.0*78)<1)flat[y*W+x]=PAPER;
        check(ScanCornerSuggestion.find(flat,W,H)==null,"oval not a sheet");
        int[] translucent=make(new int[]{26,36,157,20,145,198,35,184},false);
        for(int i=0;i<translucent.length;i++)if(translucent[i]==PAPER)translucent[i]=0x44ffffff;
        check(ScanCornerSuggestion.find(translucent,W,H)==null,"transparent overlay ignored");
        check(ScanCornerSuggestion.find(new int[]{PAPER},Integer.MAX_VALUE,Integer.MAX_VALUE)==null,"huge rejected before allocation");
        System.out.println("PASS "+checks+" conservative scan corner assertions");
    }
    private static void verify(int[] corners,boolean text){
        int[] photo=make(corners,text),original=photo.clone();
        ScanPerspective.Quad out=ScanCornerSuggestion.find(photo,W,H);
        check(out!=null,"well-lit sheet with four straight edges: "+Arrays.toString(corners));
        for(int i=0;i<4;i++){
            float x=out.x(i)*W/1000f,y=out.y(i)*H/1000f;
            check(Math.abs(x-corners[i*2])<=4&&Math.abs(y-corners[i*2+1])<=4,
                    "corner "+i+" at "+x+","+y+" near synthetic edge "+Arrays.toString(corners));
            check((i==0||i==3?x<=corners[i*2]+.3f:x>=corners[i*2]-.3f)
                    &&(i<2?y<=corners[i*2+1]+.3f:y>=corners[i*2+1]-.3f),"paper edge retained");
        }
        check(out.plan(W,H)!=null,"safe rectification plan");
        check(Arrays.equals(photo,original),"source unchanged");
    }
    private static int[] make(int[] q,boolean text){
        int[] data=new int[W*H];Arrays.fill(data,BG);
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            boolean in=true;
            for(int i=0;i<4;i++){
                int a=i*2,b=((i+1)%4)*2;
                in&=(q[b]-q[a])*(y-q[a+1])-(q[b+1]-q[a+1])*(x-q[a])>=0;
            }
            if(in)data[y*W+x]=text&&x>=61&&x<117&&y>=64&&y<165&&y%13<2?BG:PAPER;
        }
        return data;
    }
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);checks++;}
}
