// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefAcceleratedPaintEvent;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefPaintEvent;
import org.cef.handler.CefRenderHandler;
import org.cef.handler.CefRenderHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Rectangle;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

// Tests the view rectangles that CEF gets when the application does not provide one.
// CEF ends the process if a view rectangle is empty.
@ExtendWith(TestSetupExtension.class)
class DefaultViewRectTest {
    // Implements only what CefRenderHandlerAdapter leaves abstract.
    private static class BareRenderHandler extends CefRenderHandlerAdapter {
        @Override
        public void addOnPaintListener(Consumer<CefPaintEvent> listener) {}

        @Override
        public void setOnPaintListener(Consumer<CefPaintEvent> listener) {}

        @Override
        public void removeOnPaintListener(Consumer<CefPaintEvent> listener) {}

        @Override
        public void addOnAcceleratedPaintListener(Consumer<CefAcceleratedPaintEvent> listener) {}

        @Override
        public void setOnAcceleratedPaintListener(Consumer<CefAcceleratedPaintEvent> listener) {}

        @Override
        public void removeOnAcceleratedPaintListener(Consumer<CefAcceleratedPaintEvent> listener) {}
    }

    // Asks the client, as the native code does, for the view rectangle of a browser
    // that has |renderHandler|.
    private static Rectangle getClientViewRect(CefRenderHandler renderHandler) {
        CefBrowser browser = (CefBrowser) Proxy.newProxyInstance(CefBrowser.class.getClassLoader(),
                new Class<?>[] {CefBrowser.class},
                (proxy, method, args)
                        -> method.getName().equals("getRenderHandler") ? renderHandler : null);
        return getClientViewRect(browser);
    }

    private static Rectangle getClientViewRect(CefBrowser browser) {
        CefClient client = CefApp.getInstance().createClient();
        try {
            return client.getViewRect(browser);
        } finally {
            client.dispose();
        }
    }

    private static void assertNotEmpty(Rectangle rect) {
        assertFalse(rect.isEmpty(), "empty view rectangle " + rect);
    }

    @Test
    void adapterDefault() {
        assertNotEmpty(getClientViewRect(new BareRenderHandler()));
    }

    @Test
    void clientWithoutRenderHandler() {
        assertNotEmpty(getClientViewRect((CefRenderHandler) null));
    }

    @Test
    void clientWithoutBrowser() {
        assertNotEmpty(getClientViewRect((CefBrowser) null));
    }
}
