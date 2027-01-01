// Copyright (c) 2027 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.callback.CefBeforeDownloadCallback;
import org.cef.callback.CefCallback;
import org.cef.callback.CefDownloadItem;
import org.cef.callback.CefDownloadItemCallback;
import org.cef.callback.CefNative;
import org.cef.callback.CefQueryCallback;
import org.cef.callback.CefResourceReadCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefDownloadHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.cef.handler.CefResourceHandler;
import org.cef.handler.CefResourceHandlerAdapter;
import org.cef.misc.BoolRef;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// Two threads use one callback object at the same moment. Only the first call
// that completes the callback may use the CEF object.
@ExtendWith(TestSetupExtension.class)
class CallbackThreadsTest {
    private static final int ROUNDS = 3000;
    private static final String PAGE = "https://jcef.test/page.html";
    private static final String DATA = "https://jcef.test/data";

    private final CyclicBarrier barrier_ = new CyclicBarrier(2);
    private final ExecutorService first_ = Executors.newSingleThreadExecutor();
    private final ExecutorService second_ = Executors.newSingleThreadExecutor();
    private final CompletableFuture<String> result_ = new CompletableFuture<>();

    @AfterEach
    void stopThreads() {
        first_.shutdownNow();
        second_.shutdownNow();
    }

    private void meet() {
        try {
            barrier_.await(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            result_.completeExceptionally(e);
        }
    }

    // Both calls complete |callback|. It has no CEF object after either of them.
    private void race(Object callback, Runnable first, Runnable second) {
        race(
                ()
                        -> {
                    first.run();
                    checkCompleted(callback);
                },
                () -> {
                    second.run();
                    checkCompleted(callback);
                });
    }

    private void checkCompleted(Object callback) {
        if (nativeRef(callback) != 0)
            result_.completeExceptionally(new AssertionError("The callback is still usable"));
    }

    private void race(Runnable first, Runnable second) {
        first_.execute(() -> {
            meet();
            first.run();
        });
        second_.execute(() -> {
            meet();
            second.run();
        });
    }

    private static long nativeRef(Object callback) {
        return ((CefNative) callback).getNativeRef(null);
    }

    private class Frame extends TestFrame {
        private final CompletableFuture<Void> closed_ = new CompletableFuture<>();

        // Runs |round| ROUNDS times. It calls done() when CEF has answered.
        Frame(String round) {
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    if (title.equals("PASS")) result_.complete(title);
                }
            });
            addResource(PAGE,
                    "<html><script>(async()=>{for(let i=0;i<" + ROUNDS
                            + ";i++)await new Promise(done=>{" + round
                            + "});document.title='PASS'})()</script></html>",
                    "text/html");
        }

        @Override
        protected void cleanupTest() {
            super.cleanupTest();
            closed_.complete(null);
        }
    }

    private interface FrameFactory {
        Frame create();
    }

    private void run(FrameFactory factory) throws Exception {
        AtomicReference<Frame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            frame.set(factory.create());
            frame.get().createBrowser(PAGE);
        });
        try {
            assertEquals("PASS", result_.get(120, TimeUnit.SECONDS));
        } finally {
            SwingUtilities.invokeAndWait(frame.get()::terminateTest);
            frame.get().closed_.get(60, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(frame.get()::dispose);
        }
    }

    private interface Query {
        boolean handle(CefQueryCallback callback);
    }

    private void runQueries(boolean persistent, Query query) throws Exception {
        CefMessageRouter router = CefMessageRouter.create();
        router.addHandler(new CefMessageRouterHandlerAdapter() {
            @Override
            public boolean onQuery(CefBrowser browser, CefFrame frame, long id, String request,
                    boolean persistent, CefQueryCallback callback) {
                return query.handle(callback);
            }
        }, true);
        try {
            // A persistent query ends with its failure.
            run(() -> {
                Frame frame = new Frame("cefQuery({request:'x',persistent:" + persistent
                        + ",onSuccess:" + (persistent ? "()=>{}" : "done") + ",onFailure:done})");
                frame.client_.addMessageRouter(router);
                return frame;
            });
        } finally {
            router.dispose();
        }
    }

    @Test
    void querySucceedsAndFails() throws Exception {
        runQueries(false, callback -> {
            race(callback, () -> callback.success("yes"), () -> callback.failure(1, "no"));
            return true;
        });
    }

    @Test
    void binaryQuerySucceedsAndFails() throws Exception {
        runQueries(false, callback -> {
            race(callback,
                    ()
                            -> callback.success(ByteBuffer.wrap(new byte[] {1, 2, 3})),
                    () -> callback.failure(1, "no"));
            return true;
        });
    }

    @Test
    void persistentQueryFailsBetweenAnswers() throws Exception {
        runQueries(true, callback -> {
            race(
                    ()
                            -> {
                        for (int i = 0; i < 20; i++) callback.success("yes");
                    },
                    () -> {
                        callback.failure(1, "no");
                        checkCompleted(callback);
                    });
            return true;
        });
    }

    private void runRequests(CefResourceHandler handler) throws Exception {
        run(() -> new Frame("fetch('" + DATA + "').then(r=>r.text()).then(done,done)") {
            @Override
            public CefResourceHandler getResourceHandler(
                    CefBrowser browser, CefFrame frame, CefRequest request) {
                if (request.getURL().equals(DATA)) return handler;
                return super.getResourceHandler(browser, frame, request);
            }
        });
    }

    @Test
    void requestIsContinuedAndCanceled() throws Exception {
        runRequests(new CefResourceHandlerAdapter() {
            @Override
            public boolean processRequest(CefRequest request, CefCallback callback) {
                race(callback, callback::Continue, callback::cancel);
                return true;
            }
        });
    }

    // Native code takes the callback back when the handler returns false.
    @Test
    void requestIsRefusedAndContinued() throws Exception {
        runRequests(new CefResourceHandlerAdapter() {
            @Override
            public boolean processRequest(CefRequest request, CefCallback callback) {
                first_.execute(() -> {
                    meet();
                    callback.Continue();
                    checkCompleted(callback);
                });
                meet();
                return false;
            }
        });
    }

    @Test
    void readIsContinuedTwice() throws Exception {
        runRequests(new CefResourceHandlerAdapter() {
            private volatile boolean sent_;

            @Override
            public boolean open(CefRequest request, BoolRef handleRequest, CefCallback callback) {
                sent_ = false;
                handleRequest.set(true);
                return true;
            }

            @Override
            public void getResponseHeaders(
                    CefResponse response, IntRef responseLength, StringRef redirectUrl) {
                response.setStatus(200);
                responseLength.set(4);
            }

            @Override
            public boolean read(byte[] dataOut, int bytesToRead, IntRef bytesRead,
                    CefResourceReadCallback callback) {
                bytesRead.set(0);
                if (sent_) return false; // The response is complete.
                sent_ = true;
                race(callback, () -> callback.Continue(4), () -> callback.Continue(4));
                return true;
            }
        });
    }

    // pause() and resume() keep the callback usable, cancel() completes it.
    @Test
    void downloadIsPausedRepeatedlyAndCanceled(@TempDir File directory) throws Exception {
        run(() -> {
            Frame frame = new Frame("") {
                @Override
                public CefResourceHandler getResourceHandler(
                        CefBrowser browser, CefFrame frame, CefRequest request) {
                    if (request.getURL().equals(PAGE)) return new UnfinishedDownload();
                    return super.getResourceHandler(browser, frame, request);
                }
            };
            frame.client_.addDownloadHandler(new CefDownloadHandlerAdapter() {
                private boolean canceled_ = false;

                @Override
                public boolean onBeforeDownload(CefBrowser browser, CefDownloadItem item,
                        String name, CefBeforeDownloadCallback callback) {
                    callback.Continue(new File(directory, "download.bin").getPath(), false);
                    return true;
                }

                @Override
                public void onDownloadUpdated(CefBrowser browser, CefDownloadItem item,
                        CefDownloadItemCallback callback) {
                    if (item.isCanceled()) {
                        result_.complete("PASS");
                    } else if (!canceled_ && !item.getFullPath().isEmpty()) {
                        canceled_ = true;
                        try {
                            for (int i = 0; i < 3; i++) {
                                callback.pause();
                                callback.resume();
                                assertNotEquals(0, nativeRef(callback));
                            }
                            callback.cancel();
                            assertEquals(0, nativeRef(callback));
                            callback.pause();
                            callback.resume();
                            callback.cancel();
                        } catch (Throwable e) {
                            result_.completeExceptionally(e);
                        }
                    }
                }
            });
            return frame;
        });
    }

    // Sends some data and then waits until the download is canceled.
    private static class UnfinishedDownload extends CefResourceHandlerAdapter {
        private boolean sent_ = false;
        // A lost callback is canceled when it is finalized, which ends the download.
        private CefCallback pending_ = null;

        @Override
        public boolean processRequest(CefRequest request, CefCallback callback) {
            callback.Continue();
            return true;
        }

        @Override
        public void getResponseHeaders(
                CefResponse response, IntRef responseLength, StringRef redirectUrl) {
            response.setStatus(200);
            response.setMimeType("application/octet-stream");
            response.setHeaderMap(
                    new HashMap<>(Collections.singletonMap("Content-Disposition", "attachment")));
            responseLength.set(1000);
        }

        @Override
        public boolean readResponse(
                byte[] dataOut, int bytesToRead, IntRef bytesRead, CefCallback callback) {
            pending_ = callback;
            bytesRead.set(sent_ ? 0 : 10);
            sent_ = true;
            return true;
        }
    }
}
