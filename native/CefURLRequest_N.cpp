// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "CefURLRequest_N.h"

#include "include/base/cef_callback.h"
#include "include/base/cef_callback_helpers.h"
#include "include/cef_request.h"
#include "include/cef_task.h"
#include "include/cef_urlrequest.h"
#include "include/wrapper/cef_closure_task.h"

#include "critical_wait.h"
#include "jni_scoped_helpers.h"
#include "jni_util.h"
#include "url_request_client.h"

namespace {
class URLRequest : public CefBaseRefCounted {
 public:
  URLRequest(CefThreadId threadId,
             CefRefPtr<CefRequest> request,
             CefRefPtr<URLRequestClient> client)
      : threadId_(threadId), request_(request), client_(client) {}

  bool Create() {
    if (!urlRequest_)
      Dispatch(REQ_CREATE);
    return (urlRequest_.get() != nullptr);
  }

  CefURLRequest::Status GetRequestStatus() {
    if (!urlRequest_)
      return UR_UNKNOWN;
    return Dispatch(REQ_STATUS) ? status_ : UR_UNKNOWN;
  }

  CefURLRequest::ErrorCode GetRequestError() {
    if (!urlRequest_)
      return ERR_FAILED;
    return Dispatch(REQ_ERROR) ? error_ : ERR_FAILED;
  }

  CefRefPtr<CefResponse> GetResponse() {
    if (!urlRequest_)
      return nullptr;
    return Dispatch(REQ_RESPONSE) ? response_ : nullptr;
  }

  void Cancel() {
    if (!urlRequest_)
      return;
    Dispatch(REQ_CANCEL);
  }

 private:
  enum URLRequestMode {
    REQ_CREATE,
    REQ_STATUS,
    REQ_ERROR,
    REQ_RESPONSE,
    REQ_CANCEL,
  };

  // A caller that waits for its task.
  struct Waiter {
    CriticalLock lock;
    CriticalWait waitCond{&lock};
    bool executed = false;
    bool done = false;

    void Done() {
      lock.Lock();
      done = true;
      waitCond.WakeUp();
      lock.Unlock();
    }
  };

  CefThreadId threadId_;
  CefRefPtr<CefRequest> request_;
  CefRefPtr<URLRequestClient> client_;
  URLRequestMode mode_;

  // result values
  CefRefPtr<CefURLRequest> urlRequest_;
  CefURLRequest::Status status_;
  CefURLRequest::ErrorCode error_;
  CefRefPtr<CefResponse> response_;

  // Returns false if CEF shuts down and doesn't execute the request.
  bool Dispatch(URLRequestMode mode) {
    mode_ = mode;
    if (CefCurrentlyOn(threadId_)) {
      Execute();
      return true;
    }

    Waiter waiter;
    // Don't hold the lock here. A task that CEF rejects, or drops during
    // shutdown, is deleted without being executed. That runs Done() as well.
    CefPostTask(threadId_,
                base::BindOnce(&URLRequest::ExecuteFor, base::Unretained(this),
                               base::Unretained(&waiter),
                               base::ScopedClosureRunner(base::BindOnce(
                                   &Waiter::Done, base::Unretained(&waiter)))));
    waiter.lock.Lock();
    while (!waiter.done)
      waiter.waitCond.Wait();
    waiter.lock.Unlock();
    return waiter.executed;
  }

  void ExecuteFor(Waiter* waiter, base::ScopedClosureRunner done) {
    Execute();
    waiter->executed = true;
  }

  void Execute() {
    switch (mode_) {
      case REQ_CREATE:
        // TODO(JCEF): Add the ability to specify a CefRequestContext.
        urlRequest_ = CefURLRequest::Create(request_, client_.get(), nullptr);
        break;
      case REQ_STATUS:
        status_ = urlRequest_->GetRequestStatus();
        break;
      case REQ_ERROR:
        error_ = urlRequest_->GetRequestError();
        break;
      case REQ_RESPONSE:
        response_ = urlRequest_->GetResponse();
        break;
      case REQ_CANCEL:
        urlRequest_->Cancel();
        break;
    }
  }

  IMPLEMENT_REFCOUNTING(URLRequest);
};

const char kCefClassName[] = "CefURLRequest";

CefRefPtr<URLRequest> GetSelf(jlong self) {
  return reinterpret_cast<URLRequest*>(self);
}

}  // namespace

JNIEXPORT void JNICALL
Java_org_cef_network_CefURLRequest_1N_N_1Create(JNIEnv* env,
                                                jobject obj,
                                                jobject jrequest,
                                                jobject jRequestClient) {
  ScopedJNIRequest requestObj(env);
  requestObj.SetHandle(jrequest, false /* should_delete */);
  CefRefPtr<CefRequest> request = requestObj.GetCefObject();
  if (!request)
    return;

  CefRefPtr<URLRequestClient> client =
      URLRequestClient::Create(env, jRequestClient, obj);

  CefRefPtr<URLRequest> urlRequest = new URLRequest(TID_UI, request, client);
  if (!urlRequest->Create())
    return;
  SetCefForJNIObject(env, obj, urlRequest.get(), kCefClassName);
}

JNIEXPORT void JNICALL
Java_org_cef_network_CefURLRequest_1N_N_1Dispose(JNIEnv* env,
                                                 jobject obj,
                                                 jlong self) {
  SetCefForJNIObject<URLRequest>(env, obj, nullptr, kCefClassName);
}

JNIEXPORT jobject JNICALL
Java_org_cef_network_CefURLRequest_1N_N_1GetRequestStatus(JNIEnv* env,
                                                          jobject obj,
                                                          jlong self) {
  CefRefPtr<URLRequest> urlRequest = GetSelf(self);
  if (!urlRequest)
    return nullptr;

  ScopedJNIURLRequestStatus status(env, urlRequest->GetRequestStatus());
  return status.Release();
}

JNIEXPORT jobject JNICALL
Java_org_cef_network_CefURLRequest_1N_N_1GetRequestError(JNIEnv* env,
                                                         jobject obj,
                                                         jlong self) {
  CefRefPtr<URLRequest> urlRequest = GetSelf(self);
  cef_errorcode_t err = ERR_FAILED;
  if (urlRequest)
    err = urlRequest->GetRequestError();
  return NewJNIErrorCode(env, err);
}

JNIEXPORT jobject JNICALL
Java_org_cef_network_CefURLRequest_1N_N_1GetResponse(JNIEnv* env,
                                                     jobject obj,
                                                     jlong self) {
  CefRefPtr<URLRequest> urlRequest = GetSelf(self);
  if (!urlRequest)
    return nullptr;

  CefRefPtr<CefResponse> response = urlRequest->GetResponse();
  if (!response)
    return nullptr;

  ScopedJNIResponse jresponse(env, response);
  return jresponse.Release();
}

JNIEXPORT void JNICALL
Java_org_cef_network_CefURLRequest_1N_N_1Cancel(JNIEnv* env,
                                                jobject obj,
                                                jlong self) {
  CefRefPtr<URLRequest> urlRequest = GetSelf(self);
  if (!urlRequest)
    return;
  urlRequest->Cancel();
}
