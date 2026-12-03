package org.cef.callback;

/**
 * Use this callback to decide whether to grant media access. If you need to
 * make the decision asynchronously, keep a reference until the decision is
 * made. Complete the request by calling either {@link #Continue(int)} or
 * {@link #Cancel()} once; do not use the callback again afterward.
 */
public interface CefMediaAccessCallback {
    /** Grant the specified media permissions and complete the request. */
    void Continue(int allowedPermissions);

    /** Cancel the request without granting media access. */
    void Cancel();
}
