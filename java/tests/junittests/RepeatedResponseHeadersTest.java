// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.sun.net.httpserver.HttpServer;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefResourceRequestHandler;
import org.cef.misc.BoolRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

// CefResponse.getHeaderFields() must return all values of repeated headers.
@ExtendWith(TestSetupExtension.class)
class RepeatedResponseHeadersTest {
    // Loads a page that is served with |headers|, which are pairs of a name and
    // a value. Returns the header fields that onResourceResponse() gets.
    private static Map<String, List<String>> load(String... headers) throws Exception {
        AtomicReference<Map<String, List<String>>> received = new AtomicReference<>();
        HttpServer server =
                HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", exchange -> {
            for (int i = 0; i < headers.length; i += 2)
                exchange.getResponseHeaders().add(headers[i], headers[i + 1]);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            byte[] body = "<html></html>".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/page";
        try {
            TestFrame frame = new TestFrame() {
                @Override
                protected void setupTest() {
                    createBrowser(url, true /* useOSR */);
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
                public boolean onResourceResponse(CefBrowser browser, CefFrame frame,
                        CefRequest request, CefResponse response) {
                    if (url.equals(request.getURL())) received.set(response.getHeaderFields());
                    return false;
                }

                @Override
                public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                    terminateTest();
                }
            };
            frame.awaitCompletion();
        } finally {
            server.stop(0);
        }
        return received.get();
    }

    // Checks that the header |name|, in any case, has exactly |values|.
    private static void checkValues(
            Map<String, List<String>> headers, String name, String... values) {
        assertEquals(Arrays.asList(values), headers.get(name), name);
    }

    // Control: no header is repeated.
    @Test
    void singleHeaders() throws Exception {
        Map<String, List<String>> headers = load("X-Test", "one", "Set-Cookie", "first=1");
        checkValues(headers, "x-test", "one");
        checkValues(headers, "Set-Cookie", "first=1");
    }

    @Test
    void repeatedHeader() throws Exception {
        checkValues(load("X-Test", "one", "X-Test", "two"), "X-Test", "one", "two");
    }

    @Test
    void repeatedSetCookie() throws Exception {
        checkValues(load("Set-Cookie", "first=1", "Set-Cookie", "second=2"), "Set-Cookie",
                "first=1", "second=2");
    }

    // CefRequest has the same method.
    @Test
    void requestHeaders() {
        CefRequest request = CefRequest.create();
        request.setHeaderByName("X-Test", "one", true);
        request.setReferrer(
                "https://referrer.test/", CefRequest.ReferrerPolicy.REFERRER_POLICY_DEFAULT);
        Map<String, List<String>> headers = request.getHeaderFields();
        checkValues(headers, "x-test", "one");
        assertNull(headers.get("Referer"));
        request.dispose();
    }
}
