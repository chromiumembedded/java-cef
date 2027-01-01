// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Canvas;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

// CefClient's keyboard focus listener reads focusedBrowser_ once, so another
// thread can clear the field while the listener runs.
@ExtendWith(TestSetupExtension.class)
class FocusPropertyChangeRaceTest {
    @Test
    void propertyChangeSurvivesConcurrentClear() throws Exception {
        CefClient client = CefApp.getInstance().createClient();
        try {
            Field focused = CefClient.class.getDeclaredField("focusedBrowser_");
            focused.setAccessible(true);
            Field listener = CefClient.class.getDeclaredField("propertyChangeListener");
            listener.setAccessible(true);
            PropertyChangeListener pcl = (PropertyChangeListener) listener.get(client);

            final Canvas canvas = new Canvas();

            CefBrowser browser =
                    (CefBrowser) Proxy.newProxyInstance(CefBrowser.class.getClassLoader(),
                            new Class<?>[] {CefBrowser.class}, (proxy, method, args) -> {
                                if (method.getName().equals("getUIComponent")) {
                                    // Another thread clears the field, as onTakeFocus() does.
                                    focused.set(client, null);
                                    return canvas;
                                }
                                return null;
                            });

            focused.set(client, browser);

            // Focus moves from the browser to another component.
            PropertyChangeEvent evt =
                    new PropertyChangeEvent(client, "focusOwner", canvas, new Object());

            assertDoesNotThrow(() -> pcl.propertyChange(evt));
        } finally {
            clearFocusedBrowser(client);
            client.dispose();
        }
    }

    // dispose() must not see the fake browser.
    private static void clearFocusedBrowser(CefClient client) {
        try {
            Field focused = CefClient.class.getDeclaredField("focusedBrowser_");
            focused.setAccessible(true);
            focused.set(client, null);
        } catch (Exception ignored) {
        }
    }
}
