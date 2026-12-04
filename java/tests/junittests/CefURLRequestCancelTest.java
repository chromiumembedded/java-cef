// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.callback.CefAuthCallback;
import org.cef.callback.CefNativeAdapter;
import org.cef.callback.CefURLRequestClient;
import org.cef.handler.CefLoadHandler.ErrorCode;
import org.cef.network.CefRequest;
import org.cef.network.CefURLRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

// Verify that a canceled URL request can be queried from its client.
@ExtendWith(TestSetupExtension.class)
class CefURLRequestCancelTest {
    // No handler exists for this scheme, so requests fail without network access.
    private static final String UNKNOWN_SCHEME_URL = "jcef-unknown-scheme://url-request.test/";
    private static final long TIMEOUT_SECONDS = 10;

    private static class Client extends CefNativeAdapter implements CefURLRequestClient {
        final CountDownLatch complete = new CountDownLatch(1);
        volatile CefURLRequest completed;
        volatile CefURLRequest.Status status;
        volatile ErrorCode error;

        @Override
        public void onRequestComplete(CefURLRequest request) {
            completed = request;
            status = request.getRequestStatus();
            error = request.getRequestError();
            request.dispose();
            complete.countDown();
        }

        @Override
        public void onUploadProgress(CefURLRequest request, int current, int total) {}

        @Override
        public void onDownloadProgress(CefURLRequest request, int current, int total) {}

        @Override
        public void onDownloadData(CefURLRequest request, byte[] data, int dataLength) {}

        @Override
        public boolean getAuthCredentials(boolean isProxy, String host, int port, String realm,
                String scheme, CefAuthCallback callback) {
            return false;
        }
    }

    private static CefRequest createRequest() {
        CefRequest request = CefRequest.create();
        request.setURL(UNKNOWN_SCHEME_URL);
        request.setMethod("GET");
        return request;
    }

    @Test
    void canceledRequestCanBeQueriedFromCallback() throws InterruptedException {
        Client canceled = new Client();
        AtomicReference<CefURLRequest> created = new AtomicReference<>();
        Client first = new Client() {
            @Override
            public void onRequestComplete(CefURLRequest request) {
                // Client callbacks run on the thread that created the request,
                // so this request is still pending when canceled.
                CefURLRequest pending = CefURLRequest.create(createRequest(), canceled);
                created.set(pending);
                pending.cancel();
                super.onRequestComplete(request);
            }
        };
        CefURLRequest.create(createRequest(), first);
        assertTrue(first.complete.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));

        assertTrue(canceled.complete.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertSame(created.get(), canceled.completed);
        assertEquals(CefURLRequest.Status.UR_CANCELED, canceled.status);
        assertEquals(ErrorCode.ERR_ABORTED, canceled.error);
    }
}
