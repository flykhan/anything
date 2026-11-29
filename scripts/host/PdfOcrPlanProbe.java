package dev.fastsearch.android;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

public class PdfOcrPlanProbe {
    private static int count;
    private static void require(boolean good,String label){if(!good)throw new AssertionError(label);count++;}
    private interface Work{void run()throws Exception;}
    private static void reject(Work action,String label)throws Exception{
        try{action.run();}catch(IOException refused){count++;return;}
        throw new AssertionError(label);
    }
    public static void main(String... args)throws Exception{
        int[] us=PdfOcrPlan.raster(612,792);
        require(us[0]>1400&&us[1]>1650,"readable raster from letter PDF");
        for(int[] input:new int[][]{{612,792},{792,612},{32000,32000},{150,150},{100001,100000}}){
            int[] r=PdfOcrPlan.raster(input[0],input[1]);
            require(r[0]<=2400&&r[1]<=2400&&(long)r[0]*r[1]<=3_150_000,"pixel and side budgets");
            require(Math.abs((double)r[0]/r[1]-(double)input[0]/input[1])<.003,"aspect ratio preserved");
        }
        reject(()->PdfOcrPlan.raster(0,512),"zero dimensions");
        reject(()->PdfOcrPlan.raster(Integer.MAX_VALUE,1),"unusable extreme aspect");
        reject(()->PdfOcrPlan.checkRaster(2400,2400),"reject excessive returned pixels");
        reject(()->PdfOcrPlan.checkRaster(-1,100),"reject invalid raster proof");
        reject(()->PdfOcrPlan.checkRaster(Integer.MAX_VALUE,Integer.MAX_VALUE),"reject overflow-like result");
        PdfWordRange selected=PdfWordRange.of(2,4,6);
        require(selected.first==2&&selected.last==4,"physical range preserved");
        reject(()->PdfOcrPlan.checkRange(PdfWordRange.of(1,6,6)),"reject six OCR pages");
        reject(()->PdfOcrPlan.draft(selected,Arrays.asList("foo")),"missing result page detected");
        reject(()->PdfOcrPlan.draft(selected,Arrays.asList("",null,"foo")),"null cannot become a blank success");
        reject(()->PdfOcrPlan.draft(selected,Arrays.asList("", " \r\n ", "\u0000")),"all blank not exportable");
        String huge=new String(new char[PdfOcrPlan.MAX_PAGE_CHARS+1]).replace('\0','x');
        reject(()->PdfOcrPlan.draft(selected,Arrays.asList(huge,"","")),"max per page");
        String capped=huge.substring(1);
        reject(()->PdfOcrPlan.draft(selected,Arrays.asList(capped,capped,"x")),"max batch text");
        PdfTextDocx.Draft original=PdfOcrPlan.draft(selected,Arrays.asList("Original title\r\n\r\nKeep original"," ","বাংলা OCR\u0000"));
        require(original.pages.size()==3&&original.blank==1&&original.pages.get(1).isEmpty(),"blank middle page preserved");
        require(original.pages.get(2).get(0).text.equals("বাংলা OCR"),"Unicode and XML-safe normalization");
        PdfTextDocx.Draft edited=PdfTextDocx.replacePageText(original,0,"Edited title\n\nKeep original");
        require(PdfTextDocx.pageText(original,0).startsWith("Original"),"editing does not mutate source draft");
        require(PdfTextDocx.pageText(edited,0).startsWith("Edited"),"editable recognition output");
        Files.write(Paths.get(args[0]),PdfTextDocx.encode(edited));
        System.out.println("PASS "+count+" OCR range, budget, no truncation, edit, and review preservation assertions");
    }
}
