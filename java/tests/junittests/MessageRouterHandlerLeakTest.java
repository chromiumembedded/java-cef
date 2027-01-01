// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefMessageRouter;
import org.cef.handler.CefMessageRouterHandler;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.ref.PhantomReference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

// Disposing a router must release its handlers.
@ExtendWith(TestSetupExtension.class)
class MessageRouterHandlerLeakTest {
    private final ReferenceQueue<CefMessageRouterHandler> collected_ = new ReferenceQueue<>();

    @Test
    void disposeReleasesHandler() throws Exception {
        assertCollected(createAndDispose(false));
    }

    @Test
    void removeHandlerAndDisposeReleaseHandler() throws Exception {
        assertCollected(createAndDispose(true));
    }

    @Test
    void disposeKeepsHandlerOfOtherRouter() throws Exception {
        CefMessageRouter first = CefMessageRouter.create();
        CefMessageRouter second = CefMessageRouter.create();
        CefMessageRouterHandler handler = new EmptyHandler();
        assertTrue(first.addHandler(handler, true));
        assertTrue(second.addHandler(handler, true));
        // dispose() works later, in the order of the calls. Wait until the next one is done.
        CefMessageRouter last = CefMessageRouter.create();
        CefMessageRouterHandler marker = new EmptyHandler();
        assertTrue(last.addHandler(marker, true));
        first.dispose();
        last.dispose();
        awaitUnregistered(marker);
        assertTrue(isRegistered(handler), "The second router lost the handler");
        assertTrue(second.removeHandler(handler));
        second.dispose();
        awaitUnregistered(handler);
    }

    @Test
    void lastDisposeReleasesSharedHandler() throws Exception {
        CefMessageRouter first = CefMessageRouter.create();
        CefMessageRouter second = CefMessageRouter.create();
        CefMessageRouterHandler handler = new EmptyHandler();
        assertTrue(first.addHandler(handler, true));
        assertTrue(second.addHandler(handler, true));
        first.dispose();
        second.dispose();
        awaitUnregistered(handler);
    }

    @Test
    void removeHandlerReleasesHandlerOfLiveRouter() throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        try {
            assertCollected(addAndRemove(router));
        } finally {
            router.dispose();
        }
    }

    private WeakReference<CefMessageRouterHandler> addAndRemove(CefMessageRouter router) {
        CefMessageRouterHandler handler = new EmptyHandler();
        assertTrue(router.addHandler(handler, true));
        assertTrue(router.removeHandler(handler));
        return new WeakReference<>(handler, collected_);
    }

    @Test
    void disposeReleasesEqualHandlers() throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        CefMessageRouterHandler first = new EqualHandler();
        CefMessageRouterHandler second = new EqualHandler();
        assertTrue(router.addHandler(first, true));
        assertTrue(router.addHandler(second, true));
        router.dispose();
        awaitUnregistered(first);
        awaitUnregistered(second);
    }

    // The native object of a handler goes with its last registration.
    private static void awaitUnregistered(CefMessageRouterHandler handler) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (isRegistered(handler)) {
            assertTrue(System.nanoTime() < deadline, "The handler is still registered");
            Thread.sleep(10);
        }
    }

    private static boolean isRegistered(CefMessageRouterHandler handler) {
        return handler.getNativeRef("CefMessageRouterHandler") != 0;
    }

    // An application may use the monitor of a handler for its own purposes. Waiting for it in
    // dispose() could deadlock.
    @Test
    void disposeDoesNotWaitForHandlerMonitor() throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        CefMessageRouterHandler handler = new EmptyHandler();
        assertTrue(router.addHandler(handler, true));
        synchronized (handler) {
            assertReturns(router::dispose);
        }
        awaitUnregistered(handler);
    }

    @Test
    void clientDisposeDoesNotWaitForHandlerMonitor() throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        CefMessageRouterHandler handler = new EmptyHandler();
        assertTrue(router.addHandler(handler, true));
        CefClient client = CefApp.getInstance().createClient();
        client.addMessageRouter(router);
        synchronized (handler) {
            assertReturns(client::dispose);
            client.removeMessageRouter(router);
        }
        awaitUnregistered(handler);
    }

    @Test
    void garbageCollectionDoesNotWaitForHandlerMonitor() throws Exception {
        CefMessageRouterHandler handler = new EmptyHandler();
        ReferenceQueue<CefMessageRouter> finalized = new ReferenceQueue<>();
        PhantomReference<CefMessageRouter> reference = dropRouter(handler, finalized);
        synchronized (handler) {
            // Enqueued only after finalize() has returned.
            assertEquals(reference, awaitReference(finalized), "finalize() did not return");
        }
        awaitUnregistered(handler);
    }

    // The only strong reference to the router ends with this method.
    private static PhantomReference<CefMessageRouter> dropRouter(
            CefMessageRouterHandler handler, ReferenceQueue<CefMessageRouter> queue) {
        CefMessageRouter router = CefMessageRouter.create();
        assertTrue(router.addHandler(handler, true));
        return new PhantomReference<>(router, queue);
    }

    private static void assertReturns(Runnable call) throws Exception {
        Thread thread = new Thread(call);
        thread.setDaemon(true);
        thread.start();
        thread.join(TimeUnit.SECONDS.toMillis(60));
        assertFalse(thread.isAlive(), "The call did not return");
    }

    @Test
    void addHandlerDuringDisposeDoesNotLeak() throws Exception {
        List<CefMessageRouterHandler> handlers = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            CefMessageRouter router = CefMessageRouter.create();
            CefMessageRouterHandler handler = new EmptyHandler();
            handlers.add(handler);
            CyclicBarrier start = new CyclicBarrier(2);
            FutureTask<Boolean> addition = new FutureTask<>(() -> {
                start.await();
                return router.addHandler(handler, true);
            });
            new Thread(addition).start();
            start.await();
            router.dispose();
            addition.get();
        }
        for (CefMessageRouterHandler handler : handlers) awaitUnregistered(handler);
    }

    // The only strong reference to the handler ends with this method.
    private WeakReference<CefMessageRouterHandler> createAndDispose(boolean remove) {
        CefMessageRouterHandler handler = new EmptyHandler();
        CefMessageRouter router = CefMessageRouter.create();
        assertTrue(router.addHandler(handler, true));
        if (remove) assertTrue(router.removeHandler(handler));
        router.dispose();
        return new WeakReference<>(handler, collected_);
    }

    private void assertCollected(WeakReference<CefMessageRouterHandler> reference)
            throws Exception {
        assertEquals(reference, awaitReference(collected_), "The handler is still referenced");
    }

    // Collects garbage until |queue| has a reference. Returns null after 60 seconds.
    private static Object awaitReference(ReferenceQueue<?> queue) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        Object reference = null;
        while (reference == null && System.nanoTime() < deadline) {
            System.gc();
            reference = queue.remove(100);
        }
        return reference;
    }

    private static final class EmptyHandler extends CefMessageRouterHandlerAdapter {}

    // A router must tell its handlers apart even if they are equal.
    private static final class EqualHandler extends CefMessageRouterHandlerAdapter {
        @Override
        public boolean equals(Object other) {
            return other instanceof EqualHandler;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }
}
