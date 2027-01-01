// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefPrintDialogCallback_N.h"
#include "include/cef_print_handler.h"
#include "jni_scoped_helpers.h"

namespace {

CefRefPtr<CefPrintDialogCallback> TakeSelf(JNIEnv* env, jobject obj) {
  // Take the reference added in PrintHandler::OnPrintDialog.
  return GetCefFromJNICallback<CefPrintDialogCallback>(
      env, obj, "CefPrintDialogCallback", true);
}

}  // namespace

JNIEXPORT void JNICALL
Java_org_cef_callback_CefPrintDialogCallback_1N_N_1Continue(
    JNIEnv* env,
    jobject obj,
    jlong self,
    jobject jprintsettings) {
  CefRefPtr<CefPrintDialogCallback> callback = TakeSelf(env, obj);
  if (!callback)
    return;

  CefRefPtr<CefPrintSettings> settings = GetCefFromJNIObject<CefPrintSettings>(
      env, jprintsettings, "CefPrintSettings");
  if (settings) {
    callback->Continue(settings);
  } else {
    callback->Cancel();
  }
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefPrintDialogCallback_1N_N_1Cancel(JNIEnv* env,
                                                          jobject obj,
                                                          jlong self) {
  CefRefPtr<CefPrintDialogCallback> callback = TakeSelf(env, obj);
  if (!callback)
    return;
  callback->Cancel();
}
