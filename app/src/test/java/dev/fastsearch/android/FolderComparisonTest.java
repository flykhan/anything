package dev.fastsearch.android;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Synthetic in-memory tree exercises the exact traversal and bounded comparison engine. */
public final class FolderComparisonTest {
    private static int assertions;
    private static int openedFiles,openedFolders;
    private static final class Node implements FolderComparison.Dir {
        final Map<String,Node> kids=new LinkedHashMap<>();
        final FolderComparison.Type type;
        final byte[] data;
        boolean mutation,failRead;
        Runnable afterRead;
        int limitPerRead=Integer.MAX_VALUE;
        Node(FolderComparison.Type type,byte[] data){this.type=type;this.data=data;}
        Node put(String name,Node node){kids.put(name,node);return this;}
        @Override public void visit(FolderComparison.Visitor v)throws IOException{
            for(Map.Entry<String,Node> row:kids.entrySet()){
                Node n=row.getValue();v.add(new FolderComparison.Entry(row.getKey(),n.type,n.data.length,row.getKey()));
            }
        }
        @Override public FolderComparison.Dir descend(FolderComparison.Entry row)throws IOException{
            openedFolders++;
            if(row.type!=FolderComparison.Type.FOLDER)throw new AssertionError("followed excluded directory");
            return kids.get(row.name);
        }
        @Override public FolderComparison.Data open(FolderComparison.Entry row)throws IOException{
            openedFiles++;
            if(row.type!=FolderComparison.Type.FILE)throw new AssertionError("opened excluded content");
            Node n=kids.get(row.name);
            return new FolderComparison.Data(){
                int at;
                @Override public int read(byte[] out,int offset,int length)throws IOException{
                    if(n.failRead)return -1;
                    if(n.afterRead!=null)n.afterRead.run();
                    int step=Math.min(n.limitPerRead,Math.min(length,n.data.length-at));
                    System.arraycopy(n.data,at,out,offset,step);at+=step;return step;
                }
                @Override public void verify()throws IOException{
                    if(n.mutation)throw new FolderComparison.Refused(FolderComparison.Reason.CHANGED);
                }
                @Override public void close(){}
            };
        }
        @Override public void verify()throws IOException{
            if(mutation)throw new FolderComparison.Refused(FolderComparison.Reason.CHANGED);
        }
        @Override public void verify(FolderComparison.Entry row)throws IOException{}
        @Override public void close(){}
    }
    private static Node dir(){return new Node(FolderComparison.Type.FOLDER,new byte[0]);}
    private static Node file(int... values){
        byte[] bytes=new byte[values.length];for(int i=0;i<values.length;i++)bytes[i]=(byte)values[i];
        return new Node(FolderComparison.Type.FILE,bytes);
    }
    private static Node excluded(){return new Node(FolderComparison.Type.EXCLUDED,new byte[0]);}

    public static void main(String[] args)throws Exception{
        comparePaths();changes();binaryAndLimits(); cancellationAndMutation();
        System.out.println("PASS "+assertions+" folder-comparison assertions");
    }

    private static void comparePaths(){
        Iterable<String> roots=Arrays.asList("/storage/emulated/0","/storage/1E3D-AB09");
        check(FolderComparison.allowed("/storage/emulated/0/Download",roots),"primary subfolder");
        check(FolderComparison.allowed("/storage/1E3D-AB09/pictures",roots),"removable subfolder");
        check(!FolderComparison.allowed("/storage/emulated/0",roots),"whole public volume refused");
        check(!FolderComparison.allowed("/storage/1E3D-AB09",roots),"whole removable volume refused");
        check(!FolderComparison.allowed("/storage/emulated/01/folder",roots),"reject prefix collision");
        check(!FolderComparison.allowed("/storage/emulated/0/notes/../stray",roots),"reject aliased segments");
        check(!FolderComparison.allowed("/storage/emulated/0/Android/data",roots),"Android-private tree refused");
        check(!FolderComparison.allowed("/data/media/0/Download",roots),"root-only alias refused");
        check(!FolderComparison.allowed("content://cloud/document/1",roots),"cloud URI refused");
        check(!FolderComparison.allowed("/storage/emulated/0//Download",roots),"noncanonical slashes refused");
        check(FolderComparison.overlapping("/storage/x","/storage/x/y"),"parent/child refused");
        check(!FolderComparison.overlapping("/storage/x","/storage/x2/y"),"prefix siblings distinct");
        check(!FolderComparison.safeLeaf("../someone")&&!FolderComparison.safeLeaf(".."),"reject traversal leaf");
        check(FolderComparison.safeLeaf("বাংলা\t.notes"),"literal Unicode and hidden names accepted");
    }

    private static void changes()throws Exception{
        Node left=dir().put("p",dir().put("bytes",file(7,1,0)).put(".dot",file(9,1)))
                .put("remove",dir().put("not traversed",file(7))).put("type",dir())
                .put("zLink",excluded()).put("same",file());
        Node right=dir().put("p",dir().put("bytes",file(7,2,0)).put(".dot",file(9,1)))
                .put("added",dir().put("not traversed",file(7))).put("type",file(1,2))
                .put("zLink",dir().put("must skip both sides",file(7))).put("same",file());
        openedFiles=openedFolders=0;
        FolderComparison.Result result=compare(left,right);
        check(result.added==1&&result.removed==1&&result.changed==2,"complete sorted totals");
        check(result.excluded==1&&result.visited==14,"excluded row counted in work limit");
        check(result.rows.get(0).kind==FolderComparison.Kind.ADDED&&result.rows.get(0).after==FolderComparison.Type.FOLDER,
                "an added subtree is one row");
        check(result.rows.get(1).path.equals("p/bytes")&&result.rows.get(1).kind==FolderComparison.Kind.CONTENT_CHANGED,
                "true byte content change at the matching path");
        check(result.rows.get(2).kind==FolderComparison.Kind.REMOVED&&result.rows.get(2).before==FolderComparison.Type.FOLDER,
                "a removed subtree is one row");
        check(result.rows.get(3).kind==FolderComparison.Kind.TYPE_CHANGED,"exact file/folder type conflict");
        check(openedFolders==2&&openedFiles==6,"never descends unmatched or excluded child trees");
        result=compare(dir().put("FILE",file(1)),dir().put("file",file(1)));
        check(result.added==1&&result.removed==1,"literal case differences are separate paths");
        check(compare(dir(),dir()).differences()==0,"empty folders compare equal");
        check(compare(dir().put("link",excluded()),dir().put("link",excluded())).excluded==2,"skipped entries counted on both sides");
        Node many=dir();
        for(int n=0;n<FolderComparison.MAX_ROWS+8;n++)many.put("x"+n,file());
        result=compare(dir(),many);
        check(result.added==FolderComparison.MAX_ROWS+8&&result.rows.size()==FolderComparison.MAX_ROWS,"display cap never truncates totals");
    }

    private static void binaryAndLimits()throws Exception{
        openedFiles=0;
        check(compare(dir().put("x",file(1)),dir().put("x",file(1,0))).changed==1&&openedFiles==0,"different size no payload opened");
        Node shortRead=file(1,2,3);shortRead.limitPerRead=1;
        check(compare(dir().put("x",shortRead),dir().put("x",file(1,2,3))).changed==0,"partial reads are assembled correctly");
        refusal(FolderComparison.Reason.ENTRIES,()->compare(dir().put("x",excluded()),dir().put("x",file()),1,16,100),"entry cap includes skipped entries");
        refusal(FolderComparison.Reason.DEPTH,()->compare(dir().put("x",dir()),dir().put("x",dir()),10,0,100),"depth cap fails closed");
        check(compare(dir().put("x",dir()),dir(),10,0,100).removed==1,"unmatched folder is never traversed at depth cap");
        refusal(FolderComparison.Reason.BYTES,()->compare(dir().put("x",file(1,2)),dir().put("x",file(1,2)),10,9,3),"content cap counts both sides");
        check(compare(dir().put("x",file(1,2)),dir().put("x",file(1,2)),10,9,4).differences()==0,"exact byte cap accepted");
        refusal(FolderComparison.Reason.CHANGED,()->compare(dir().put("../escape",file()),dir()),"unexpected leaf refused");
        refusal(FolderComparison.Reason.TIME,()->FolderComparison.compare(dir(),dir(),()->false,12,12,12,System.nanoTime()-1),"deadline checked before reading");
    }

    private static void cancellationAndMutation()throws Exception{
        Node changed=file(1);changed.mutation=true;
        refusal(FolderComparison.Reason.CHANGED,()->compare(dir().put("x",changed),dir().put("x",file(1))),"changed opened file yields no result");
        Node eof=file(1);eof.failRead=true;
        refusal(FolderComparison.Reason.CHANGED,()->compare(dir().put("x",eof),dir().put("x",file(1))),"short/invalid content yields no result");
        Node changedDir=dir();changedDir.mutation=true;
        refusal(FolderComparison.Reason.CHANGED,()->compare(changedDir,dir()),"changed directory yields no result");
        boolean[] stop={false};
        Node x=file(1,2,3);x.afterRead=()->stop[0]=true;
        try{
            FolderComparison.compare(dir().put("x",x),dir().put("x",file(1,2,3)),()->stop[0]);
            throw new AssertionError("cancel during content reading");
        }catch(InterruptedIOException canceled){check(true,"cancellation is checked between actual reads");}
        Thread.currentThread().interrupt();
        try{
            FolderComparison.compare(dir(),dir(),()->false);
            throw new AssertionError("thread canceled");
        }catch(InterruptedIOException canceled){check(Thread.currentThread().isInterrupted(),"thread interruption is preserved");}
        finally{Thread.interrupted();}
    }

    private static FolderComparison.Result compare(Node a,Node b)throws IOException{return FolderComparison.compare(a,b,()->false);}
    private static FolderComparison.Result compare(Node a,Node b,int entries,int depth,long bytes)throws IOException{
        return FolderComparison.compare(a,b,()->false,entries,depth,bytes,System.nanoTime()+10_000_000_000L);
    }
    private static void refusal(FolderComparison.Reason reason,Work work,String label)throws Exception{
        try{work.run();}catch(FolderComparison.Refused error){check(reason==error.reason,label);return;}
        throw new AssertionError(label);
    }
    private static void check(boolean value,String label){assertions++;if(!value)throw new AssertionError(label);}
    private interface Work{void run()throws IOException;}
}
