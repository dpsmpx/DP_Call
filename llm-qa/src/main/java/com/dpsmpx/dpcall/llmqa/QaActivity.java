// SPDX-License-Identifier: Apache-2.0
package com.dpsmpx.dpcall.llmqa;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import java.io.IOException;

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
    private final Runnable timeout=()->stop("Timeout / Тайм-аут",true);
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(24,24,24,24);
        TextView intro=new TextView(this);
        intro.setText("Experimental ARM64 CPU QA / Экспериментальная проверка. Fixed synthetic prompts only. Select the exact GGUF file manually. No network or archive access.");
        layout.addView(intro);
        model=spinner(new String[]{"Qwen3 0.6B Q4_K_M","Qwen3 0.6B Q8_0"});layout.addView(model);
        fixture=spinner(new String[]{"RU","EN","UNKNOWN","INJECTION"});layout.addView(fixture);
        start=new Button(this);start.setText("Select weights and run / Выбрать веса и запустить");layout.addView(start);
        cancel=new Button(this);cancel.setText("Cancel / Отмена");cancel.setEnabled(false);layout.addView(cancel);
        status=new TextView(this);layout.addView(status);
        ScrollView scroll=new ScrollView(this);scroll.addView(layout);setContentView(scroll);
        start.setOnClickListener(v->{
            if(active)return;
            selectedModel=model.getSelectedItemPosition();selectedFixture=fixture.getSelectedItemPosition();
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/octet-stream")
                .addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try{startActivityForResult(pick,17);}catch(ActivityNotFoundException e){status.setText("No file picker");}
        });
        cancel.setOnClickListener(v->stop("Cancelled / Отменено",true));
    }
    private Spinner spinner(String[] values){
        Spinner view=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,values);
        view.setAdapter(adapter);return view;
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=17||result!=RESULT_OK||data==null||data.getData()==null||active)return;
        try{
            if(!"content".equals(data.getData().getScheme()))throw new IOException();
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
                try{stop(FixtureContract.decode(m.getData().getByteArray("frame"),currentFixture),true);}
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
        if(!bindService(new Intent(this,GenerationService.class),connection,BIND_AUTO_CREATE)){
            connection=null;stop("Worker unavailable",false);return;
        }
        handler.postDelayed(timeout,190000L);
    }
    private void stop(String text,boolean notify){
        generation++;active=false;handler.removeCallbacks(timeout);
        if(notify&&remote!=null)try{remote.send(Message.obtain(null,FixtureContract.CANCEL));}catch(RemoteException ignored){}
        remote=null;
        if(connection!=null){try{unbindService(connection);}catch(IllegalArgumentException ignored){}connection=null;}
        if(pending!=null){try{pending.close();}catch(IOException ignored){}pending=null;}
        start.setEnabled(true);cancel.setEnabled(false);model.setEnabled(true);fixture.setEnabled(true);
        status.setText(text);
    }
    @Override protected void onStop(){if(active)stop("Stopped / Остановлено",true);super.onStop();}
    @Override protected void onDestroy(){if(active||pending!=null)stop("Stopped",true);super.onDestroy();}
}
