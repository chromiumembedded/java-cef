// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefMessageRouter;
import org.cef.handler.CefMessageRouterHandler;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.FutureTask;

// removeHandler() returns true only if the handler was removed.
@ExtendWith(TestSetupExtension.class)
class RemoveHandlerResultTest {
    @Test
    void handlerOfOtherRouterIsNotRemoved() {
        CefMessageRouter first = CefMessageRouter.create();
        CefMessageRouter second = CefMessageRouter.create();
        CefMessageRouterHandler handler = new CefMessageRouterHandlerAdapter() {};
        try {
            assertTrue(first.addHandler(handler, true));
            assertFalse(second.removeHandler(handler), "The second router never had the handler");
            assertTrue(first.removeHandler(handler), "The first router lost the handler");
        } finally {
            first.dispose();
            second.dispose();
        }
    }

    @Test
    void unregisteredHandlerIsNotRemoved() {
        CefMessageRouter router = CefMessageRouter.create();
        try {
            assertFalse(router.removeHandler(new CefMessageRouterHandlerAdapter() {}));
        } finally {
            router.dispose();
        }
    }

    @Test
    void registeredHandlerIsRemoved() {
        CefMessageRouter router = CefMessageRouter.create();
        CefMessageRouterHandler handler = new CefMessageRouterHandlerAdapter() {};
        try {
            assertTrue(router.addHandler(handler, true));
            assertTrue(router.removeHandler(handler));
            assertFalse(router.removeHandler(handler), "The handler was removed before");
            assertTrue(router.addHandler(handler, true));
        } finally {
            router.dispose();
        }
        assertFalse(router.removeHandler(handler), "The router was disposed");
    }

    @Test
    void onlyOneOfTwoConcurrentRemovalsSucceeds() throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        CefMessageRouterHandler handler = new CefMessageRouterHandlerAdapter() {};
        try {
            for (int i = 0; i < 1000; i++) {
                assertTrue(router.addHandler(handler, true));
                CyclicBarrier start = new CyclicBarrier(2);
                FutureTask<Boolean> removal = new FutureTask<>(() -> {
                    start.await();
                    return router.removeHandler(handler);
                });
                new Thread(removal).start();
                start.await();
                boolean removed = router.removeHandler(handler);
                assertTrue(removed ^ removal.get(), "Exactly one call must remove the handler");
            }
        } finally {
            router.dispose();
        }
    }
}
