// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefPrintDialogCallback_N.h"
#include "include/cef_print_handler.h"
#include "jni_scoped_helpers.h"
#include "jni_util.h"

namespace {

CefRefPtr<CefPrintDialogCallback> GetSelf(jlong self) {
  return reinterpret_cast<CefPrintDialogCallback*>(self);
}

void ClearSelf(JNIEnv* env, jobject obj) {
  // Clear the reference added in PrintHandler::OnPrintDialog.
  SetCefForJNIObject<CefPrintDialogCallback>(env, obj, nullptr,
                                             "CefPrintDialogCallback");
}

// True for the settings object of PrintHandler::OnPrintSettings.
bool IsOwnedByCef(JNIEnv* env, jobject jprintsettings) {
  ScopedJNIClass cls(env, "org/cef/misc/CefPrintSettings_N");
  int owned = 0;
  return cls &&
         GetJNIFieldBoolean(env, cls, jprintsettings, "ownedByCef_", &owned) &&
         owned;
}

}  // namespace

JNIEXPORT jboolean JNICALL
Java_org_cef_callback_CefPrintDialogCallback_1N_N_1Continue(
    JNIEnv* env,
    jobject obj,
    jlong self,
    jobject jprintsettings) {
  CefRefPtr<CefPrintDialogCallback> callback = GetSelf(self);
  if (!callback)
    return JNI_TRUE;  // The callback was already executed. Nothing to do.

  CefRefPtr<CefPrintSettings> settings = GetCefFromJNIObject<CefPrintSettings>(
      env, jprintsettings, "CefPrintSettings");
  if (settings) {
    // The callback stays usable. The Java caller throws an exception.
    if (IsOwnedByCef(env, jprintsettings))
      return JNI_FALSE;
    callback->Continue(settings);
    // CEF takes the contents of |settings|, maybe later on another thread.
    // Release the Java object now, so that it can't be used a second time.
    SetCefForJNIObject<CefPrintSettings>(env, jprintsettings, nullptr,
                                         "CefPrintSettings");
  } else {
    callback->Cancel();
  }
  ClearSelf(env, obj);
  return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefPrintDialogCallback_1N_N_1Cancel(JNIEnv* env,
                                                          jobject obj,
                                                          jlong self) {
  CefRefPtr<CefPrintDialogCallback> callback = GetSelf(self);
  if (!callback)
    return;
  callback->Cancel();
  ClearSelf(env, obj);
}
