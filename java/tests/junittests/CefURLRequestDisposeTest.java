// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.callback.CefAuthCallback;
import org.cef.callback.CefNativeAdapter;
import org.cef.callback.CefURLRequestClient;
import org.cef.network.CefRequest;
import org.cef.network.CefURLRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// Verify that URL requests can be disposed from any thread.
@ExtendWith(TestSetupExtension.class)
class CefURLRequestDisposeTest {
    // No handler exists for this scheme, so requests fail without network access.
    private static final String UNKNOWN_SCHEME_URL = "jcef-unknown-scheme://url-request.test/";
    private static final long TIMEOUT_SECONDS = 10;

    private static class Client extends CefNativeAdapter implements CefURLRequestClient {
        final CountDownLatch complete = new CountDownLatch(1);

        @Override
        public void onRequestComplete(CefURLRequest request) {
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
    void completedRequestCanBeDisposedOnAnyThread() throws InterruptedException {
        // CEF's OnComplete() holds its own reference to the request while the
        // Java callback runs. If this thread releases first, CEF drops the last
        // reference on the UI thread and nothing fails. Repeat so that this
        // thread releases the last reference at least once.
        for (int i = 0; i < 20; ++i) {
            Client client = new Client();
            CefURLRequest request = CefURLRequest.create(createRequest(), client);
            assertTrue(client.complete.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            // This thread did not create the native request.
            request.dispose();
            assertNull(request.getRequestStatus());
        }
    }
}
