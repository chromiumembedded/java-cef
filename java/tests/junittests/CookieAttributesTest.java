// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.network.CefCookie;
import org.cef.network.CefCookieManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A cookie that is read with a visitor and stored again must stay the same.
@ExtendWith(TestSetupExtension.class)
class CookieAttributesTest {
    private static final String TEST_URL = "https://www.cookie-attributes.test/test.html";

    // Returns what DevTools shows for the cookie, or null if there is none.
    private static String describe(CefBrowser browser, String name) throws Exception {
        String cookies = browser.getDevToolsClient()
                                 .executeDevToolsMethod(
                                         "Network.getCookies", "{\"urls\":[\"" + TEST_URL + "\"]}")
                                 .get(10, TimeUnit.SECONDS);
        Matcher matcher =
                Pattern.compile("\\{[^{}]*\"name\":\\s*\"" + name + "\"[^{}]*\\}").matcher(cookies);
        return matcher.find() ? matcher.group() : null;
    }

    private static String field(String cookie, String name) {
        Matcher matcher = Pattern.compile("\"" + name + "\":\\s*\"?([^,\"}]*)").matcher(cookie);
        return matcher.find() ? matcher.group(1) : "not set";
    }

    private static String fields(String cookie) {
        return "domain=" + field(cookie, "domain") + " path=" + field(cookie, "path")
                + " secure=" + field(cookie, "secure") + " sameSite=" + field(cookie, "sameSite")
                + " priority=" + field(cookie, "priority");
    }

    private static String await(CefBrowser browser, String name, boolean present) throws Exception {
        String cookie = null;
        for (int i = 0; i < 100; ++i) {
            cookie = describe(browser, name);
            if ((cookie != null) == present) return cookie;
            Thread.sleep(50);
        }
        throw new AssertionError("Cookie " + name + (present ? " is missing" : " still exists"));
    }

    // Stores a cookie with |attributes|, copies it through the Java API and
    // returns its description before and after that.
    private static String[] copy(String name, String attributes) throws Exception {
        CountDownLatch loaded = new CountDownLatch(1);
        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                addResource(TEST_URL,
                        "<html><script>document.cookie = '" + name
                                + "=1; Domain=cookie-attributes.test; Path=/; Secure" + attributes
                                + "';</script></html>",
                        "text/html");
                createBrowser(TEST_URL, true /* useOSR */);
            }

            @Override
            public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                loaded.countDown();
            }
        };
        try {
            assertTrue(loaded.await(20, TimeUnit.SECONDS), "The page did not load");
            String before = fields(await(frame.browser_, name, true));

            CefCookieManager manager = CefCookieManager.getGlobalManager();
            CefCookie[] visited = {null};
            CountDownLatch found = new CountDownLatch(1);
            manager.visitUrlCookies(TEST_URL, true, (cookie, count, total, delete) -> {
                if (!cookie.name.equals(name)) return true;
                visited[0] = cookie;
                delete.set(true);
                found.countDown();
                return false;
            });
            assertTrue(found.await(10, TimeUnit.SECONDS), "The visitor did not get the cookie");
            await(frame.browser_, name, false);
            assertTrue(manager.setCookie(TEST_URL, visited[0]));
            return new String[] {before, fields(await(frame.browser_, name, true))};
        } finally {
            frame.terminateTest();
            frame.awaitCompletion();
        }
    }

    // Control: a cookie without these settings.
    @Test
    void plainCookieIsKept() throws Exception {
        String[] cookie = copy("plain", "");
        assertEquals(cookie[0], cookie[1]);
    }

    @Test
    void sameSiteIsKept() throws Exception {
        for (String value : new String[] {"Strict", "Lax", "None"}) {
            String[] cookie = copy("samesite" + value, "; SameSite=" + value);
            assertTrue(cookie[0].contains("sameSite=" + value), cookie[0]);
            assertEquals(cookie[0], cookie[1]);
        }
    }

    @Test
    void priorityIsKept() throws Exception {
        for (String value : new String[] {"High", "Low"}) {
            String[] cookie = copy("priority" + value, "; Priority=" + value);
            assertTrue(cookie[0].contains("priority=" + value), cookie[0]);
            assertEquals(cookie[0], cookie[1]);
        }
    }
}
