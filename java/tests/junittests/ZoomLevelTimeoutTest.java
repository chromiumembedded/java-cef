// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefSettings.LogSeverity;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

// Tests CefBrowser.getZoomLevel() called from a thread other than the CEF UI thread.
@ExtendWith(TestSetupExtension.class)
class ZoomLevelTimeoutTest {
    private static final String TEST_URL = "https://zoom.test/test.html";
    private static final String TEST_CONTENT = "<html><body>Zoom test</body></html>";

    // Only notices a freeze. A passing test never waits this long.
    private static final int TIMEOUT_SECONDS = 60;

    private static class ZoomTestFrame extends TestFrame {
        private final CountDownLatch loaded_ = new CountDownLatch(1);
        private final CountDownLatch busy_ = new CountDownLatch(1);
        private final CountDownLatch release_ = new CountDownLatch(1);

        @Override
        protected void setupTest() {
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                // Called on the CEF UI thread, which stays busy until releaseUiThread().
                @Override
                public boolean onConsoleMessage(CefBrowser browser, LogSeverity level,
                        String message, String source, int line) {
                    busy_.countDown();
                    try {
                        release_.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return true;
                }
            });
            addResource(TEST_URL, TEST_CONTENT, "text/html");
            createBrowser(TEST_URL);
            super.setupTest();
        }

        @Override
        public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
            if (frame.isMain()) loaded_.countDown();
        }

        void awaitLoaded() throws InterruptedException {
            assertTrue(loaded_.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "page load timed out");
        }

        void blockUiThread() throws InterruptedException {
            browser_.executeJavaScript("console.log('block')", TEST_URL, 1);
            assertTrue(busy_.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "UI thread not blocked");
        }

        void releaseUiThread() {
            release_.countDown();
        }

        void setZoomLevelAndWait(double zoomLevel) throws InterruptedException {
            browser_.setZoomLevel(zoomLevel);
            awaitZoomLevel(zoomLevel);
        }

        // A single call may time out on a slow machine, so poll.
        void awaitZoomLevel(double zoomLevel) throws InterruptedException {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            double actual = browser_.getZoomLevel();
            while (actual != zoomLevel && System.nanoTime() < end) {
                Thread.sleep(10);
                actual = browser_.getZoomLevel();
            }
            assertEquals(zoomLevel, actual);
        }

        long timeGetZoomLevelMs() {
            long start = System.nanoTime();
            browser_.getZoomLevel();
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        }

        void closeAndWait() {
            releaseUiThread();
            SwingUtilities.invokeLater(() -> terminateTest());
            awaitCompletion();
        }
    }

    // Reuses the stack of a native call that has returned, so that a task which
    // still points into it fails reliably.
    private static long overwriteStack(int depth, long a, long b, long c, long d) {
        return depth == 0 ? a + b + c + d : overwriteStack(depth - 1, d, a, b, c) + 1;
    }

    @Test
    void getZoomLevelReturnsCurrentLevel() throws Exception {
        ZoomTestFrame frame = new ZoomTestFrame();
        try {
            frame.awaitLoaded();
            frame.setZoomLevelAndWait(2.0);
            frame.setZoomLevelAndWait(-1.5);

            // The answer ends the wait early. Allow for slow calls on a slow machine.
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            long elapsedMs = frame.timeGetZoomLevelMs();
            while (elapsedMs >= 950 && System.nanoTime() < end) {
                elapsedMs = frame.timeGetZoomLevelMs();
            }
            assertTrue(elapsedMs < 950, "always waited for the whole limit");
        } finally {
            frame.closeAndWait();
        }
    }

    // The call gives up after about a second and returns 0.0. Its task runs when
    // the UI thread is free again and must not touch the memory of the old call.
    @Test
    void getZoomLevelWhileUiThreadBusy() throws Exception {
        ZoomTestFrame frame = new ZoomTestFrame();
        try {
            frame.awaitLoaded();
            frame.setZoomLevelAndWait(2.0);

            frame.blockUiThread();
            long start = System.nanoTime();
            double zoomLevel = frame.browser_.getZoomLevel();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertEquals(0.0, zoomLevel);
            assertTrue(elapsedMs >= 950, "gave up after " + elapsedMs + " ms");

            overwriteStack(500, -1, -1, -1, -1);

            // The UI thread runs tasks in order, so an answer to a later call
            // proves that the late task is done.
            frame.releaseUiThread();
            frame.awaitZoomLevel(2.0);
        } finally {
            frame.closeAndWait();
        }
    }
}
