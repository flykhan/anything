package dev.fastsearch.android;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipInputStream;

/** Independent geometry injection for real-PDF fixtures, and fail-closed unit checks. */
public final class PdfWorkbookGeometryTest {
    private static int checks;
    public static void main(String[] args)throws Exception{
        if(args.length==2){
            PdfWordGeometry.Page page=read(args[0]);
            PdfTableReconstruction.Table table;
            try{table=PdfTableReconstruction.reconstruct(page);}
            catch(IOException refused){System.out.println("REFUSED: "+refused.getMessage());return;}
            Files.write(Paths.get(args[1]),PdfTableXlsx.write(table),StandardOpenOption.CREATE_NEW);
            System.out.println(table.evidence+" "+table.rows.size()+"x"+table.columns);return;
        }
        List<PdfWordGeometry.Word> words=Arrays.asList(w("ID",18,20),w("Amount",89,20),w("0007",18,47),w("1.025,30",89,47),
                w("+SUM",18,74),w("বাংলা",89,74));
        List<PdfWordGeometry.Rule> rulings=Arrays.asList(h(10),h(38),h(66),h(95),v(10),v(80),v(160));
        PdfTableReconstruction.Table ruled=PdfTableReconstruction.reconstruct(page(words,rulings));
        check(ruled.evidence==PdfTableReconstruction.Evidence.COMPLETE_VECTOR_RULINGS,"proved grid strokes");
        check(ruled.rows.get(1).equals(Arrays.asList("0007","1.025,30")),"original localized display and ID");
        PdfTableReconstruction.Table inferred=PdfTableReconstruction.reconstruct(page(words,Collections.emptyList()));
        check(inferred.evidence==PdfTableReconstruction.Evidence.ALIGNED_SELECTABLE_TEXT,"inference distinctly labeled");
        check(ruled.rows.equals(inferred.rows),"alignment agrees when fully populated");
        List<PdfWordGeometry.Word> missing=new ArrayList<>(words);missing.remove(3);
        reject(()->PdfTableReconstruction.reconstruct(page(missing,Collections.emptyList())));
        List<PdfWordGeometry.Word> separated=new ArrayList<>(words);
        separated.add(w("other",18,137));separated.add(w("group",89,137));
        reject(()->PdfTableReconstruction.reconstruct(page(separated,Collections.emptyList())));
        check(PdfTableReconstruction.reconstruct(page(missing,rulings)).rows.get(1).get(1).isEmpty(),"ruled blank stays in column B");
        List<PdfWordGeometry.Word> outside=new ArrayList<>(words);outside.add(w("Title",160,4));
        reject(()->PdfTableReconstruction.reconstruct(page(outside,rulings)));
        List<PdfWordGeometry.Word> crossing=new ArrayList<>(words);crossing.set(0,new PdfWordGeometry.Word("wide",75,20,84,32));
        reject(()->PdfTableReconstruction.reconstruct(page(crossing,rulings)));
        List<PdfWordGeometry.Rule> incomplete=new ArrayList<>(rulings);incomplete.set(1,new PdfWordGeometry.Rule(10,38,119,38));
        reject(()->PdfTableReconstruction.reconstruct(page(words,incomplete)));
        reject(()->PdfTableReconstruction.reconstruct(page(Collections.emptyList(),rulings)));
        reject(()->page(Arrays.asList(w("discrete text",15,20)),rulings));
        reject(()->page(Arrays.asList(new PdfWordGeometry.Word("bad",Double.NaN,0,4,5)),rulings));
        List<PdfWordGeometry.Word> combined=new ArrayList<>(words);combined.add(w("עברית",50,20));
        reject(()->PdfTableReconstruction.reconstruct(page(combined,rulings)));
        List<PdfWordGeometry.Word> replacement=new ArrayList<>(words);replacement.set(0,w("\ufffd",18,20));
        reject(()->PdfTableReconstruction.reconstruct(page(replacement,rulings)));
        PdfTableReconstruction.Table writerCase=new PdfTableReconstruction.Table(ruled.evidence,
                Arrays.asList(Arrays.asList("0012","=1+2","-10","+10","@quoted","বাংলা & <>","_x000D_", "", "€", "  exact  ")));
        byte[] xlsx=PdfTableXlsx.write(writerCase);
        String sheet="";
        try(ZipInputStream zip=new ZipInputStream(new java.io.ByteArrayInputStream(xlsx))){
            for(java.util.zip.ZipEntry next;(next=zip.getNextEntry())!=null;){
                if(!next.getName().equals("xl/worksheets/sheet1.xml"))continue;
                java.io.ByteArrayOutputStream xml=new java.io.ByteArrayOutputStream();
                byte[] b=new byte[1024];for(int n;(n=zip.read(b))!=-1;)xml.write(b,0,n);
                sheet=new String(xml.toByteArray(),StandardCharsets.UTF_8);
            }
        }
        check(sheet.contains("A1:J1")&&!sheet.contains("r=\"H1\"")&&sheet.contains("B1\" t=\"inlineStr\""),"true rectangular worksheet");
        check(!sheet.contains("<f")&&sheet.contains(">=1+2</t>")&&sheet.contains(">-10</t>")&&sheet.contains(">+10</t>")
                &&sheet.contains(">@quoted</t>"),"dangerous-looking values are text, never formulas");
        check(sheet.contains("0012")&&sheet.contains("বাংলা &amp; &lt;&gt;")&&sheet.contains("_x005F_x000D_")
                &&sheet.contains(">  exact  </t>"),"preserves Unicode, XML escapes, spaces and text escapes");
        reject(()->PdfTableXlsx.write(new PdfTableReconstruction.Table(ruled.evidence,
                Arrays.asList(Arrays.asList("value","\u0001")))));
        System.out.println("PASS "+checks+" PDF grid and XLSX safety checks");
    }
    private static PdfWordGeometry.Page read(String path)throws Exception{
        try(BufferedReader reader=Files.newBufferedReader(Paths.get(path),StandardCharsets.UTF_8)){
            String[] head=reader.readLine().split("\t",-1);
            List<PdfWordGeometry.Word> words=new ArrayList<>();List<PdfWordGeometry.Rule> rules=new ArrayList<>();
            String line;
            while((line=reader.readLine())!=null){
                String[] f=line.split("\t",-1);
                double a=Double.parseDouble(f[1]),b=Double.parseDouble(f[2]),c=Double.parseDouble(f[3]),d=Double.parseDouble(f[4]);
                if(f[0].equals("r"))rules.add(new PdfWordGeometry.Rule(a,b,c,d));
                else if(f[0].equals("w"))words.add(new PdfWordGeometry.Word(new String(Base64.getDecoder().decode(f[5]),StandardCharsets.UTF_8),a,b,c,d));
                else throw new AssertionError("malformed geometry fixture");
            }
            return new PdfWordGeometry.Page(Double.parseDouble(head[0]),Double.parseDouble(head[1]),words,rules);
        }
    }
    private static PdfWordGeometry.Page page(List<PdfWordGeometry.Word> w,List<PdfWordGeometry.Rule> r)throws IOException{
        return new PdfWordGeometry.Page(200,200,w,r);
    }
    private static PdfWordGeometry.Word w(String value,int x,int y){return new PdfWordGeometry.Word(value,x,y,x+24,y+10);}
    private static PdfWordGeometry.Rule h(double at){return new PdfWordGeometry.Rule(10,at,160,at);}
    private static PdfWordGeometry.Rule v(double at){return new PdfWordGeometry.Rule(at,10,at,95);}
    private static void reject(Task call)throws Exception{
        try{call.run();}catch(IOException expected){checks++;return;}throw new AssertionError("ambiguous geometry/encoding accepted");
    }
    private static void check(boolean yes,String what){if(!yes)throw new AssertionError(what);checks++;}
    private interface Task {void run()throws Exception;}
}
