// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.KeyboardFocusManager;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

// Tests CefClient.dispose() while browsers are open.
@ExtendWith(TestSetupExtension.class)
class ClientDisposeTest {
    private void disposeWithOpenBrowsers(int count) throws Exception {
        CountDownLatch created = new CountDownLatch(count);
        CountDownLatch closed = new CountDownLatch(count);
        Set<CefBrowser> open = ConcurrentHashMap.newKeySet();
        Set<Object> before = focusListeners();
        CefClient client = CefApp.getInstance().createClient();
        Object listener = newListener(before);
        // The adapter's doClose() allows every close.
        client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
            @Override
            public void onAfterCreated(CefBrowser browser) {
                open.add(browser);
                created.countDown();
            }

            @Override
            public void onBeforeClose(CefBrowser browser) {
                open.remove(browser);
                closed.countDown();
            }
        });
        for (int i = 0; i < count; ++i) {
            client.createBrowser("about:blank", true /* useOSR */, false).createImmediately();
        }
        assertTrue(created.await(60, TimeUnit.SECONDS), "browsers were not created");

        Throwable[] error = {null};
        boolean allClosed;
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    client.dispose();
                } catch (Throwable t) {
                    error[0] = t;
                }
            });
            allClosed = closed.await(60, TimeUnit.SECONDS);
        } finally {
            // Close what dispose() left open, so that CEF can shut down.
            for (CefBrowser browser : open) browser.close(true);
            assertTrue(closed.await(60, TimeUnit.SECONDS), "cleanup did not close the browsers");
        }
        if (error[0] != null) error[0].printStackTrace();
        assertNull(error[0], "dispose() threw");
        assertTrue(allClosed, "dispose() left browsers open");
        assertFinished(listener);
    }

    // The client finishes just after the last onBeforeClose().
    private static void assertFinished(Object listener) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (focusListeners().contains(listener) && System.nanoTime() < deadline)
            Thread.sleep(10);
        assertFalse(focusListeners().contains(listener), "the client did not finish");
    }

    // A client listens for focus changes until it is finished.
    private static Set<Object> focusListeners() {
        return new HashSet<>(Arrays.asList(KeyboardFocusManager.getCurrentKeyboardFocusManager()
                                                   .getPropertyChangeListeners()));
    }

    // Returns the listener of the client that was created since |before|.
    private static Object newListener(Set<Object> before) {
        Set<Object> added = focusListeners();
        added.removeAll(before);
        added.removeIf(listener -> !listener.getClass().getName().startsWith("org.cef.CefClient$"));
        assertEquals(1, added.size());
        return added.iterator().next();
    }

    @Test
    void disposeClosesOneBrowser() throws Exception {
        disposeWithOpenBrowsers(1);
    }

    @Test
    void disposeClosesAllBrowsers() throws Exception {
        disposeWithOpenBrowsers(3);
    }

    // The client finishes when its last browser is removed, and CEF can shut down then.
    // Another thread must not cause that while dispose() is still in close().
    @Test
    void clientStaysWhileDisposeClosesBrowser() throws Exception {
        Set<Object> before = focusListeners();
        CefClient client = CefApp.getInstance().createClient();
        Object listener = newListener(before);
        Thread[] closer = {null};
        boolean[] finishedInClose = {false};
        // Only a stand-in can stop inside close().
        CefBrowser browser = (CefBrowser) Proxy.newProxyInstance(CefBrowser.class.getClassLoader(),
                new Class<?>[] {CefBrowser.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getIdentifier")) return 1;
                    if (!method.getName().equals("close")) return null;
                    closer[0] = new Thread(() -> client.onBeforeClose((CefBrowser) proxy));
                    closer[0].start();
                    Thread.State state;
                    do {
                        Thread.sleep(1);
                        state = closer[0].getState();
                    } while (state != Thread.State.BLOCKED && state != Thread.State.TERMINATED);
                    finishedInClose[0] = !focusListeners().contains(listener);
                    return null;
                });
        client.onAfterCreated(browser);
        client.dispose();
        closer[0].join();
        assertFalse(finishedInClose[0], "the client finished during close()");
        assertFinished(listener);
    }
}
