// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefDragData;
import org.cef.callback.CefNative;
import org.cef.handler.CefRenderHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import javax.swing.SwingUtilities;

// CefDragData.getFileContents(null) must return the size of the dragged file.
@ExtendWith(TestSetupExtension.class)
class DragDataFileSizeTest {
    private static final String TEST_URL = "https://drag-data-file-size.test/";

    // A page that is one large image. The image data is a 1x1 GIF of 42 bytes.
    private static final String PAGE = "<html><body style='margin:0'>"
            + "<img style='width:300px;height:200px' src='data:image/gif;base64,"
            + "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7'></body></html>";

    @Test
    void sizeWithoutWriter() throws Exception {
        assertEquals(42, drag(PAGE)[0]);
    }

    // Control
    @Test
    void sizeWithWriter() throws Exception {
        assertEquals(42, drag(PAGE)[1]);
    }

    // Drags from an off-screen page. startDragging() is only passed to the browser, so
    // the frame puts a wrapper in place of the browser to see it.
    private static class DragFrame extends TestFrame {
        final CompletableFuture<Void> loaded_ = new CompletableFuture<>();
        final CompletableFuture<int[]> result_ = new CompletableFuture<>();

        DragFrame(String page) {
            addResource(TEST_URL, page, "text/html");
            createBrowser(TEST_URL, true /* useOSR */);
        }

        @Override
        public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
            loaded_.complete(null);
        }

        @Override
        public void onAfterCreated(CefBrowser browser) {
            super.onAfterCreated(browser);
            if (Proxy.isProxyClass(browser.getClass())) return;
            // Native code also calls getScreenInfo() on the browser object.
            Class<?>[] types = {CefBrowser.class, CefRenderHandler.class, CefNative.class};
            Object handler = wrap(types, browser.getRenderHandler(), "startDragging", args -> {
                CefDragData data = (CefDragData) args[1];
                result_.complete(new int[] {data.getFileContents(null),
                        data.getFileContents(new ByteArrayOutputStream())});
                return false;
            });
            client_.onAfterCreated(
                    (CefBrowser) wrap(types, browser, "getRenderHandler", args -> handler));
        }

        // Returns |target| with one method replaced.
        private static Object wrap(Class<?>[] types, Object target, String method,
                Function<Object[], Object> replacement) {
            return Proxy.newProxyInstance(
                    DragFrame.class.getClassLoader(), types, (proxy, called, args) -> {
                        if (called.getName().equals(method)) return replacement.apply(args);
                        try {
                            return called.invoke(target, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        }

        private void sendMouse(int id, int x) throws Exception {
            Component view = browser_.getUIComponent();
            SwingUtilities.invokeAndWait(() -> {
                view.dispatchEvent(new MouseEvent(view, id, System.currentTimeMillis(),
                        id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK, x, 50,
                        1, false, MouseEvent.BUTTON1));
            });
        }
    }

    // Drags the content of |page| and returns what startDragging() was given.
    private static int[] drag(String page) throws Exception {
        AtomicReference<DragFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new DragFrame(page)));
        try {
            frame.get().loaded_.get(10, TimeUnit.SECONDS);
            // The page can miss the first events, so repeat the gesture.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!frame.get().result_.isDone() && System.nanoTime() < deadline) {
                frame.get().sendMouse(MouseEvent.MOUSE_PRESSED, 50);
                for (int x = 55; x < 150; x += 5)
                    frame.get().sendMouse(MouseEvent.MOUSE_DRAGGED, x);
                frame.get().sendMouse(MouseEvent.MOUSE_RELEASED, 150);
            }
            return frame.get().result_.get(1, TimeUnit.SECONDS);
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }
}
