// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.cef.browser.CefBrowser;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.event.MouseEvent;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// A mouse press or release must reach the page with any click count that AWT
// reports. CEF accepts 1 to 3: a Debug build aborts on others, and with it the test
// run.
@ExtendWith(TestSetupExtension.class)
class MouseClickCountTest {
    private static final String TEST_URL = "https://click-count.test/";

    private static class ClickFrame extends TestFrame {
        final BlockingQueue<String> titles_ = new LinkedBlockingQueue<>();

        ClickFrame() {
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    titles_.add(title);
                }
            });
            addResource(TEST_URL,
                    "<html><head><title>READY</title></head><body style='height:500px'><script>"
                            + "let n=0;onmousemove=()=>document.title='MOVE';"
                            + "onmousedown=e=>document.title='DOWN'+(++n)+':'+e.detail;"
                            + "onmouseup=e=>document.title='UP'+(++n)+':'+e.detail"
                            + "</script></body></html>",
                    "text/html");
            createBrowser(TEST_URL, true /* useOSR */);
        }

        void awaitTitle(String expected) throws InterruptedException {
            List<String> seen = new ArrayList<>();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            for (;;) {
                String title = titles_.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (expected.equals(title)) return;
                if (title == null) break;
                seen.add(title);
            }
            fail("The page did not report " + expected + ", titles: " + seen);
        }

        // Calls sendMouseEvent(), which the mouse listener of the browser component calls.
        // It is not visible here.
        void send(int id, int clickCount) throws Exception {
            MouseEvent event = new MouseEvent(browser_.getUIComponent(), id,
                    System.currentTimeMillis(), 0, 100, 100, clickCount, false,
                    id == MouseEvent.MOUSE_MOVED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1);
            for (Class<?> c = browser_.getClass(); c != null; c = c.getSuperclass()) {
                for (Method method : c.getDeclaredMethods()) {
                    if (method.getName().equals("sendMouseEvent")) {
                        method.setAccessible(true);
                        method.invoke(browser_, event);
                        return;
                    }
                }
            }
            fail("No sendMouseEvent()");
        }

        // Input is ignored until the page has been drawn.
        void awaitInput() throws Exception {
            awaitTitle("READY");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (!titles_.contains("MOVE")) {
                assertTrue(System.nanoTime() < deadline, "The page did not get the mouse");
                send(MouseEvent.MOUSE_MOVED, 0);
                Thread.sleep(50);
            }
        }

        void click(int pressCount, int releaseCount, String down, String up) throws Exception {
            send(MouseEvent.MOUSE_PRESSED, pressCount);
            awaitTitle(down);
            send(MouseEvent.MOUSE_RELEASED, releaseCount);
            awaitTitle(up);
        }
    }

    @Test
    void clickCountOutsideOneToThreeReachesThePage() throws Exception {
        AtomicReference<ClickFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new ClickFrame()));
        try {
            frame.get().awaitInput();
            frame.get().click(0, 0, "DOWN1:1", "UP2:1");
            // AWT on X11 releases with click count 0 after the mouse was dragged.
            frame.get().click(1, 0, "DOWN3:1", "UP4:1");
            // A triple click keeps its count.
            frame.get().click(3, 3, "DOWN5:3", "UP6:3");
            // AWT goes on counting after a triple click.
            frame.get().click(4, 4, "DOWN7:3", "UP8:3");
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }
}
