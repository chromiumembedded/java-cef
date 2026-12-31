// Copyright (c) 2015 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "util.h"

#include <X11/Xlib.h>
#undef Success

#include <mutex>

#include "include/base/cef_callback.h"
#include "include/base/cef_logging.h"

#include "jni_util.h"
#include "temp_window.h"

namespace util {

namespace {

void X_XMoveResizeWindow(unsigned long browserHandle,
                         int x,
                         int y,
                         unsigned int width,
                         unsigned int height) {
  ::Display* xdisplay = (::Display*)TempWindow::GetDisplay();
  XMoveResizeWindow(xdisplay, browserHandle, 0, 0, width, height);
  XFlush(xdisplay);
}

// Can be called on any thread. CEF's display is only for the UI thread, so this
// uses a display of its own.
void X_XReparentWindow(unsigned long browserHandle,
                       unsigned long parentDrawable) {
  static std::mutex lock;
  std::lock_guard<std::mutex> guard(lock);
  static ::Display* xdisplay = XOpenDisplay(nullptr);
  if (!xdisplay) {
    LOG(ERROR) << "Cannot move the browser window: no X display";
    return;
  }
  XReparentWindow(xdisplay, browserHandle, parentDrawable, 0, 0);
  // Return after the X server has moved the window.
  XSync(xdisplay, False);
}

}  // namespace

// This function is called by LifeSpanHandler::OnAfterCreated().
void AddCefBrowser(CefRefPtr<CefBrowser> browser) {
  // TODO(jcef): Implement this function stub to do some platform dependent
  // tasks for the browser reference like registering mouse events.

  UNUSED(browser);
}

// This function is called by LifeSpanHandler::DoClose().
void DestroyCefBrowser(CefRefPtr<CefBrowser> browser) {
  browser->GetHost()->CloseBrowser(true);
}

CefWindowHandle GetWindowHandle(JNIEnv* env, jobject canvas) {
  return GetDrawableOfCanvas(canvas, env);
}

void SetParent(CefWindowHandle browserHandle,
               CefWindowHandle parentHandle,
               base::OnceClosure callback) {
  if (parentHandle == kNullWindowHandle)
    parentHandle = TempWindow::GetWindowHandle();
  if (parentHandle != kNullWindowHandle && browserHandle != kNullWindowHandle)
    X_XReparentWindow(browserHandle, parentHandle);
  std::move(callback).Run();
}

void ClearBrowserFocus(CefWindowHandle browserHandle) {
  if (browserHandle == kNullWindowHandle)
    return;
  ::Display* xdisplay = (::Display*)TempWindow::GetDisplay();
  ::Window focused = None;
  int revert_to = RevertToParent;
  XGetInputFocus(xdisplay, &focused, &revert_to);

  // Find whether |focused| is inside the browser and the browser's parent.
  ::Window parent = None;
  for (::Window current = focused; current != None && current != PointerRoot;) {
    ::Window root = None, current_parent = None;
    ::Window* children = nullptr;
    unsigned int count = 0;
    if (!XQueryTree(xdisplay, current, &root, &current_parent, &children,
                    &count)) {
      break;
    }
    if (children)
      XFree(children);
    if (current == browserHandle) {
      parent = current_parent;
      break;
    }
    if (current == root)
      break;
    current = current_parent;
  }

  // CEF ignores SetFocus(false) for windowed browsers. If this browser owns X
  // focus, give it back to the AWT parent so AWT receives keyboard input.
  if (parent == None)
    return;
  XSetInputFocus(xdisplay, parent, RevertToParent, CurrentTime);

  XFlush(xdisplay);
}

void SetWindowBounds(CefWindowHandle browserHandle,
                     const CefRect& contentRect) {
  X_XMoveResizeWindow(browserHandle, contentRect.x, contentRect.y,
                      contentRect.width, contentRect.height);
}

void SetWindowSize(CefWindowHandle browserHandle, int width, int height) {
  X_XMoveResizeWindow(browserHandle, 0, 0, width, height);
}

}  // namespace util
