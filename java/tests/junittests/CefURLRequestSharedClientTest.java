// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.cef.callback.CefAuthCallback;
import org.cef.callback.CefNativeAdapter;
import org.cef.callback.CefURLRequestClient;
import org.cef.network.CefRequest;
import org.cef.network.CefURLRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// Verify that one client can be used for several URL requests.
@ExtendWith(TestSetupExtension.class)
class CefURLRequestSharedClientTest {
    // No handler exists for this scheme, so requests fail without network access.
    private static final String UNKNOWN_SCHEME_URL = "jcef-unknown-scheme://url-request.test/";
    private static final long TIMEOUT_SECONDS = 10;

    private static class Client extends CefNativeAdapter implements CefURLRequestClient {
        private final BlockingQueue<CefURLRequest> completed_ = new LinkedBlockingQueue<>();

        @Override
        public void onRequestComplete(CefURLRequest request) {
            completed_.add(request);
            request.dispose();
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

        CefURLRequest awaitComplete() throws InterruptedException {
            CefURLRequest request = completed_.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(request, "onRequestComplete was not called");
            return request;
        }
    }

    private static CefRequest createRequest() {
        CefRequest request = CefRequest.create();
        request.setURL(UNKNOWN_SCHEME_URL);
        request.setMethod("GET");
        return request;
    }

    @Test
    void sharedClientReceivesEachRequest() throws InterruptedException {
        Client client = new Client();
        CefURLRequest first = CefURLRequest.create(createRequest(), client);
        assertSame(first, client.awaitComplete());
        CefURLRequest second = CefURLRequest.create(createRequest(), client);
        assertSame(second, client.awaitComplete());
    }
}
