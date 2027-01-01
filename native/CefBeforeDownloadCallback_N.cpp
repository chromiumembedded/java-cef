// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefBeforeDownloadCallback_N.h"
#include "include/cef_download_handler.h"
#include "jni_scoped_helpers.h"
#include "jni_util.h"

namespace {

CefRefPtr<CefBeforeDownloadCallback> TakeSelf(JNIEnv* env, jobject obj) {
  // Take the reference added in DownloadHandler::OnBeforeDownload.
  return GetCefFromJNICallback<CefBeforeDownloadCallback>(
      env, obj, "CefBeforeDownloadCallback", true);
}

}  // namespace

JNIEXPORT void JNICALL
Java_org_cef_callback_CefBeforeDownloadCallback_1N_N_1Continue(
    JNIEnv* env,
    jobject obj,
    jlong self,
    jstring jdownloadPath,
    jboolean jshowDialog) {
  CefRefPtr<CefBeforeDownloadCallback> callback = TakeSelf(env, obj);
  if (!callback)
    return;
  callback->Continue(GetJNIString(env, jdownloadPath),
                     jshowDialog != JNI_FALSE);
}
