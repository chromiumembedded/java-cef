// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.network.CefCookie;
import org.cef.network.CefCookieManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.SwingUtilities;

@ExtendWith(TestSetupExtension.class)
class CefCookieManagerTest {
    private static final String URL = "https://cookie-manager.test/page.html";

    private static CefCookie cookie(String name) {
        Date now = new Date();
        return new CefCookie(name, "1", "", "/", false, false, now, now, false, null);
    }

    @Test
    void setCookieRejectsInvalidUrl() {
        assertFalse(CefCookieManager.getGlobalManager().setCookie("not a url", cookie("invalid")));
    }

    // CEF requires a non-empty URL for these methods.
    @Test
    void emptyUrlIsRejected() {
        CefCookieManager manager = CefCookieManager.getGlobalManager();
        for (String url : new String[] {"", null}) {
            assertFalse(manager.setCookie(url, cookie("empty")), "setCookie(" + url + ")");
            assertFalse(manager.visitUrlCookies(url, true, (c, count, total, delete) -> true),
                    "visitUrlCookies(" + url + ")");
        }
    }

    // A cookie set on the UI thread is visible to a visit started after it.
    @Test
    void setCookieIsVisibleToNextVisit() throws InterruptedException {
        List<String> names = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch visited = new CountDownLatch(1);
        AtomicBoolean setResult = new AtomicBoolean();
        AtomicBoolean visitResult = new AtomicBoolean();

        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                // The page sets a cookie, so the visit below always has a last
                // cookie to report.
                HashMap<String, String> headers = new HashMap<>();
                headers.put("Set-Cookie", "existing=1; Path=/");
                addResource(URL, "<html><body>cookies</body></html>", "text/html", headers);
                createBrowser(URL);
                super.setupTest();
            }

            @Override
            public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                if (!frame.isMain()) return;
                CefCookieManager manager = CefCookieManager.getGlobalManager();
                setResult.set(manager.setCookie(URL, cookie("added")));
                visitResult.set(
                        manager.visitUrlCookies(URL, true, (cookie, count, total, delete) -> {
                            names.add(cookie.name);
                            if (count == total - 1) visited.countDown();
                            return true;
                        }));
                if (!setResult.get() || !visitResult.get()) visited.countDown();
            }
        };
        boolean done = visited.await(30, TimeUnit.SECONDS);
        // On Windows this can block for ever on another thread than the EDT.
        SwingUtilities.invokeLater(frame::terminateTest);
        frame.awaitCompletion();

        assertTrue(setResult.get(), "setCookie() failed");
        assertTrue(visitResult.get(), "visitUrlCookies() failed");
        assertTrue(done, "cookies were not visited");
        Collections.sort(names);
        assertEquals(Arrays.asList("added", "existing"), names);

        // Remove the cookies from the global store.
        assertTrue(CefCookieManager.getGlobalManager().deleteCookies(URL, ""));
    }
}
