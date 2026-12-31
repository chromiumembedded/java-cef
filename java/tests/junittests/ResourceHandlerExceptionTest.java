// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefCallback;
import org.cef.callback.CefResourceReadCallback;
import org.cef.handler.CefResourceHandler;
import org.cef.handler.CefResourceHandlerAdapter;
import org.cef.misc.BoolRef;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.cef.network.CefURLRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.nio.charset.StandardCharsets;

// A page must not load successfully if its CefResourceHandler fails in the
// middle of the body.
@ExtendWith(TestSetupExtension.class)
class ResourceHandlerExceptionTest {
    private static final String TEST_URL = "https://read-exception.test/test.html";
    private static final String FIRST_PART = "<html><body>First part of the page";

    // Serves FIRST_PART and then fails.
    private static class FailingHandler extends CefResourceHandlerAdapter {
        private final boolean throwException_;
        private boolean sent_ = false;

        FailingHandler(boolean throwException) {
            throwException_ = throwException;
        }

        @Override
        public boolean open(CefRequest request, BoolRef handleRequest, CefCallback callback) {
            handleRequest.set(true);
            return true;
        }

        @Override
        public void getResponseHeaders(
                CefResponse response, IntRef responseLength, StringRef redirectUrl) {
            response.setMimeType("text/html");
            response.setStatus(200);
            responseLength.set(-1);
        }

        @Override
        public boolean read(byte[] dataOut, int bytesToRead, IntRef bytesRead,
                CefResourceReadCallback callback) {
            if (!sent_) {
                sent_ = true;
                byte[] data = FIRST_PART.getBytes(StandardCharsets.UTF_8);
                System.arraycopy(data, 0, dataOut, 0, data.length);
                bytesRead.set(data.length);
                return true;
            }
            if (throwException_) throw new IllegalStateException("Test: the data source failed");
            // The documented way to report ERR_FAILED.
            bytesRead.set(-2);
            return false;
        }
    }

    private static void checkLoadFails(boolean throwException) {
        CefURLRequest.Status[] status = {null};
        int[] loadErrors = {0};
        long[] length = {0};
        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                createBrowser(TEST_URL, true /* useOSR */);
            }

            @Override
            public CefResourceHandler getResourceHandler(
                    CefBrowser browser, CefFrame frame, CefRequest request) {
                return TEST_URL.equals(request.getURL()) ? new FailingHandler(throwException)
                                                         : null;
            }

            @Override
            public void onResourceLoadComplete(CefBrowser browser, CefFrame frame,
                    CefRequest request, CefResponse response, CefURLRequest.Status loadStatus,
                    long receivedContentLength) {
                if (!TEST_URL.equals(request.getURL())) return;
                status[0] = loadStatus;
                length[0] = receivedContentLength;
            }

            @Override
            public void onLoadError(CefBrowser browser, CefFrame frame, ErrorCode errorCode,
                    String errorText, String failedUrl) {
                if (TEST_URL.equals(failedUrl)) ++loadErrors[0];
            }

            @Override
            public void onLoadingStateChange(CefBrowser browser, boolean isLoading,
                    boolean canGoBack, boolean canGoForward) {
                if (!isLoading) terminateTest();
            }
        };
        frame.awaitCompletion();
        assertEquals(CefURLRequest.Status.UR_FAILED, status[0],
                "Status after " + length[0] + " bytes and " + loadErrors[0]
                        + " calls to onLoadError()");
    }

    // Control: the handler reports the failure itself.
    @Test
    void reportedFailureFailsLoad() {
        checkLoadFails(false);
    }

    @Test
    void exceptionFailsLoad() {
        checkLoadFails(true);
    }
}
