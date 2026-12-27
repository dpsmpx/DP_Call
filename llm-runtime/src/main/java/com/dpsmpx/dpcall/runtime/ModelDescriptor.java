// SPDX-License-Identifier: Apache-2.0
package com.dpsmpx.dpcall.runtime;

import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Arrays;

/** Verify the very same read-only descriptor that will be passed to llama.cpp. */
public final class ModelDescriptor {
    private ModelDescriptor() {}
    public static long verify(ParcelFileDescriptor fd,String expected,long expectedBytes)throws Exception{
        if(Build.VERSION.SDK_INT<30)throw new IOException("Android API 30 required");
        StructStat before=Os.fstat(fd.getFileDescriptor());
        if(!OsConstants.S_ISREG(before.st_mode)||before.st_size!=expectedBytes||before.st_size<24||before.st_size>800L*1024*1024)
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
}
