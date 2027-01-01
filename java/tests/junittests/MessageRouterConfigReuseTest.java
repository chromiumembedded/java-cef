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

// A router keeps the function names it was created with, also when the caller
// changes the configuration object afterwards.
@ExtendWith(TestSetupExtension.class)
class MessageRouterConfigReuseTest {
    private static final String URL = "https://jcef.test/config-reuse.html";

    @Test
    void reusedConfigObject() throws Exception {
        CefMessageRouterConfig config = config("reusedFirst");
        CefMessageRouter first = CefMessageRouter.create(config);
        config.jsQueryFunction = "reusedSecond";
        config.jsCancelFunction = "reusedSecondCancel";
        runTest(first, "reusedFirst", CefMessageRouter.create(config), "reusedSecond");
        assertEquals("reusedFirst", first.getMessageRouterConfig().jsQueryFunction);
        assertEquals("reusedFirstCancel", first.getMessageRouterConfig().jsCancelFunction);
    }

    @Test
    void separateConfigObjects() throws Exception {
        runTest(CefMessageRouter.create(config("separateFirst")), "separateFirst",
                CefMessageRouter.create(config("separateSecond")), "separateSecond");
    }

    private void runTest(CefMessageRouter first, String firstFunction, CefMessageRouter second,
            String secondFunction) throws Exception {
        CefMessageRouterHandler firstHandler = new ReplyHandler("first");
        CefMessageRouterHandler secondHandler = new ReplyHandler("second");
        assertTrue(first.addHandler(firstHandler, true));
        assertTrue(second.addHandler(secondHandler, true));
        Page page = Page.create();
        try {
            page.client().addMessageRouter(first);
            page.client().addMessageRouter(second);
            page.open(URL);
            try {
                assertEquals("second", page.ask(secondFunction, "request"));
                assertEquals("function", page.evaluate("typeof window." + firstFunction));
                assertEquals("first", page.ask(firstFunction, "request"));
            } finally {
                page.close();
            }
        } finally {
            first.removeHandler(firstHandler);
            second.removeHandler(secondHandler);
            first.dispose();
            second.dispose();
        }
    }

    private static CefMessageRouterConfig config(String function) {
        return new CefMessageRouterConfig(function, function + "Cancel");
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
