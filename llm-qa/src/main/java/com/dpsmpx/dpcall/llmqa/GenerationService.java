// SPDX-License-Identifier: Apache-2.0
package com.dpsmpx.dpcall.llmqa;

import android.app.ActivityManager;
import android.app.Application;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.os.Process;
import com.dpsmpx.dpcall.runtime.ModelDescriptor;
import java.io.IOException;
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
                    long size=ModelDescriptor.verify(owned,FixtureContract.SHA[model],FixtureContract.BYTES[model]);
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
