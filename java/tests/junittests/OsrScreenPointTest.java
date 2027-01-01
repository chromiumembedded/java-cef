// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import org.cef.browser.CefBrowser;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Point;
import java.awt.Robot;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// The screen position of an off-screen browser must follow its window.
@ExtendWith(TestSetupExtension.class)
class OsrScreenPointTest {
    private static final String TEST_URL = "https://osr-screen-point.test/";

    private static class PositionFrame extends TestFrame {
        final BlockingQueue<String> titles_ = new LinkedBlockingQueue<>();

        PositionFrame() {
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    titles_.add(title);
                }
            });
            addResource(TEST_URL, "<html><head><title>READY</title></head></html>", "text/html");
            createBrowser(TEST_URL, true /* useOSR */);
        }

        // Returns the rest of the first title that starts with |prefix|.
        String awaitTitle(String prefix, String message) throws InterruptedException {
            List<String> seen = new ArrayList<>();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            for (;;) {
                String title = titles_.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (title == null) break;
                if (title.startsWith(prefix)) return title.substring(prefix.length());
                seen.add(title);
            }
            return fail(message + ", titles: " + seen);
        }

        // Waits until the browser reports the position that its component has.
        void awaitScreenPoint(Point moved, String message) throws Exception {
            Point[] points = new Point[2];
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            do {
                SwingUtilities.invokeAndWait(() -> {
                    points[0] = browser_.getUIComponent().getLocationOnScreen();
                    points[1] =
                            browser_.getRenderHandler().getScreenPoint(browser_, new Point(0, 0));
                });
                if (points[0].equals(points[1]) && !points[0].equals(moved)) return;
                Thread.sleep(50);
            } while (System.nanoTime() < deadline);
            assertEquals(points[0], points[1], message);
            fail("The window did not move");
        }
    }

    @Test
    void screenPointFollowsWindow() throws Exception {
        AtomicReference<PositionFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new PositionFrame()));
        try {
            frame.get().awaitTitle("READY", "The page did not load");
            frame.get().awaitScreenPoint(null, "screen position after opening the window");
            Point old = new Point();
            SwingUtilities.invokeAndWait(() -> {
                old.setLocation(frame.get().browser_.getUIComponent().getLocationOnScreen());
                frame.get().setLocation(frame.get().getX() + 120, frame.get().getY() + 90);
            });
            frame.get().awaitScreenPoint(old, "screen position after moving the window");

            // Wait after each step, so that the window system has finished it.
            Robot robot = new Robot();
            SwingUtilities.invokeAndWait(() -> {
                old.setLocation(frame.get().browser_.getUIComponent().getLocationOnScreen());
                frame.get().setVisible(false);
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(()
                                                 -> frame.get().setLocation(frame.get().getX() - 60,
                                                         frame.get().getY() - 40));
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> frame.get().setVisible(true));
            frame.get().awaitScreenPoint(old, "screen position after moving the hidden window");
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }
}
