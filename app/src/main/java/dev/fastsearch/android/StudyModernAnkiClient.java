package dev.fastsearch.android;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import dev.fastsearch.core.StudyText;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Reach the non-exported reader only in a build that intentionally includes it. */
final class StudyModernAnkiClient implements ServiceConnection {
    static final String LAB="com.callcraftstudio.anything.ankimodern.fresh",SERVICE="dev.fastsearch.android.AnkiModernIsolatedService";
    static final int READ=61,REPLY=62;
    private static final AtomicInteger REQUESTS=new AtomicInteger();
    private static final String FAILED="Study could not read this modern Anki package. Try one plain Basic deck without media. No cards were imported.";
    private final int nonce=REQUESTS.incrementAndGet();
    private final ParcelFileDescriptor in,out;
    private final CountDownLatch arrived=new CountDownLatch(1);
    private final Messenger answers=new Messenger(new Handler(Looper.getMainLooper(),this::receive));
    private boolean closed,sent;
    private int length=-1,count=-1;

    static boolean available(Context context){
        if(Build.VERSION.SDK_INT<Build.VERSION_CODES.R||!BuildConfig.MODERN_ANKI_ENABLED
                ||!BuildConfig.APPLICATION_ID.equals(context.getPackageName()))return false;
        try{
            ServiceInfo info=context.getPackageManager().getServiceInfo(new ComponentName(BuildConfig.APPLICATION_ID,SERVICE),0);
            return info.enabled&&!info.exported&&BuildConfig.APPLICATION_ID.equals(info.packageName)
                    &&SERVICE.equals(info.name)&&(info.flags&ServiceInfo.FLAG_ISOLATED_PROCESS)!=0;
        }catch(PackageManager.NameNotFoundException|RuntimeException unavailable){return false;}
    }
    private StudyModernAnkiClient(ParcelFileDescriptor in,ParcelFileDescriptor out){this.in=in;this.out=out;}

    /** Called from the Study worker, never main. Input is the unlinked read-only snapshot, not the user's URI. */
    static List<StudyText.Card> read(Context context,FileDescriptor source)throws IOException{
        if(Looper.myLooper()==Looper.getMainLooper()||!available(context))throw new IOException(FAILED);
        Context app=context.getApplicationContext();
        File slot=File.createTempFile("anki-isolated-", ".tmp",app.getCacheDir());
        try(RandomAccessFile target=new RandomAccessFile(slot,"rw");
            ParcelFileDescriptor in=ParcelFileDescriptor.dup(source);
            ParcelFileDescriptor out=ParcelFileDescriptor.dup(target.getFD())){
            if(!slot.delete())throw new IOException(FAILED);
            StudyModernAnkiClient client=new StudyModernAnkiClient(in,out);
            boolean bound=false;
            try{
                Intent start=new Intent().setComponent(new ComponentName(BuildConfig.APPLICATION_ID,SERVICE));
                bound=app.bindService(start,client,Context.BIND_AUTO_CREATE);
                if(!bound||!client.arrived.await(20,TimeUnit.SECONDS))throw new IOException(FAILED);
                int n=client.length,rows=client.count;
                if(n<1||n>StudyText.MAX_BYTES||rows<1||rows>StudyText.MAX_ROWS||target.length()!=n)
                    throw new IOException(FAILED);
                byte[] copy=new byte[n];target.seek(0);target.readFully(copy);
                List<StudyText.Card> cards=StudyText.decode(copy,'\t',true);
                if(cards.size()!=rows)throw new IOException(FAILED);
                return cards;
            }catch(InterruptedException e){
                Thread.currentThread().interrupt();throw new IOException("Study import canceled.",e);
            }catch(RuntimeException rejected){throw new IOException(FAILED,rejected);}
            finally{
                client.close();
                if(bound)try{app.unbindService(client);}catch(RuntimeException ignored){/* binding already released */}
            }
        }finally{if(slot.exists())slot.delete();}
    }
    @Override public synchronized void onServiceConnected(ComponentName name,IBinder endpoint){
        if(closed||sent)return;
        if(!new ComponentName(BuildConfig.APPLICATION_ID,SERVICE).equals(name)){arrived.countDown();return;}
        try{
            Message job=Message.obtain();job.what=READ;job.arg1=nonce;job.replyTo=answers;
            Bundle params=new Bundle();params.putParcelable("readOnly",in);params.putParcelable("emptySlot",out);job.setData(params);
            sent=true;new Messenger(endpoint).send(job);
        }catch(Exception rejected){arrived.countDown();}
    }
    private synchronized boolean receive(Message message){
        if(closed||!sent||message.what!=REPLY||message.arg1!=nonce)return false;
        if(Build.VERSION.SDK_INT>=34&&!android.os.Process.isIsolatedUid(message.sendingUid)){
            arrived.countDown();return true;
        }
        if(arrived.getCount()>0){
            try{length=message.arg2;count=message.getData().getInt("rows",-1);}
            catch(RuntimeException invalid){length=-1;count=-1;}
            finally{arrived.countDown();}
        }
        return true;
    }
    @Override public void onServiceDisconnected(ComponentName name){arrived.countDown();}
    @Override public void onBindingDied(ComponentName name){arrived.countDown();}
    @Override public void onNullBinding(ComponentName name){arrived.countDown();}
    private synchronized void close(){closed=true;}
}
