// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// openDevTools() must not create a normal browser if there is nothing to inspect.
@ExtendWith(TestSetupExtension.class)
class OpenDevToolsWithoutBrowserTest {
    private static final String TEST_URL = "https://open-devtools.test/";

    private static class DevToolsFrame extends TestFrame {
        final CountDownLatch created_ = new CountDownLatch(1);
        final CountDownLatch closed_ = new CountDownLatch(1);
        final BlockingQueue<CefBrowser> others_ = new LinkedBlockingQueue<>();

        DevToolsFrame(boolean openEarly) {
            addResource(TEST_URL, "<html><body>Test</body></html>", "text/html");
            if (openEarly) {
                browser_ = client_.createBrowser(TEST_URL, true, false);
                browser_.openDevTools();
                getContentPane().add(browser_.getUIComponent());
                setSize(800, 600);
                setVisible(true);
            } else {
                createBrowser(TEST_URL, true /* useOSR */);
            }
        }

        @Override
        public void onAfterCreated(CefBrowser browser) {
            super.onAfterCreated(browser);
            if (browser == browser_)
                created_.countDown();
            else
                others_.add(browser);
        }

        @Override
        public void onBeforeClose(CefBrowser browser) {
            System.out.println("onBeforeClose " + (browser == browser_ ? "own" : "other"));
            if (browser == browser_) closed_.countDown();
        }

        // Fails if a browser other than |browser_| was created.
        void checkNoOtherBrowser() throws Exception {
            // No event tells that nothing was created, so this can only be a pause.
            CefBrowser other = others_.poll(3, TimeUnit.SECONDS);
            if (other == null) return;
            String url = other.getURL();
            // Without a window, only setCloseAllowed() lets this browser close.
            other.setCloseAllowed();
            other.close(true);
            assertNull(other,
                    "openDevTools() created a browser, isPopup=" + other.isPopup() + " URL='" + url
                            + "'");
        }
    }

    @Test
    void openAfterClose() throws Exception {
        DevToolsFrame frame = open(false);
        assertTrue(frame.created_.await(10, TimeUnit.SECONDS), "not created");
        close(frame);
        try {
            SwingUtilities.invokeAndWait(() -> frame.browser_.openDevTools());
            frame.checkNoOtherBrowser();
        } finally {
            frame.cleanupTest();
        }
    }

    @Test
    void openBeforeCreated() throws Exception {
        DevToolsFrame frame = open(true);
        try {
            assertTrue(frame.created_.await(10, TimeUnit.SECONDS), "not created");
            frame.checkNoOtherBrowser();
        } finally {
            close(frame);
            frame.cleanupTest();
        }
    }

    private static DevToolsFrame open(boolean openEarly) throws Exception {
        AtomicReference<DevToolsFrame> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> ref.set(new DevToolsFrame(openEarly)));
        return ref.get();
    }

    private static void close(DevToolsFrame frame) throws Exception {
        SwingUtilities.invokeAndWait(frame::terminateTest);
        assertTrue(frame.closed_.await(10, TimeUnit.SECONDS), "not closed");
    }
}
