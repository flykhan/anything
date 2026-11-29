package dev.fastsearch.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Test-APK-only fixture provider with private files inaccessible by local path from Anything. */
public final class IncomingFileSyntheticProvider extends ContentProvider {
    static final String NAME="Shared *? evidence.txt";
    static final String BODY="Synthetic contents from a separate Android application.\n";
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){
        return "unsupported".equals(uri.getLastPathSegment())?"application/octet-stream":"text/plain";
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){
        MatrixCursor cursor=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE,"_data"});
        String mode=uri.getLastPathSegment();
        cursor.addRow(new Object[]{"badName".equals(mode)?"../private.txt":"unsupported".equals(mode)?"Evidence.customunknown":NAME,
                BODY.length(),"/storage/emulated/0/Download/UntrustedPath.txt"});
        return cursor;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException("Read only fixture");
        String key=uri.getLastPathSegment();
        if(!"view".equals(key)&&!"share".equals(key)&&!"clip".equals(key)
                &&!"noGrant".equals(key)&&!"badName".equals(key)&&!"unsupported".equals(key))
            throw new FileNotFoundException("Missing test fixture");
        return ParcelFileDescriptor.open(new File(getContext().getCacheDir(),"incoming-route-proof.txt"),
                ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Uri insert(Uri uri,ContentValues content){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues content,String where,String[] args){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String where,String[] args){throw new UnsupportedOperationException();}
}
