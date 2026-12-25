// The same inside a process of the app, in case Google's service doesn't answer a separate program.
#include <jni.h>
#include <unistd.h>

int tpu_chat(int in, int out, const char *model, const char *tokenizer, const char *pretending);

JNIEXPORT jint JNICALL Java_com_bspblueprint_aihelper_tpu_TpuInside_tpuChat(JNIEnv *env, jclass c, jint in, jint out, jint err, jstring model, jstring tokenizer, jstring pretending) {
  (void)c;
  const char *m = (*env)->GetStringUTFChars(env, model, NULL), *t = (*env)->GetStringUTFChars(env, tokenizer, NULL), *p = (*env)->GetStringUTFChars(env, pretending, NULL);
  dup2(err, 1); dup2(err, 2);
  const int r = tpu_chat(in, out, m, t, p);
  (*env)->ReleaseStringUTFChars(env, model, m); (*env)->ReleaseStringUTFChars(env, tokenizer, t); (*env)->ReleaseStringUTFChars(env, pretending, p);
  return r;
}
