// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.cef.browser.CefBrowser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// Test the mouse moves that a windowed browser forwards to Java listeners. The moves are passed to
// the window handler in the same way as the native mouse hook passes them.
@EnabledOnOs(OS.WINDOWS)
@ExtendWith(TestSetupExtension.class)
@Tag("windowed-input")
class WindowedMouseMoveTest {
    private static final String URL = "https://jcef.test/mouse-move.html";

    private static final class Frame extends TestFrame implements AutoCloseable {
        final CompletableFuture<Void> loaded = new CompletableFuture<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        // Screen positions of the events seen by a listener. Only used on the event thread.
        final List<Point> moves = new ArrayList<>();

        @Override
        protected void setupTest() {}

        void open() {
            addResource(URL, "<html><body></body></html>", "text/html");
            createBrowser(URL, false);
            setLocation(200, 150);
            browser_.getUIComponent().addMouseMotionListener(new MouseMotionAdapter() {
                @Override
                public void mouseMoved(MouseEvent event) {
                    moves.add(new Point(event.getXOnScreen(), event.getYOnScreen()));
                }
            });
        }

        @Override
        public void onLoadingStateChange(
                CefBrowser browser, boolean isLoading, boolean canGoBack, boolean canGoForward) {
            if (!isLoading && loaded != null) loaded.complete(null);
        }

        // Returns how often a move to |screen| reached the listener.
        int move(Point screen) throws Exception {
            SwingUtilities.invokeAndWait(moves::clear);
            client_.onMouseEvent(browser_, MouseEvent.MOUSE_MOVED, screen.x, screen.y, 0, 0);
            // Runs after the event that the handler queued.
            AtomicReference<Integer> count = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                int n = 0;
                for (Point p : moves) {
                    if (p.equals(screen)) n++;
                }
                count.set(n);
            });
            return count.get();
        }

        Point origin() throws Exception {
            AtomicReference<Point> origin = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> origin.set(getLocationOnScreen()));
            return origin.get();
        }

        @Override
        protected void cleanupTest() {
            super.cleanupTest();
            closed.complete(null);
        }

        @Override
        public void close() throws Exception {
            try {
                SwingUtilities.invokeAndWait(this::terminateTest);
                closed.get(10, TimeUnit.SECONDS);
            } finally {
                SwingUtilities.invokeAndWait(this::dispose);
            }
        }
    }

    private static Frame open() throws Exception {
        AtomicReference<Frame> created = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            Frame frame = new Frame();
            frame.open();
            created.set(frame);
        });
        created.get().loaded.get(10, TimeUnit.SECONDS);
        return created.get();
    }

    // Control.
    @Test
    void differentPositionsAreDelivered() throws Exception {
        try (Frame frame = open()) {
            assertEquals(1, frame.move(new Point(500, 400)));
            assertEquals(1, frame.move(new Point(510, 410)));
        }
    }

    @Test
    void repeatedPositionIsDeliveredOnce() throws Exception {
        try (Frame frame = open()) {
            Point point = new Point(500, 400);
            assertEquals(1, frame.move(point));
            assertEquals(0, frame.move(new Point(point)), "the cursor did not move");
        }
    }

    @Test
    void moveToOtherPositionIsNotDropped() throws Exception {
        try (Frame frame = open()) {
            Point first = new Point(500, 400);
            Point origin = frame.origin();
            assertEquals(1, frame.move(first));
            // A different position: |first| relative to the window.
            Point second = new Point(first.x - origin.x, first.y - origin.y);
            assertEquals(1, frame.move(second), "the cursor moved from " + first);
        }
    }
}
