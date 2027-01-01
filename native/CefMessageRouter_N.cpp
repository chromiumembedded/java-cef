// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefMessageRouter_N.h"

#include <atomic>
#include <map>
#include <set>

#include "include/base/cef_callback.h"
#include "include/wrapper/cef_closure_task.h"
#include "include/wrapper/cef_message_router.h"

#include "context.h"
#include "jni_scoped_helpers.h"
#include "jni_util.h"
#include "message_router_handler.h"

namespace {

const char kCefClassName[] = "CefMessageRouter";

CefRefPtr<CefMessageRouter> GetSelf(jlong self) {
  return reinterpret_cast<CefMessageRouter*>(self);
}

CefRefPtr<MessageRouterHandler> GetHandler(JNIEnv* env,
                                           jobject jrouterHandler,
                                           bool allow_create) {
  // CancelPending accepts a null handler to select all handlers on this router.
  if (!jrouterHandler)
    return nullptr;

  // Serialize lookup/reservation with clearing the last registration's JNI
  // binding. Construct the returned reference before releasing the monitor.
  if (env->MonitorEnter(jrouterHandler) != JNI_OK)
    return nullptr;
  ScopedJNIObject<MessageRouterHandler> jrouterHandlerObj(
      env, jrouterHandler, false /* should_delete */,
      "CefMessageRouterHandler");
  CefRefPtr<MessageRouterHandler> handler =
      allow_create ? jrouterHandlerObj.GetOrCreateCefObject()
                   : jrouterHandlerObj.GetCefObject();
  if (allow_create && handler)
    handler->AddRegistration();
  env->MonitorExit(jrouterHandler);
  return handler;
}

using HandlerSet = std::set<CefRefPtr<MessageRouterHandler>>;

// True once a handler was added to any router, which needs a running CEF.
std::atomic_bool g_handler_added{false};

// The handlers that are registered with each router. Only used on the UI
// thread.
std::map<CefMessageRouter*, HandlerSet>& GetRegisteredHandlers() {
  static auto* handlers = new std::map<CefMessageRouter*, HandlerSet>();
  return *handlers;
}

void RemoveHandlerOnUIThread(CefRefPtr<CefMessageRouter> msgRouter,
                             CefRefPtr<MessageRouterHandler> routerHandler) {
  if (!msgRouter->RemoveHandler(routerHandler.get()))
    return;  // Not registered with this router.

  auto it = GetRegisteredHandlers().find(msgRouter.get());
  it->second.erase(routerHandler);
  if (it->second.empty())
    GetRegisteredHandlers().erase(it);
  routerHandler->RemoveRegistration();
}

void RemoveAllHandlersOnUIThread(CefRefPtr<CefMessageRouter> msgRouter) {
  auto it = GetRegisteredHandlers().find(msgRouter.get());
  if (it == GetRegisteredHandlers().end())
    return;  // The router has no handlers.

  const HandlerSet handlers = it->second;
  for (auto& routerHandler : handlers) {
    RemoveHandlerOnUIThread(msgRouter, routerHandler);
  }
}

}  // namespace

JNIEXPORT jobject JNICALL
Java_org_cef_browser_CefMessageRouter_1N_N_1Create(JNIEnv* env,
                                                   jclass cls,
                                                   jobject jrouterConfig) {
  CefMessageRouterConfig config = GetJNIMessageRouterConfig(env, jrouterConfig);
  CefRefPtr<CefMessageRouterBrowserSide> msgRouter =
      CefMessageRouterBrowserSide::Create(config);
  ScopedJNIMessageRouter jmsgRouter(env, msgRouter);

  JNI_CALL_VOID_METHOD(
      env, jmsgRouter, "setMessageRouterConfig",
      "(Lorg/cef/browser/CefMessageRouter$CefMessageRouterConfig;)V",
      jrouterConfig);

  return jmsgRouter.Release();
}

JNIEXPORT void JNICALL
Java_org_cef_browser_CefMessageRouter_1N_N_1Dispose(JNIEnv* env,
                                                    jobject obj,
                                                    jlong self) {
  // A registered handler is never garbage collected, so remove all. Do not wait
  // here, because the garbage collector may have called. The router needs no
  // cleanup if CEF is not running.
  CefRefPtr<CefMessageRouter> msgRouter = GetSelf(self);
  if (msgRouter && g_handler_added && Context::GetInstance()) {
    CefPostTask(TID_UI,
                base::BindOnce(&RemoveAllHandlersOnUIThread, msgRouter));
  }

  SetCefForJNIObject<CefMessageRouterBrowserSide>(env, obj, nullptr,
                                                  kCefClassName);
}

JNIEXPORT jboolean JNICALL
Java_org_cef_browser_CefMessageRouter_1N_N_1AddHandler(JNIEnv* env,
                                                       jobject obj,
                                                       jlong self,
                                                       jobject jrouterHandler,
                                                       jboolean jfirst) {
  CefRefPtr<CefMessageRouter> msgRouter = GetSelf(self);
  if (!msgRouter)
    return JNI_FALSE;

  CefRefPtr<MessageRouterHandler> routerHandler =
      GetHandler(env, jrouterHandler, true /* allow_create */);

  if (!routerHandler)
    return JNI_FALSE;

  // Queue both registration operations, including calls from OnQuery, so a
  // remove/re-add keeps its order while CEF finishes dispatching the query.
  if (!CefPostTask(
          TID_UI,
          base::BindOnce(
              [](CefRefPtr<CefMessageRouter> msgRouter,
                 CefRefPtr<MessageRouterHandler> routerHandler, bool first) {
                if (msgRouter->AddHandler(routerHandler.get(), first)) {
                  GetRegisteredHandlers()[msgRouter.get()].insert(
                      routerHandler);
                } else {
                  routerHandler->RemoveRegistration();
                }
              },
              msgRouter, routerHandler, (jfirst != JNI_FALSE)))) {
    routerHandler->RemoveRegistration();
    return JNI_FALSE;
  }
  g_handler_added = true;
  return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_org_cef_browser_CefMessageRouter_1N_N_1RemoveHandler(
    JNIEnv* env,
    jobject obj,
    jlong self,
    jobject jrouterHandler) {
  CefRefPtr<CefMessageRouter> msgRouter = GetSelf(self);
  if (!msgRouter)
    return JNI_FALSE;

  CefRefPtr<MessageRouterHandler> routerHandler =
      GetHandler(env, jrouterHandler, false /* allow_create */);
  if (!routerHandler)
    return JNI_FALSE;

  // CEF records the handler in its pending-query map after OnQuery returns.
  // Keep the handler alive and registered until that dispatch has unwound,
  // then remove it and cancel the now-recorded query before releasing JNI
  // ownership. Other routers and queued adds retain their own registrations.
  return CefPostTask(TID_UI, base::BindOnce(&RemoveHandlerOnUIThread, msgRouter,
                                            routerHandler))
             ? JNI_TRUE
             : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_org_cef_browser_CefMessageRouter_1N_N_1CancelPending(
    JNIEnv* env,
    jobject obj,
    jlong self,
    jobject jbrowser,
    jobject jrouterHandler) {
  CefRefPtr<CefMessageRouter> msgRouter = GetSelf(self);
  if (!msgRouter)
    return;

  // Browser and/or routerHandler may be null.
  CefRefPtr<CefBrowser> browser = GetJNIBrowser(env, jbrowser);
  CefRefPtr<MessageRouterHandler> routerHandler =
      GetHandler(env, jrouterHandler, false /* allow_create */);

  msgRouter->CancelPending(browser, routerHandler.get());
}
