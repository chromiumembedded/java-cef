// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.browser.CefMessageRouter.CefMessageRouterConfig;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// Exercise registration, query dispatch and cancellation.
@ExtendWith(TestSetupExtension.class)
class CefMessageRouterTest {
    private final Queue<CefQueryCallback> callbacks_ = new ConcurrentLinkedQueue<>();
    private static final String QUERY_SCRIPT =
            "const ask=(name,request)=>new Promise((ok,bad)=>window[name]({request,"
            + "onSuccess:ok,onFailure:code=>bad(code)}));"
            + "const canceled=async(name,request)=>{try{await ask(name,request)}"
            + "catch(code){if(code===-1)return;throw code}throw 'unexpected success'};";

    private abstract class QueryHandler extends CefMessageRouterHandlerAdapter {
        final AtomicInteger queries = new AtomicInteger();
        final AtomicInteger cancellations = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        protected abstract boolean handle(String request, CefQueryCallback callback);

        @Override
        public boolean onQuery(CefBrowser browser, CefFrame frame, long id, String request,
                boolean persistent, CefQueryCallback callback) {
            callbacks_.add(callback);
            queries.incrementAndGet();
            try {
                return handle(request, callback);
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
                callback.failure(500, error.toString());
                return true;
            }
        }

        @Override
        public boolean onQuery(CefBrowser browser, CefFrame frame, long id, ByteBuffer request,
                boolean persistent, CefQueryCallback callback) {
            byte[] bytes = new byte[request.remaining()];
            request.get(bytes);
            return onQuery(browser, frame, id, new String(bytes, StandardCharsets.UTF_8),
                    persistent, callback);
        }

        @Override
        public void onQueryCanceled(CefBrowser browser, CefFrame frame, long id) {
            cancellations.incrementAndGet();
        }
    }

    private static final class RouterFrame extends TestFrame {
        private final CompletableFuture<String> result_ = new CompletableFuture<>();
        private final CompletableFuture<Void> closed_ = new CompletableFuture<>();

        RouterFrame(CefMessageRouter[] routers, String script) {
            for (CefMessageRouter router : routers) client_.addMessageRouter(router);
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    if (title.equals("PASS") || title.startsWith("FAIL:")) result_.complete(title);
                }
            });
            String url = "https://jcef.test/router-lifetime.html";
            addResource(url,
                    "<html><script>" + QUERY_SCRIPT + "(async()=>{" + script
                            + ";document.title='PASS'})().catch(e=>document.title='FAIL:'+e)"
                            + "</script></html>",
                    "text/html");
            createBrowser(url);
        }

        @Override
        protected void cleanupTest() {
            super.cleanupTest();
            closed_.complete(null);
        }

        void closeAndWait() throws Exception {
            SwingUtilities.invokeAndWait(this::terminateTest);
            closed_.get(10, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(this::dispose);
        }
    }

    private void runPage(String script, CefMessageRouter... routers) throws Exception {
        AtomicReference<RouterFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new RouterFrame(routers, script)));
        try {
            assertEquals("PASS", frame.get().result_.get(10, TimeUnit.SECONDS));
        } finally {
            frame.get().closeAndWait();
            // Release Java callback bindings after cancellation has detached them.
            for (CefQueryCallback callback : callbacks_) callback.failure(-1, "Test cleanup");
        }
    }

    @Test
    void handlerStaysAfterRemovalFromOtherRouter() throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        CefMessageRouter other = CefMessageRouter.create();
        QueryHandler handler = new QueryHandler() {
            @Override
            protected boolean handle(String request, CefQueryCallback callback) {
                callback.success("reply");
                return true;
            }
        };
        try {
            assertTrue(router.addHandler(handler, true));
            assertFalse(other.removeHandler(handler));
            runPage("if(await ask('cefQuery','')!=='reply')throw 'wrong reply'", router);
        } finally {
            router.dispose();
            other.dispose();
        }
    }

    @Test
    void selfRemovalCancelsCurrentQuery() throws Exception {
        runSelfRemoval(false, false);
    }

    @Test
    void binarySelfRemovalCancelsCurrentQuery() throws Exception {
        runSelfRemoval(true, false);
    }

    @Test
    void selfRemovalAndReadditionPreserveOrder() throws Exception {
        runSelfRemoval(false, true);
    }

    @Test
    void disposeCancelsCurrentQuery() throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        QueryHandler handler = new QueryHandler() {
            @Override
            protected boolean handle(String request, CefQueryCallback callback) {
                router.dispose();
                return true;
            }
        };
        assertTrue(router.addHandler(handler, true));
        runPage("await canceled('cefQuery','dispose');", router);
        assertNull(handler.failure.get());
        assertEquals(1, handler.queries.get());
        assertEquals(1, handler.cancellations.get());
        assertEquals(0, handler.getNativeRef("CefMessageRouterHandler"));
    }

    private void runSelfRemoval(boolean binary, boolean readd) throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        QueryHandler handler = new QueryHandler() {
            @Override
            protected boolean handle(String request, CefQueryCallback callback) {
                if (queries.get() == 1) {
                    assertTrue(router.removeHandler(this));
                    if (readd) assertTrue(router.addHandler(this, true));
                } else {
                    callback.success("again");
                }
                return true;
            }
        };
        assertTrue(router.addHandler(handler, true));
        try {
            String request =
                    binary ? "new Uint8Array([114,101,109,111,118,101]).buffer" : "'remove'";
            runPage("await canceled('cefQuery'," + request + ");"
                            + (readd ? "if(await ask('cefQuery','again')!=='again')throw 'readd';"
                                     : ""),
                    router);
            assertNull(handler.failure.get());
            assertEquals(readd ? 2 : 1, handler.queries.get());
            assertEquals(1, handler.cancellations.get());
        } finally {
            router.removeHandler(handler);
            router.dispose();
        }
    }

    @Test
    void removingAnotherHandlerDuringDispatchIsSafe() throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        QueryHandler removed = new QueryHandler() {
            @Override
            protected boolean handle(String request, CefQueryCallback callback) {
                // CEF copied the handler list before the front handler removed us.
                return true;
            }
        };
        QueryHandler front = new QueryHandler() {
            @Override
            protected boolean handle(String request, CefQueryCallback callback) {
                if (request.equals("remove")) {
                    assertTrue(router.removeHandler(removed));
                    return false;
                }
                callback.success("remaining");
                return true;
            }
        };
        assertTrue(router.addHandler(removed, false));
        assertTrue(router.addHandler(front, true));
        try {
            runPage("await canceled('cefQuery','remove');"
                            + "if(await ask('cefQuery','next')!=='remaining')throw 'remaining';",
                    router);
            assertNull(front.failure.get());
            assertNull(removed.failure.get());
            assertEquals(2, front.queries.get());
            assertEquals(1, removed.queries.get());
            assertEquals(1, removed.cancellations.get());
        } finally {
            router.removeHandler(front);
            router.removeHandler(removed);
            router.dispose();
        }
    }

    @Test
    void removingFromOneRouterPreservesSharedHandler() throws Exception {
        CefMessageRouter first =
                CefMessageRouter.create(new CefMessageRouterConfig("queryA", "cancelA"));
        CefMessageRouter second =
                CefMessageRouter.create(new CefMessageRouterConfig("queryB", "cancelB"));
        QueryHandler handler = new QueryHandler() {
            @Override
            protected boolean handle(String request, CefQueryCallback callback) {
                if (request.equals("removeA")) {
                    assertTrue(first.removeHandler(this));
                } else if (request.equals("removeB")) {
                    assertTrue(second.removeHandler(this));
                } else {
                    callback.success("still registered");
                }
                return true;
            }
        };
        assertTrue(first.addHandler(handler, true));
        // The queued duplicate must release its reservation when CEF rejects it.
        assertTrue(first.addHandler(handler, true));
        assertTrue(second.addHandler(handler, true));
        try {
            runPage("await canceled('queryA','removeA');"
                            + "if(await ask('queryB','check')!=='still registered')throw 'shared';"
                            + "await canceled('queryB','removeB');",
                    first, second);
            assertNull(handler.failure.get());
            assertEquals(3, handler.queries.get());
            assertEquals(2, handler.cancellations.get());
            assertEquals(0, handler.getNativeRef("CefMessageRouterHandler"));
        } finally {
            first.removeHandler(handler);
            second.removeHandler(handler);
            first.dispose();
            second.dispose();
        }
    }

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
