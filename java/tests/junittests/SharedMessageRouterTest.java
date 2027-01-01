// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.browser.CefMessageRouter.CefMessageRouterConfig;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefMessageRouterHandler;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// The documentation says to add one router to every client that needs it, so
// disposing one of these clients must leave the router usable.
@ExtendWith(TestSetupExtension.class)
class SharedMessageRouterTest {
    private static final String URL = "https://jcef.test/shared-router.html";

    @Test
    void routerWorksAfterOtherClientIsDisposed() throws Exception {
        runTest("sharedRouterQuery", true);
    }

    @Test
    void routerWorksWhileBothClientsExist() throws Exception {
        runTest("sharedRouterControl", false);
    }

    @Test
    void lastClientDisposesRouter() {
        CefMessageRouter router = CefMessageRouter.create();
        CefClient first = CefApp.getInstance().createClient();
        CefClient second = CefApp.getInstance().createClient();
        first.addMessageRouter(router);
        // Adding the router again must not keep it after both clients are gone.
        first.addMessageRouter(router);
        second.addMessageRouter(router);
        first.dispose();
        assertTrue(canAddHandler(router), "The second client still has the router");
        second.dispose();
        assertFalse(canAddHandler(router), "The router was not disposed");
    }

    @Test
    void removedRouterIsNotCounted() {
        CefMessageRouter router = CefMessageRouter.create();
        CefClient first = CefApp.getInstance().createClient();
        CefClient second = CefApp.getInstance().createClient();
        CefClient third = CefApp.getInstance().createClient();
        first.addMessageRouter(router);
        second.addMessageRouter(router);
        third.addMessageRouter(router);
        first.removeMessageRouter(router);
        // Removing the router again does not count.
        first.removeMessageRouter(router);
        first.dispose();
        second.dispose();
        assertTrue(canAddHandler(router), "The third client still has the router");
        third.dispose();
        assertFalse(canAddHandler(router), "The router was not disposed");
    }

    @Test
    void clientDoesNotDisposeRemovedRouter() {
        CefMessageRouter router = CefMessageRouter.create();
        CefClient client = CefApp.getInstance().createClient();
        client.addMessageRouter(router);
        client.removeMessageRouter(router);
        client.dispose();
        assertTrue(canAddHandler(router), "The application still owns the router");
        router.dispose();
    }

    @Test
    void disposedClientDoesNotKeepRouter() {
        CefMessageRouter router = CefMessageRouter.create();
        CefClient disposed = CefApp.getInstance().createClient();
        CefClient client = CefApp.getInstance().createClient();
        disposed.dispose();
        disposed.addMessageRouter(router);
        client.addMessageRouter(router);
        client.dispose();
        assertFalse(canAddHandler(router), "The router was not disposed");
        disposed.removeMessageRouter(router);
    }

    private static boolean canAddHandler(CefMessageRouter router) {
        CefMessageRouterHandler handler = new ReplyHandler("unused");
        return router.addHandler(handler, true) && router.removeHandler(handler);
    }

    private void runTest(String function, boolean disposeFirst) throws Exception {
        CefMessageRouterHandler early = new ReplyHandler("early");
        CefMessageRouterHandler late = new ReplyHandler("late");
        CefMessageRouter router = CefMessageRouter.create(
                new CefMessageRouterConfig(function, function + "Cancel"), early);
        // This client never has a browser.
        CefClient other = CefApp.getInstance().createClient();
        Page page = Page.create();
        try {
            other.addMessageRouter(router);
            page.client().addMessageRouter(router);
            page.open(URL);
            try {
                assertEquals("early", page.ask(function, "request"));
                if (disposeFirst) other.dispose();
                assertTrue(router.addHandler(late, true), "The router rejects a new handler");
                assertEquals("late", page.ask(function, "request"));
            } finally {
                page.close();
            }
        } finally {
            if (!disposeFirst) other.dispose();
            router.removeHandler(early);
            router.removeHandler(late);
            router.dispose();
        }
    }

    private static final class ReplyHandler extends CefMessageRouterHandlerAdapter {
        private final String reply_;

        ReplyHandler(String reply) {
            reply_ = reply;
        }

        @Override
        public boolean onQuery(CefBrowser browser, CefFrame frame, long queryId, String request,
                boolean persistent, CefQueryCallback callback) {
            callback.success(reply_);
            return true;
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
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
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
            assertTrue(closed_.await(60, TimeUnit.SECONDS), "The browser did not close");
            // The client finishes its cleanup on this thread, after the close event.
            SwingUtilities.invokeAndWait(this::dispose);
        }
    }
}
