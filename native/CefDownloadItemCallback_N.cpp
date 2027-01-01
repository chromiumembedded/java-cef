// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefDownloadItemCallback_N.h"
#include "include/cef_download_handler.h"
#include "jni_scoped_helpers.h"

namespace {

// |take| removes the reference added in DownloadHandler::OnDownloadUpdated.
CefRefPtr<CefDownloadItemCallback> GetSelf(JNIEnv* env,
                                           jobject obj,
                                           bool take) {
  return GetCefFromJNICallback<CefDownloadItemCallback>(
      env, obj, "CefDownloadItemCallback", take);
}

}  // namespace

JNIEXPORT void JNICALL
Java_org_cef_callback_CefDownloadItemCallback_1N_N_1Cancel(JNIEnv* env,
                                                           jobject obj,
                                                           jlong self) {
  CefRefPtr<CefDownloadItemCallback> callback = GetSelf(env, obj, true);
  if (!callback)
    return;
  callback->Cancel();
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefDownloadItemCallback_1N_N_1Pause(JNIEnv* env,
                                                          jobject obj,
                                                          jlong self) {
  CefRefPtr<CefDownloadItemCallback> callback = GetSelf(env, obj, false);
  if (!callback)
    return;
  callback->Pause();
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefDownloadItemCallback_1N_N_1Resume(JNIEnv* env,
                                                           jobject obj,
                                                           jlong self) {
  CefRefPtr<CefDownloadItemCallback> callback = GetSelf(env, obj, false);
  if (!callback)
    return;
  callback->Resume();
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefDownloadItemCallback_1N_N_1Dispose(JNIEnv* env,
                                                            jobject obj,
                                                            jlong self) {
  CefRefPtr<CefDownloadItemCallback> callback = GetSelf(env, obj, true);
  if (!callback)
    return;
  // Intentionally not executing any callback methods here.
}
