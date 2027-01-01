// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefDevToolsClient;
import org.cef.browser.CefDevToolsClient.DevToolsException;
import org.cef.browser.CefFrame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// Closing a CefDevToolsClient must end the methods that wait for a result.
@ExtendWith(TestSetupExtension.class)
class CefDevToolsClientTest {
    private static final String URL = "https://devtools.test/page.html";
    // A method whose result never arrives.
    private static final String NEVER_SETTLES =
            "{\"expression\":\"new Promise(()=>{})\",\"awaitPromise\":true}";

    private static final class DevToolsFrame extends TestFrame {
        final CompletableFuture<Void> loaded = new CompletableFuture<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();

        DevToolsFrame(boolean useOSR) {
            addResource(URL, "<html><body>devtools</body></html>", "text/html");
            createBrowser(URL, useOSR);
        }

        @Override
        public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
            if (frame.isMain()) loaded.complete(null);
        }

        @Override
        protected void cleanupTest() {
            super.cleanupTest();
            closed.complete(null);
        }

        void closeAndWait() throws Exception {
            if (closed.isDone()) return;
            SwingUtilities.invokeAndWait(this::terminateTest);
            get(closed);
            SwingUtilities.invokeAndWait(this::dispose);
        }
    }

    private interface FrameTest {
        void run(DevToolsFrame frame) throws Exception;
    }

    private static void withLoadedFrame(boolean useOSR, FrameTest test) throws Exception {
        AtomicReference<DevToolsFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new DevToolsFrame(useOSR)));
        try {
            get(frame.get().loaded);
            test.run(frame.get());
        } finally {
            frame.get().closeAndWait();
        }
    }

    // The limit only ends a test that hangs.
    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(60, TimeUnit.SECONDS);
    }

    private static void assertClosedFailure(CompletableFuture<String> result) {
        ExecutionException e = assertThrows(ExecutionException.class, () -> get(result));
        assertTrue(e.getCause() instanceof DevToolsException, e.toString());
        assertEquals("Client is closed", e.getCause().getMessage());
    }

    // Sends a method that gets no result, and waits until CEF has sent it.
    private static CompletableFuture<String> startPendingMethod(CefDevToolsClient client)
            throws Exception {
        CompletableFuture<String> result =
                client.executeDevToolsMethod("Runtime.evaluate", NEVER_SETTLES);
        get(client.executeDevToolsMethod("Runtime.evaluate", "{\"expression\":\"1\"}"));
        return result;
    }

    @Test
    void closeFailsPendingMethods() throws Exception {
        withLoadedFrame(true, frame -> {
            CefDevToolsClient client = frame.browser_.getDevToolsClient();
            CompletableFuture<String> result = startPendingMethod(client);
            client.close();
            assertClosedFailure(result);
            client.close(); // Does nothing.
            assertClosedFailure(client.executeDevToolsMethod("Runtime.enable"));
        });
    }

    // The client closes before CEF has sent the method.
    @Test
    void closeFailsUnsentMethods() throws Exception {
        withLoadedFrame(true, frame -> {
            CefDevToolsClient client = frame.browser_.getDevToolsClient();
            CountDownLatch blocked = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            // Blocks the CEF UI thread, where the listeners run.
            client.addEventListener((name, message) -> {
                blocked.countDown();
                awaitUninterrupted(release);
            });
            client.executeDevToolsMethod("Runtime.enable");
            awaitUninterrupted(blocked);
            CompletableFuture<String> result;
            try {
                result = client.executeDevToolsMethod("Runtime.evaluate", NEVER_SETTLES);
                client.close();
            } finally {
                release.countDown();
            }
            assertClosedFailure(result);
        });
    }

    @Test
    void browserCloseFailsPendingMethods() throws Exception {
        testBrowserClose(true);
    }

    @Test
    void windowedBrowserCloseFailsPendingMethods() throws Exception {
        testBrowserClose(false);
    }

    // The methods fail without a lock on the browser, so their continuations can wait for a
    // thread that uses the browser.
    private static void testBrowserClose(boolean useOSR) throws Exception {
        withLoadedFrame(useOSR, frame -> {
            CompletableFuture<String> result =
                    startPendingMethod(frame.browser_.getDevToolsClient());
            CompletableFuture<CefDevToolsClient> newClient = result.handle((value, error) -> {
                try {
                    return get(CompletableFuture.supplyAsync(frame.browser_::getDevToolsClient));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            frame.closeAndWait();
            assertClosedFailure(result);
            assertNull(get(newClient), "A closed browser returned a client");
        });
    }

    // A listener closes the client while CEF calls it. A new client of the browser works.
    @Test
    void closeInListener() throws Exception {
        withLoadedFrame(true, frame -> {
            CefDevToolsClient client = frame.browser_.getDevToolsClient();
            AtomicInteger events = new AtomicInteger();
            CompletableFuture<Void> closed = new CompletableFuture<>();
            client.addEventListener((name, message) -> {
                events.incrementAndGet();
                client.close();
                closed.complete(null);
            });
            CompletableFuture<String> pending =
                    client.executeDevToolsMethod("Runtime.evaluate", NEVER_SETTLES);
            client.executeDevToolsMethod("Runtime.enable");
            get(closed);
            assertClosedFailure(pending);

            CefDevToolsClient newClient = frame.browser_.getDevToolsClient();
            assertNotSame(client, newClient);
            CompletableFuture<Void> logged = new CompletableFuture<>();
            newClient.addEventListener((name, message) -> {
                if (name.equals("Runtime.consoleAPICalled")) logged.complete(null);
            });
            String result = get(newClient.executeDevToolsMethod(
                    "Runtime.evaluate", "{\"expression\":\"console.log('x'); 6 * 7\"}"));
            assertTrue(result.contains("42"), result);
            get(logged);
            assertEquals(1, events.get(), "The closed client got an event");
        });
    }

    private static void awaitUninterrupted(CountDownLatch latch) {
        try {
            assertTrue(latch.await(60, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
