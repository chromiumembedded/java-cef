// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.callback;

import org.cef.misc.CefPrintSettings;

/**
 * Callback interface for asynchronous continuation of print dialog requests.
 */
public interface CefPrintDialogCallback {
    /**
     * Continue printing with the specified |settings|. This uses up |settings|. Create a new
     * object for each print job.
     *
     * @throws IllegalArgumentException if |settings| is not valid, for example because it was
     *         already used, or if it is the object of {@link
     *         org.cef.handler.CefPrintHandler#onPrintSettings}. The callback can still be executed
     *         after that.
     */
    void Continue(CefPrintSettings settings);

    /**
     * Cancel the printing.
     */
    void cancel();
}
