package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.provider.DocumentsContract;
import java.util.Collections;

import static android.provider.DocumentsContract.Document;

/** Synthetic SAF rows and intent contracts only; no socket, account, real provider, or mutation. */
public final class CloudDocumentsProbe extends Instrumentation {
    private static final String[] FIELDS={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,Document.COLUMN_FLAGS,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED};
    private static final int READ=Intent.FLAG_GRANT_READ_URI_PERMISSION, WRITE=Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private int assertions;

    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{checkScope();readRows();verifyLocalCopy();assertions+=CloudDocumentsMutationCases.run();result.putBoolean("passed",true);result.putString("stream",
                "PASS "+assertions+" synthetic Android document-provider checks.");finish(Activity.RESULT_OK,result);}
        catch(Throwable error){result.putBoolean("passed",false);result.putString("stream",android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED,result);}
    }

    private void checkScope(){
        Intent folderPicker=CloudDocuments.picker(true),filePicker=CloudDocuments.picker(false);
        check(Intent.ACTION_OPEN_DOCUMENT_TREE.equals(folderPicker.getAction())&&(folderPicker.getFlags()&READ)!=0
                &&(folderPicker.getFlags()&WRITE)==0,"tree picker requests read, never write");
        check(Intent.ACTION_OPEN_DOCUMENT.equals(filePicker.getAction())&&"*/*".equals(filePicker.getType())
                &&(filePicker.getFlags()&WRITE)==0&&!filePicker.hasCategory(Intent.CATEGORY_OPENABLE),
                "file fallback allows virtual docs without write");
        Uri root=Uri.parse("content://test.provider/tree/account%3Afolder");
        check(CloudDocuments.accepted(root,READ,true)&&!CloudDocuments.accepted(root,WRITE,true)
                &&!CloudDocuments.accepted(root,READ,false),"tree must include actual incoming read flag");
        Intent edit=CloudDocuments.editPicker(root);
        check(Intent.ACTION_OPEN_DOCUMENT_TREE.equals(edit.getAction())&&(edit.getFlags()&(READ|WRITE))==(READ|WRITE)
                &&(edit.getFlags()&Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)==0,
                "explicit edit picker asks for temporary read/write only");
        Uri nested=DocumentsContract.buildDocumentUriUsingTree(root,"opaque/child:xyz");
        check(root.getAuthority().equals(nested.getAuthority())&&DocumentsContract.getTreeDocumentId(nested).equals("account:folder")
                &&DocumentsContract.getDocumentId(nested).equals("opaque/child:xyz")
                &&!CloudDocuments.accepted(nested,READ,true),"opaque document ID preserves explicit tree scope; can't relabel child as grant");
        Uri single=Uri.parse("content://test.provider/document/selected%2Fone");
        check(CloudDocuments.accepted(single,READ,false)
                &&!CloudDocuments.accepted(Uri.parse("file:///secret"),READ,false)
                &&!CloudDocuments.accepted(Uri.parse("https://evil.example/document/private"),READ,false),
                "single document must be selected content URI");
        Intent view=CloudDocuments.viewIntent(new CloudDocuments.Item("id","report","text/plain",0,-1,-1),nested);
        check(Intent.ACTION_VIEW.equals(view.getAction())&&nested.equals(view.getData())&&nested.equals(view.getClipData().getItemAt(0).getUri())
                &&(view.getFlags()&READ)!=0&&(view.getFlags()&(WRITE|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION))==0,
                "external app gets selected file URI read-only without tree-prefix flag");
    }

    private void readRows(){
        try(MatrixCursor rows=new MatrixCursor(FIELDS)){
            rows.addRow(new Object[]{"home","Cycle",Document.MIME_TYPE_DIR,0,null,null});
            rows.addRow(new Object[]{"virtual","Sheet","application/vnd.google-apps.spreadsheet",0,null,null});
            rows.addRow(new Object[]{"child","Subfolder",Document.MIME_TYPE_DIR,Document.FLAG_DIR_SUPPORTS_CREATE,null,null});
            rows.addRow(new Object[]{"child","Duplicate",Document.MIME_TYPE_DIR,0,null,null});
            rows.addRow(new Object[]{"normal","Plain","text/plain",Document.FLAG_SUPPORTS_WRITE,2,10});
            rows.addRow(new Object[]{"flag","Virtual only","application/octet-stream",Document.FLAG_VIRTUAL_DOCUMENT,null,null});
            CloudDocuments.Listing parsed=CloudDocuments.parse(rows,Collections.singleton("home"),new CancellationSignal());
            check(parsed.children.size()==4&&parsed.children.get(0).folder()&&parsed.children.get(0).id.equals("child"),
                    "skip ancestor and duplicate IDs; put folders before files");
            check(parsed.children.get(2).virtual()&&parsed.children.get(3).virtual()&&!parsed.children.get(1).virtual()
                    &&parsed.children.get(2).size<0,"virtual provider flags and native MIME do not invent a byte size");
        }
        try(MatrixCursor rows=new MatrixCursor(FIELDS)){
            for(int i=0;i<502;i++)rows.addRow(new Object[]{"doc"+i,"Report","text/plain",0,null,null});
            CloudDocuments.Listing parsed=CloudDocuments.parse(rows,Collections.emptySet(),new CancellationSignal());
            check(parsed.limited&&parsed.children.size()==500,"cursor processing is bounded");
            rows.moveToPosition(-1);
            CancellationSignal cancelled=new CancellationSignal();cancelled.cancel();
            boolean stopped=false;
            try{CloudDocuments.parse(rows,Collections.emptySet(),cancelled);}
            catch(OperationCanceledException expected){stopped=true;}
            check(stopped,"cancellation skips stale provider results");
        }
    }

    private void verifyLocalCopy()throws Exception{
        java.io.File output=java.io.File.createTempFile("connected-copy-probe-", ".tmp",getTargetContext().getCacheDir());
        try{
            check(new ConnectedLocalCopy.Receipt("opaque.txt",null,"opaque",0).reveal(getTargetContext())==null,
                    "opaque result has no shared-file reveal intent");
            byte[] source=new byte[132_001];
            new java.util.Random(61).nextBytes(source);
            try(android.os.ParcelFileDescriptor descriptor=android.os.ParcelFileDescriptor.open(output,android.os.ParcelFileDescriptor.MODE_READ_WRITE)){
                ConnectedLocalCopy.writeNew(descriptor.getFileDescriptor(),source,()->false);
            }
            check(java.util.Arrays.equals(source,java.nio.file.Files.readAllBytes(output.toPath())),
                    "exact verified local bytes after independently reopening the descriptor");
            try(android.os.ParcelFileDescriptor existing=android.os.ParcelFileDescriptor.open(output,android.os.ParcelFileDescriptor.MODE_READ_WRITE)){
                try{
                    ConnectedLocalCopy.writeNew(existing.getFileDescriptor(),new byte[]{9},()->false);
                    throw new AssertionError("overwrote existing local file");
                }catch(java.io.IOException refused){
                    check(java.util.Arrays.equals(source,java.nio.file.Files.readAllBytes(output.toPath())),"existing file bytes stay unchanged");
                }
            }
        }finally{output.delete();}
    }

    private void check(boolean condition,String label){if(!condition)throw new AssertionError(label);assertions++;}
}
