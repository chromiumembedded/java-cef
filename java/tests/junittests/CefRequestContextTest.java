// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import org.cef.browser.CefRequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

@ExtendWith(TestSetupExtension.class)
class CefRequestContextTest {
    // Each context creates an in-memory profile, so keep the count small.
    private static final int ITERATIONS = 200;

    // A browser releases its request context on the UI thread when it closes,
    // while the application may release the same context from another thread.
    // Concurrent dispose() calls must release the native context only once.
    @Test
    void concurrentDisposeReleasesOnce() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        for (int i = 0; i < ITERATIONS; i++) {
            CefRequestContext context = CefRequestContext.createContext(null);
            CompletableFuture<Void> other = CompletableFuture.runAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                context.dispose();
            });
            barrier.await(10, TimeUnit.SECONDS);
            context.dispose();
            // Rethrows any failure of the other thread.
            other.get(10, TimeUnit.SECONDS);
        }
    }
}
