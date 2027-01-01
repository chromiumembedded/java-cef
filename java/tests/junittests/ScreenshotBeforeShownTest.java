// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jogamp.opengl.GLAutoDrawable;
import com.jogamp.opengl.GLEventListener;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Component;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

// An off-screen browser without a screenshot to give returns a future that has
// failed with an IllegalStateException.
@ExtendWith(TestSetupExtension.class)
class ScreenshotBeforeShownTest {
    private final CountDownLatch created_ = new CountDownLatch(1);
    private final CountDownLatch closed_ = new CountDownLatch(1);
    private final CountDownLatch hasContext_ = new CountDownLatch(1);
    private JFrame window_;

    @Test
    void neverShownBrowser() throws Exception {
        CefClient client = CefApp.getInstance().createClient();
        CefBrowser browser = client.createBrowser("about:blank", true /* OSR */, false, null);
        try {
            assertFails(browser);
        } finally {
            client.dispose();
        }
    }

    @Test
    void closedBrowser() throws Exception {
        CefClient client = createClient();
        CefBrowser browser = show(client);
        try {
            browser.setCloseAllowed();
            browser.close(true);
            assertTrue(closed_.await(60, TimeUnit.SECONDS), "Browser did not close");
            waitUntilClosed(browser);
            assertFails(browser);
        } finally {
            dispose(client, browser);
        }
    }

    @Test
    void browserRemovedFromWindow() throws Exception {
        CefClient client = createClient();
        CefBrowser browser = show(client);
        try {
            SwingUtilities.invokeAndWait(() -> window_.remove(browser.getUIComponent()));
            assertFails(browser);
        } finally {
            dispose(client, browser);
        }
    }

    @Test
    void browserInHiddenWindow() throws Exception {
        CefClient client = createClient();
        CefBrowser browser = show(client);
        try {
            SwingUtilities.invokeAndWait(() -> window_.setVisible(false));
            assertFails(browser);
            // The event thread does not wait for a paint, so it still gets the image.
            AtomicReference<CompletableFuture<BufferedImage>> future = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> future.set(browser.createScreenshot(false)));
            assertNotNull(future.get().get(60, TimeUnit.SECONDS));
        } finally {
            dispose(client, browser);
        }
    }

    private static void assertFails(CefBrowser browser) {
        CompletableFuture<BufferedImage> future = browser.createScreenshot(false);
        ExecutionException failure =
                assertThrows(ExecutionException.class, () -> future.get(60, TimeUnit.SECONDS));
        assertTrue(failure.getCause() instanceof IllegalStateException, failure.toString());
    }

    private CefClient createClient() {
        CefClient client = CefApp.getInstance().createClient();
        client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
            @Override
            public void onAfterCreated(CefBrowser browser) {
                created_.countDown();
            }

            @Override
            public void onBeforeClose(CefBrowser browser) {
                closed_.countDown();
            }
        });
        return client;
    }

    // Returns a browser that is created and has an OpenGL context in a window.
    private CefBrowser show(CefClient client) throws Exception {
        CefBrowser browser = client.createBrowser("about:blank", true /* OSR */, false, null);
        SwingUtilities.invokeAndWait(() -> {
            Component component = browser.getUIComponent();
            ((GLAutoDrawable) component).addGLEventListener(new GLEventListener() {
                @Override
                public void init(GLAutoDrawable drawable) {}

                @Override
                public void display(GLAutoDrawable drawable) {
                    hasContext_.countDown();
                }

                @Override
                public void reshape(GLAutoDrawable drawable, int x, int y, int w, int h) {}

                @Override
                public void dispose(GLAutoDrawable drawable) {}
            });
            window_ = new JFrame();
            window_.add(component);
            window_.setSize(400, 300);
            window_.setVisible(true);
        });
        assertTrue(hasContext_.await(60, TimeUnit.SECONDS), "No OpenGL context");
        assertTrue(created_.await(60, TimeUnit.SECONDS), "Browser was not created");
        return browser;
    }

    // onBeforeClose() of the handler runs before the browser marks itself closed.
    private static void waitUntilClosed(CefBrowser browser) throws Exception {
        Class<?> type = browser.getClass();
        while (!type.getSimpleName().equals("CefBrowser_N")) type = type.getSuperclass();
        Method isClosed = type.getDeclaredMethod("isClosed");
        isClosed.setAccessible(true);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!(Boolean) isClosed.invoke(browser)) {
            assertTrue(System.nanoTime() < deadline, "Browser is not marked closed");
            Thread.sleep(10);
        }
    }

    private void dispose(CefClient client, CefBrowser browser) throws Exception {
        browser.setCloseAllowed();
        client.dispose();
        assertTrue(closed_.await(60, TimeUnit.SECONDS), "Browser did not close");
        SwingUtilities.invokeAndWait(() -> window_.dispose());
    }
}
