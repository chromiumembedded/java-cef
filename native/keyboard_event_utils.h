// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#ifndef JCEF_NATIVE_KEYBOARD_EVENT_UTILS_H_
#define JCEF_NATIVE_KEYBOARD_EVENT_UTILS_H_

#include <jni.h>

#include "include/cef_browser.h"

// Convert AWT's resolved logical key/text without consulting another layout.
bool GetCefKeyboardEvent(JNIEnv* env,
                         jobject key_event,
                         CefKeyboardInputEvent& result);

#endif  // JCEF_NATIVE_KEYBOARD_EVENT_UTILS_H_
