// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// Tests CefBrowser.close(true) together with CefBrowser.doClose().
@ExtendWith(TestSetupExtension.class)
class ForceCloseTest {
    // An off-screen browser that is not in a window. doClose() is answered by
    // CefBrowser.doClose(), exactly as when no life span handler is installed.
    private static class TestBrowser {
        final CountDownLatch created_ = new CountDownLatch(1);
        final CountDownLatch closeRequested_ = new CountDownLatch(1);
        final CountDownLatch closed_ = new CountDownLatch(1);
        final CefClient client_ = CefApp.getInstance().createClient();
        final CefBrowser browser_;
        // If set, setCloseAllowed() is called once more during the next doClose().
        volatile boolean allowInDoClose_ = false;
        volatile boolean isClosingAfterAllow_ = false;

        TestBrowser() throws InterruptedException {
            client_.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
                @Override
                public void onAfterCreated(CefBrowser browser) {
                    created_.countDown();
                }

                @Override
                public boolean doClose(CefBrowser browser) {
                    if (allowInDoClose_) {
                        browser.setCloseAllowed();
                        // Returns null only while the browser is closing.
                        isClosingAfterAllow_ = browser.getDevToolsClient() == null;
                    }
                    boolean result = browser.doClose();
                    closeRequested_.countDown();
                    return result;
                }

                @Override
                public void onBeforeClose(CefBrowser browser) {
                    closed_.countDown();
                }
            });
            browser_ = client_.createBrowser("about:blank", true /* useOSR */, false);
            browser_.createImmediately();
            assertTrue(created_.await(20, TimeUnit.SECONDS), "browser was not created");
        }

        boolean awaitClosed() throws InterruptedException {
            return closed_.await(10, TimeUnit.SECONDS);
        }

        // Closes the browser even if close(true) no longer works, so that CEF can
        // shut down and a failure is reported.
        void cleanup() throws InterruptedException {
            if (closed_.getCount() != 0) {
                browser_.setCloseAllowed();
                browser_.executeJavaScript("window.close()", "", 0);
                assertTrue(awaitClosed(), "cleanup did not close the browser");
            }
            client_.dispose();
        }
    }

    @Test
    void forceCloseWhenAllowed() throws Exception {
        TestBrowser test = new TestBrowser();
        try {
            test.browser_.setCloseAllowed();
            test.browser_.close(true);
            assertTrue(test.awaitClosed(), "browser did not close");
        } finally {
            test.cleanup();
        }
    }

    // The first close is refused because setCloseAllowed() was not called. That
    // must not prevent a later close that is allowed.
    @Test
    void forceCloseAgainAfterRefusedClose() throws Exception {
        TestBrowser test = new TestBrowser();
        try {
            test.browser_.close(true);
            assertTrue(test.closeRequested_.await(10, TimeUnit.SECONDS), "doClose was not called");

            test.browser_.setCloseAllowed();
            test.browser_.close(true);
            assertTrue(test.awaitClosed(), "second close(true) did not close the browser");
        } finally {
            test.cleanup();
        }
    }

    // Allowing the close again while an allowed close is running must not make the
    // browser look open.
    @Test
    void allowAgainDuringForcedClose() throws Exception {
        allowDuringForcedClose(true);
    }

    // Only a refused close(true) may be forgotten, not a refused close(false).
    @Test
    void allowDuringForcedCloseAfterRefusedClose() throws Exception {
        allowDuringForcedClose(false);
    }

    // Lets a close(|force|) be refused, then allows closing during a close(true).
    private void allowDuringForcedClose(boolean force) throws Exception {
        TestBrowser test = new TestBrowser();
        try {
            test.browser_.close(force);
            assertTrue(test.closeRequested_.await(10, TimeUnit.SECONDS), "doClose was not called");

            if (force) test.browser_.setCloseAllowed();
            test.allowInDoClose_ = true;
            test.browser_.close(true);
            assertTrue(test.awaitClosed(), "browser did not close");
            assertTrue(test.isClosingAfterAllow_, "browser looked open while it was closing");
        } finally {
            test.cleanup();
        }
    }
}
