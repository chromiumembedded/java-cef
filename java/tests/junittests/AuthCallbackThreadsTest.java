// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;

import org.cef.callback.CefAuthCallback;
import org.cef.callback.CefURLRequestClient;
import org.cef.network.CefRequest;
import org.cef.network.CefURLRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// A login answered by the user at the moment a timeout cancels it: Continue()
// and cancel() are called on one CefAuthCallback from two threads.
@ExtendWith(TestSetupExtension.class)
class AuthCallbackThreadsTest {
    private static final int LOGINS = 3000;

    // UR_FLAG_ALLOW_STORED_CREDENTIALS in cef_types.h. The Java constants have
    // other values.
    private static final int ALLOW_STORED_CREDENTIALS = 1 << 3;

    private final AtomicInteger logins_ = new AtomicInteger();
    private final AtomicReference<Throwable> failure_ = new AtomicReference<>();
    private final CountDownLatch done_ = new CountDownLatch(1);
    private final CyclicBarrier barrier_ = new CyclicBarrier(2);
    private final ExecutorService user_ = Executors.newSingleThreadExecutor();
    private final ExecutorService timeout_ = Executors.newSingleThreadExecutor();
    private HttpServer server_;

    @BeforeEach
    void startServer() throws Exception {
        // Refuses every login, so that each answer leads to the next question.
        server_ = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server_.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"test\"");
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        server_.start();
    }

    @AfterEach
    void stopServer() {
        user_.shutdownNow();
        timeout_.shutdownNow();
        server_.stop(0);
    }

    private class Client implements CefURLRequestClient {
        private final boolean twoThreads_;
        private long nativeRef_ = 0;

        Client(boolean twoThreads) {
            twoThreads_ = twoThreads;
        }

        @Override
        public boolean getAuthCredentials(boolean isProxy, String host, int port, String realm,
                String scheme, CefAuthCallback callback) {
            if (logins_.incrementAndGet() >= LOGINS) return false;
            if (twoThreads_) {
                user_.execute(() -> answer(() -> callback.Continue("user", "password")));
                timeout_.execute(() -> answer(callback::cancel));
            } else {
                user_.execute(() -> {
                    callback.Continue("user", "password");
                    callback.cancel();
                });
            }
            return true;
        }

        private void answer(Runnable call) {
            try {
                barrier_.await(60, TimeUnit.SECONDS);
                call.run();
            } catch (Exception e) {
                failure_.compareAndSet(null, e);
            }
        }

        @Override
        public void onRequestComplete(CefURLRequest request) {
            if (logins_.get() >= LOGINS || failure_.get() != null) {
                done_.countDown();
            } else {
                start(twoThreads_);
            }
        }

        @Override
        public void onUploadProgress(CefURLRequest request, int current, int total) {}

        @Override
        public void onDownloadProgress(CefURLRequest request, int current, int total) {}

        @Override
        public void onDownloadData(CefURLRequest request, byte[] data, int data_length) {}

        @Override
        public void setNativeRef(String identifer, long nativeRef) {
            nativeRef_ = nativeRef;
        }

        @Override
        public long getNativeRef(String identifer) {
            return nativeRef_;
        }
    }

    private void start(boolean twoThreads) {
        CefRequest request = CefRequest.create();
        request.setURL("http://127.0.0.1:" + server_.getAddress().getPort() + "/");
        request.setMethod("GET");
        request.setFlags(ALLOW_STORED_CREDENTIALS);
        CefURLRequest.create(request, new Client(twoThreads));
    }

    private void run(boolean twoThreads) throws Exception {
        SwingUtilities.invokeAndWait(() -> start(twoThreads));
        assertTrue(done_.await(120, TimeUnit.SECONDS), "Stopped after " + logins_ + " logins");
        assertNull(failure_.get());
        assertEquals(LOGINS, logins_.get());
    }

    @Test
    void answeredAndCancelledByOneThread() throws Exception {
        run(false);
    }

    @Test
    void answeredAndCancelledByTwoThreads() throws Exception {
        run(true);
    }
}
