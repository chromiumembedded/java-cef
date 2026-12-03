package org.cef.callback;

import org.cef.handler.CefPermissionRequestResult;

/**
 * Use this callback to respond to a permission prompt. If you need to make the
 * decision asynchronously, keep a reference until it is made. Call
 * {@link #Continue(CefPermissionRequestResult)} once to complete the request;
 * do not use the callback again afterward.
 */
public interface CefPermissionPromptCallback {
    /** Complete the request with the specified result. */
    void Continue(CefPermissionRequestResult result);
}
