// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.callback.CefAuthCallback;
import org.cef.callback.CefCallback;
import org.cef.callback.CefNativeAdapter;
import org.cef.callback.CefURLRequestClient;
import org.cef.handler.CefResourceHandlerAdapter;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefPostData;
import org.cef.network.CefPostDataElement;
import org.cef.network.CefRequest;
import org.cef.network.CefRequest.CefUrlRequestFlags;
import org.cef.network.CefResponse;
import org.cef.network.CefURLRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// Verify that CefUrlRequestFlags select the matching CEF behavior.
@ExtendWith(TestSetupExtension.class)
class CefURLRequestFlagsTest {
    private static final String DOMAIN = "url-request-flags.test";
    private static final byte[] CONTENT = "url-request-content".getBytes(StandardCharsets.UTF_8);
    private static final byte[] UPLOAD = "upload-data".getBytes(StandardCharsets.UTF_8);
    private static final long TIMEOUT_SECONDS = 10;

    private static class FixedContentHandler extends CefResourceHandlerAdapter {
        private int offset_ = 0;

        @Override
        public boolean processRequest(CefRequest request, CefCallback callback) {
            callback.Continue();
            return true;
        }

        @Override
        public void getResponseHeaders(
                CefResponse response, IntRef responseLength, StringRef redirectUrl) {
            responseLength.set(CONTENT.length);
            response.setMimeType("application/octet-stream");
            response.setStatus(200);
        }

        @Override
        public boolean readResponse(
                byte[] dataOut, int bytesToRead, IntRef bytesRead, CefCallback callback) {
            if (offset_ >= CONTENT.length) return false;
            int length = Math.min(bytesToRead, CONTENT.length - offset_);
            System.arraycopy(CONTENT, offset_, dataOut, 0, length);
            offset_ += length;
            bytesRead.set(length);
            return true;
        }
    }

    private static class Client extends CefNativeAdapter implements CefURLRequestClient {
        final CountDownLatch complete = new CountDownLatch(1);
        final List<String> events = new CopyOnWriteArrayList<>();

        @Override
        public void onRequestComplete(CefURLRequest request) {
            complete.countDown();
        }

        @Override
        public void onUploadProgress(CefURLRequest request, int current, int total) {
            events.add("upload " + current + "/" + total);
        }

        @Override
        public void onDownloadProgress(CefURLRequest request, int current, int total) {}

        @Override
        public void onDownloadData(CefURLRequest request, byte[] data, int dataLength) {
            events.add("data");
        }

        @Override
        public boolean getAuthCredentials(boolean isProxy, String host, int port, String realm,
                String scheme, CefAuthCallback callback) {
            return false;
        }
    }

    @Test
    void uploadProgressAndNoDownloadDataFlags() throws InterruptedException {
        CefApp.getInstance().registerSchemeHandlerFactory("https", DOMAIN,
                (browser, frame, schemeName, request) -> new FixedContentHandler());
        try {
            CefRequest request = CefRequest.create();
            request.setURL("https://" + DOMAIN + "/upload");
            request.setMethod("POST");
            request.setFlags(CefUrlRequestFlags.UR_FLAG_REPORT_UPLOAD_PROGRESS
                    | CefUrlRequestFlags.UR_FLAG_NO_DOWNLOAD_DATA);
            CefPostDataElement element = CefPostDataElement.create();
            element.setToBytes(UPLOAD.length, UPLOAD);
            CefPostData postData = CefPostData.create();
            postData.addElement(element);
            request.setPostData(postData);

            Client client = new Client();
            CefURLRequest urlRequest = CefURLRequest.create(request, client);
            assertTrue(client.complete.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertEquals(CefURLRequest.Status.UR_SUCCESS, urlRequest.getRequestStatus());
            // Upload progress reaches the whole body, and no data is delivered.
            List<String> events = client.events;
            assertTrue(events.contains("upload " + UPLOAD.length + "/" + UPLOAD.length),
                    events.toString());
            assertFalse(events.contains("data"), events.toString());
        } finally {
            CefApp.getInstance().clearSchemeHandlerFactories();
        }
    }
}
