// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefCallback;
import org.cef.callback.CefResourceReadCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefResourceHandler;
import org.cef.handler.CefResourceHandlerAdapter;
import org.cef.misc.BoolRef;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

// CefResourceHandler.read() reports how many bytes it stored in the buffer. A
// count above the size of the buffer must not lose data without an error.
@ExtendWith(TestSetupExtension.class)
class ReadCountTest {
    private static final String PAGE_URL = "https://read-count.test/test.html";
    private static final String DATA_URL = "https://read-count.test/data.txt";

    // Fetches DATA_URL and puts the size of the data or "failed" in the title.
    private static final String PAGE = "<html><script>"
            + "fetch('" + DATA_URL + "').then(response => response.text())"
            + ".then(text => { document.title = 'result ' + text.length; })"
            + ".catch(() => { document.title = 'result failed'; });</script></html>";

    // Fills the buffer once and reports |extra| bytes more than its size, from
    // read() or, if |async| is true, later through the callback.
    private static class CountHandler extends CefResourceHandlerAdapter {
        private final int extra_;
        private final int[] size_;
        private final boolean async_;

        CountHandler(int extra, int[] size, boolean async) {
            async_ = async;
            extra_ = extra;
            size_ = size;
        }

        @Override
        public boolean open(CefRequest request, BoolRef handleRequest, CefCallback callback) {
            handleRequest.set(true);
            return true;
        }

        @Override
        public void getResponseHeaders(
                CefResponse response, IntRef responseLength, StringRef redirectUrl) {
            response.setMimeType("text/plain");
            response.setStatus(200);
            responseLength.set(-1);
        }

        @Override
        public boolean read(byte[] dataOut, int bytesToRead, IntRef bytesRead,
                CefResourceReadCallback callback) {
            if (size_[0] > 0) {
                bytesRead.set(0);
                return false;
            }
            size_[0] = bytesToRead;
            Arrays.fill(dataOut, (byte) 'a');
            if (async_) {
                // CEF runs the callback after read() has returned.
                bytesRead.set(0);
                new Thread(() -> callback.Continue(bytesToRead + extra_)).start();
            } else {
                bytesRead.set(bytesToRead + extra_);
            }
            return true;
        }
    }

    // Returns what the page gets. |size| receives the size of the buffer.
    private static String fetch(int extra, int[] size, boolean async) throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();
        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                    @Override
                    public void onTitleChange(CefBrowser browser, String title) {
                        if (title.startsWith("result ")) result.complete(title.substring(7));
                    }
                });
                addResource(PAGE_URL, PAGE, "text/html");
                createBrowser(PAGE_URL, true /* useOSR */);
            }

            @Override
            public CefResourceHandler getResourceHandler(
                    CefBrowser browser, CefFrame frame, CefRequest request) {
                if (DATA_URL.equals(request.getURL())) return new CountHandler(extra, size, async);
                return super.getResourceHandler(browser, frame, request);
            }
        };
        try {
            return result.get(60, TimeUnit.SECONDS);
        } finally {
            frame.terminateTest();
            frame.awaitCompletion();
        }
    }

    // Control: the count is the size of the buffer.
    @Test
    void fullBuffer() throws Exception {
        int[] size = {0};
        String result = fetch(0, size, false);
        assertEquals(String.valueOf(size[0]), result);
    }

    @Test
    void countAboveBufferSize() throws Exception {
        checkCountAboveBufferSize(false);
    }

    @Test
    void asyncCountAboveBufferSize() throws Exception {
        checkCountAboveBufferSize(true);
    }

    private static void checkCountAboveBufferSize(boolean async) throws Exception {
        int[] size = {0};
        String result = fetch(1000, size, async);
        assertTrue(result.equals("failed") || result.equals(String.valueOf(size[0])),
                "The handler sent " + size[0] + " bytes, but the page got " + result
                        + " without an error");
    }
}
