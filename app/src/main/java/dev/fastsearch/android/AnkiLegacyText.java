package dev.fastsearch.android;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import dev.fastsearch.core.StudyText;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Passive bounded reader of the legacy schema-11 plain Basic subset. Never opens SQLite. */
final class AnkiLegacyText {
    private static final int MAX_CELL=256*1024, MAX_DEPTH=12;
    private final byte[] data;
    private final int pageSize,pages;
    private final BitSet followed;

    // Called only after the envelope and SQLite header have both been verified.
    static List<StudyText.Card> read(byte[] data,int pageSize)throws IOException{
        return new AnkiLegacyText(data,pageSize).readCards();
    }
    private AnkiLegacyText(byte[] bytes,int page)throws IOException{
        data=bytes;pageSize=page;pages=bytes.length/page;
        if(u8(20)!=0||i32(44)!=4||i32(56)!=1)throw bad();
        followed=new BitSet(pages+1);
    }

    private interface Rows{void accept(long id,List<Object> columns)throws IOException;}
    private void table(int number,int depth,Rows rows,long[] last,int[] count)throws IOException{
        PreviewText.cancelled();
        if(depth>MAX_DEPTH)throw bad();
        int base=follow(number), end=base+pageSize;
        int head=base+(number==1?100:0), type=u8(head);
        if(type!=5&&type!=13)throw bad();
        int n=u16(head+3), ptr=head+(type==5?12:8), free=ptr+n*2;
        int cellStart=u16(head+5);
        if(cellStart==0&&pageSize==65536)cellStart=65536;
        if(free>end||cellStart<free-base||cellStart>pageSize)throw bad();
        int earliest=base+cellStart;
        int[] offsets=new int[n];
        for(int i=0;i<n;i++){
            int cell=base+u16(ptr+2*i);
            if(cell<earliest||cell>=end)throw bad();
            offsets[i]=cell;
        }
        int[] physical=offsets.clone();
        java.util.Arrays.sort(physical);
        for(int i=1;i<n;i++)if(physical[i]==physical[i-1])throw bad();
        for(int i=0;i<n;i++){
            int cell=offsets[i];
            int index=java.util.Arrays.binarySearch(physical,cell);
            int limit=index+1<n?physical[index+1]:end;
            if(type==5){
                if(cell>limit-5)throw bad();
                IntAt divider=new IntAt(cell+4);
                long key=vint(data,divider,limit);
                if(key<=last[0])throw bad();
                table(i32(cell),depth+1,rows,last,count);
                if(last[0]>key)throw bad();
                last[0]=key;
            }else{
                IntAt offset=new IntAt(cell);
                long bytes=vint(data,offset,limit),rowid=vint(data,offset,limit);
                if(bytes<1||bytes>MAX_CELL||rowid<=last[0]||++count[0]>StudyText.MAX_ROWS)throw bad();
                last[0]=rowid;
                rows.accept(rowid,decode(payload((int)bytes,offset.p,limit)));
            }
        }
        if(type==5)table(i32(head+8),depth+1,rows,last,count);
    }
    private int follow(int number)throws IOException{
        if(number<1||number>pages||followed.get(number))throw bad();
        followed.set(number);
        return (number-1)*pageSize;
    }
    private byte[] payload(int length,int offset,int end)throws IOException{
        int x=pageSize-35,m=((pageSize-12)*32/255)-23;
        int local=length;
        if(length>x){int k=m+((length-m)%(pageSize-4));local=k<=x?k:m;}
        if(offset>end-local||(local<length&&offset+local>end-4))throw bad();
        byte[] out=new byte[length];
        System.arraycopy(data,offset,out,0,local);
        if(local==length)return out;
        int next=i32(offset+local),done=local;
        while(done<length){
            PreviewText.cancelled();
            int page=follow(next);next=i32(page);
            int n=Math.min(length-done,pageSize-4);
            System.arraycopy(data,page+4,out,done,n);done+=n;
        }
        if(next!=0)throw bad();
        return out;
    }
    private static List<Object> decode(byte[] b)throws IOException{
        IntAt at=new IntAt(0);
        long header=vint(b,at,b.length);
        if(header<at.p||header>b.length)throw bad();
        int body=(int)header;
        List<Object> fields=new ArrayList<>();
        while(at.p<header){
            if(fields.size()>=24)throw bad();
            long t=vint(b,at,(int)header);
            if(t==0){fields.add(null);continue;}
            if(t>=1&&t<=6){
                int n=(int)(t<=4?t:t==5?6:8);
                if(body>b.length-n)throw bad();
                long value=b[body++]; // sign-extend the leading byte
                for(int i=1;i<n;i++)value=(value<<8)|(b[body++]&255L);
                fields.add(value);continue;
            }
            if(t==8||t==9){fields.add(t-8);continue;}
            if(t<13||(t&1)==0||t>2L*b.length+13)throw bad(); // deliberately reject blobs and reals
            int n=(int)((t-13)/2);
            if(body>b.length-n)throw bad();
            fields.add(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b,body,n)).toString());
            body+=n;
        }
        if(body!=b.length)throw bad();
        return fields;
    }
    private static final class IntAt{int p;IntAt(int at){p=at;}}
    private static long vint(byte[] b,IntAt pos,int limit)throws IOException{
        long value=0;
        for(int i=0;i<9;i++){
            if(pos.p>=limit)throw bad();
            int next=b[pos.p++]&255;
            if(i==8)return (value<<8)|next;
            value=(value<<7)|(next&127);
            if(next<128)return value;
        }
        throw bad();
    }
    private int u8(int p){return data[p]&255;}
    private int u16(int p){return (u8(p)<<8)|u8(p+1);}
    private int i32(int p){return (u16(p)<<16)|u16(p+2);}
    private static long integer(List<Object> row,int i)throws IOException{
        if(!(row.get(i) instanceof Long))throw bad();return (Long)row.get(i);
    }
    private static String text(List<Object> row,int i)throws IOException{
        if(!(row.get(i) instanceof String))throw bad();return (String)row.get(i);
    }
    private void walk(int root,Rows rows)throws IOException{table(root,0,rows,new long[]{0},new int[]{0});}
    private static IOException bad(){return new IOException(
            "Only compatible Anki decks with plain Basic front/back cards are supported. No cards were imported.");}
    private List<StudyText.Card> readCards()throws IOException{
        Map<String,Integer> roots=new HashMap<>();
        Set<Integer> schemaPages=new HashSet<>();
        Set<String> names=new HashSet<>();
        walk(1,(id,row)->{
            if(row.size()!=5)throw bad();
            String kind=text(row,0),name=text(row,1),table=text(row,2);
            long root=integer(row,3);
            if(root<=1||root>pages||followed.get((int)root)||!schemaPages.add((int)root)||!names.add(name))throw bad();
            if("index".equals(kind)&&allowedIndex(name,table,text(row,4)))return;
            if(!"table".equals(kind)||!name.equals(table)||!knownShape(name,text(row,4)))throw bad();
            if(roots.put(name,(int)root)!=null)throw bad();
        });
        if(!roots.keySet().containsAll(java.util.Arrays.asList("col","notes","cards","revlog","graves")))throw bad();
        Set<Long> basicModels=new HashSet<>();
        long[] collectionRows={0};
        walk(roots.get("col"),(id,row)->{
            if(++collectionRows[0]!=1||id!=1||row.size()!=13||row.get(0)!=null||integer(row,4)!=11)throw bad();
            Object decoded;
            try{decoded=SubdlJson.read(text(row,9));}catch(IOException invalid){throw bad();}
            for(Map.Entry<?,?> model:object(decoded).entrySet()){
                Map<?,?> shape=object(model.getValue());
                if(isBasic(shape)&&String.valueOf(shape.get("id")).equals(model.getKey()))
                    basicModels.add((Long)shape.get("id"));
            }
        });
        if(collectionRows[0]!=1||basicModels.isEmpty())throw bad();
        Map<Long,StudyText.Card> notes=new LinkedHashMap<>();
        int[] total={0};
        walk(roots.get("notes"),(id,row)->{
            if(row.size()!=11||row.get(0)!=null||!basicModels.contains(integer(row,2)))throw bad();
            String fields=text(row,6);
            int cut=fields.indexOf(31);
            if(cut<1||cut!=fields.lastIndexOf(31))throw bad();
            String front=fields.substring(0,cut),back=fields.substring(cut+1);
            // Do not silently render or strip Anki HTML, media references, math or cloze syntax.
            if(!plain(front)||!plain(back))throw bad();
            StudyText.Card card=new StudyText.Card(front,back);
            total[0]+=front.getBytes(StandardCharsets.UTF_8).length+back.getBytes(StandardCharsets.UTF_8).length;
            if(total[0]>StudyText.MAX_BYTES)throw bad();
            notes.put(id,card);
        });
        Set<Long> used=new HashSet<>();
        Set<Long> decks=new HashSet<>();
        walk(roots.get("cards"),(id,row)->{
            if(row.size()!=18||row.get(0)!=null||integer(row,3)!=0)throw bad();
            long note=integer(row,1),deck=integer(row,2);
            if(deck<=0||!notes.containsKey(note)||!used.add(note))throw bad();
            decks.add(deck);
            if(decks.size()!=1)throw bad();
        });
        if(notes.isEmpty()||used.size()!=notes.size())throw bad();
        return Collections.unmodifiableList(new ArrayList<>(notes.values()));
    }
    private static boolean plain(String value){
        String lower=value.toLowerCase(java.util.Locale.ROOT);
        return !lower.contains("[sound:")&&!lower.contains("[latex]")&&!lower.contains("[$")
                &&!lower.contains("{{")&&!lower.contains("}}")&&!lower.contains("&")
                &&!lower.contains("<")&&!lower.contains(">")&&!lower.contains("\\(")&&!lower.contains("\\[");
    }
    private static boolean isBasic(Map<?,?> model)throws IOException{
        if(!(model.get("id") instanceof Long)||!Long.valueOf(0).equals(model.get("type")))return false;
        List<?> fields=array(model.get("flds")),forms=array(model.get("tmpls"));
        if(fields.size()!=2||forms.size()!=1)return false;
        Map<?,?> front=object(fields.get(0)),back=object(fields.get(1)),form=object(forms.get(0));
        Object reverse=form.get("bqfmt"),reverseBack=form.get("bafmt");
        if(reverse!=null&&!"".equals(reverse)||reverseBack!=null&&!"".equals(reverseBack))return false;
        Object question=form.get("qfmt"),answer=form.get("afmt");
        if(!(question instanceof String)||!(answer instanceof String))return false;
        String a=((String)answer).replaceAll("[ \t\r\n]","");
        return "Front".equals(front.get("name"))&&Long.valueOf(0).equals(front.get("ord"))
                &&"Back".equals(back.get("name"))&&Long.valueOf(1).equals(back.get("ord"))
                &&Long.valueOf(0).equals(form.get("ord"))&&"{{Front}}".equals(((String)question).trim())
                &&(a.equals("{{FrontSide}}<hrid=answer>{{Back}}")||a.equals("{{FrontSide}}<hrid=\"answer\">{{Back}}"));
    }
    private static Map<?,?> object(Object value)throws IOException{
        if(!(value instanceof Map))throw bad();return (Map<?,?>)value;
    }
    private static List<?> array(Object value)throws IOException{
        if(!(value instanceof List))throw bad();return (List<?>)value;
    }
    private static boolean allowedIndex(String name,String table,String sql){
        String columns;
        switch(name){
            case "ix_notes_usn":
            case "ix_cards_usn":
            case "ix_revlog_usn": columns="usn";break;
            case "ix_cards_nid": columns="nid";break;
            case "ix_cards_sched": columns="did,queue,due";break;
            case "ix_revlog_cid": columns="cid";break;
            case "ix_notes_csum": columns="csum";break;
            default:return false;
        }
        return name.startsWith("ix_"+table+"_")&&compact(sql).equals("createindex"+name+"on"+table+"("+columns+")");
    }
    private static String compact(String sql){return sql.toLowerCase(java.util.Locale.ROOT)
            .replaceAll("--[^\r\n]*","").replaceAll("[ \t\r\n]","");}
    private static boolean knownShape(String table,String sql){
        String fields;
        if("sqlite_stat1".equals(table))return compact(sql).equals("createtablesqlite_stat1(tbl,idx,stat)");
        if("sqlite_stat4".equals(table))return compact(sql).equals("createtablesqlite_stat4(tbl,idx,neq,nlt,ndlt,sample)");
        switch(table){
            case "col": fields="id# crt mod scm ver dty usn ls conf$ models$ decks$ dconf$ tags$";break;
            case "notes": fields="id# guid$ mid mod usn tags$ flds$ sfld csum flags data$";break;
            case "cards": fields="id# nid did ord mod usn type queue due ivl factor reps lapses left odue odid flags data$";break;
            case "revlog": fields="id# cid usn ease ivl lastivl factor time type";break;
            case "graves": fields="usn oid type";break;
            default:return false;
        }
        StringBuilder expected=new StringBuilder("createtable").append(table).append('(');
        for(String field:fields.split(" ")){
            if(expected.charAt(expected.length()-1)!='(')expected.append(',');
            if(field.endsWith("#"))expected.append(field,0,field.length()-1).append("integerprimarykey");
            else if(field.endsWith("$"))expected.append(field,0,field.length()-1).append("textnotnull");
            else expected.append(field).append("integernotnull");
        }
        return expected.append(')').toString().equals(compact(sql));
    }
}
