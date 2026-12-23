// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefCallback;
import org.cef.handler.CefResourceHandler;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

// Tests how CefResourceHandler.readResponse() reports the end of the data.
@ExtendWith(TestSetupExtension.class)
class ReadResponseTest {
    private static final String TEST_URL = "https://read-response.test/test.html";
    private static final String TEST_CONTENT = "<html><body>Read response</body></html>";

    // Serves a stream of unknown length, at most |maxCount| bytes at a time. At the
    // end of the stream it stores |endValue| in bytesRead and returns false.
    private static class StreamHandler extends TestResourceHandler {
        private final InputStream stream_ =
                new ByteArrayInputStream(TEST_CONTENT.getBytes(StandardCharsets.UTF_8));
        private final int maxCount_;
        private final int endValue_;

        StreamHandler(int maxCount, int endValue) {
            super(TEST_CONTENT, "text/html", null);
            maxCount_ = maxCount;
            endValue_ = endValue;
        }

        @Override
        public void getResponseHeaders(
                CefResponse response, IntRef response_length, StringRef redirectUrl) {
            super.getResponseHeaders(response, response_length, redirectUrl);
            response_length.set(-1);
        }

        @Override
        public boolean readResponse(
                byte[] data_out, int bytes_to_read, IntRef bytes_read, CefCallback callback) {
            int count;
            try {
                count = stream_.read(data_out, 0, Math.min(bytes_to_read, maxCount_));
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            bytes_read.set(count < 0 ? endValue_ : count);
            return count > 0;
        }
    }

    // Loads the page and checks that all of its data arrived.
    private void loadPage(int maxCount, int endValue) {
        int[] status = {0};
        String[] text = {null};
        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                createBrowser(TEST_URL);
                super.setupTest();
            }

            @Override
            public CefResourceHandler getResourceHandler(
                    CefBrowser browser, CefFrame frame, CefRequest request) {
                return TEST_URL.equals(request.getURL()) ? new StreamHandler(maxCount, endValue)
                                                         : null;
            }

            @Override
            public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                status[0] = httpStatusCode;
                browser.getText(string -> {
                    text[0] = string.trim();
                    terminateTest();
                });
            }
        };
        frame.awaitCompletion();
        assertEquals(200, status[0]);
        assertEquals("Read response", text[0]);
    }

    @Test
    void endOfDataWithZeroBytesRead() {
        loadPage(Integer.MAX_VALUE, 0);
    }

    // InputStream.read() returns -1 at the end of the stream.
    @Test
    void endOfDataWithNegativeBytesRead() {
        loadPage(Integer.MAX_VALUE, -1);
    }

    @Test
    void oneByteAtATime() {
        loadPage(1, -1);
    }
}
