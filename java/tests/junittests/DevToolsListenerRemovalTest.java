// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefDevToolsClient;
import org.cef.browser.CefFrame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// A DevTools event must reach all listeners, even if one removes itself.
@ExtendWith(TestSetupExtension.class)
class DevToolsListenerRemovalTest {
    private static final String TEST_URL = "https://devtools-listener.test/";
    private static final String EVENT = "Runtime.consoleAPICalled";

    private static class DevToolsFrame extends TestFrame {
        final CountDownLatch loaded_ = new CountDownLatch(1);

        DevToolsFrame() {
            addResource(TEST_URL, "<html><body>Test</body></html>", "text/html");
            createBrowser(TEST_URL, true /* useOSR */);
        }

        @Override
        public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
            loaded_.countDown();
        }
    }

    @Test
    void firstListenerRemovesItself() throws Exception {
        sendEvent(true);
    }

    // Control: the same listeners, none is removed.
    @Test
    void noListenerIsRemoved() throws Exception {
        sendEvent(false);
    }

    private static void sendEvent(boolean remove) throws Exception {
        AtomicReference<DevToolsFrame> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> ref.set(new DevToolsFrame()));
        DevToolsFrame frame = ref.get();
        try {
            assertTrue(frame.loaded_.await(10, TimeUnit.SECONDS), "The page did not load");
            CefDevToolsClient client = frame.browser_.getDevToolsClient();
            CountDownLatch first = new CountDownLatch(1);
            CountDownLatch others = new CountDownLatch(2);
            client.addEventListener(new CefDevToolsClient.EventListener() {
                @Override
                public void onEvent(String name, String json) {
                    if (!name.equals(EVENT)) return;
                    if (remove) client.removeEventListener(this);
                    first.countDown();
                }
            });
            for (int i = 0; i < 2; i++) {
                client.addEventListener((name, json) -> {
                    if (name.equals(EVENT)) others.countDown();
                });
            }
            client.executeDevToolsMethod("Runtime.enable").get(10, TimeUnit.SECONDS);
            client.executeDevToolsMethod(
                          "Runtime.evaluate", "{\"expression\":\"console.log('test')\"}")
                    .get(10, TimeUnit.SECONDS);
            assertTrue(first.await(10, TimeUnit.SECONDS), "The first listener got no event");
            assertTrue(others.await(3, TimeUnit.SECONDS),
                    others.getCount() + " of 2 other listeners missed the event");
        } finally {
            SwingUtilities.invokeAndWait(frame::terminateTest);
            frame.awaitCompletion();
        }
    }
}
