package dev.fastsearch.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.system.Os;
import android.system.OsConstants;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.UUID;

/** Exact temporary camera slot only. No directory listing or arbitrary path access. */
public final class ScanCaptureProvider extends ContentProvider {
    private static String authority(Context app){return app.getPackageName()+".scan-capture";}
    static Uri create(Context app)throws IOException{
        String token=UUID.randomUUID().toString();
        Uri result=new Uri.Builder().scheme("content").authority(authority(app)).appendPath(token).build();
        if(!slot(app,result).createNewFile())throw new IOException("Could not reserve a new camera slot.");
        return result;
    }
    static File slot(Context app,Uri value)throws FileNotFoundException{
        if(value==null||!"content".equals(value.getScheme())||!authority(app).equals(value.getAuthority())
                ||value.getPathSegments().size()!=1||value.getQuery()!=null||value.getFragment()!=null)
            throw new FileNotFoundException("Unknown camera slot.");
        String token=value.getLastPathSegment();
        if(token==null||!token.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new FileNotFoundException("Unknown camera slot.");
        return new File(app.getCacheDir(),"scan-capture-"+token+".jpg");
    }
    @Override public void attachInfo(Context app,ProviderInfo info){
        if(info.exported||!info.grantUriPermissions)throw new IllegalStateException("Camera slots must use exact URI grants.");
        super.attachInfo(app,info);
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){try{slot(getContext(),uri);return "image/jpeg";}catch(FileNotFoundException invalid){return null;}}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        File file=slot(getContext(),uri);
        java.io.FileDescriptor raw=null;
        try{
            int flags=OsConstants.O_NOFOLLOW|OsConstants.O_NONBLOCK;
            if(android.os.Build.VERSION.SDK_INT>=27)flags|=OsConstants.O_CLOEXEC;
            switch(mode){
                case "r": flags|=OsConstants.O_RDONLY;break;
                case "w": case "wt": flags|=OsConstants.O_WRONLY;break;
                case "rw": case "rwt": flags|=OsConstants.O_RDWR;break;
                default: throw new FileNotFoundException("Camera slot mode unsupported.");
            }
            raw=Os.open(file.getPath(),flags,0);
            if(!OsConstants.S_ISREG(Os.fstat(raw).st_mode))throw new FileNotFoundException("Camera slot expired.");
            if(mode.equals("w")||mode.equals("wt")||mode.equals("rwt"))Os.ftruncate(raw,0);
            return ParcelFileDescriptor.dup(raw);
        }catch(android.system.ErrnoException|IOException unavailable){throw new FileNotFoundException("Camera slot expired.");}
        finally{if(raw!=null)try{Os.close(raw);}catch(android.system.ErrnoException ignored){}}
    }
    @Override public Cursor query(Uri uri,String[] projection,String s,String[] args,String order){
        try{
            File f=slot(getContext(),uri);
            if(!f.isFile())return null;
            String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
            MatrixCursor reply=new MatrixCursor(columns,1);Object[] row=new Object[columns.length];
            for(int i=0;i<columns.length;i++)if(OpenableColumns.DISPLAY_NAME.equals(columns[i]))row[i]="New scan.jpg";
            else if(OpenableColumns.SIZE.equals(columns[i]))row[i]=f.length();
            reply.addRow(row);return reply;
        }catch(FileNotFoundException invalid){return null;}
    }
    @Override public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String s,String[] args){throw new UnsupportedOperationException();}
}
