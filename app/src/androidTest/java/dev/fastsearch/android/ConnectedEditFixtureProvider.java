package dev.fastsearch.android;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Test APK only. Exactly one writable copy slot and one immutable synthetic source. */
public final class ConnectedEditFixtureProvider extends DocumentsProvider {
    static final String ROOT_TITLE="Anything edit fixture";
    static final String ROOT="fixture-root",SOURCE="source",COPY="copy";
    static final String ORIGINAL_NAME="Fixture original.txt",COPY_NAME="Fixture revised.txt";
    static final String ORIGINAL="Original Bengali: বাংলা\nOriginal second line.\n";
    static final String REVISED="Revised Japanese: 日本語\nA second line replaces the draft.\n";
    private static final String[] ROOT_FIELDS={Root.COLUMN_ROOT_ID,Root.COLUMN_DOCUMENT_ID,Root.COLUMN_TITLE,Root.COLUMN_FLAGS};
    private static final String[] DOC_FIELDS={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED};

    @Override public boolean onCreate(){return true;}
    @Override public Cursor queryRoots(String[] projection){
        MatrixCursor result=new MatrixCursor(projection==null?ROOT_FIELDS:projection);
        MatrixCursor.RowBuilder row=result.newRow();
        set(result,row,Root.COLUMN_ROOT_ID,ROOT);set(result,row,Root.COLUMN_DOCUMENT_ID,ROOT);
        set(result,row,Root.COLUMN_TITLE,ROOT_TITLE);
        set(result,row,Root.COLUMN_FLAGS,Root.FLAG_LOCAL_ONLY|Root.FLAG_SUPPORTS_CREATE|Root.FLAG_SUPPORTS_IS_CHILD);
        return result;
    }
    @Override public synchronized Cursor queryDocument(String id,String[] projection)throws FileNotFoundException{
        MatrixCursor result=new MatrixCursor(projection==null?DOC_FIELDS:projection);
        add(result,id);return result;
    }
    @Override public synchronized Cursor queryChildDocuments(String id,String[] projection,String order)throws FileNotFoundException{
        if(!ROOT.equals(id))throw new FileNotFoundException("Unknown fixture location");
        MatrixCursor result=new MatrixCursor(projection==null?DOC_FIELDS:projection);
        add(result,SOURCE);if(copy().isFile())add(result,COPY);
        return result;
    }
    @Override public boolean isChildDocument(String parent,String id){return ROOT.equals(parent)&&(SOURCE.equals(id)||COPY.equals(id));}
    @Override public synchronized String createDocument(String parent,String mime,String name)throws FileNotFoundException{
        if(!ROOT.equals(parent)||!"text/plain".equals(mime)||!COPY_NAME.equals(name))
            throw new FileNotFoundException("Outside synthetic copy slot");
        try{if(!copy().createNewFile())throw new IOException("Fixture copy already exists");}
        catch(IOException e){throw new FileNotFoundException(e.toString());}
        return COPY;
    }
    @Override public synchronized ParcelFileDescriptor openDocument(String id,String mode,CancellationSignal signal)throws FileNotFoundException{
        if(signal!=null)signal.throwIfCanceled();
        if(SOURCE.equals(id)&&"r".equals(mode)){
            File original=new File(getContext().getCacheDir(),"connected-edit-source");
            if(!original.isFile())try{
                java.nio.file.Files.write(original.toPath(),bytes(),java.nio.file.StandardOpenOption.CREATE_NEW,
                        java.nio.file.StandardOpenOption.WRITE);
            }catch(IOException e){throw new FileNotFoundException(e.toString());}
            return ParcelFileDescriptor.open(original,ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if(COPY.equals(id)&&copy().isFile()){
            if("r".equals(mode))return ParcelFileDescriptor.open(copy(),ParcelFileDescriptor.MODE_READ_ONLY);
            if("w".equals(mode)&&copy().length()==0)return ParcelFileDescriptor.open(copy(),ParcelFileDescriptor.MODE_WRITE_ONLY);
        }
        throw new FileNotFoundException("Original can never be written; no other fixture");
    }
    private File copy(){return new File(getContext().getCacheDir(),"connected-edit-copy");}
    private static byte[] bytes(){return ORIGINAL.getBytes(StandardCharsets.UTF_8);}
    private void add(MatrixCursor c,String id)throws FileNotFoundException{
        boolean root=ROOT.equals(id),source=SOURCE.equals(id);
        if(!root&&!source&&(!COPY.equals(id)||!copy().isFile()))throw new FileNotFoundException("Missing fixture");
        MatrixCursor.RowBuilder row=c.newRow();
        set(c,row,Document.COLUMN_DOCUMENT_ID,id);
        set(c,row,Document.COLUMN_DISPLAY_NAME,root?ROOT_TITLE:source?ORIGINAL_NAME:COPY_NAME);
        set(c,row,Document.COLUMN_MIME_TYPE,root?Document.MIME_TYPE_DIR:"text/plain");
        set(c,row,Document.COLUMN_FLAGS,root?Document.FLAG_DIR_SUPPORTS_CREATE:source?0:Document.FLAG_SUPPORTS_WRITE);
        set(c,row,Document.COLUMN_SIZE,root?null:source?bytes().length:copy().length());
        set(c,row,Document.COLUMN_LAST_MODIFIED,1L);
    }
    private static void set(MatrixCursor c,MatrixCursor.RowBuilder row,String k,Object v){
        if(c.getColumnIndex(k)>=0)row.add(k,v);
    }
}
