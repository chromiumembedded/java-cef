// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefQueryCallback_N.h"
#include "include/wrapper/cef_message_router.h"
#include "jni_scoped_helpers.h"
#include "jni_util.h"

namespace {

using CefQueryCallback = CefMessageRouterBrowserSide::Callback;

// |take| removes the reference added in ClientHandler::OnQuery.
CefRefPtr<CefQueryCallback> GetSelf(JNIEnv* env, jobject obj, bool take) {
  return GetCefFromJNICallback<CefQueryCallback>(env, obj, "CefQueryCallback",
                                                 take);
}

}  // namespace

JNIEXPORT void JNICALL
Java_org_cef_callback_CefQueryCallback_1N_N_1Success(JNIEnv* env,
                                                     jobject obj,
                                                     jlong self,
                                                     jstring response,
                                                     jboolean persistent) {
  CefRefPtr<CefQueryCallback> callback = GetSelf(env, obj, !persistent);
  if (!callback)
    return;
  callback->Success(GetJNIString(env, response));
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefQueryCallback_1N_N_1SuccessBinary(
    JNIEnv* env,
    jobject obj,
    jlong self,
    jobject response,
    jboolean persistent) {
  CefRefPtr<CefQueryCallback> callback = GetSelf(env, obj, false);
  if (!callback)
    return;
  jboolean isDirect = JNI_TRUE;
  if (response)
    JNI_CALL_BOOLEAN_METHOD(isDirect, env, response, "isDirect", "()Z");
  // Take the callback right before it is executed, so that it stays usable if
  // there is no memory for the data. Nothing is left to do if another thread
  // has executed it in the meantime.
  if (isDirect != JNI_FALSE) {
    if (persistent || GetSelf(env, obj, true)) {
      callback->Success(GetJNIByteBufferData(env, response),
                        GetJNIByteBufferLength(env, response));
    }
  } else {
    ScopedJNIObjectResult responseArrayObj(env);
    jint responseOffset = 0;
    jint responseLength = 0;
    JNI_CALL_METHOD(env, response, "array", "()[B", Object, responseArrayObj);
    JNI_CALL_METHOD(env, response, "arrayOffset", "()I", Int, responseOffset);
    JNI_CALL_METHOD(env, response, "capacity", "()I", Int, responseLength);
    jbyteArray responseArray = static_cast<jbyteArray>(responseArrayObj.get());
    if (!responseArray) {
      if (GetSelf(env, obj, true)) {
        callback->Failure(-1,
                          "Binary response has no accessible backing array");
      }
      return;
    }
    jsize responseArrayLength = env->GetArrayLength(responseArray);
    if (responseOffset < 0 || responseOffset > responseArrayLength ||
        responseLength < 0 ||
        responseLength > responseArrayLength - responseOffset) {
      if (GetSelf(env, obj, true))
        callback->Failure(-1, "Invalid binary response array bounds");
      return;
    }
    if (responseLength == 0) {
      if (persistent || GetSelf(env, obj, true))
        callback->Success(nullptr, 0);
    } else {
      // isCopy is ignored
      jboolean isCopy = JNI_FALSE;
      jbyte* responseBytes = env->GetByteArrayElements(responseArray, &isCopy);
      if (!responseBytes)
        return;
      if (persistent || GetSelf(env, obj, true)) {
        callback->Success(static_cast<void*>(responseBytes + responseOffset),
                          static_cast<size_t>(responseLength));
      }
      // JNI_ABORT: no need to copy back the data
      env->ReleaseByteArrayElements(responseArray, responseBytes, JNI_ABORT);
    }
  }
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefQueryCallback_1N_N_1Failure(JNIEnv* env,
                                                     jobject obj,
                                                     jlong self,
                                                     jint error_code,
                                                     jstring error_message) {
  CefRefPtr<CefQueryCallback> callback = GetSelf(env, obj, true);
  if (!callback)
    return;
  callback->Failure(error_code, GetJNIString(env, error_message));
}
