package dev.fastsearch.android;

import dev.fastsearch.core.StudyText;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Passively reads a bounded, already-decompressed Anki v18 Basic database. */
final class AnkiModernBasicText {
    private static final int MAX_DB=16*1024*1024, MAX_CELL=256*1024, MAX_PROTO=32*1024, MAX_DEPTH=12;
    private static final byte[] MAGIC="SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    private static final Set<String> TABLES=new HashSet<>(Arrays.asList(
            "col","notes","cards","revlog","graves","notetypes","fields","templates","decks","deck_config",
            "config","tags","sqlite_stat1","sqlite_stat4"));
    private final byte[] data;
    private final int pageSize,pages;
    private final BitSet visited,reserved;
    int indexBranches,overflowPages;
    private AnkiModernBasicText(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length<512||bytes.length>MAX_DB)throw bad("database size");
        for(int i=0;i<MAGIC.length;i++)if(bytes[i]!=MAGIC[i])throw bad("database header");
        data=bytes;
        int p=u16(16);pageSize=p==1?65536:p;
        // The hash-pinned official modern export has WAL-mode bits despite being a
        // complete standalone SQLite snapshot. No sidecar is permitted by the host envelope.
        if(pageSize<512||pageSize>65536||(pageSize&(pageSize-1))!=0||bytes.length%pageSize!=0
                ||(at(18)!=1&&at(18)!=2)||at(19)!=at(18)||at(20)!=0||at(21)!=64||at(22)!=32||at(23)!=32
                ||integer(24)!=integer(92)||integer(44)!=4||integer(56)!=1)throw bad("unsupported SQLite layout");
        for(int i=72;i<92;i++)if(at(i)!=0)throw bad("reserved SQLite header bytes");
        pages=bytes.length/pageSize;
        if(integer(28)!=pages)throw bad("page total");
        visited=new BitSet(pages+1);reserved=new BitSet(pages+1);reserved.set(1);
    }
    private interface Record {void accept(long rowId,List<Object> values)throws IOException;}
    private void walk(int root,boolean index,Record rows)throws IOException{
        long[] previous={0};
        tree(root,root,index,0,rows,previous,new int[]{0});
    }
    private void tree(int page,int root,boolean index,int depth,Record rows,long[] previous,int[] count)throws IOException{
        cancelled();
        if(depth>MAX_DEPTH)throw bad("tree depth");
        int base=follow(page,root), end=base+pageSize, head=base+(page==1?100:0);
        int type=at(head);
        boolean branch=type==(index?2:5);
        if(!branch&&type!=(index?10:13))throw bad("incorrect B-tree page type");
        int n=u16(head+3), ptr=head+(branch?12:8), floor=ptr+2*n, start=u16(head+5);
        if(start==0&&pageSize==65536)start=65536;
        if(floor>end||start<floor-base||start>pageSize||branch&&n<1)throw bad("cell table bounds");
        int[] cells=new int[n];
        for(int i=0;i<n;i++){
            cells[i]=base+u16(ptr+2*i);
            if(cells[i]<base+start||cells[i]>=end)throw bad("invalid cell address");
        }
        int[] ordered=cells.clone();Arrays.sort(ordered);
        for(int i=1;i<n;i++)if(ordered[i]==ordered[i-1])throw bad("shared cell address");
        if(branch&&index)indexBranches++;
        for(int offset:cells){
            cancelled();
            int position=Arrays.binarySearch(ordered,offset);
            int limit=position+1<n?ordered[position+1]:end;
            ByteAt cell=new ByteAt(offset);
            if(branch){
                if(cell.where>limit-5)throw bad("branch bounds");
                int child=integer(cell.where);cell.where+=4;
                if(index)tree(child,root,true,depth+1,rows,previous,count);
                else{
                    long divider=sqliteVarint(data,cell,limit);
                    if(divider<=previous[0])throw bad("nonmonotonic table divider");
                    tree(child,root,false,depth+1,rows,previous,count);
                    if(previous[0]>divider)throw bad("table branch key outside divider");
                    previous[0]=divider;
                    continue;
                }
            }
            long length=sqliteVarint(data,cell,limit);
            long id=index?0:sqliteVarint(data,cell,limit);
            if(length<1||length>MAX_CELL||++count[0]>StudyText.MAX_ROWS||!index&&id<=previous[0])
                throw bad("row count, length or key");
            if(!index)previous[0]=id;
            rows.accept(id,decode(payload((int)length,cell.where,limit,index,root)));
        }
        if(branch)tree(integer(head+8),root,index,depth+1,rows,previous,count);
    }
    private int follow(int page,int root)throws IOException{
        if(page<1||page>pages||visited.get(page)||page!=root&&reserved.get(page))throw bad("shared, reserved or invalid page");
        visited.set(page);return (page-1)*pageSize;
    }
    private byte[] payload(int size,int offset,int end,boolean index,int root)throws IOException{
        int max=index?((pageSize-12)*64/255)-23:pageSize-35;
        int min=((pageSize-12)*32/255)-23;
        int local=size;
        if(size>max){int candidate=min+(size-min)%(pageSize-4);local=candidate<=max?candidate:min;}
        if(offset>end-local||local<size&&offset+local>end-4)throw bad("cell/overflow pointer exceeds cell");
        byte[] record=new byte[size];
        System.arraycopy(data,offset,record,0,local);
        if(local==size)return record;
        int next=integer(offset+local),pending=local;
        while(pending<size){
            cancelled();overflowPages++;
            int page=follow(next,root);next=integer(page);
            int wrote=Math.min(size-pending,pageSize-4);
            System.arraycopy(data,page+4,record,pending,wrote);pending+=wrote;
        }
        if(next!=0)throw bad("extra overflow chain");
        return record;
    }

    private List<StudyText.Card> readCards()throws IOException{
        Map<String,Integer> roots=new HashMap<>();
        Set<String> names=new HashSet<>();
        walk(1,false,(id,row)->{
            if(row.size()!=5)throw bad("schema row size");
            String entity=text(row,0),name=text(row,1),table=text(row,2);
            long page=number(row,3);
            if(!TABLES.contains(table)||!names.add(name)||page<=1||page>pages||reserved.get((int)page))throw bad("unrecognized schema root");
            if(entity.equals("table")&&table.equals(name)&&shape(table,text(row,4)))roots.put(name,(int)page);
            else if(!entity.equals("index")||!name.matches("(?:ix_|idx_|sqlite_autoindex_)[a-z0-9_]{1,72}"))throw bad("unsupported schema object");
            reserved.set((int)page);
        });
        for(int p=reserved.nextSetBit(2);p>=0;p=reserved.nextSetBit(p+1))
            if(visited.get(p))throw bad("schema overlaps another root");
        for(String required:new String[]{"col","notes","cards","notetypes","fields","templates","decks","revlog"})
            if(!roots.containsKey(required))throw bad("missing "+required);
        final int[] collections={0};
        walk(roots.get("col"),false,(id,row)->{
            if(++collections[0]!=1||id!=1||row.size()!=13||row.get(0)!=null||number(row,4)!=18)
                throw bad("expected schema 18");
        });
        if(collections[0]!=1)throw bad("missing collection");

        Map<Long,Model> models=new HashMap<>();
        walk(roots.get("notetypes"),false,(id,row)->{
            if(row.size()!=5||row.get(0)!=null||models.size()>=128)throw bad("notetype bounds");
            byte[] binary=blob(row,4);
            Map<Integer,Object> model=proto(binary,"nnTnTTnMnn");
            if(value(model,1)!=0||value(model,2)!=0||value(model,9)!=0&&value(model,9)!=1)throw bad("not a normal Basic notetype");
            if(model.containsKey(255))throw bad("unrecognized notetype metadata");
            models.put(id,new Model());
        });
        walkModelIndex(roots.get("fields"),(row,ntid,ord)->{
            if(row.size()!=4)throw bad("field row size");
            Model model=models.get(ntid);
            // Official export leaves normalized rows of unexported default notetypes.
            // Their uninterpreted payloads cannot supply a model or cards.
            if(model==null)return;
            if(ord>1||ord!=model.fields++||!(ord==0?"Front":"Back").equals(text(row,2)))
                throw bad("expected ordered Front and Back");
            if(proto(blob(row,3),"nnTnTnnnnnn").containsKey(255))throw bad("unrecognized field metadata");
        });
        walkModelIndex(roots.get("templates"),(row,ntid,ord)->{
            if(row.size()!=6)throw bad("template row size");
            Model model=models.get(ntid);
            if(model==null)return;
            if(ord!=0||model.templates++!=0)throw bad("multiple templates");
            Map<Integer,Object> t=proto(blob(row,5),"TTTTnTnn");
            String q=string(t,1).trim(),a=string(t,2).replaceAll("[ \t\r\n]","");
            if(!q.equals("{{Front}}")||!(a.equals("{{FrontSide}}<hrid=answer>{{Back}}")||a.equals("{{FrontSide}}<hrid=\"answer\">{{Back}}"))
                    ||!string(t,3).isEmpty()||!string(t,4).isEmpty()||value(t,5)!=0||t.containsKey(255))
                throw bad("unsupported template layout");
        });
        for(Model model:models.values())if(model.fields!=2||model.templates!=1)throw bad("incomplete Basic notetype");
        Map<Long,StudyText.Card> notes=new LinkedHashMap<>();
        int[] textBytes={0};
        walk(roots.get("notes"),false,(id,row)->{
            if(row.size()!=11||row.get(0)!=null||!models.containsKey(number(row,2)))throw bad("invalid note");
            String f=text(row,6);int cut=f.indexOf(31);
            if(cut<1||cut!=f.lastIndexOf(31))throw bad("expected exactly two text sides");
            String front=f.substring(0,cut),back=f.substring(cut+1);
            if(!plain(front)||!plain(back))throw bad("non-plain text");
            StudyText.Card card=new StudyText.Card(front,back);
            textBytes[0]+=front.getBytes(StandardCharsets.UTF_8).length+back.getBytes(StandardCharsets.UTF_8).length;
            if(textBytes[0]>StudyText.MAX_BYTES)throw bad("aggregate text budget");
            notes.put(id,card);
        });
        Set<Long> seen=new HashSet<>();
        long[] sourceDeck={0};
        walk(roots.get("cards"),false,(id,row)->{
            if(row.size()!=18||row.get(0)!=null||number(row,3)!=0)throw bad("only single Basic cards");
            long key=number(row,1),deck=number(row,2);
            if(!notes.containsKey(key)||!seen.add(key)||deck<1||sourceDeck[0]!=0&&sourceDeck[0]!=deck)
                throw bad("unlinked, duplicate, or multiple-deck card");
            sourceDeck[0]=deck;
        });
        if(notes.isEmpty()||seen.size()!=notes.size())throw bad("unpaired notes/cards");
        final int[] knownDeck={0};
        walk(roots.get("decks"),false,(id,row)->{
            if(row.size()!=6||row.get(0)!=null)throw bad("invalid deck");
            if(id==sourceDeck[0])knownDeck[0]++;
        });
        if(knownDeck[0]!=1)throw bad("missing deck");
        return Collections.unmodifiableList(new ArrayList<>(notes.values()));
    }
    private static final class Model {int fields,templates;}
    private interface ModelRecord{void accept(List<Object> row,long ntid,long ordinal)throws IOException;}
    private void walkModelIndex(int page,ModelRecord record)throws IOException{
        long[] previous={0,-1};
        walk(page,true,(unused,row)->{
            if(row.size()<2)throw bad("incomplete composite key");
            long key=number(row,0),ord=number(row,1);
            if(key<1||ord<0||key<previous[0]||key==previous[0]&&ord<=previous[1])throw bad("duplicate or nonmonotonic composite key");
            previous[0]=key;previous[1]=ord;
            record.accept(row,key,ord);
        });
    }

    /** Known fields only; no dynamic classes, reflection, nested evaluation, or template execution. */
    private static Map<Integer,Object> proto(byte[] b,String schema)throws IOException{
        if(b.length>MAX_PROTO)throw bad("protobuf field budget");
        Map<Integer,Object> found=new HashMap<>();
        ByteAt c=new ByteAt(0);int fields=0;
        while(c.where<b.length){
            if(++fields>64)throw bad("protobuf field count");
            long key=protobufVarint(b,c);
            if(key<=0||key>2042)throw bad("protobuf tag");
            int num=(int)(key>>>3),wire=(int)(key&7);
            if(num==0||num>schema.length()&&num!=255)throw bad("unexpected protobuf field");
            char expected=num==255?'b':schema.charAt(num-1);
            boolean repeat=expected=='M';
            if(!repeat&&found.containsKey(num))throw bad("duplicate protobuf field");
            if(expected=='n'){
                if(wire!=0)throw bad("protobuf wire mismatch");
                found.put(num,protobufVarint(b,c));
            }else{
                if(wire!=2)throw bad("protobuf wire mismatch");
                long length=protobufVarint(b,c);
                if(length<0||length>b.length-c.where||expected=='T'&&length>8192)throw bad("protobuf length");
                int n=(int)length;
                if(expected=='T')found.put(num,utf8(b,c.where,n));
                else if(expected=='b')found.put(num,n>0);
                c.where+=n;
            }
        }
        return found;
    }
    private static long protobufVarint(byte[] b,ByteAt p)throws IOException{
        long value=0;
        for(int i=0;i<10;i++){
            if(p.where>=b.length)throw bad("truncated protobuf varint");
            int step=b[p.where++]&255;
            if(i==9&&step>1)throw bad("protobuf varint overflow");
            value|=(step&127L)<<(7*i);
            if(step<128){
                if(i>0&&step==0)throw bad("noncanonical protobuf varint");
                return value;
            }
        }
        throw bad("protobuf varint overflow");
    }
    private static long value(Map<Integer,Object> map,int key){Object v=map.get(key);return v instanceof Long?(Long)v:0;}
    private static String string(Map<Integer,Object> map,int key){Object v=map.get(key);return v instanceof String?(String)v:"";}
    private static List<Object> decode(byte[] b)throws IOException{
        ByteAt offsets=new ByteAt(0);
        long header=sqliteVarint(b,offsets,b.length);
        if(header<offsets.where||header>b.length)throw bad("record header size");
        int body=(int)header;
        List<Object> row=new ArrayList<>();
        while(offsets.where<header){
            if(row.size()>=24)throw bad("record column budget");
            long serial=sqliteVarint(b,offsets,(int)header);
            if(serial==0){row.add(null);continue;}
            if(serial>=1&&serial<=6){
                int n=(int)(serial<=4?serial:serial==5?6:8);
                if(body>b.length-n)throw bad("integer cell overflow");
                long num=b[body++]; // sign extend
                for(int i=1;i<n;i++)num=(num<<8)|(b[body++]&255L);
                row.add(num);continue;
            }
            if(serial==8||serial==9){row.add(serial-8);continue;}
            if(serial<12||serial>2L*b.length+13)throw bad("unsupported or unbounded serial type");
            int n=(int)((serial-12)/2);
            if(body>b.length-n)throw bad("text/blob cell overflow");
            row.add((serial&1)==1?utf8(b,body,n):Arrays.copyOfRange(b,body,body+n));
            body+=n;
        }
        if(body!=b.length)throw bad("unconsumed cell bytes");
        return row;
    }
    private static String utf8(byte[] b,int offset,int size)throws IOException{
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b,offset,size)).toString();
    }
    private static final class ByteAt{int where;ByteAt(int where){this.where=where;}}
    private static long sqliteVarint(byte[] bytes,ByteAt p,int end)throws IOException{
        long value=0;
        for(int i=0;i<9;i++){
            if(p.where>=end)throw bad("truncated SQLite varint");
            int next=bytes[p.where++]&255;
            if(i==8)return (value<<8)|next;
            value=(value<<7)|(next&127);
            if(next<128)return value;
        }
        throw bad("SQLite varint overflow");
    }
    private int at(int offset){return data[offset]&255;}
    private int u16(int offset){return (at(offset)<<8)|at(offset+1);}
    private int integer(int offset){return (u16(offset)<<16)|u16(offset+2);}
    private static long number(List<Object> row,int i)throws IOException{
        if(!(row.get(i) instanceof Long))throw bad("expected integer cell");return (Long)row.get(i);
    }
    private static byte[] blob(List<Object> row,int i)throws IOException{
        if(!(row.get(i) instanceof byte[]))throw bad("expected protobuf bytes");return (byte[])row.get(i);
    }
    private static String text(List<Object> row,int i)throws IOException{
        if(!(row.get(i) instanceof String))throw bad("expected text cell");return (String)row.get(i);
    }
    private static boolean plain(String value){
        String lower=value.toLowerCase(Locale.ROOT);
        return !lower.contains("[sound:")&&!lower.contains("[latex]")&&!lower.contains("[$")
                &&!lower.contains("{{")&&!lower.contains("}}")&&!lower.contains("&")
                &&!lower.contains("<")&&!lower.contains(">")&&!lower.contains("\\(")&&!lower.contains("\\[");
    }
    private static String compact(String sql){
        return sql.toLowerCase(Locale.ROOT).replaceAll("--[^\r\n]*","").replaceAll("[ \t\r\n]","");
    }
    private static boolean shape(String table,String schema){
        String expected;
        switch(table){
            case "col":expected="id# crt mod scm ver dty usn ls conf$ models$ decks$ dconf$ tags$";break;
            case "notes":expected="id# guid$ mid mod usn tags$ flds$ sfld csum flags data$";break;
            case "cards":expected="id# nid did ord mod usn type queue due ivl factor reps lapses left odue odid flags data$";break;
            case "notetypes":return compact(schema).equals("createtablenotetypes(idintegernotnullprimarykey,nametextnotnullcollateunicase,mtime_secsintegernotnull,usnintegernotnull,configblobnotnull)");
            case "fields":return compact(schema).equals("createtablefields(ntidintegernotnull,ordintegernotnull,nametextnotnullcollateunicase,configblobnotnull,primarykey(ntid,ord))withoutrowid");
            case "templates":return compact(schema).equals("createtabletemplates(ntidintegernotnull,ordintegernotnull,nametextnotnullcollateunicase,mtime_secsintegernotnull,usnintegernotnull,configblobnotnull,primarykey(ntid,ord))withoutrowid");
            case "decks":return compact(schema).equals("createtabledecks(idintegerprimarykeynotnull,nametextnotnullcollateunicase,mtime_secsintegernotnull,usnintegernotnull,commonblobnotnull,kindblobnotnull)");
            default:return true; // Recognized, unused tables are not interpreted; their roots stay protected.
        }
        StringBuilder shape=new StringBuilder("createtable").append(table).append('(');
        for(String column:expected.split(" ")){
            if(shape.charAt(shape.length()-1)!='(')shape.append(',');
            if(column.endsWith("#"))shape.append(column,0,column.length()-1).append("integerprimarykey");
            else if(column.endsWith("$"))shape.append(column,0,column.length()-1).append("textnotnull");
            else shape.append(column).append("integernotnull");
        }
        return shape.append(')').toString().equals(compact(schema));
    }
    private static void cancelled()throws IOException{
        if(Thread.currentThread().isInterrupted())throw bad("canceled");
    }
    private static IOException bad(String reason){return new IOException("This modern Anki package uses an unsupported Basic deck layout: "+reason);}
    static List<StudyText.Card> read(byte[] source)throws IOException{return new AnkiModernBasicText(source).readCards();}
    static int[] stats(byte[] source)throws IOException{
        AnkiModernBasicText once=new AnkiModernBasicText(source);int rows=once.readCards().size();
        return new int[]{rows,once.indexBranches,once.overflowPages};
    }
}
