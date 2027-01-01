// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefBeforeDownloadCallback;
import org.cef.callback.CefDownloadItem;
import org.cef.callback.CefDownloadItemCallback;
import org.cef.handler.CefDownloadHandlerAdapter;
import org.cef.handler.CefResourceRequestHandler;
import org.cef.misc.BoolRef;
import org.cef.network.CefRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// An application must be able to tell a download that failed from one that it canceled.
@ExtendWith(TestSetupExtension.class)
class InterruptedDownloadTest {
    private static final int SENT = 64 * 1024;

    // The state of a download in the first update after it ended.
    private static class EndState {
        boolean complete;
        boolean canceled;
        boolean interrupted;
        long total;
    }

    // Declares more data than it sends. Resets the connection when |received|
    // is released, so that the browser has seen the first part by then.
    private static void serve(ServerSocket server, CountDownLatch received) {
        while (true) {
            try (Socket socket = server.accept()) {
                byte[] request = new byte[8192];
                if (socket.getInputStream().read(request) <= 0) continue;
                String headers = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n"
                        + "Content-Disposition: attachment; filename=\"part.bin\"\r\n"
                        + "Content-Length: " + (4 * SENT) + "\r\n\r\n";
                socket.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().write(new byte[SENT]);
                socket.getOutputStream().flush();
                received.await(20, TimeUnit.SECONDS);
                socket.setSoLinger(true, 0);
            } catch (IOException e) {
                if (server.isClosed()) return;
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static EndState download(boolean cancel) throws Exception {
        CompletableFuture<EndState> end = new CompletableFuture<>();
        CountDownLatch received = new CountDownLatch(1);
        Path dir = Files.createTempDirectory("jcef");
        File target = dir.resolve("part.bin").toFile();
        try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            Thread thread = new Thread(() -> serve(server, received));
            thread.setDaemon(true);
            thread.start();
            String url = "http://127.0.0.1:" + server.getLocalPort() + "/part.bin";

            TestFrame frame = new TestFrame() {
                @Override
                protected void setupTest() {
                    client_.addDownloadHandler(new CefDownloadHandlerAdapter() {
                        @Override
                        public boolean onBeforeDownload(CefBrowser browser, CefDownloadItem item,
                                String suggestedName, CefBeforeDownloadCallback callback) {
                            callback.Continue(target.getPath(), false);
                            return true;
                        }

                        @Override
                        public void onDownloadUpdated(CefBrowser browser, CefDownloadItem item,
                                CefDownloadItemCallback callback) {
                            if (item.isInProgress()) {
                                if (item.getReceivedBytes() < SENT) return;
                                if (cancel) callback.cancel();
                                received.countDown();
                                return;
                            }
                            EndState state = new EndState();
                            state.complete = item.isComplete();
                            state.canceled = item.isCanceled();
                            state.interrupted = item.isInterrupted();
                            state.total = item.getTotalBytes();
                            end.complete(state);
                        }
                    });
                    createBrowser(url, true /* useOSR */);
                }

                @Override
                public CefResourceRequestHandler getResourceRequestHandler(CefBrowser browser,
                        CefFrame frame, CefRequest request, boolean isNavigation,
                        boolean isDownload, String requestInitiator,
                        BoolRef disableDefaultHandling) {
                    // Use the server above.
                    return null;
                }
            };
            try {
                return end.get(20, TimeUnit.SECONDS);
            } finally {
                frame.terminateTest();
                frame.awaitCompletion();
            }
        } finally {
            File[] files = dir.toFile().listFiles();
            if (files != null)
                for (File file : files) file.delete();
            dir.toFile().delete();
        }
    }

    // The application cancels the same download.
    @Test
    void canceledDownloadIsCanceled() throws Exception {
        EndState state = download(true);
        assertFalse(state.complete);
        assertTrue(state.canceled);
        assertFalse(state.interrupted);
    }

    @Test
    void interruptedDownloadIsInterrupted() throws Exception {
        EndState state = download(false);
        assertFalse(state.complete, "The download is complete");
        assertEquals(4 * SENT, state.total);
        assertTrue(state.interrupted, "The connection was reset during the download");
        assertFalse(state.canceled);
    }
}
