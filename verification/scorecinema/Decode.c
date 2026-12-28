// Host libwebp, no UI. Compare the same production asset before and after the change.
// cc -O2 Decode.c -l:libwebp.so.7 -o decode && ./decode old.webp new.webp
#define _POSIX_C_SOURCE 200809L
#include <stdio.h>
#include <stdlib.h>
#include <time.h>
#include <stdint.h>
#include <assert.h>
extern uint8_t *WebPDecodeRGBA(const uint8_t *,size_t,int *,int *);
extern void WebPFree(void *);
enum { N=31 };
static double now(void) {
    struct timespec t; clock_gettime(CLOCK_THREAD_CPUTIME_ID,&t);
    return t.tv_sec*1000. + t.tv_nsec/1e6;
}
static int order(const void *a,const void *b) {
    double x=*(const double*)a,y=*(const double*)b;
    return (x>y)-(x<y);
}
int main(int argc,char **argv){
    uint8_t *data[2]; size_t len[2]; int w[2],h[2]; double samples[2][N];
    if(argc!=3) return 2;
    for(int i=0;i<2;i++){
        FILE *f=fopen(argv[i+1],"rb"); if(!f)return 3;
        fseek(f,0,SEEK_END); long n=ftell(f);rewind(f);if(n<=0)return 4;
        len[i]=(size_t)n;data[i]=malloc(len[i]);
        if(!data[i] || fread(data[i],1,len[i],f)!=len[i]) return 5;
        fclose(f);
    }
    for(int r=-3;r<N;r++)for(int k=0;k<2;k++){
        int i=(k+r+4)%2;
        double t=now(); uint8_t *pixels=WebPDecodeRGBA(data[i],len[i],&w[i],&h[i]);
        if(!pixels)return 6;
        WebPFree(pixels);
        if(r>=0)samples[i][r]=now()-t;
    }
    assert(w[0]==w[1] && h[0]==h[1]);
    for(int i=0;i<2;i++){
        qsort(samples[i],N,sizeof(double),order);
        printf("%s %dx%d %zu bytes median %.3f ms p90 %.3f ms\n",
            i?"1.0":"M08.4.5",w[i],h[i],len[i],samples[i][N/2],samples[i][27]);
        free(data[i]);
    }
}
