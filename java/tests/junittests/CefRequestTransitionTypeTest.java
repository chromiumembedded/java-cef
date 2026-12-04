// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.network.CefRequest.TransitionFlags;
import org.cef.network.CefRequest.TransitionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// Exercise the transition types of navigation requests.
@ExtendWith(TestSetupExtension.class)
class CefRequestTransitionTypeTest {
    private static final String PAGE_URL = "https://request.test/page";
    private static final long TIMEOUT_SECONDS = 10;

    // A main frame navigation seen by onLoadStart().
    private static final class Navigation {
        String url;
        TransitionType type;
        int qualifiers;
        boolean forwardBack;
    }

    private static final class NavigationFrame extends TestFrame {
        final BlockingQueue<Navigation> navigations = new LinkedBlockingQueue<>();
        final BlockingQueue<String> loads = new LinkedBlockingQueue<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();

        NavigationFrame() {
            for (int i = 1; i <= 3; i++) {
                addResource(
                        PAGE_URL + i + ".html", "<html><body>" + i + "</body></html>", "text/html");
            }
            createBrowser(PAGE_URL + "1.html", true /* useOSR */);
        }

        @Override
        public void onLoadStart(CefBrowser browser, CefFrame frame, TransitionType type) {
            if (frame.isMain()) {
                // Read the transition type during the callback.
                Navigation navigation = new Navigation();
                navigation.url = frame.getURL();
                navigation.type = type;
                navigation.qualifiers = type.getQualifiers();
                navigation.forwardBack = type.isSet(TransitionFlags.TT_FORWARD_BACK_FLAG);
                navigations.add(navigation);
            }
        }

        @Override
        public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
            if (frame.isMain()) loads.add(frame.getURL());
        }

        Navigation awaitNavigation(String url) throws Exception {
            Navigation navigation = navigations.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(navigation, "navigation timed out: " + url);
            assertEquals(url, navigation.url);
            assertEquals(url, loads.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            return navigation;
        }

        @Override
        protected void cleanupTest() {
            super.cleanupTest();
            closed.complete(null);
        }

        void closeAndWait() throws Exception {
            SwingUtilities.invokeAndWait(this::terminateTest);
            closed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(this::dispose);
        }
    }

    @Test
    void transitionQualifiersBelongToOneNavigation() throws Exception {
        AtomicReference<NavigationFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new NavigationFrame()));
        NavigationFrame test = frame.get();
        try {
            test.awaitNavigation(PAGE_URL + "1.html");
            test.browser_.loadURL(PAGE_URL + "2.html");
            Navigation second = test.awaitNavigation(PAGE_URL + "2.html");
            assertFalse(second.forwardBack);

            // A back navigation has the forward/back qualifier. It may be
            // restored from the back/forward cache without a new request, but
            // onLoadStart() is still called.
            test.browser_.goBack();
            Navigation back = test.awaitNavigation(PAGE_URL + "1.html");
            assertTrue(back.forwardBack);

            // The qualifiers of the back navigation must not carry over to a
            // later navigation with the same source.
            test.browser_.loadURL(PAGE_URL + "3.html");
            Navigation third = test.awaitNavigation(PAGE_URL + "3.html");
            assertEquals(second.type, third.type);
            assertFalse(third.forwardBack);
            assertEquals(second.qualifiers, third.qualifiers);
        } finally {
            test.closeAndWait();
        }
    }
}
