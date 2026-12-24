#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "sherpa-onnx/c-api/c-api.h"
static double now(){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec*1e3+t.tv_nsec/1e6;}
// bench kind threads enc dec join tokens wavs...   prints: name|audio_ms|work_ms|after_end_ms|first_text_audio_ms|text
int main(int c,char**v){
  const char*k=v[1];int th=atoi(v[2]);
  int online=!strncmp(k,"online",6);
  const SherpaOnnxOnlineRecognizer*on=0;const SherpaOnnxOfflineRecognizer*off=0;double l=now();
  if(online){SherpaOnnxOnlineRecognizerConfig g;memset(&g,0,sizeof g);g.feat_config.sample_rate=16000;g.feat_config.feature_dim=80;
    g.model_config.transducer.encoder=v[3];g.model_config.transducer.decoder=v[4];g.model_config.transducer.joiner=v[5];g.model_config.tokens=v[6];g.model_config.num_threads=th;g.model_config.provider="cpu";
    g.decoding_method="greedy_search";on=SherpaOnnxCreateOnlineRecognizer(&g);}
  else{SherpaOnnxOfflineRecognizerConfig g;memset(&g,0,sizeof g);g.feat_config.sample_rate=16000;g.feat_config.feature_dim=80;g.model_config.tokens=v[6];g.model_config.num_threads=th;g.model_config.provider="cpu";g.decoding_method="greedy_search";
    if(!strcmp(k,"whisper")){g.model_config.whisper.encoder=v[3];g.model_config.whisper.decoder=v[4];g.model_config.whisper.language="en";g.model_config.whisper.task="transcribe";g.model_config.whisper.tail_paddings=-1;}
    else if(!strcmp(k,"moonshine")){g.model_config.moonshine.encoder=v[3];g.model_config.moonshine.merged_decoder=v[4];}
    else if(!strcmp(k,"tdt")){g.model_config.transducer.encoder=v[3];g.model_config.transducer.decoder=v[4];g.model_config.transducer.joiner=v[5];g.model_config.model_type="nemo_transducer";} else g.model_config.nemo_ctc.model=v[3];
    off=SherpaOnnxCreateOfflineRecognizer(&g);}
  if(!on&&!off)return 1;fprintf(stderr,"load %.0f ms\n",now()-l);
  for(int i=6;i<c;i++){ if(i==6){} int w=i==6?7:i; const SherpaOnnxWave*a=SherpaOnnxReadWave(v[w]);double dur=a->num_samples/16.0,work=0,after=0,first=-1;char txt[4000]="";
    if(online){const SherpaOnnxOnlineStream*s=SherpaOnnxCreateOnlineStream(on);
      for(int p=0;p<a->num_samples;p+=1600){double t=now();int n=a->num_samples-p<1600?a->num_samples-p:1600;SherpaOnnxOnlineStreamAcceptWaveform(s,16000,a->samples+p,n);
        while(SherpaOnnxIsOnlineStreamReady(on,s))SherpaOnnxDecodeOnlineStream(on,s);
        const SherpaOnnxOnlineRecognizerResult*r=SherpaOnnxGetOnlineStreamResult(on,s);if(first<0&&strlen(r->text)>1)first=(p+n)/16.0;SherpaOnnxDestroyOnlineRecognizerResult(r);work+=now()-t;}
      double t=now();static float z[16000];SherpaOnnxOnlineStreamAcceptWaveform(s,16000,z,9600);SherpaOnnxOnlineStreamInputFinished(s);while(SherpaOnnxIsOnlineStreamReady(on,s))SherpaOnnxDecodeOnlineStream(on,s);
      const SherpaOnnxOnlineRecognizerResult*r=SherpaOnnxGetOnlineStreamResult(on,s);strcpy(txt,r->text);SherpaOnnxDestroyOnlineRecognizerResult(r);after=now()-t;work+=after;SherpaOnnxDestroyOnlineStream(s);}
    else{double t=now();const SherpaOnnxOfflineStream*s=SherpaOnnxCreateOfflineStream(off);SherpaOnnxAcceptWaveformOffline(s,16000,a->samples,a->num_samples);SherpaOnnxDecodeOfflineStream(off,s);const SherpaOnnxOfflineRecognizerResult*r=SherpaOnnxGetOfflineStreamResult(s);strcpy(txt,r->text);work=after=now()-t;SherpaOnnxDestroyOfflineRecognizerResult(r);SherpaOnnxDestroyOfflineStream(s);}
    if(i>6)printf("%s|%.0f|%.0f|%.0f|%.0f|%s\n",strrchr(v[w],'/')+1,dur,work,after,first,txt);SherpaOnnxFreeWave(a);}
}
