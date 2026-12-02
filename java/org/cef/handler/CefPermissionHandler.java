package org.cef.handler;

import java.util.EnumSet;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefMediaAccessCallback;
import org.cef.callback.CefPermissionPromptCallback;

/**
 * Handles browser permission requests. CEF calls these methods on the browser
 * process UI thread. Return {@code true} if you handle a request and complete
 * its callback; return {@code false} to let CEF handle it by default.
 */
public interface CefPermissionHandler {
    /**
     * Handles a request for media access. Return {@code true} if you handle the
     * request and complete {@code callback} with
     * {@link CefMediaAccessCallback#Continue(int)} or
     * {@link CefMediaAccessCallback#Cancel()}. Return {@code false} to leave
     * the decision to CEF; do not use the callback in that case.
     */
    boolean onRequestMediaAccessPermission(
            CefBrowser browser,
            CefFrame frame,
            String requestingOrigin,
            int requestedPermissions,
            CefMediaAccessCallback callback);

    /**
     * Handles a permission prompt. Return {@code true} if you handle the
     * request and complete {@code callback}. Return {@code false} to leave the
     * decision to CEF; do not use the callback in that case.
     */
    boolean onShowPermissionPrompt(
            CefBrowser browser,
            long promptId,
            String requestingOrigin,
            EnumSet<CefPermissionRequestType> requestedPermissions,
            CefPermissionPromptCallback callback);

    /**
     * Called when a prompt handled by this handler is closed. CEF does not call
     * this if {@link #onShowPermissionPrompt} returns {@code false}.
     */
    void onDismissPermissionPrompt(
            CefBrowser browser,
            long promptId,
            CefPermissionRequestResult result);
}
