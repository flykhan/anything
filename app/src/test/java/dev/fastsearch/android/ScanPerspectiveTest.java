package dev.fastsearch.android;

import java.util.Random;

public final class ScanPerspectiveTest {
    private static int checks;
    public static void main(String[] ignored){
        ScanPerspective.Quad identity=ScanPerspective.Quad.rectangle(0,0,0,0);
        ScanPerspective.Plan unchanged=identity.plan(2400,1333);
        check(identity.fullFrame()&&unchanged.width==2400&&unchanged.height==1333,"full-frame identity");
        check(new ScanPageTuning.Recipe(ScanPageTuning.Mode.ORIGINAL,0,165,50,50,50,50,identity).unchanged(),
                "explicit full frame does not also crop edges");
        ScanPerspective.Quad box=ScanPerspective.Quad.rectangle(100,200,100,200);
        ScanPerspective.Plan crop=box.plan(1000,1000);
        check(crop.width==800&&crop.height==600,"axis-only corners take the bounded rectangle");
        ScanPerspective.Quad q=ScanPerspective.Quad.of(180,110,790,175,915,890,85,825);
        check(q!=null&&!q.fullFrame(),"ordinary photographed trapezoid admitted");
        check(new ScanPageTuning.Recipe(ScanPageTuning.Mode.BW,0,165,10,20,30,40,q).straightened(),
                "effect recipe carries perspective without applying trim again");
        check(q.move(0,900,900)==null&&q.x(0)==180&&q.y(0)==110,"invalid edit preserves prior point");
        check(q.move(0,170,105)!=null&&q.move(4,100,100)==null,"individual corners editable only in range");
        check(ScanPerspective.Quad.of(0,0,1000,1000,1000,0,0,1000)==null,"bowtie rejected");
        check(ScanPerspective.Quad.of(0,0,1000,0,750,40,0,1000)==null,"concave or reverse corner rejected");
        check(ScanPerspective.Quad.of(-1,0,1000,0,1000,1000,0,1000)==null,"out of photo rejected");
        check(ScanPerspective.Quad.of(0,0,1000,0,1000,36,0,36)==null,"near-line geometry rejected");
        check(ScanPerspective.Quad.of(450,100,550,100,950,950,50,950)==null,"extreme projective depth rejected");
        check(q.plan(12,100)==null&&q.plan(3000,1000)==null&&q.plan(2400,1400)==null,"unbounded or unusably small input");
        double[][] corners={{0,0},{1,0},{1,1},{0,1}};
        for(int i=0;i<4;i++){
            check(same(q.sourceX(corners[i][0],corners[i][1]),q.x(i)/1000d)
                    &&same(q.sourceY(corners[i][0],corners[i][1]),q.y(i)/1000d),"mapped exact corner "+i);
        }
        // Center is the intersection of the two source diagonals, unlike bilinear interpolation.
        double ax=q.x(0),ay=q.y(0),bx=q.x(1),by=q.y(1);
        double ux=q.x(2)-ax,uy=q.y(2)-ay,vx=q.x(3)-bx,vy=q.y(3)-by;
        double t=((bx-ax)*vy-(by-ay)*vx)/(ux*vy-uy*vx);
        check(same(q.sourceX(.5,.5),(ax+t*ux)/1000)&&same(q.sourceY(.5,.5),(ay+t*uy)/1000),"true projective center");
        Random random=new Random(9);
        for(int i=0;i<160;i++){
            ScanPerspective.Quad sample=ScanPerspective.Quad.of(random.nextInt(260),random.nextInt(260),
                    740+random.nextInt(260),random.nextInt(260),740+random.nextInt(260),740+random.nextInt(260),
                    random.nextInt(260),740+random.nextInt(260));
            check(sample!=null,"ordinary perspective fits");
            verifyMatrix(sample,1800,1200);verifyMatrix(sample,240,160);
        }
        System.out.println("PASS "+checks+" scanner four-corner geometry assertions");
    }

    private static void verifyMatrix(ScanPerspective.Quad q,int sourceW,int sourceH){
        ScanPerspective.Plan p=q.plan(sourceW,sourceH);float[] a=p.destinationToSource();
        check(p.width>0&&p.height>0&&Math.max(p.width,p.height)<=Math.max(sourceW,sourceH)
                &&(long)p.width*p.height<=(long)sourceW*sourceH,"bitmap bounds");
        for(int oy=0;oy<=4;oy++)for(int ox=0;ox<=4;ox++){
            double x=p.width*ox/4d,y=p.height*oy/4d,z=a[6]*x+a[7]*y+a[8];
            double sx=(a[0]*x+a[1]*y+a[2])/z/sourceW,sy=(a[3]*x+a[4]*y+a[5])/z/sourceH;
            check(sx>=-1e-5&&sx<=1+1e-5&&sy>=-1e-5&&sy<=1+1e-5
                    &&Math.abs(sx-q.sourceX(ox/4d,oy/4d))<1e-5
                    &&Math.abs(sy-q.sourceY(ox/4d,oy/4d))<1e-5,"native coefficients match rectifier across resolutions");
        }
        a[0]=Float.NaN;check(Float.isFinite(p.destinationToSource()[0]),"readonly plan coefficients");
    }
    private static boolean same(double a,double b){return Math.abs(a-b)<1e-8;}
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
}
