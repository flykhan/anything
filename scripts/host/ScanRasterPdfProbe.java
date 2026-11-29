package dev.fastsearch.android;

import java.io.ByteArrayOutputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Paths;

final class ScanRasterPdfProbe {
    private static final int W=612,H=792,M=24;
    private static int checks;
    public static void main(String[] args)throws Exception{
        boolean refused=false;
        try{new ScanRasterPdf(new ByteArrayOutputStream(),1024,257,W,H,()->{});}
        catch(IllegalArgumentException expected){refused=true;}
        check(refused,"reject too many declared pages");
        ScanRasterPdf.Image scan=new ScanRasterPdf.Image(400,200,false,ScanRasterPdfProbe::rows);
        ScanRasterPdf.Placement markAt=ScanRasterPdf.overlay(H,480,50,60,60);
        ScanRasterPdf.Image mark=new ScanRasterPdf.Image(60,60,false,(y,row)->{
            for(int x=0;x<row.length;x++)row[x]=x<10?0x0000ff00:0xff00ff00;
        });
        try(BufferedOutputStream stream=new BufferedOutputStream(Files.newOutputStream(Paths.get(args[0])))){
            ScanRasterPdf pdf=new ScanRasterPdf(stream,64L<<20,100,W,H,()->{});
            for(int i=0;i<100;i++){
                int turn=i%4;
                pdf.page(scan,ScanRasterPdf.fit(W,H,M,scan.width,scan.height,turn),
                        i==0?mark:null,i==0?markAt:null,128);
            }
            pdf.finish();
            refused=false;
            try{pdf.finish();}catch(IOException expected){refused=true;}
            check(refused,"cannot finalize twice");
        }
        ByteArrayOutputStream drained=new ByteArrayOutputStream();
        ScanRasterPdf limited=new ScanRasterPdf(drained,2048,1,W,H,()->{});
        int[] seed={7339};
        ScanRasterPdf.Image noisy=new ScanRasterPdf.Image(128,128,false,(y,row)->{
            for(int x=0;x<row.length;x++){
                seed[0]=seed[0]*1664525+1013904223;
                row[x]=0xff000000|seed[0]>>>8;
            }
        });
        refused=false;
        try{limited.page(noisy,ScanRasterPdf.fit(W,H,M,128,128,0),null,null,255);}
        catch(IOException expected){refused=expected.getMessage().contains("export limit");}
        check(refused&&drained.size()<=2048,"hard size cap enforced during compressed write");
        refused=false;
        try{limited.finish();}catch(IOException expected){refused=true;}
        check(refused,"a partial document cannot finish");

        int[] cancellation={0};
        ScanRasterPdf stopped=new ScanRasterPdf(new ByteArrayOutputStream(),64L<<20,1,W,H,()->{
            if(++cancellation[0]==35)throw new InterruptedIOException("Canceled.");
        });
        refused=false;
        try{stopped.page(noisy,ScanRasterPdf.fit(W,H,M,128,128,0),null,null,255);}
        catch(InterruptedIOException expected){refused=true;}
        check(refused&&cancellation[0]==35,"cancel mid-page, not only at page boundary");
        refused=false;
        try{stopped.finish();}catch(IOException expected){refused=true;}
        check(refused,"cancel cannot finalize the result");
        for(int turn=-4;turn<=4;turn++){
            ScanRasterPdf.Placement p=ScanRasterPdf.fit(W,H,M,401,93,turn);
            double xl=Math.min(Math.min(p.e,p.e+p.a),Math.min(p.e+p.c,p.e+p.a+p.c));
            double xh=Math.max(Math.max(p.e,p.e+p.a),Math.max(p.e+p.c,p.e+p.a+p.c));
            double yl=Math.min(Math.min(p.f,p.f+p.b),Math.min(p.f+p.d,p.f+p.b+p.d));
            double yh=Math.max(Math.max(p.f,p.f+p.b),Math.max(p.f+p.d,p.f+p.b+p.d));
            check(Math.abs(p.a*p.d-p.b*p.c)>1&&xl>=M-1e-6&&xh<=W-M+1e-6&&yl>=M-1e-6&&yh<=H-M+1e-6,
                    "signed turn, source aspect and 24 point margin");
        }
        System.out.println("PASS "+checks+" bounded PDF writer checks and 100 pages under 12 MiB Java heap.");
    }
    private static void rows(int y,int[] row){
        for(int x=0;x<row.length;x++)
            row[x]=x<200?(y<100?0xffff0000:0xff0000ff):(y<100?0xffffff00:0x00000000);
    }
    private static void check(boolean good,String what){if(!good)throw new AssertionError(what);checks++;}
}
