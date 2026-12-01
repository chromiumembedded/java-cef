// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefMessageRouter;
import org.cef.browser.CefMessageRouter.CefMessageRouterConfig;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

// Exercise registration and cancellation without creating a browser.
@ExtendWith(TestSetupExtension.class)
class CefMessageRouterTest {
    @Test
    void createAddRemoveHandlerWithoutABrowser() {
        CefMessageRouter router = CefMessageRouter.create();
        assertNotNull(router);

        try {
            CefMessageRouterHandlerAdapter handler = new CefMessageRouterHandlerAdapter() {};
            assertTrue(router.addHandler(handler, true));

            router.cancelPending(null, handler);
            // A null handler selects every handler registered with this router.
            router.cancelPending(null, null);

            assertTrue(router.removeHandler(handler));
        } finally {
            router.dispose();
        }
    }

    @Test
    void configDefaultsMatchDocumentedJsFunctionNames() {
        CefMessageRouterConfig config = new CefMessageRouterConfig();
        assertEquals("cefQuery", config.jsQueryFunction);
        assertEquals("cefQueryCancel", config.jsCancelFunction);

        CefMessageRouter router = CefMessageRouter.create(config);
        try {
            assertEquals(config, router.getMessageRouterConfig());
        } finally {
            router.dispose();
        }
    }
}
