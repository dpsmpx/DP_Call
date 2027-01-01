// SPDX-License-Identifier: GPL-3.0-only
// Exercise the actual parser and handshake against a synthetic ASoC card.
// No sound device, phone number, su or real audio involved.
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <poll.h>
#include <dlfcn.h>
static int scenario, commands, delivered;
static FILE *card(const char *path, const char *mode) {
    assert(!strcmp(mode,"r"));
    FILE *f=tmpfile();
    assert(f);
    if (!strcmp(path,"/proc/asound/pcm")) {
        fputs("00-00: MultiMedia1 : : playback 1 : capture 1\n"
              "00-01: VoiceMMode1 : : playback 1 : capture 1\n"
              "00-02: VOLTE : : playback 1 : capture 1\n"
              "00-03: VoiceMMode1 HOST RX CAPTURE : : capture 1\n"
              "00-04: VoiceMMode1 HOST TX CAPTURE : : capture 1\n",f);
        if (scenario!=1) fputs("00-05: VoiceMMode1 HOST RX PLAYBACK : : playback 1\n"
                               "00-06: VoiceMMode1 HOST TX PLAYBACK : : playback 1\n",f);
        if (scenario==3) fputs("00-07: VoiceMMode1 HOST TX PLAYBACK : : playback 1\n",f);
    } else {
        int active=strstr(path,"pcm1p")!=NULL || (scenario==2 && strstr(path,"pcm2p"));
        fputs(active?"state: RUNNING\n":"closed\n",f);
    }
    rewind(f);
    return f;
}
#ifndef SIM_PIPE_TEST
static int requests;
static ssize_t reply(int fd,void *dst,size_t n) {
    assert(fd==0);
    memset(dst,0,n);
    ((unsigned char*)dst)[0]=(scenario==4 ? 4 : 3);
    return n;
}
static ssize_t send_packet(int fd,const void *src,size_t n) {
    const unsigned char *p=src;
    assert(fd==1);
    if (n==3) {
        assert(p[0]=='D' && p[1]==0);
        assert((scenario==1 && p[2]==3) || (scenario==2 && p[2]==2) || (scenario==3 && p[2]==1));
    } else if(n==2) {
        assert(p[0]=='D' && p[1]==3);
    } else {
        assert(n==1281 && p[0]==3 && p[1]==3 && p[641]==4);
    }
    requests++;
    return n;
}
static int waiting(struct pollfd *fd,nfds_t n,int timeout) {
    assert(n==1 && timeout>0);
    fd->revents=POLLIN;
    return scenario==5 && requests>1 ? 0 : 1;
}
#endif
static void *fake_lib(const char *name,int flags) {return (void *)1;}
static void *symbol(void *lib,const char *name);
#define HOST_VOICE_TEST
#define fopen card
#ifndef SIM_PIPE_TEST
#define read reply
#define write send_packet
#define poll waiting
#endif
#define dlopen fake_lib
#define dlsym symbol
#include "host_voice.c"
#undef fopen
#undef read
#undef write
#undef poll
static void *mix(unsigned card) {assert(!card); return (void *)1;}
static void *lookup(void *m,const char *key) {
    assert(!strcmp(key,"HPCM_VMMode1 tappoint direction samplerate")); return m;
}
static unsigned count(void *ctl) {return 3;}
static int yes(void *ctl) {return 1;}
static int prepare(void *pcm) {return 0;}
static int set(void *ctl,const void *values,size_t n) {
    const long *x=values;
    commands++;
    assert(n==3 && x[0]==commands && x[1]==2 && x[2]==16000);
    return 0;
}
static int ids[8];
static void *open_test(unsigned card,unsigned id,unsigned flags,Config *cfg) {
    assert(card==0 && id>=3 && id<=6 && cfg->rate==16000 && cfg->period==320);
    assert((flags==PCM_IN)==(id<5));
    ids[id]=id;
    return &ids[id];
}
#ifdef SIM_PIPE_TEST
// Use the same packet deadlines and actual process pipes as on Android.
// Only the card and tinyalsa functions are simulated. No privilege required.
static FILE *wave[2], *expected[2];
static int get(void *pcm,void *data,unsigned n) {
    if (delivered>=404) return -1;
    int i=*(int*)pcm-3;
    assert(i>=0 && i<2 && n==640);
    if (!i) usleep(20000);
    if (delivered>=400) memset(data,0,n);
    else assert(fread(data,1,n,wave[i])==n);
    return 0;
}
static int put(void *pcm,const void *data,unsigned n) {
    int i=*(int*)pcm-5;
    assert(i==delivered%2 && n==640);
    unsigned char buf[640];
    assert(fread(buf,1,n,expected[i])==n && !memcmp(data,buf,n));
    delivered++;
    return 0;
}
#else
static int get(void *pcm,void *data,unsigned n) {
    if (delivered) return -1;
    assert(n==640);
    memset(data,*(int*)pcm,n);
    return 0;
}
static int put(void *pcm,const void *data,unsigned n) {
    assert(*(int*)pcm==5+delivered && n==640 && !((const unsigned char*)data)[0]);
    delivered++;
    return 0;
}
#endif
static void *symbol(void *lib,const char *name) {
#define MOCK(f,v) if (!strcmp(name,#f)) return (void*)v
    MOCK(mixer_open,mix); MOCK(mixer_get_ctl_by_name,lookup); MOCK(mixer_ctl_get_num_values,count);
    MOCK(mixer_ctl_get_type,yes); MOCK(mixer_ctl_set_array,set); MOCK(pcm_open,open_test);
    MOCK(pcm_is_ready,yes); MOCK(pcm_prepare,prepare); MOCK(pcm_read,get); MOCK(pcm_write,put);
    return NULL;
}
int main(void) {
#ifdef SIM_PIPE_TEST
    wave[0]=fopen("fan-160.in","rb");
    wave[1]=fopen("typing-160.in","rb");
    expected[0]=fopen("fan-sim.out","rb");
    expected[1]=fopen("typing-sim.out","rb");
    assert(wave[0] && wave[1] && expected[0] && expected[1]);
    run();
    fprintf(stderr,"SIM adapter frames matched: %d / 404\n",delivered);
    return (delivered==404 && commands==2) ? 0 : 1;
#else
    Session initial[COUNT];
    memcpy(initial,sessions,sizeof(sessions));
    for (scenario=0;scenario<6;scenario++) {
        memcpy(sessions,initial,sizeof(sessions));
        requests=commands=delivered=0;
        run();
        alarm(0);
        assert(requests>0);
        assert(delivered==(scenario==0?2:0));
        assert(commands==((scenario==0 || scenario==5)?2:0));
    }
    puts("Host PCM adapter: 6 simulated scenarios passed");
#endif
}
