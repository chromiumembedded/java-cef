// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.callback.CefBeforeDownloadCallback;
import org.cef.callback.CefDownloadItem;
import org.cef.callback.CefDownloadItemCallback;
import org.cef.handler.CefDownloadHandlerAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.File;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

@ExtendWith(TestSetupExtension.class)
class DownloadHandlerTest {
    private File downloaded_;

    @AfterEach
    void deleteDownload() {
        if (downloaded_ != null) downloaded_.delete();
    }

    // Returning true from onBeforeDownload without calling Continue() leaves the
    // download waiting for the application. Dropping the callback must not
    // start the download later, when the garbage collector finalizes it.
    @Test
    void droppedBeforeDownloadCallbackDoesNotContinueDownload() throws Exception {
        String name = "jcef-dropped-" + System.nanoTime() + ".bin";
        String url = "https://download.test/" + name;
        CountDownLatch before = new CountDownLatch(1);
        CountDownLatch complete = new CountDownLatch(1);
        CountDownLatch canceled = new CountDownLatch(1);
        AtomicReference<String> fullPath = new AtomicReference<>();

        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                HashMap<String, String> headers = new HashMap<>();
                headers.put("Content-Disposition", "attachment; filename=\"" + name + "\"");
                addResource(url, "download bytes", "application/octet-stream", headers);
                client_.addDownloadHandler(new CefDownloadHandlerAdapter() {
                    @Override
                    public boolean onBeforeDownload(CefBrowser browser, CefDownloadItem item,
                            String suggestedName, CefBeforeDownloadCallback callback) {
                        before.countDown();
                        return true;
                    }

                    @Override
                    public void onDownloadUpdated(CefBrowser browser, CefDownloadItem item,
                            CefDownloadItemCallback callback) {
                        if (item.isComplete()) {
                            fullPath.set(item.getFullPath());
                            complete.countDown();
                        }
                        if (item.isCanceled()) canceled.countDown();
                    }
                });
                createBrowser(url, true /* useOSR */);
            }
        };

        try {
            assertTrue(before.await(10, TimeUnit.SECONDS), "onBeforeDownload was not called");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (complete.getCount() > 0 && System.nanoTime() < deadline) {
                System.gc();
                System.runFinalization();
                if (canceled.await(100, TimeUnit.MILLISECONDS)) break;
            }
            if (fullPath.get() != null) downloaded_ = new File(fullPath.get());
            assertEquals(1, complete.getCount(),
                    "download continued without Continue() into " + fullPath.get());
            assertEquals(0, canceled.getCount(), "The download was not canceled");
        } finally {
            frame.terminateTest();
            frame.awaitCompletion();
        }
    }

    @Test
    void forwardsWithoutJavaBrowser() throws Exception {
        SwingUtilities.invokeAndWait(() -> checkDispatch(null));
    }

    @Test
    void preservesJavaBrowser() throws Exception {
        CefBrowser browser = (CefBrowser) Proxy.newProxyInstance(CefBrowser.class.getClassLoader(),
                new Class<?>[] {CefBrowser.class}, (proxy, method, args) -> {
                    throw new AssertionError("Unexpected browser call: " + method.getName());
                });
        SwingUtilities.invokeAndWait(() -> checkDispatch(browser));
    }

    private void checkDispatch(CefBrowser browser) {
        CefClient client = CefApp.getInstance().createClient();
        List<String> calls = new ArrayList<>();
        AtomicBoolean handled = new AtomicBoolean(true);
        CefDownloadItem item =
                (CefDownloadItem) Proxy.newProxyInstance(CefDownloadItem.class.getClassLoader(),
                        new Class<?>[] {CefDownloadItem.class}, (proxy, method, args) -> {
                            if (method.getName().equals("getId")) return 42;
                            throw new AssertionError("Unexpected item call: " + method.getName());
                        });
        CefBeforeDownloadCallback before = (path, dialog) -> {
            assertEquals("download.bin", path);
            assertFalse(dialog);
            calls.add("continue");
        };
        CefDownloadItemCallback update = new CefDownloadItemCallback() {
            @Override
            public void cancel() {
                calls.add("cancel");
            }
            @Override
            public void pause() {
                calls.add("pause");
            }
            @Override
            public void resume() {
                calls.add("resume");
            }
        };
        try {
            assertFalse(client.onBeforeDownload(browser, item, "download.bin", before));
            client.onDownloadUpdated(browser, item, update);
            assertTrue(calls.isEmpty());
            client.addDownloadHandler(new CefDownloadHandlerAdapter() {
                @Override
                public boolean onBeforeDownload(CefBrowser actual, CefDownloadItem download,
                        String name, CefBeforeDownloadCallback callback) {
                    assertSame(browser, actual);
                    assertSame(item, download);
                    assertEquals(42, download.getId());
                    assertEquals("download.bin", name);
                    assertSame(before, callback);
                    calls.add("before");
                    if (handled.get()) callback.Continue(name, false);
                    return handled.get();
                }
                @Override
                public void onDownloadUpdated(CefBrowser actual, CefDownloadItem download,
                        CefDownloadItemCallback callback) {
                    assertSame(browser, actual);
                    assertSame(item, download);
                    assertEquals(42, download.getId());
                    assertSame(update, callback);
                    calls.add("update");
                    callback.pause();
                    callback.resume();
                    callback.cancel();
                }
            });
            assertTrue(client.onBeforeDownload(browser, item, "download.bin", before));
            handled.set(false);
            assertFalse(client.onBeforeDownload(browser, item, "download.bin", before));
            client.onDownloadUpdated(browser, item, update);
            List<String> expected = Arrays.asList(
                    "before", "continue", "before", "update", "pause", "resume", "cancel");
            assertEquals(expected, calls);
            client.removeDownloadHandler();
            assertFalse(client.onBeforeDownload(browser, item, "download.bin", before));
            client.onDownloadUpdated(browser, item, update);
            assertEquals(expected, calls);
        } finally {
            client.dispose();
        }
    }
}
