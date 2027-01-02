// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefCookieAccessFilter;
import org.cef.handler.CefResourceRequestHandler;
import org.cef.misc.BoolRef;
import org.cef.network.CefCookie;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

// An exception in a CefCookieAccessFilter must block the cookie.
@ExtendWith(TestSetupExtension.class)
class CookieFilterExceptionTest {
    private interface Check {
        boolean allow(CefCookie cookie);
    }

    private static boolean fail() {
        throw new IllegalStateException("Test: the filter failed");
    }

    // Loads a page that sets a cookie and then goes to a second page. Returns
    // whether the server receives this cookie for the second page.
    private static boolean load(String name, Check send, Check save) throws Exception {
        String[] received = {null};
        AtomicInteger saveCalls = new AtomicInteger();
        HttpServer server =
                HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", exchange -> {
            boolean first = exchange.getRequestURI().getPath().equals("/first");
            if (first) {
                exchange.getResponseHeaders().add("Set-Cookie", name + "=1; Path=/second");
            } else if (exchange.getRequestURI().getPath().equals("/second")) {
                received[0] = String.valueOf(exchange.getRequestHeaders().getFirst("Cookie"));
            }
            byte[] body = (first ? "<html><script>location.href = '/second';</script></html>"
                                 : "<html>second</html>")
                                  .getBytes();
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        try {
            TestFrame frame = new TestFrame() {
                @Override
                protected void setupTest() {
                    createBrowser(url + "/first", true /* useOSR */);
                }

                @Override
                public CefResourceRequestHandler getResourceRequestHandler(CefBrowser browser,
                        CefFrame frame, CefRequest request, boolean isNavigation,
                        boolean isDownload, String requestInitiator,
                        BoolRef disableDefaultHandling) {
                    // Use the server above.
                    return this;
                }

                @Override
                public CefCookieAccessFilter getCookieAccessFilter(
                        CefBrowser browser, CefFrame frame, CefRequest request) {
                    return new CefCookieAccessFilter() {
                        @Override
                        public boolean canSendCookie(CefBrowser browser, CefFrame frame,
                                CefRequest request, CefCookie cookie) {
                            return send.allow(cookie);
                        }

                        @Override
                        public boolean canSaveCookie(CefBrowser browser, CefFrame frame,
                                CefRequest request, CefResponse response, CefCookie cookie) {
                            saveCalls.incrementAndGet();
                            return save.allow(cookie);
                        }
                    };
                }

                @Override
                public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                    if (frame.getURL().endsWith("/second")) terminateTest();
                }
            };
            frame.awaitCompletion();
        } finally {
            server.stop(0);
        }
        assertTrue(saveCalls.get() > 0, "canSaveCookie() was not called");
        assertNotNull(received[0], "The second page was not requested");
        return received[0].contains(name + "=1");
    }

    // Control: the filter allows everything.
    @Test
    void allowedCookieIsSent() throws Exception {
        assertTrue(load("allowed", cookie -> true, cookie -> true),
                "The server did not receive the cookie");
    }

    @Test
    void exceptionInCanSendCookieBlocksCookie() throws Exception {
        AtomicBoolean called = new AtomicBoolean();
        assertFalse(load("send", cookie -> {
            if (!cookie.name.equals("send")) return true; // Of another test.
            called.set(true);
            return fail();
        }, cookie -> true), "The server received the cookie");
        assertTrue(called.get(), "canSendCookie() was not called");
    }

    @Test
    void exceptionInCanSaveCookieBlocksCookie() throws Exception {
        assertFalse(
                load("save", cookie -> true, cookie -> fail()), "The server received the cookie");
    }
}
