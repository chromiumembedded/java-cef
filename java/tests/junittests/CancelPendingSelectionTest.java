// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.browser.CefMessageRouter.CefMessageRouterConfig;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// cancelPending() with a browser or handler that has no queries must not cancel
// the queries of others.
@ExtendWith(TestSetupExtension.class)
class CancelPendingSelectionTest {
    private static final String URL = "https://jcef.test/cancel-pending.html";

    private interface Cancel {
        void run(CefMessageRouter router, PendingHandler handler, CefClient client);
    }

    @Test
    void unregisteredHandlerSelectsNothing() throws Exception {
        runTest("cancelUnregistered", 0,
                (router, handler, client) -> router.cancelPending(null, new PendingHandler()));
    }

    @Test
    void browserThatIsNotOpenSelectsNothing() throws Exception {
        runTest("cancelNotOpen", 0,
                (router, handler, client)
                        -> router.cancelPending(client.createBrowser(URL, false, false), null));
    }

    @Test
    void otherRegisteredHandlerSelectsNothing() throws Exception {
        runTest("cancelOther", 0, (router, handler, client) -> {
            PendingHandler other = new PendingHandler();
            assertTrue(router.addHandler(other, false));
            router.cancelPending(null, other);
            assertTrue(router.removeHandler(other));
        });
    }

    @Test
    void matchingHandlerSelectsItsQuery() throws Exception {
        runTest("cancelMatching", 1,
                (router, handler, client) -> router.cancelPending(null, handler));
    }

    private void runTest(String function, int expected, Cancel cancel) throws Exception {
        PendingHandler handler = new PendingHandler();
        CefMessageRouter router = CefMessageRouter.create(
                new CefMessageRouterConfig(function, function + "Cancel"), handler);
        Page page = Page.create();
        try {
            page.client().addMessageRouter(router);
            page.open(URL);
            try {
                page.evaluate("{window." + function + "({request:'wait'})}");
                // Queries arrive in order, so the first one is pending now.
                assertEquals("reply", page.ask(function, "reply"));
                assertNotNull(handler.pending_.get());

                cancel.run(router, handler, page.client());
                // This query is handled after the cancellation, on the same thread.
                assertEquals("reply", page.ask(function, "reply"));
                assertEquals(expected, handler.canceled_.get(), "Canceled queries");
            } finally {
                CefQueryCallback callback = handler.pending_.get();
                if (callback != null) callback.failure(-1, "Test cleanup");
                page.close();
            }
        } finally {
            router.removeHandler(handler);
            router.dispose();
        }
    }

    // Leaves the query "wait" unanswered.
    private static final class PendingHandler extends CefMessageRouterHandlerAdapter {
        final AtomicReference<CefQueryCallback> pending_ = new AtomicReference<>();
        final AtomicInteger canceled_ = new AtomicInteger();

        @Override
        public boolean onQuery(CefBrowser browser, CefFrame frame, long queryId, String request,
                boolean persistent, CefQueryCallback callback) {
            if (request.equals("wait"))
                pending_.set(callback);
            else
                callback.success("reply");
            return true;
        }

        @Override
        public void onQueryCanceled(CefBrowser browser, CefFrame frame, long queryId) {
            canceled_.incrementAndGet();
        }
    }

    // A window with one browser. Scripts report their result through the title.
    private static final class Page extends TestFrame {
        private final BlockingQueue<String> titles_ = new LinkedBlockingQueue<>();
        private final BlockingQueue<String> loads_ = new LinkedBlockingQueue<>();
        private final CountDownLatch closed_ = new CountDownLatch(1);
        private int evaluations_ = 0;

        static Page create() throws Exception {
            AtomicReference<Page> page = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> page.set(new Page()));
            return page.get();
        }

        @Override
        protected void setupTest() {
            addResource(URL, "<html></html>", "text/html");
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    titles_.add(title);
                }
            });
        }

        CefClient client() {
            return client_;
        }

        void open(String url) throws Exception {
            SwingUtilities.invokeAndWait(() -> createBrowser(url));
            awaitItem(loads_, url);
        }

        @Override
        public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
            if (frame.isMain()) loads_.add(frame.getURL());
        }

        // Returns the value of |expression|, or of the promise it returns.
        String evaluate(String expression) throws Exception {
            String tag = "result" + ++evaluations_ + "=";
            browser_.executeJavaScript("(async()=>" + expression + ")().then(v=>document.title='"
                            + tag + "'+v,e=>document.title='" + tag + "error '+e)",
                    "", 0);
            return awaitItem(titles_, tag).substring(tag.length());
        }

        // Sends |request| to |function| and returns the answer.
        String ask(String function, String request) throws Exception {
            return evaluate("new Promise((ok,bad)=>window." + function + "({request:'" + request
                    + "',onSuccess:ok,onFailure:code=>bad(code)}))");
        }

        // Returns the next item that starts with |prefix|.
        private static String awaitItem(BlockingQueue<String> queue, String prefix)
                throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (true) {
                String item = queue.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                assertNotNull(item, "Timed out waiting for " + prefix);
                if (item.startsWith(prefix)) return item;
            }
        }

        @Override
        protected void cleanupTest() {
            super.cleanupTest();
            closed_.countDown();
        }

        void close() throws Exception {
            SwingUtilities.invokeAndWait(this::terminateTest);
            assertTrue(closed_.await(10, TimeUnit.SECONDS), "The browser did not close");
            // The client finishes its cleanup on this thread, after the close event.
            SwingUtilities.invokeAndWait(this::dispose);
        }
    }
}
