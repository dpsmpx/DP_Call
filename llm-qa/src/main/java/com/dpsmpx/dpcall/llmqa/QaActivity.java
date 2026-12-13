// SPDX-License-Identifier: Apache-2.0
package com.dpsmpx.dpcall.llmqa;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import java.io.IOException;
import java.io.File;
import android.system.Os;
import android.system.OsConstants;

/** Explicit SAF selection each run. No persisted URI, no archive access. */
public final class QaActivity extends Activity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Spinner model,fixture;
    private TextView status;
    private Button start,cancel;
    private ParcelFileDescriptor pending;
    private Messenger remote;
    private ServiceConnection connection;
    private int selectedModel,selectedFixture;
    private long generation;
    private boolean active;
    private boolean picking;
    private boolean installedMode(){return !getPackageName().equals("com.dpsmpx.dpcall.llmqa");}
    private final Runnable timeout=()->stop("Timeout / Тайм-аут",true);
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(state!=null){selectedModel=state.getInt("model",-1);selectedFixture=state.getInt("fixture",-1);}
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(24,24,24,24);
        TextView intro=new TextView(this);
        intro.setText(installedMode()?"Experimental DP Call QA / Эксперимент DP Call. Installed models only; fixed synthetic questions, no archive data.":"Experimental ARM64 CPU QA / Экспериментальная проверка. Fixed synthetic prompts only. Select the exact GGUF file manually. No network or archive access.");
        layout.addView(intro);
        model=spinner(new String[]{"Qwen3 0.6B Q4_K_M","Qwen3 0.6B Q8_0"});layout.addView(model);
        fixture=spinner(new String[]{"RU","EN","UNKNOWN","INJECTION"});layout.addView(fixture);
        start=new Button(this);start.setText(installedMode()?"Run installed model / Запустить установленную модель":"Select weights and run / Выбрать веса и запустить");layout.addView(start);
        cancel=new Button(this);cancel.setText("Cancel / Отмена");cancel.setEnabled(false);layout.addView(cancel);
        status=new TextView(this);layout.addView(status);
        ScrollView scroll=new ScrollView(this);scroll.addView(layout);setContentView(scroll);
        start.setOnClickListener(v->{
            if(active||picking)return;
            if(Build.VERSION.SDK_INT<30||!android.os.Process.is64Bit()||
                !java.util.Arrays.asList(Build.SUPPORTED_64_BIT_ABIS).contains("arm64-v8a")){
                status.setText("ARM64 Android 11+ required / Требуется ARM64 Android 11+");return;
            }
            selectedModel=model.getSelectedItemPosition();selectedFixture=fixture.getSelectedItemPosition();
            if(installedMode()){openInstalled();return;}
            picking=true;start.setEnabled(false);model.setEnabled(false);fixture.setEnabled(false);
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/octet-stream")
                .addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try{startActivityForResult(pick,17);}catch(ActivityNotFoundException e){picking=false;stop("No file picker",false);}
        });
        cancel.setOnClickListener(v->stop("Cancelled / Отменено",true));
    }
    private void openInstalled(){
        try{
            if(!FixtureContract.approved(selectedModel))throw new IOException();
            // The same content-addressed path as the main model shelf, never an
            // archive path or caller-supplied filename. Worker rechecks exact hash.
            File file=new File(new File(getNoBackupFilesDir(),"local-llm-models-v1"),
                FixtureContract.SHA[selectedModel]+".weights");
            java.io.FileDescriptor raw=Os.open(file.getAbsolutePath(),
                OsConstants.O_RDONLY|OsConstants.O_NOFOLLOW|OsConstants.O_CLOEXEC|OsConstants.O_NONBLOCK,0);
            try{pending=ParcelFileDescriptor.dup(raw);}finally{Os.close(raw);}
            if(pending==null)throw new IOException();
            launch();
        }catch(Exception failure){stop("Installed model unavailable / Модель недоступна",false);}
    }
    private Spinner spinner(String[] values){
        Spinner view=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,values);
        view.setAdapter(adapter);return view;
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=17)return;
        picking=false;
        if(installedMode()||result!=RESULT_OK||data==null||data.getData()==null||active){stop("Cancelled / Отменено",false);return;}
        try{
            if(!FixtureContract.approved(selectedModel)||!FixtureContract.validFixture(selectedFixture)||
                !"content".equals(data.getData().getScheme()))throw new IOException();
            pending=getContentResolver().openFileDescriptor(data.getData(),"r");
            if(pending==null)throw new IOException();
            launch();
        }catch(Exception e){stop("Cannot open weights / Ошибка открытия",false);}
    }
    private void launch(){
        active=true;start.setEnabled(false);cancel.setEnabled(true);
        model.setEnabled(false);fixture.setEnabled(false);
        status.setText("Verifying and running / Проверка и генерация");
        final long stamp=++generation;
        final int currentFixture=selectedFixture;
        final Messenger reply=new Messenger(new Handler(Looper.getMainLooper(),m->{
            if(!active||stamp!=generation)return true;
            if(m.what==FixtureContract.RESULT){
                try{
                    String decoded=FixtureContract.decode(m.getData().getByteArray("frame"),currentFixture);
                    long rss=m.getData().getLong("peak_rss_kib",-1L);
                    long available=m.getData().getLong("available_before",-1L);
                    stop(decoded+"\nPeak worker RSS (KiB): "+(rss>0?Long.toString(rss):"unavailable")+
                         "\nAvailable RAM before inference (bytes): "+(available>0?Long.toString(available):"unavailable"),true);
                }
                catch(Exception e){stop("Invalid result / Ошибка результата",true);}
            }else if(m.what==FixtureContract.FAILED)stop("Rejected: model, RAM or runtime / Отказ проверки",true);
            return true;
        }));
        connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName name,IBinder binder){
                if(!active||stamp!=generation)return;
                remote=new Messenger(binder);
                try{
                    binder.linkToDeath(()->handler.post(()->{if(active&&stamp==generation)stop("Worker exited",false);}),0);
                    Message message=Message.obtain(null,FixtureContract.RUN,selectedModel,currentFixture);
                    Bundle b=new Bundle();b.putParcelable("fd",pending);message.setData(b);message.replyTo=reply;
                    remote.send(message);
                    pending.close();pending=null;
                }catch(Exception e){stop("Worker unavailable",true);}
            }
            @Override public void onServiceDisconnected(ComponentName name){if(active&&stamp==generation)stop("Worker disconnected",false);}
            @Override public void onNullBinding(ComponentName name){if(active&&stamp==generation)stop("Isolation refused",false);}
            @Override public void onBindingDied(ComponentName name){if(active&&stamp==generation)stop("Binding died",false);}
        };
        boolean bound;
        try{bound=bindService(new Intent(this,GenerationService.class),connection,BIND_AUTO_CREATE);}
        catch(RuntimeException failure){bound=false;}
        if(!bound){
            connection=null;stop("Worker unavailable",false);return;
        }
        handler.postDelayed(timeout,190000L);
    }
    private void stop(String text,boolean notify){
        generation++;active=false;picking=false;handler.removeCallbacks(timeout);
        if(notify&&remote!=null)try{remote.send(Message.obtain(null,FixtureContract.CANCEL));}catch(RemoteException ignored){}
        remote=null;
        if(connection!=null){try{unbindService(connection);}catch(IllegalArgumentException ignored){}connection=null;}
        if(pending!=null){try{pending.close();}catch(IOException ignored){}pending=null;}
        start.setEnabled(true);cancel.setEnabled(false);model.setEnabled(true);fixture.setEnabled(true);
        status.setText(text);
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putInt("model",selectedModel);state.putInt("fixture",selectedFixture);
    }
    @Override protected void onStop(){if(active)stop("Stopped / Остановлено",true);super.onStop();}
    @Override protected void onDestroy(){if(active||pending!=null)stop("Stopped",true);super.onDestroy();}
}
