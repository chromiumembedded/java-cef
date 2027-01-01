// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.browser;

import org.cef.callback.CefNative;
import org.cef.handler.CefMessageRouterHandler;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

class CefMessageRouter_N extends CefMessageRouter implements CefNative {
    // Used internally to store a pointer to the CEF object.
    private long N_CefHandle = 0;
    // Orders all changes of the handlers. Lock the monitor of the handler first: native code
    // needs it, and dispose() must not wait for it.
    private final Object lock_ = new Object();
    // The registered handlers, compared by identity as in native code. Protected by |lock_|.
    private final Set<CefMessageRouterHandler> handlers_ =
            Collections.newSetFromMap(new IdentityHashMap<>());

    @Override
    public void setNativeRef(String identifer, long nativeRef) {
        N_CefHandle = nativeRef;
    }

    @Override
    public long getNativeRef(String identifer) {
        return N_CefHandle;
    }

    private CefMessageRouter_N() {
        super();
    }

    public static final CefMessageRouter createNative(CefMessageRouterConfig config) {
        try {
            return CefMessageRouter_N.N_Create(config);
        } catch (UnsatisfiedLinkError ule) {
            ule.printStackTrace();
            return null;
        }
    }

    @Override
    public void dispose() {
        try {
            synchronized (lock_) {
                handlers_.clear();
                N_Dispose(N_CefHandle);
            }
        } catch (UnsatisfiedLinkError ule) {
            ule.printStackTrace();
        }
    }

    @Override
    public boolean addHandler(CefMessageRouterHandler handler, boolean first) {
        if (handler == null) return false;
        try {
            synchronized (handler) {
                synchronized (lock_) {
                    if (!N_AddHandler(N_CefHandle, handler, first)) return false;
                    handlers_.add(handler);
                    return true;
                }
            }
        } catch (UnsatisfiedLinkError ule) {
            ule.printStackTrace();
            return false;
        }
    }

    @Override
    public boolean removeHandler(CefMessageRouterHandler handler) {
        if (handler == null) return false;
        try {
            synchronized (handler) {
                synchronized (lock_) {
                    // The native removal is asynchronous and cannot report whether the handler
                    // was registered.
                    return handlers_.contains(handler) && N_RemoveHandler(N_CefHandle, handler)
                            && handlers_.remove(handler);
                }
            }
        } catch (UnsatisfiedLinkError ule) {
            ule.printStackTrace();
            return false;
        }
    }

    @Override
    public void cancelPending(CefBrowser browser, CefMessageRouterHandler handler) {
        try {
            N_CancelPending(N_CefHandle, browser, handler);
        } catch (UnsatisfiedLinkError ule) {
            ule.printStackTrace();
        }
    }

    private final native static CefMessageRouter_N N_Create(CefMessageRouterConfig config);
    private final native void N_Dispose(long self);
    private final native boolean N_AddHandler(
            long self, CefMessageRouterHandler handler, boolean first);
    private final native boolean N_RemoveHandler(long self, CefMessageRouterHandler handler);
    private final native void N_CancelPending(
            long self, CefBrowser browser, CefMessageRouterHandler handler);
}
