// SPDX-License-Identifier: GPL-3.0-only
// Short-lived Qualcomm Host PCM adapter. No shell, network, logging or audio files.
// The installed binary takes no arguments. Only full OUT_IN pairs on the unique
// running voice session are eligible. Never touch ordinary capture/music devices.
#include <dlfcn.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <signal.h>
#include <unistd.h>
#include <sys/prctl.h>

enum { RX = 1, TX = 2, BYTES = 640, PCM_IN = 0x10000000, OUT_IN = 2 };
typedef struct {
    const char *name, *control;
    int voice, input[2], output[2];
} Session;
#define SESSION(n, c) { n, "HPCM_" c " tappoint direction samplerate", -1, {-1,-1}, {-1,-1} }
static Session sessions[] = {
    SESSION("CS-VOICE","Voice"), SESSION("VOLTE","VoLTE"),
    SESSION("VoiceMMode1","VMMode1"), SESSION("VoiceMMode2","VMMode2")
};
#define COUNT (sizeof(sessions)/sizeof(*sessions))

// Android tinyalsa ABI. Resolve only the system library, never a writable path.
typedef struct {
    unsigned channels, rate, period, periods, format, start, stop, silence, size;
    int avail_min;
} Config;
static void *(*mixer_open)(unsigned), *(*mixer_get_ctl_by_name)(void *,const char *);
static unsigned (*mixer_ctl_get_num_values)(void *);
static int (*mixer_ctl_get_type)(void *), (*mixer_ctl_set_array)(void *,const void *,size_t);
static void *(*pcm_open)(unsigned,unsigned,unsigned,Config *);
static int (*pcm_is_ready)(void *), (*pcm_prepare)(void *), (*pcm_read)(void *,void *,unsigned);
static int (*pcm_write)(void *,const void *,unsigned);
static int load_library(void) {
    void *lib = dlopen(sizeof(void*) == 8 ? "/system/lib64/libtinyalsa.so" :
                       "/system/lib/libtinyalsa.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) lib=dlopen(sizeof(void*) == 8 ? "/vendor/lib64/libtinyalsa.so" :
                         "/vendor/lib/libtinyalsa.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) return 0;
#define LOAD(f) if (!(f = dlsym(lib,#f))) return 0
    LOAD(mixer_open); LOAD(mixer_get_ctl_by_name); LOAD(mixer_ctl_get_num_values);
    LOAD(mixer_ctl_get_type); LOAD(mixer_ctl_set_array); LOAD(pcm_open);
    LOAD(pcm_is_ready); LOAD(pcm_prepare); LOAD(pcm_read); LOAD(pcm_write);
    return 1;
}

// Reject ambiguous names, devices on other cards and incomplete direction pairs.
static int inventory(FILE *file) {
    char line[1024], name[128];
    int device;
    unsigned char seen[256] = {0};
    while (fgets(line,sizeof(line),file)) {
        if (!strchr(line,'\n')) return 0;
        if (sscanf(line,"00-%3d: %127[^:]",&device,name) != 2) continue;
        if (device < 0 || device > 255 || seen[device]++) return 0;
        for (unsigned i=0; i<COUNT; ++i) {
            Session *s = &sessions[i];
            size_t len = strlen(s->name);
            if (strncasecmp(name,s->name,len)) continue;
            const char *end = name + len;
            int *slot = NULL;
            if (!*end || !strncmp(end," (",2) || !strncmp(end," *",2) || !strcmp(end," "))
                slot = &s->voice;
            for (int j=0; j<2; ++j) {
                char suffix[40];
                for (int in=0; in<2; ++in) {
                    snprintf(suffix,sizeof(suffix)," HOST %s %s",j?"TX":"RX",in?"CAPTURE":"PLAYBACK");
                    size_t n = strlen(suffix);
                    if (strncmp(end,suffix,n) || (end[n] && end[n]!=' ')) continue;
                    if (!strstr(line,in?"capture 1":"playback 1")) return 0;
                    slot = in ? &s->input[j] : &s->output[j];
                }
            }
            if (slot) {
                if (*slot != -1) return 0;
                *slot = device;
            }
        }
    }
    return !ferror(file);
}

static int status(int device, char dir) {
    char path[96], line[128];
    snprintf(path,sizeof(path),"/proc/asound/card0/pcm%d%c/sub0/status",device,dir);
    FILE *f=fopen(path,"r");
    if (!f) return -1;
    int state=0;
    if (fgets(line,sizeof(line),f)) {
        if (!strcmp(line,"state: RUNNING\n")) state=1;
        else if (!strncmp(line,"closed",6)) state=2;
    }
    fclose(f);
    return state;
}
static Session *live(void) {
    Session *found=NULL;
    for (unsigned i=0;i<COUNT;i++) {
        Session *s=&sessions[i];
        if (s->voice<0) continue;
        int p=status(s->voice,'p'), c=status(s->voice,'c');
        if (p<0 && c<0) return NULL;
        if (p==1 || c==1) {
            if (found) return NULL;
            found=s;
        }
    }
    return found;
}
static int pairs(Session *s) {
    int mask=0;
    for (int j=0;j<2;j++)
        if (s->input[j]>=0 && s->output[j]>=0 && status(s->input[j],'c')==2 &&
                status(s->output[j],'p')==2) mask |= 1<<j;
    return mask;
}
static void *control(void *mixer,Session *s) {
    void *ctl=mixer_get_ctl_by_name(mixer,s->control);
    return ctl && mixer_ctl_get_num_values(ctl)==3 && mixer_ctl_get_type(ctl)==1 ? ctl : NULL;
}
static void *open_pcm(int id,unsigned flags) {
    Config cfg={1,16000,320,2,0,320,640,0,0,0};
    void *p=pcm_open(0,id,flags,&cfg);
    return p && pcm_is_ready(p) && cfg.period==320 && cfg.periods==2 && !pcm_prepare(p) ? p : NULL;
}
static int receive(unsigned char *dst,size_t bytes,int timeout) {
    struct pollfd fd={.fd=0,.events=POLLIN};
    while (bytes) {
        if (poll(&fd,1,timeout)!=1 || fd.revents!=POLLIN) return 0;
        ssize_t n=read(0,dst,bytes);
        if (n<=0) return 0;
        dst+=n; bytes-=n;
    }
    return 1;
}
// 'D' + capability mask is a read-only probe. No setup until a fresh start
// byte arrives. The caller must respond to each packet within the deadline.
static int unavailable(int reason) {
    unsigned char hello[]={'D',0,(unsigned char)reason};
    return write(1,hello,3)==3 ? 0 : 1;
}
static int run(void) {
    FILE *f=fopen("/proc/asound/pcm","r");
    if (!f) return unavailable(1);
    int ok=inventory(f);
    fclose(f);
    if (!ok) return unavailable(1);
    Session *s=live();
    if (!s) return unavailable(2);
    int offered=pairs(s);
    if (!offered) return unavailable(3);
    void *m=load_library()?mixer_open(0):NULL;
    if (!m || !control(m,s)) return unavailable(4);
    unsigned char hello[]={'D',(unsigned char)offered}, mask;
    if (write(1,hello,2)!=2 || !receive(&mask,1,3000)) return 0;
    if (!mask || (mask & ~offered) || live()!=s || (mask & ~pairs(s))) return 1;
    void *ctl=control(m,s), *in[2]={0}, *out[2]={0};
    if (!ctl) return 1;
    for (int j=0;j<2;j++) if (mask & (1<<j)) {
        long values[]={j+1,OUT_IN,16000};
        if (mixer_ctl_set_array(ctl,values,3)) return 1;
    }
    for (int j=0;j<2;j++) if (mask & (1<<j)) {
        in[j]=open_pcm(s->input[j],PCM_IN);
        if (!in[j]) return 1;
        out[j]=open_pcm(s->output[j],4); // PCM_NORESTART
        if (!out[j]) return 1;
    }
    unsigned char packet[1+2*BYTES];
    for (unsigned cycle=0;;cycle++) {
        alarm(1);
        if (cycle%10==0 && live()!=s) return 1;
        packet[0]=mask;
        int size=1;
        for (int j=0;j<2;j++) if (in[j]) {
            if (pcm_read(in[j],packet+size,BYTES)) return 1;
            size+=BYTES;
        }
        if (write(1,packet,size)!=size || !receive(packet,size,cycle?35:100) || packet[0]!=mask) return 1;
        int pos=1;
        for (int j=0;j<2;j++) if (out[j]) {
            if (pcm_write(out[j],packet+pos,BYTES)) return 1;
            pos+=BYTES;
        }
    }
}
#ifndef HOST_VOICE_TEST
int main(int argc,char **argv) {
    (void)argv;
    if (argc!=1 || prctl(PR_SET_DUMPABLE,0)) return 1;
    signal(SIGALRM,SIG_DFL);
    sigset_t timers;
    sigemptyset(&timers);
    sigaddset(&timers,SIGALRM);
    if (sigprocmask(SIG_UNBLOCK,&timers,NULL)) return 1;
    alarm(5);
    // Process exit closes the HPCM descriptors, which stops DSP host processing.
    return run();
}
#endif
