// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "drag_handler.h"

#include <limits>

#include "jni_util.h"

DragHandler::DragHandler(JNIEnv* env, jobject handler)
    : handle_(env, handler) {}

bool DragHandler::OnDragEnter(CefRefPtr<CefBrowser> browser,
                              CefRefPtr<CefDragData> dragData,
                              CefDragHandler::DragOperationsMask mask) {
  ScopedJNIEnv env;
  if (!env)
    return false;

  ScopedJNIBrowser jbrowser(env, browser);
  ScopedJNIDragData jdragData(env, dragData);
  jdragData.SetTemporary();
  jboolean result = JNI_FALSE;

  JNI_CALL_METHOD(
      env, handle_, "onDragEnter",
      "(Lorg/cef/browser/CefBrowser;Lorg/cef/callback/CefDragData;I)Z", Boolean,
      result, jbrowser.get(), jdragData.get(), (jint)mask);

  return (result != JNI_FALSE);
}

void DragHandler::OnDraggableRegionsChanged(
    CefRefPtr<CefBrowser> browser,
    CefRefPtr<CefFrame> frame,
    const std::vector<CefDraggableRegion>& regions) {
  ScopedJNIEnv env;
  if (!env ||
      regions.size() > static_cast<size_t>(std::numeric_limits<jsize>::max()))
    return;
  ScopedJNIBrowser jbrowser(env, browser);
  ScopedJNIFrame jframe(env, frame);
  jframe.SetTemporary();
  ScopedJNIClass cls(env, "org/cef/misc/CefDraggableRegion");
  if (!cls)
    return;
  ScopedJNIObjectLocal array(
      env,
      env->NewObjectArray(static_cast<jsize>(regions.size()), cls, nullptr));
  if (!array)
    return;
  for (size_t i = 0; i < regions.size(); ++i) {
    const auto& region = regions[i];
    ScopedJNIObjectLocal value(
        env, NewJNIObject(env, "org/cef/misc/CefDraggableRegion", "(IIIIZ)V",
                          region.bounds.x, region.bounds.y, region.bounds.width,
                          region.bounds.height,
                          region.draggable ? JNI_TRUE : JNI_FALSE));
    if (!value)
      return;
    env->SetObjectArrayElement(static_cast<jobjectArray>(array.get()),
                               static_cast<jsize>(i), value);
  }
  JNI_CALL_VOID_METHOD(env, handle_, "onDraggableRegionsChanged",
                       "(Lorg/cef/browser/CefBrowser;Lorg/cef/browser/CefFrame;"
                       "[Lorg/cef/misc/CefDraggableRegion;)V",
                       jbrowser.get(), jframe.get(), array.get());
}
