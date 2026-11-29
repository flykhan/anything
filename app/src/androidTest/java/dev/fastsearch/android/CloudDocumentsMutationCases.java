package dev.fastsearch.android;

import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import static android.provider.DocumentsContract.Document;

/** In-memory provider-contract stand-in: no authority is registered and no provider is called. */
final class CloudDocumentsMutationCases {
    private final Uri tree=Uri.parse("content://fixture.documents/tree/root");
    private int n;
    static int run()throws IOException{return new CloudDocumentsMutationCases().check();}
    public static void main(String[] args)throws Exception{System.out.println("PASS "+run()+" synthetic mutation policy assertions");}
    private int check()throws IOException{
        Fake data=new Fake();
        byte[] payload=new byte[]{0,1,-10,12};
        CloudDocumentActions.create(data,tree,"root","New.txt","text/plain",payload);
        expect(data.createCount==1&&data.writeCount==1&&data.readCount==1&&Arrays.equals(data.contents.get("new"),payload),
                "single new copy is read back; only newly verified URI written");
        expect(Arrays.equals(data.contents.get("old"),new byte[]{8,8}),"already existing file unchanged");
        refused(()->CloudDocumentActions.create(data,tree,"root","old.txt","text/plain",payload),"case-insensitive collision");
        expect(data.createCount==1&&data.writeCount==1,"collision produces no mutation");
        Fake folder=new Fake();
        CloudDocumentActions.create(folder,tree,"root","Subfolder",Document.MIME_TYPE_DIR,null);
        expect(folder.rows.get("new").folder()&&folder.writeCount==0,"empty folder via create only");
        Fake readOnly=new Fake();readOnly.permitted=false;
        refused(()->CloudDocumentActions.create(readOnly,tree,"root","New","text/plain",payload),"missing current Android write grant");
        expect(readOnly.createCount==0,"no provider mutation without write");
        Fake flags=new Fake();flags.parentFlags=0;
        refused(()->CloudDocumentActions.create(flags,tree,"root","New","text/plain",payload),"provider without create capability");
        expect(flags.createCount==0,"capability gate distinct from grant");
        Fake revoked=new Fake();revoked.revokeAfterFirst=true;
        refused(()->CloudDocumentActions.create(revoked,tree,"root","New","text/plain",payload),"write grant revoked during preflight");
        expect(revoked.createCount==0,"final gate prevents create after a lost grant");
        for(String problem:new String[]{"foreign","different-tree","old","unlisted","unknown-size","read-only-file","different-name"}){
            Fake f=new Fake();f.problem=problem;
            refused(()->CloudDocumentActions.create(f,tree,"root","New","text/plain",payload),"unsafe create response "+problem);
            expect(f.writeCount==0,"returned destination not safe to open: "+problem);
        }
        Fake partial=new Fake();partial.incomplete=true;
        refused(()->CloudDocumentActions.create(partial,tree,"root","New","text/plain",payload),"loading list is inconclusive");
        expect(partial.createCount==0,"no name decision on partial listing");
        Fake verify=new Fake();verify.problem="readback";
        refused(()->CloudDocumentActions.create(verify,tree,"root","New","text/plain",payload),"byte mismatch not reported as a saved copy");
        expect(verify.writeCount==1&&verify.readCount==1&&verify.rows.containsKey("old"),"unsafe failure never deletes original");
        Fake rename=new Fake();
        CloudDocumentActions.rename(rename,tree,"root",rename.rows.get("old"),"Renamed.txt");
        expect(rename.renameCount==1&&rename.rows.get("changed").name.equals("Renamed.txt")
                &&Arrays.equals(rename.contents.get("changed"),new byte[]{8,8})&&rename.writeCount==0,"rename uses return identity; contents unchanged");
        CloudDocumentActions.rename(rename,tree,"root",rename.rows.get("changed"),"Old.txt");
        expect(rename.rows.get("changed").name.equals("Old.txt"),"same reviewed rename can reverse operation");
        Fake stale=new Fake();
        CloudDocuments.Item old=stale.rows.get("old");
        stale.rows.put("old",new CloudDocuments.Item("old","Edited.txt","text/plain",Document.FLAG_SUPPORTS_RENAME,3,2));
        refused(()->CloudDocumentActions.rename(stale,tree,"root",old,"Renamed.txt"),"stale listing item never renamed");
        expect(stale.renameCount==0,"no stale rename");
        CloudDocuments.Item virtual=new CloudDocuments.Item("x","Cloud sheet","application/vnd.google-apps.spreadsheet",
                Document.FLAG_SUPPORTS_RENAME|Document.FLAG_SUPPORTS_WRITE,20,10);
        expect(!CloudDocumentActions.renameable(virtual)&&!CloudDocumentActions.eligibleSource(virtual),"native editor document refused despite flags");
        for(String text:new String[]{"","..","a/b","a\\b","empty ","a\u202eb","\ud800","line\nnew"})
            refused(()->CloudDocumentActions.name(text),"unsafe user-requested name");
        expect("বাংলা.txt".equals(CloudDocumentActions.name("বাংলা.txt")),"non-English names are preserved");
        return n;
    }
    private void expect(boolean ok,String label){if(!ok)throw new AssertionError(label);n++;}
    private interface Call{void run()throws IOException;}
    private void refused(Call ask,String label)throws IOException{
        try{ask.run();throw new AssertionError(label);}catch(IOException expected){n++;}
    }
    private final class Fake implements CloudDocumentActions.Backend {
        final Map<String,CloudDocuments.Item> rows=new LinkedHashMap<>();
        final Map<String,byte[]> contents=new LinkedHashMap<>();
        int parentFlags=Document.FLAG_DIR_SUPPORTS_CREATE,createCount,writeCount,readCount,renameCount;
        boolean incomplete,permitted=true,revokeAfterFirst;
        int grantChecks;
        String problem="";
        Fake(){rows.put("old",new CloudDocuments.Item("old","Old.txt","text/plain",Document.FLAG_SUPPORTS_RENAME,2,1));
            contents.put("old",new byte[]{8,8});}
        Uri uri(String id){return DocumentsContract.buildDocumentUriUsingTree(tree,id);}
        public boolean permits(Uri document){return permitted&&(!revokeAfterFirst||grantChecks++==0);}
        public CloudDocuments.Item item(Uri uri){return new CloudDocuments.Item("root","Root",Document.MIME_TYPE_DIR,parentFlags,-1,-1);}
        public CloudDocuments.Listing list(Uri tree,String folder){
            CloudDocuments.Listing listing=new CloudDocuments.Listing();
            listing.children.addAll(rows.values());listing.loading=incomplete;return listing;
        }
        public Uri create(Uri parent,String mime,String label){
            createCount++;
            if(problem.equals("foreign"))return Uri.parse("content://other/tree/root/document/new");
            if(problem.equals("different-tree"))return Uri.parse("content://fixture.documents/tree/not-root/document/new");
            if(problem.equals("old"))return uri("old");
            if(problem.equals("unlisted"))return uri("missing");
            int flags=problem.equals("read-only-file")?0:Document.FLAG_SUPPORTS_WRITE;
            long size=problem.equals("unknown-size")?-1:0;
            if(problem.equals("different-name"))label+=" (2)";
            rows.put("new",new CloudDocuments.Item("new",label,mime,flags,size,1));return uri("new");
        }
        public Uri rename(Uri uri,String name){
            renameCount++;
            String id=DocumentsContract.getDocumentId(uri);
            CloudDocuments.Item existing=rows.remove(id);contents.put("changed",contents.remove(id));
            rows.put("changed",new CloudDocuments.Item("changed",name,existing.mime,existing.flags,existing.size,existing.modified));
            return uri("changed");
        }
        public InputStream read(Uri uri){
            readCount++;
            return new ByteArrayInputStream(problem.equals("readback")?new byte[]{9}:contents.get(DocumentsContract.getDocumentId(uri)));
        }
        public OutputStream write(Uri uri){
            writeCount++;
            return new ByteArrayOutputStream(){@Override public void close(){contents.put(DocumentsContract.getDocumentId(uri),toByteArray());}};
        }
    }
}
