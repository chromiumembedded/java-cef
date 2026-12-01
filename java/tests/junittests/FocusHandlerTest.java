// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE.txt file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.handler.CefFocusHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

@ExtendWith(TestSetupExtension.class)
class FocusHandlerTest {
    @Test
    void gotFocusDoesNotRequestFocusAgain() {
        CefClient client = CefApp.getInstance().createClient();
        AtomicInteger focusRequests = new AtomicInteger();
        AtomicInteger notifications = new AtomicInteger();
        CefBrowser browser = (CefBrowser) Proxy.newProxyInstance(CefBrowser.class.getClassLoader(),
                new Class<?>[] {CefBrowser.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setFocus") && (Boolean) args[0]) {
                        // Model native focus delivery that synchronously reenters the client.
                        // Bound reentry so a regression fails instead of overflowing the stack.
                        if (focusRequests.incrementAndGet() == 1) {
                            client.onGotFocus((CefBrowser) proxy);
                        }
                    }
                    return null;
                });
        client.addFocusHandler(new CefFocusHandlerAdapter() {
            @Override
            public void onGotFocus(CefBrowser focusedBrowser) {
                assertSame(browser, focusedBrowser);
                notifications.incrementAndGet();
            }
        });

        try {
            client.onGotFocus(browser);
            assertEquals(0, focusRequests.get());
            assertEquals(1, notifications.get());
        } finally {
            client.dispose();
        }
    }
}
