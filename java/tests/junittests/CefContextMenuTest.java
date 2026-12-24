// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefContextMenuParams;
import org.cef.callback.CefMenuModel;
import org.cef.handler.CefContextMenuHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

// Test CefMenuModel from a right-click in an OSR browser.
@ExtendWith(TestSetupExtension.class)
class CefContextMenuTest {
    private static final String URL = "https://contextmenu.test/page.html";
    private static final int X = 50;
    private static final int Y = 40;

    private static final class ContextMenuFrame extends TestFrame {
        final CompletableFuture<Void> loaded = new CompletableFuture<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        private volatile CompletableFuture<Void> menuChecked_ =
                CompletableFuture.completedFuture(null);
        private volatile Consumer<CefMenuModel> check_;
        private Timer clickTimer_;

        ContextMenuFrame() {
            setAutoRequestFocus(false);
            setFocusableWindowState(false);
            client_.addContextMenuHandler(new CefContextMenuHandlerAdapter() {
                @Override
                public void onBeforeContextMenu(CefBrowser browser, CefFrame frame,
                        CefContextMenuParams params, CefMenuModel model) {
                    CompletableFuture<Void> menuChecked = menuChecked_;
                    try {
                        if (menuChecked.isDone()) return;
                        check_.accept(model);
                        menuChecked.complete(null);
                    } catch (Throwable failure) {
                        menuChecked.completeExceptionally(failure);
                    } finally {
                        // An empty model suppresses the native menu.
                        model.clear();
                    }
                }
            });
            // An empty page so the click target is always the page itself.
            addResource(URL,
                    "<html><head><style>html,body{margin:0;height:100%}</style></head>"
                            + "<body></body></html>",
                    "text/html");
            createBrowser(URL, true /* useOSR */);
        }

        @Override
        public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
            if (frame.isMain()) loaded.complete(null);
        }

        // Right-click until the next menu is reported, then run |check| on its model.
        void checkNextMenu(Consumer<CefMenuModel> check) throws Exception {
            CompletableFuture<Void> menuChecked = new CompletableFuture<>();
            check_ = check;
            menuChecked_ = menuChecked;
            SwingUtilities.invokeAndWait(() -> {
                clickTimer_ = new Timer(100, event -> {
                    if (menuChecked.isDone()) {
                        ((Timer) event.getSource()).stop();
                    } else {
                        browser_.setFocus(true);
                        rightClick();
                    }
                });
                clickTimer_.setInitialDelay(0);
                clickTimer_.start();
            });
            try {
                menuChecked.get(10, TimeUnit.SECONDS);
                // The callback runs on the EDT. Wait until it has returned.
                SwingUtilities.invokeAndWait(() -> {});
            } catch (ExecutionException e) {
                // Report assertion failures from the menu callback directly.
                if (e.getCause() instanceof Error) throw(Error) e.getCause();
                throw e;
            }
        }

        private void rightClick() {
            Component component = browser_.getUIComponent();
            long when = System.currentTimeMillis();
            MouseEvent pressed = new MouseEvent(component, MouseEvent.MOUSE_PRESSED, when,
                    InputEvent.BUTTON3_DOWN_MASK, X, Y, 1, true, MouseEvent.BUTTON3);
            MouseEvent released = new MouseEvent(component, MouseEvent.MOUSE_RELEASED, when, 0, X,
                    Y, 1, true, MouseEvent.BUTTON3);
            for (MouseListener listener : component.getMouseListeners()) {
                listener.mousePressed(pressed);
                listener.mouseReleased(released);
            }
        }

        @Override
        protected void cleanupTest() {
            super.cleanupTest();
            closed.complete(null);
        }

        void closeAndWait() throws Exception {
            SwingUtilities.invokeAndWait(() -> {
                if (clickTimer_ != null) clickTimer_.stop();
                terminateTest();
            });
            closed.get(10, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(this::dispose);
        }
    }

    private interface FrameTest {
        void run(ContextMenuFrame frame) throws Exception;
    }

    private static void withLoadedFrame(FrameTest test) throws Exception {
        AtomicReference<ContextMenuFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new ContextMenuFrame()));
        try {
            frame.get().loaded.get(10, TimeUnit.SECONDS);
            test.run(frame.get());
        } finally {
            if (frame.get() != null) frame.get().closeAndWait();
        }
    }

    @Test
    void submenusAreInvalidAfterCallback() throws Exception {
        List<CefMenuModel> submenus = new ArrayList<>();
        withLoadedFrame(frame -> {
            frame.checkNextMenu(model -> {
                assertTrue(model.clear());
                CefMenuModel added = model.addSubMenu(1, "Added");
                CefMenuModel inserted = model.insertSubMenuAt(0, 2, "Inserted");
                assertTrue(added.addItem(3, "Three"));
                assertTrue(inserted.addItem(4, "Four"));
                submenus.addAll(
                        Arrays.asList(added, inserted, model.getSubMenu(1), model.getSubMenuAt(0)));
                for (CefMenuModel submenu : submenus) assertEquals(1, submenu.getCount());
            });

            // Like the menu itself, submenus are only valid during their callback,
            // whether used from another thread or from a later callback.
            for (CefMenuModel submenu : submenus) {
                assertEquals(0, submenu.getCount());
                assertFalse(submenu.addItem(5, "Five"));
            }
            frame.checkNextMenu(model -> {
                for (CefMenuModel submenu : submenus) {
                    assertEquals(0, submenu.getCount());
                    assertFalse(submenu.addItem(6, "Six"));
                }
            });
        });
    }
}
