// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefCallback_N.h"
#include "include/cef_callback.h"
#include "jni_scoped_helpers.h"

namespace {

CefRefPtr<CefCallback> TakeSelf(JNIEnv* env, jobject obj) {
  // Take the reference added in ResourceHandler.
  return GetCefFromJNICallback<CefCallback>(env, obj, "CefCallback", true);
}

}  // namespace

JNIEXPORT void JNICALL
Java_org_cef_callback_CefCallback_1N_N_1Continue(JNIEnv* env,
                                                 jobject obj,
                                                 jlong self) {
  CefRefPtr<CefCallback> callback = TakeSelf(env, obj);
  if (!callback)
    return;
  callback->Continue();
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefCallback_1N_N_1Cancel(JNIEnv* env,
                                               jobject obj,
                                               jlong self) {
  CefRefPtr<CefCallback> callback = TakeSelf(env, obj);
  if (!callback)
    return;
  callback->Cancel();
}
