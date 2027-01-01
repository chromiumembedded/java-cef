// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.cef.callback.CefAuthCallback;
import org.cef.callback.CefNativeAdapter;
import org.cef.callback.CefURLRequestClient;
import org.cef.network.CefRequest;
import org.cef.network.CefURLRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// CefURLRequest must report the right progress for a large download.
@ExtendWith(TestSetupExtension.class)
class LargeDownloadProgressTest {
    private static class Client extends CefNativeAdapter implements CefURLRequestClient {
        final CountDownLatch completed_ = new CountDownLatch(1);
        final BlockingQueue<int[]> progress_ = new LinkedBlockingQueue<>();

        @Override
        public void onRequestComplete(CefURLRequest request) {
            completed_.countDown();
        }

        @Override
        public void onUploadProgress(CefURLRequest request, int current, int total) {}

        @Override
        public void onDownloadProgress(CefURLRequest request, int current, int total) {
            progress_.add(new int[] {current, total});
        }

        @Override
        public void onDownloadData(CefURLRequest request, byte[] data, int dataLength) {}

        @Override
        public boolean getAuthCredentials(boolean isProxy, String host, int port, String realm,
                String scheme, CefAuthCallback callback) {
            return false;
        }
    }

    // Returns the first progress of a download with the declared size |length|.
    // The server sends only the first bytes.
    private static int[] firstProgress(long length) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            Thread thread = new Thread(() -> {
                while (true) {
                    try (Socket socket = server.accept()) {
                        if (socket.getInputStream().read(new byte[8192]) <= 0) continue;
                        socket.getOutputStream().write(
                                ("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n"
                                        + "Content-Length: " + length + "\r\n\r\n0123456789")
                                        .getBytes(StandardCharsets.US_ASCII));
                        done.await(20, TimeUnit.SECONDS);
                    } catch (IOException e) {
                        if (server.isClosed()) return;
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            });
            thread.setDaemon(true);
            thread.start();

            CefRequest request = CefRequest.create();
            request.setURL("http://127.0.0.1:" + server.getLocalPort() + "/");
            Client client = new Client();
            CefURLRequest urlRequest = CefURLRequest.create(request, client);
            int[] progress = client.progress_.poll(20, TimeUnit.SECONDS);
            urlRequest.cancel();
            client.completed_.await(10, TimeUnit.SECONDS);
            done.countDown();
            assertNotNull(progress, "No progress was reported");
            return progress;
        }
    }

    // Control: the size fits into an int.
    @Test
    void totalBelow2GB() throws Exception {
        int[] progress = firstProgress(2000000000L);
        assertEquals(10, progress[0]);
        assertEquals(2000000000, progress[1]);
    }

    // The largest size that is reported unchanged, and the next one.
    @Test
    void totalAtLimit() throws Exception {
        int[] progress = firstProgress(2147483647L);
        assertEquals(10, progress[0]);
        assertEquals(2147483647, progress[1]);
        progress = firstProgress(2147483648L);
        assertEquals(5, progress[0]);
        assertEquals(1073741824, progress[1]);
    }

    // The parameters are ints, so both values are divided by the same number.
    @Test
    void totalAbove2GB() throws Exception {
        int[] progress = firstProgress(3000000000L);
        assertEquals(5, progress[0]);
        assertEquals(1500000000, progress[1]);
    }

    @Test
    void totalAbove4GB() throws Exception {
        int[] progress = firstProgress(6000000000L);
        assertEquals(2, progress[0]);
        assertEquals(1500000000, progress[1]);
    }
}
