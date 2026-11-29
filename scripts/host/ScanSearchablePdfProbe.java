package dev.fastsearch.android;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

final class ScanSearchablePdfProbe {
    static void require(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}

    static List<ScanRasterPdf.Word> words(Path tsv)throws Exception{
        var all=new ArrayList<String[]>();
        for(String line:Files.readAllLines(tsv,StandardCharsets.UTF_8)){
            String[] f=line.split("\t",-1);
            if(f.length==12&&f[0].equals("5")&&!f[11].trim().isEmpty())all.add(f);
        }
        var found=new ArrayList<ScanRasterPdf.Word>();
        for(int i=0;i<all.size();i++){
            var f=all.get(i);
            int l=Integer.parseInt(f[6]),t=Integer.parseInt(f[7]);
            boolean same=i+1<all.size()&&Arrays.equals(Arrays.copyOfRange(f,1,5),Arrays.copyOfRange(all.get(i+1),1,5));
            found.add(new ScanRasterPdf.Word(f[11].trim(),l,t,l+Integer.parseInt(f[8]),
                    t+Integer.parseInt(f[9]),same));
        }
        return found;
    }

    private static ScanRasterPdf.Image image(BufferedImage upright,int turns){
        int w=upright.getWidth(),h=upright.getHeight();
        return new ScanRasterPdf.Image((turns&1)==0?w:h,(turns&1)==0?h:w,true,(y,row)->{
            for(int x=0;x<row.length;x++){
                if(turns==1)row[x]=upright.getRGB(w-1-y,x);
                else if(turns==2)row[x]=upright.getRGB(w-1-x,h-1-y);
                else if(turns==3)row[x]=upright.getRGB(y,h-1-x);
                else row[x]=upright.getRGB(x,y);
            }
        });
    }

    static void write(Path dir,boolean searchable,BufferedImage[] photos,List<List<ScanRasterPdf.Word>> words)throws Exception{
        try(var output=Files.newOutputStream(dir.resolve(searchable?"searchable.pdf":"image-only.pdf"))){
            var pdf=new ScanRasterPdf(output,64L<<20,4,842,595,()->{});
            var mark=new ScanRasterPdf.Image(8,8,false,(y,row)->Arrays.fill(row,0x8000a080));
            var markAt=ScanRasterPdf.overlay(595,745,28,41,29);
            for(int p=0;p<4;p++){
                int turn=p;
                var upright=photos[p];
                var image=image(upright,turn);
                var at=ScanRasterPdf.fit(842,595,23,image.width,image.height,turn);
                var uprightAt=ScanRasterPdf.fit(842,595,23,upright.getWidth(),upright.getHeight(),0);
                if(searchable)pdf.page(image,at,mark,markAt,211,words.get(p),uprightAt,upright.getWidth(),upright.getHeight());
                else pdf.page(image,at,mark,markAt,211);
            }
            pdf.finish();
        }
    }
    public static void main(String[] args)throws Exception{
        Path dir=Path.of(args[0]);
        BufferedImage[] input={ImageIO.read(Path.of(args[1]).toFile()),ImageIO.read(Path.of(args[2]).toFile()),
                new BufferedImage(31,41,BufferedImage.TYPE_INT_RGB),new BufferedImage(260,190,BufferedImage.TYPE_INT_RGB)};
        var many=new ArrayList<ScanRasterPdf.Word>();
        for(int i=0;i<300;i++){
            int x=i%15*17,y=i/15*8;
            many.add(new ScanRasterPdf.Word(String.format("code%03d",i),x,y,x+12,y+6,i%15<14));
        }
        var en=words(dir.resolve("eng.tsv"));var bn=words(dir.resolve("ben.tsv"));
        require(en.size()>=12&&bn.size()>=10,"OCR fixture must return positioned English and Bengali");
        List<List<ScanRasterPdf.Word>> tokens=List.of(en,bn,List.of(),many);
        write(dir,false,input,tokens);
        write(dir,true,input,tokens);
        System.out.println("PASS writer: "+en.size()+" English, "+bn.size()+" Bengali and 300 font-group stress words; blank page retained.");
    }
}
