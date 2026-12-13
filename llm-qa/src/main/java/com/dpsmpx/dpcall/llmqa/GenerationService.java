// SPDX-License-Identifier: Apache-2.0
package com.dpsmpx.dpcall.llmqa;

import android.app.ActivityManager;
import android.app.Application;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.os.Process;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** Isolated, one-shot synthetic inference. No permission, app path or arbitrary prompt. */
public final class GenerationService extends Service {
    private final AtomicBoolean started=new AtomicBoolean();
    private Handler handler;
    private Messenger endpoint;
    private boolean isolated(){
        if(Build.VERSION.SDK_INT<30)return false;
        return Process.myUid()%100000>=90000&&Process.myUid()%100000<=99999&&
            (getPackageName()+":llm_worker").equals(Application.getProcessName());
    }
    private void exit(){if(isolated())Process.killProcess(Process.myPid());}
    @Override public void onCreate(){
        super.onCreate();
        handler=new Handler(Looper.getMainLooper(),this::handle);
        endpoint=new Messenger(handler);
    }
    @Override public IBinder onBind(Intent intent){return isolated()?endpoint.getBinder():null;}
    private boolean handle(Message message){
        if(!isolated())return true;
        if(message.what==FixtureContract.CANCEL){exit();return true;}
        if(message.what!=FixtureContract.RUN)return true;
        ParcelFileDescriptor fd=null;
        Messenger reply=message.replyTo;
        final int model=message.arg1,fixture=message.arg2;
        try{
            fd=message.getData().getParcelable("fd");
            if(reply==null||fd==null||!FixtureContract.approved(model)||!FixtureContract.validFixture(fixture)||
                !started.compareAndSet(false,true))throw new IOException();
            final ParcelFileDescriptor input=fd;
            handler.postDelayed(this::exit,FixtureContract.WATCHDOG);
            new Thread(()->{
                byte[] result=null;
                try(ParcelFileDescriptor owned=input){
                    long size=verify(owned,FixtureContract.SHA[model],FixtureContract.BYTES[model]);
                    ActivityManager manager=getSystemService(ActivityManager.class);
                    ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
                    if(manager==null)throw new IOException();
                    manager.getMemoryInfo(info);
                    if(info.lowMemory||info.availMem<size+FixtureContract.RAM_RESERVE)throw new IOException();
                    System.loadLibrary("dpcall_llm_qa");
                    result=generate(owned.getFd(),FixtureContract.prompt(fixture));
                    FixtureContract.decode(result,fixture);
                    send(reply,result,peakRssKiB(),info.availMem);
                }catch(Exception|LinkageError failure){send(reply,null);}
                catch(OutOfMemoryError fatal){exit();}
                finally{
                    if(result!=null)Arrays.fill(result,(byte)0);
                    handler.postDelayed(this::exit,1000);
                }
            },"local-llm-cpu").start();
            fd=null;
        }catch(Exception failure){
            if(fd!=null)try{fd.close();}catch(IOException ignored){}
            send(reply,null);
        }
        return true;
    }
    private static long verify(ParcelFileDescriptor fd,String expected,long expectedBytes)throws Exception{
        if(Build.VERSION.SDK_INT<30)throw new IOException("Android API 30 required");
        StructStat before=Os.fstat(fd.getFileDescriptor());
        if(!OsConstants.S_ISREG(before.st_mode)||before.st_size!=expectedBytes||before.st_size<24||before.st_size>FixtureContract.MAX_BYTES)
            throw new IOException();
        if((Os.fcntlInt(fd.getFileDescriptor(),OsConstants.F_GETFL,0)&OsConstants.O_ACCMODE)!=OsConstants.O_RDONLY)
            throw new IOException();
        Os.lseek(fd.getFileDescriptor(),0,OsConstants.SEEK_SET);
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[65536],header=new byte[8];
        long count=0;
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd.getFileDescriptor()))){
            int n;
            while((n=in.read(buffer))!=-1){
                if(n<=0||n>before.st_size-count)throw new IOException();
                if(count<8)System.arraycopy(buffer,0,header,(int)count,Math.min(n,8-(int)count));
                count+=n;md.update(buffer,0,n);
            }
        }finally{Arrays.fill(buffer,(byte)0);}
        StringBuilder hash=new StringBuilder(64);
        for(byte b:md.digest())hash.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
        StructStat after=Os.fstat(fd.getFileDescriptor());
        if(count!=before.st_size||after.st_size!=count||after.st_mtime!=before.st_mtime||
            after.st_ctime!=before.st_ctime||!expected.contentEquals(hash)||
            header[0]!='G'||header[1]!='G'||header[2]!='U'||header[3]!='F'||
            (header[4]!=2&&header[4]!=3)||header[5]!=0||header[6]!=0||header[7]!=0)throw new IOException();
        Os.lseek(fd.getFileDescriptor(),0,OsConstants.SEEK_SET);
        return count;
    }
    // VmHWM is process peak RSS including ART/JNI, not PSS or whole-device RAM.
    // Android may deny this proc entry: report unavailable, never substitute a guess.
    private static long peakRssKiB(){
        try(java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.FileReader("/proc/self/status"))){
            String line;
            while((line=reader.readLine())!=null){
                if(line.startsWith("VmHWM:")){
                    String[] fields=line.trim().split("\\s+");
                    if(fields.length==3&&fields[2].equals("kB")){
                        long value=Long.parseLong(fields[1]);
                        return value>0?value:-1L;
                    }
                    break;
                }
            }
        }catch(Exception ignored){}
        return -1L;
    }
    private static void send(Messenger reply,byte[] result){send(reply,result,-1L,-1L);}
    private static void send(Messenger reply,byte[] result,long peak,long available){
        if(reply==null)return;
        Message message=Message.obtain(null,result==null?FixtureContract.FAILED:FixtureContract.RESULT);
        if(result!=null){Bundle b=new Bundle();b.putByteArray("frame",result);b.putLong("peak_rss_kib",peak);b.putLong("available_before",available);message.setData(b);}
        try{reply.send(message);}catch(RemoteException ignored){}
    }
    @Override public void onDestroy(){exit();super.onDestroy();}
    private static native byte[] generate(int descriptor,byte[] prompt);
}
