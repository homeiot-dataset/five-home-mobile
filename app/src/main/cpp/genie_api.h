/* libGenie.so (QAIRT 2.40) 에서 쓰는 함수만 선언한다.
 * 공식 헤더(GenieCommon.h, GenieDialog.h)가 배포 묶음에 없어 공개 API 시그니처로 직접 선언.
 * 보드 시험(test_genie)으로 genie-t2t-run 과 같은 출력이 나오는지 확인한 뒤 앱에 쓴다. */
#pragma once
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef int32_t Genie_Status_t;
#define GENIE_STATUS_SUCCESS 0

typedef const struct _GenieDialogConfig_Handle_t* GenieDialogConfig_Handle_t;
typedef const struct _GenieDialog_Handle_t* GenieDialog_Handle_t;

typedef enum {
  GENIE_DIALOG_SENTENCE_COMPLETE = 0,
  GENIE_DIALOG_SENTENCE_BEGIN = 1,
  GENIE_DIALOG_SENTENCE_CONTINUE = 2,
  GENIE_DIALOG_SENTENCE_END = 3,
  GENIE_DIALOG_SENTENCE_ABORT = 4,
} GenieDialog_SentenceCode_t;

typedef void (*GenieDialog_QueryCallback_t)(const char* response,
                                            const GenieDialog_SentenceCode_t sentenceCode,
                                            const void* userData);

Genie_Status_t GenieDialogConfig_createFromJson(const char* str, GenieDialogConfig_Handle_t* configHandle);
Genie_Status_t GenieDialogConfig_free(const GenieDialogConfig_Handle_t configHandle);
Genie_Status_t GenieDialog_create(const GenieDialogConfig_Handle_t configHandle, GenieDialog_Handle_t* dialogHandle);
Genie_Status_t GenieDialog_query(const GenieDialog_Handle_t dialogHandle, const char* queryStr,
                                 const GenieDialog_SentenceCode_t sentenceCode,
                                 const GenieDialog_QueryCallback_t callback, const void* userData);
Genie_Status_t GenieDialog_reset(const GenieDialog_Handle_t dialogHandle);
Genie_Status_t GenieDialog_free(const GenieDialog_Handle_t dialogHandle);

#ifdef __cplusplus
}
#endif

/* 로그 (GenieLog.h) */
#include <stdarg.h>
#ifdef __cplusplus
extern "C" {
#endif
typedef const struct _GenieLog_Handle_t* GenieLog_Handle_t;
typedef enum { GENIE_LOG_LEVEL_ERROR = 1, GENIE_LOG_LEVEL_WARN = 2, GENIE_LOG_LEVEL_INFO = 3, GENIE_LOG_LEVEL_VERBOSE = 4 } GenieLog_Level_t;
typedef void (*GenieLog_Callback_t)(const GenieLog_Handle_t handle, const char* fmt, GenieLog_Level_t level,
                                    uint64_t timestamp, va_list args);
Genie_Status_t GenieLog_create(const void* configHandle, const GenieLog_Callback_t callback,
                               const GenieLog_Level_t logLevel, GenieLog_Handle_t* logHandle);
Genie_Status_t GenieDialogConfig_bindLogger(const GenieDialogConfig_Handle_t configHandle, const GenieLog_Handle_t logHandle);
#ifdef __cplusplus
}
#endif
