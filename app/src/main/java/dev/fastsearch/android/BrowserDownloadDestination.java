package dev.fastsearch.android;

import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;

/** Owns only the precise newly returned pending Downloads row. No raw writes to public paths. */
@TargetApi(29)
final class BrowserDownloadDestination implements AutoCloseable {
    static boolean hasVideoSample(Path file,BrowserDownloadProtocol.Gate gate)throws IOException{
        MediaExtractor media=new MediaExtractor();
        try{
            gate.check();media.setDataSource(file.toString());gate.check();
            int tracks=media.getTrackCount();
            if(tracks<=0||tracks>32)return false;
            for(int i=0;i<tracks;i++){
                gate.check();
                MediaFormat format=media.getTrackFormat(i);
                String mime=format.getString(MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("video/")){
                    media.selectTrack(i);
                    return media.getSampleTrackIndex()==i&&media.getSampleTime()>=0&&media.getSampleSize()>0;
                }
            }
            return false;
        }finally{media.release();}
    }

    private static final Uri COLLECTION=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    private static final String PATH=Environment.DIRECTORY_DOWNLOADS+"/";
    private static final String[] COLUMNS={MediaStore.MediaColumns._ID,MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME,MediaStore.MediaColumns.RELATIVE_PATH,MediaStore.MediaColumns.IS_PENDING};
    private final ContentResolver resolver;
    private final Uri item;
    private final String owner;
    private final String display;
    private final long id;
    private ParcelFileDescriptor pinned;
    private StructStat writtenStamp;
    private boolean newlyEmpty,verified,committed;

    static BrowserDownloadDestination reserve(Context context,String filename)throws IOException{
        return reserve(context,filename,"application/octet-stream");
    }

    static BrowserDownloadDestination reserve(Context context,String filename,String mime)throws IOException{
        ContentResolver resolver=context.getContentResolver();
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,filename);
        values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,PATH);
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri item=resolver.insert(COLLECTION,values);
        long id=exactId(item);
        if(id<=0)throw new IOException("Android Downloads did not assign a fresh file.");
        Row row=query(resolver,item,id,context.getPackageName());
        if(row==null||!row.pending)throw new IOException("Android Downloads did not verify its pending file.");
        return new BrowserDownloadDestination(resolver,item,id,context.getPackageName(),row.display);
    }

    private BrowserDownloadDestination(ContentResolver resolver,Uri item,long id,String owner,String display){
        this.resolver=resolver;this.item=item;this.id=id;this.owner=owner;this.display=display;
    }

    Uri uri(){return item;}
    String displayName(){return display;}

    /** Pin a proven empty pending item immediately, before the next cancellable copy step. */
    void prepareOwnedEmpty()throws Exception{
        assertPending();
        // rw never truncates a file. Refuse anything other than the newly allocated empty inode.
        if(pinned!=null)throw new IOException("This pending file was already opened.");
        pinned=resolver.openFileDescriptor(item,"rw");
        if(pinned==null)throw new IOException("Android Downloads could not open its pending file.");
        StructStat initial=Os.fstat(pinned.getFileDescriptor());
        if(!regular(initial)||initial.st_size!=0)throw new IOException("The output was not a new empty Downloads file.");
        assertPending();newlyEmpty=true;
    }

    void verifyCopy(File stage,long size,BrowserDownloadProtocol.Gate gate)throws Exception{
        verifyCopy(stage,size,gate,BrowserDownloadProtocol.MAX_BYTES);
    }

    void verifyCopy(File stage,long size,BrowserDownloadProtocol.Gate gate,long limit)throws Exception{
        if(verified||committed||stage==null||size<0||size>limit)
            throw new IOException("Invalid private download stage.");
        gate.check();assertPending();
        if(pinned==null)prepareOwnedEmpty();
        if(!newlyEmpty)throw new IOException("The pending Downloads identity was not proven.");
        ParcelFileDescriptor fd=pinned;
        try(FileInputStream source=new FileInputStream(stage)){
            StructStat original=Os.fstat(fd.getFileDescriptor());
            StructStat staged=Os.fstat(source.getFD());
            if(!regular(original)||original.st_size!=0||!regular(staged)||staged.st_size!=size
                    ||sameInode(staged,original))
                throw new IOException("The output was not a new empty Downloads file.");
            MessageDigest expected=MessageDigest.getInstance("SHA-256"),actual=MessageDigest.getInstance("SHA-256");
            byte[] buffer=new byte[64*1024];
            assertPending();
            try(ParcelFileDescriptor.AutoCloseOutputStream sink=new ParcelFileDescriptor.AutoCloseOutputStream(
                    ParcelFileDescriptor.dup(fd.getFileDescriptor()))){
                for(long written=0;written<size;){
                    gate.check();
                    int n=source.read(buffer,0,(int)Math.min(buffer.length,size-written));
                    if(n<=0)throw new EOFException("Temporary download ended early.");
                    sink.write(buffer,0,n);expected.update(buffer,0,n);written+=n;
                }
                if(source.read()!=-1)throw new IOException("Temporary download grew.");
                sink.getFD().sync();
            }
            StructStat written=Os.fstat(fd.getFileDescriptor());
            if(!sameInode(original,written)||!regular(written)||written.st_size!=size)
                throw new IOException("The saved file size or identity did not match.");
            for(long offset=0;offset<size;){
                gate.check();
                int count=Os.pread(fd.getFileDescriptor(),buffer,0,(int)Math.min(buffer.length,size-offset),offset);
                if(count<=0)throw new EOFException("Could not verify the Downloads bytes.");
                actual.update(buffer,0,count);offset+=count;
            }
            StructStat read=Os.fstat(fd.getFileDescriptor());
            if(!sameRevision(written,read)||read.st_size!=size
                    ||!MessageDigest.isEqual(expected.digest(),actual.digest()))
                throw new IOException("Downloads readback did not match. The partial copy stayed private.");
            assertPending();gate.check();writtenStamp=read;verified=true;
        }
    }

    /** Explicit final commit. A missing receipt is reported as uncertain, never as success. */
    boolean publish(){
        if(!verified||committed)throw new IllegalStateException("Unverified pending download");
        try{
            assertPending();
            if(!sameRevision(writtenStamp,Os.fstat(pinned.getFileDescriptor())))return false;
            try(ParcelFileDescriptor current=resolver.openFileDescriptor(item,"r")){
                if(current==null||!sameRevision(writtenStamp,Os.fstat(current.getFileDescriptor())))return false;
            }
            ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.IS_PENDING,0);
            int count=resolver.update(item,values,null,null);
            if(count==1)committed=true;
            Row row=query(resolver,item,id,owner);
            if(row!=null&&!row.pending){
                committed=true;
                return display.equals(row.display);
            }
        }catch(IOException|android.system.ErrnoException|RuntimeException unknown){
            // Android may have accepted it before a provider/connection failure. Never infer a success.
        }
        return false;
    }

    @Override public void close(){
        try{
            if(newlyEmpty&&!committed){
                Row row=query(resolver,item,id,owner);
                // Do not delete an unproven occupied slot, or a final row after uncertain publish.
                if(row!=null&&row.pending&&display.equals(row.display)){
                    try(ParcelFileDescriptor current=resolver.openFileDescriptor(item,"r")){
                        if(current!=null&&sameInode(Os.fstat(pinned.getFileDescriptor()),Os.fstat(current.getFileDescriptor())))
                            resolver.delete(item,null,null);
                    }
                }
            }
        }catch(IOException|android.system.ErrnoException|RuntimeException unknown){/* Leave it pending; Android expires these rows. */}
        finally{if(pinned!=null)try{pinned.close();}catch(IOException ignored){}pinned=null;}
    }

    private void assertPending()throws IOException{
        Row row=query(resolver,item,id,owner);
        if(row==null||!row.pending||!display.equals(row.display))
            throw new IOException("The pending Downloads file could not be verified.");
    }
    @SuppressWarnings("deprecation")
    private static Row query(ContentResolver resolver,Uri item,long id,String owner)throws IOException{
        Cursor cursor;
        if(Build.VERSION.SDK_INT>=30){
            Bundle args=new Bundle();args.putInt(MediaStore.QUERY_ARG_MATCH_PENDING,MediaStore.MATCH_INCLUDE);
            cursor=resolver.query(item,COLUMNS,args,null);
        }else cursor=resolver.query(MediaStore.setIncludePending(item),COLUMNS,null,null,null);
        try(Cursor row=cursor){
            if(row==null||!row.moveToFirst()||row.getLong(0)!=id||!owner.equals(row.getString(2))
                    ||!PATH.equals(row.getString(3))||row.isNull(4))return null;
            String name=row.getString(1);
            int pending=row.getInt(4);
            if(name==null||name.isEmpty()||name.contains("/")||name.contains("\\")||pending<0||pending>1||row.moveToNext())
                return null;
            return new Row(name,pending==1);
        }
    }
    private static long exactId(Uri item){
        if(item==null||item.getQuery()!=null||item.getFragment()!=null)return -1;
        try{
            long id=ContentUris.parseId(item);
            return id>0&&ContentUris.withAppendedId(COLLECTION,id).equals(item)?id:-1;
        }catch(RuntimeException invalid){return -1;}
    }
    private static boolean regular(StructStat value){return OsConstants.S_ISREG(value.st_mode)&&value.st_nlink==1;}
    private static boolean sameInode(StructStat one,StructStat two){return one.st_dev==two.st_dev&&one.st_ino==two.st_ino;}
    private static boolean sameRevision(StructStat one,StructStat other){
        return one!=null&&regular(other)&&sameInode(one,other)&&one.st_size==other.st_size
                &&one.st_mtim.equals(other.st_mtim)&&one.st_ctim.equals(other.st_ctim);
    }
    private static final class Row{
        final String display;final boolean pending;
        Row(String name,boolean pending){this.display=name;this.pending=pending;}
    }
}
