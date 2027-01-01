// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefAuthCallback_N.h"
#include "include/cef_request_handler.h"
#include "jni_scoped_helpers.h"
#include "jni_util.h"

namespace {

CefRefPtr<CefAuthCallback> TakeSelf(JNIEnv* env, jobject obj) {
  // Take the reference added in RequestHandler::GetAuthCredentials.
  return GetCefFromJNICallback<CefAuthCallback>(env, obj, "CefAuthCallback",
                                                true);
}

}  // namespace

JNIEXPORT void JNICALL
Java_org_cef_callback_CefAuthCallback_1N_N_1Continue(JNIEnv* env,
                                                     jobject obj,
                                                     jlong self,
                                                     jstring username,
                                                     jstring password) {
  CefRefPtr<CefAuthCallback> callback = TakeSelf(env, obj);
  if (!callback)
    return;
  callback->Continue(GetJNIString(env, username), GetJNIString(env, password));
}

JNIEXPORT void JNICALL
Java_org_cef_callback_CefAuthCallback_1N_N_1Cancel(JNIEnv* env,
                                                   jobject obj,
                                                   jlong self) {
  CefRefPtr<CefAuthCallback> callback = TakeSelf(env, obj);
  if (!callback)
    return;
  callback->Cancel();
}
