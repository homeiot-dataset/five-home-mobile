// JNI bridge: 앱이 켜질 때 Genie 대화를 한 번 만들고, 명령마다 query 만 보낸다.
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include "genie_api.h"

#define TAG "FiveHomeGenie"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

static void on_log(const GenieLog_Handle_t h, const char* fmt, GenieLog_Level_t lv, uint64_t ts, va_list a) {
  (void)h; (void)ts;
  int prio = lv == GENIE_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : lv == GENIE_LOG_LEVEL_WARN ? ANDROID_LOG_WARN : ANDROID_LOG_INFO;
  __android_log_vprint(prio, TAG, fmt, a);
}

typedef struct { GenieDialogConfig_Handle_t cfg; GenieDialog_Handle_t dlg; } Engine;
typedef struct { char* buf; size_t len, cap; } Out;

static void on_token(const char* resp, const GenieDialog_SentenceCode_t code, const void* ud) {
  Out* o = (Out*)ud;
  (void)code;
  if (!resp) return;
  size_t n = strlen(resp);
  if (o->len + n + 1 > o->cap) {
    size_t cap = (o->cap ? o->cap * 2 : 256) + n;
    char* p = realloc(o->buf, cap);
    if (!p) return;
    o->buf = p; o->cap = cap;
  }
  memcpy(o->buf + o->len, resp, n);
  o->len += n;
  o->buf[o->len] = 0;
}

JNIEXPORT jlong JNICALL
Java_com_fivehome_app_GenieNative_create(JNIEnv* env, jclass clazz, jstring configJson) {
  (void)clazz;
  const char* json = (*env)->GetStringUTFChars(env, configJson, NULL);
  Engine* e = calloc(1, sizeof(Engine));
  Genie_Status_t st = GenieDialogConfig_createFromJson(json, &e->cfg);
  (*env)->ReleaseStringUTFChars(env, configJson, json);
  if (st != GENIE_STATUS_SUCCESS) { LOGE("config error %d", st); free(e); return 0; }
  GenieLog_Handle_t lg = NULL;  // Genie/QNN 내부 로그를 logcat(FiveHomeGenie)으로 보낸다
  if (GenieLog_create(NULL, on_log, GENIE_LOG_LEVEL_INFO, &lg) == GENIE_STATUS_SUCCESS && lg)
    GenieDialogConfig_bindLogger(e->cfg, lg);
  st = GenieDialog_create(e->cfg, &e->dlg);
  if (st != GENIE_STATUS_SUCCESS) { LOGE("create error %d", st); GenieDialogConfig_free(e->cfg); free(e); return 0; }
  LOGI("Genie dialog ready");
  return (jlong)(intptr_t)e;
}

JNIEXPORT jstring JNICALL
Java_com_fivehome_app_GenieNative_query(JNIEnv* env, jclass clazz, jlong handle, jstring prompt) {
  (void)clazz;
  Engine* e = (Engine*)(intptr_t)handle;
  if (!e) return NULL;
  const char* p = (*env)->GetStringUTFChars(env, prompt, NULL);
  Out o = {NULL, 0, 0};
  Genie_Status_t st = GenieDialog_query(e->dlg, p, GENIE_DIALOG_SENTENCE_COMPLETE, on_token, &o);
  (*env)->ReleaseStringUTFChars(env, prompt, p);
  GenieDialog_reset(e->dlg);  // 다음 명령과 문맥이 섞이지 않게 KV 캐시를 비운다
  if (st != GENIE_STATUS_SUCCESS) { LOGE("query error %d", st); free(o.buf); return NULL; }
  jstring r = (*env)->NewStringUTF(env, o.buf ? o.buf : "");
  free(o.buf);
  return r;
}

JNIEXPORT void JNICALL
Java_com_fivehome_app_GenieNative_free(JNIEnv* env, jclass clazz, jlong handle) {
  (void)env; (void)clazz;
  Engine* e = (Engine*)(intptr_t)handle;
  if (!e) return;
  GenieDialog_free(e->dlg);
  GenieDialogConfig_free(e->cfg);
  free(e);
}
