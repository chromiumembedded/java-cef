// Copyright (c) 2016 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#ifndef JCEF_NATIVE_CONTEXT_H_
#define JCEF_NATIVE_CONTEXT_H_
#pragma once

#include <jni.h>

#include "include/base/cef_macros.h"
#include "include/base/cef_thread_checker.h"

#include "temp_window.h"

#if defined(OS_MACOSX)
#include "include/wrapper/cef_library_loader.h"
#endif

class Context {
 public:
  static void Create();
  static void Destroy();

  // Returns the singleton instance of this object.
  static Context* GetInstance();

  bool PreInitialize(JNIEnv* env, jobject c);
  bool Initialize(JNIEnv* env,
                  jobject c,
                  jobject appHandler,
                  jobject jsettings);
  void OnContextInitialized();
#if defined(OS_MACOSX)
  void OnContextShutdown();
#endif
  void DoMessageLoopWork();
  void Shutdown(JNIEnv* env, jobject app);
  cef_color_t GetOpaqueBackgroundColor() const {
    return opaque_background_color_;
  }

 private:
  Context();
  ~Context();

  bool external_message_pump_;
  cef_color_t opaque_background_color_ = CefColorSetARGB(255, 255, 255, 255);
  base::ThreadChecker thread_checker_;

  std::unique_ptr<TempWindow> temp_window_;

  DISALLOW_COPY_AND_ASSIGN(Context);
};

#endif  // JCEF_NATIVE_CONTEXT_H_
