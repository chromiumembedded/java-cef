// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.callback;

import org.cef.misc.CefPrintSettings;

class CefPrintDialogCallback_N extends CefNativeAdapter implements CefPrintDialogCallback {
    CefPrintDialogCallback_N() {}

    @Override
    protected void finalize() throws Throwable {
        cancel();
        super.finalize();
    }

    @Override
    public void Continue(CefPrintSettings settings) {
        if (settings == null) {
            cancel();
            return;
        }
        // If two threads continue with the same settings, only one of them can use them.
        synchronized (settings) {
            // Executing the callback a second time does nothing, whatever |settings| is.
            if (getNativeRef(null) != 0 && !settings.isValid()) {
                throw new IllegalArgumentException("Print settings are not valid. They were "
                        + "already used or disposed. Create new settings for each print job.");
            }
            try {
                if (!N_Continue(getNativeRef(null), settings)) {
                    throw new IllegalArgumentException("Print settings belong to CEF. Create new "
                            + "settings instead of using those of onPrintSettings().");
                }
            } catch (UnsatisfiedLinkError ule) {
                ule.printStackTrace();
            }
        }
    }

    @Override
    public void cancel() {
        try {
            N_Cancel(getNativeRef(null));
        } catch (UnsatisfiedLinkError ule) {
            ule.printStackTrace();
        }
    }

    private final native boolean N_Continue(long self, CefPrintSettings settings);
    private final native void N_Cancel(long self);
}
