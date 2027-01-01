// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;

import org.cef.CefApp;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefResourceRequestHandler;
import org.cef.misc.BoolRef;
import org.cef.network.CefRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// registerSchemeHandlerFactory() "may be called multiple times to change or
// remove the factory", which means passing null as the factory.
@ExtendWith(TestSetupExtension.class)
class RemoveSchemeHandlerFactoryTest {
    private interface Removal {
        boolean remove(CefApp app);
    }

    private static void load(String url) {
        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                createBrowser(url, true /* useOSR */);
            }

            @Override
            public CefResourceRequestHandler getResourceRequestHandler(CefBrowser browser,
                    CefFrame frame, CefRequest request, boolean isNavigation, boolean isDownload,
                    String requestInitiator, BoolRef disableDefaultHandling) {
                // Use the factory or the server.
                return null;
            }

            @Override
            public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                terminateTest();
            }
        };
        frame.awaitCompletion();
    }

    // Registers a factory for a local server, removes it again and checks who
    // answers before, in between and after that.
    private static void checkRemoval(Removal removal) throws Exception {
        List<String> answers = new CopyOnWriteArrayList<>();
        HttpServer server =
                HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/page")) answers.add("server " + path);
            byte[] body = "<html></html>".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String origin = "http://127.0.0.1:" + server.getAddress().getPort();
        CefApp app = CefApp.getInstance();
        try {
            load(origin + "/page1");
            assertTrue(app.registerSchemeHandlerFactory(
                    "http", "127.0.0.1", (browser, frame, schemeName, request) -> {
                        String path = request.getURL().substring(origin.length());
                        if (path.startsWith("/page")) answers.add("factory " + path);
                        return new TestResourceHandler("<html></html>", "text/html", null);
                    }));
            load(origin + "/page2");
            boolean removed = removal.remove(app);
            load(origin + "/page3");
            assertEquals("[server /page1, factory /page2, server /page3]", answers.toString(),
                    "The removal returned " + removed);
            assertTrue(removed);
        } finally {
            app.clearSchemeHandlerFactories();
            server.stop(0);
        }
    }

    // Control: remove all factories.
    @Test
    void clearRemovesFactory() throws Exception {
        checkRemoval(app -> app.clearSchemeHandlerFactories());
    }

    @Test
    void nullRemovesFactory() throws Exception {
        checkRemoval(app -> app.registerSchemeHandlerFactory("http", "127.0.0.1", null));
    }
}
