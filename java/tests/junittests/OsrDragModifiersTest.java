// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import org.cef.OS;
import org.cef.browser.CefBrowser;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Component;
import java.awt.Point;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

// A page in an off-screen browser must see Ctrl and Shift while something is dragged
// over it if AWT's action shows that they are held, which it does only on Windows. It
// must never see a key that may not be held.
@ExtendWith(TestSetupExtension.class)
class OsrDragModifiersTest {
    private static final String TEST_URL = "https://osr-drag-modifiers.test/";
    private static final Point LOCATION = new Point(100, 100);

    private static class DragFrame extends TestFrame {
        final BlockingQueue<String> titles_ = new LinkedBlockingQueue<>();

        DragFrame() {
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    titles_.add(title);
                }
            });
            addResource(TEST_URL,
                    "<html><head><title>READY</title></head><body style='height:500px'><script>"
                            + "const keys=e=>'ctrl='+e.ctrlKey+' shift='+e.shiftKey;"
                            + "ondragover=e=>document.title='DRAG:'+keys(e);"
                            + "onmousemove=e=>document.title='MOVE:'+keys(e);"
                            + "</script></body></html>",
                    "text/html");
            createBrowser(TEST_URL, true /* useOSR */);
        }

        // Returns the rest of the first title that starts with |prefix|.
        String awaitTitle(String prefix, String message) throws InterruptedException {
            List<String> seen = new ArrayList<>();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            for (;;) {
                String title = titles_.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (title == null) break;
                if (title.startsWith(prefix)) return title.substring(prefix.length());
                seen.add(title);
            }
            return fail(message + ", titles: " + seen);
        }

        // Input is ignored until the page has been drawn.
        String awaitMouseMove(int modifiers) throws InterruptedException {
            Component component = browser_.getUIComponent();
            Timer timer = new Timer(100, event -> {
                MouseEvent moved = new MouseEvent(component, MouseEvent.MOUSE_MOVED,
                        System.currentTimeMillis(), modifiers, LOCATION.x, LOCATION.y, 0, false);
                for (MouseMotionListener listener : component.getMouseMotionListeners())
                    listener.mouseMoved(moved);
            });
            timer.start();
            try {
                return awaitTitle("MOVE:", "The page did not see the mouse");
            } finally {
                timer.stop();
            }
        }
    }

    private static class DragEvent extends DropTargetDragEvent {
        DragEvent(DropTarget target, int action, int sourceActions) {
            super(target.getDropTargetContext(), LOCATION, action, sourceActions);
        }

        @Override
        public Transferable getTransferable() {
            return new StringSelection("dragged text");
        }
    }

    private static final int ALL_ACTIONS =
            DnDConstants.ACTION_COPY_OR_MOVE | DnDConstants.ACTION_LINK;

    private String drag(int action, int sourceActions) throws Exception {
        AtomicReference<DragFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new DragFrame()));
        try {
            frame.get().awaitTitle("READY", "The page did not load");
            frame.get().awaitMouseMove(0);
            DropTarget target = frame.get().browser_.getUIComponent().getDropTarget();
            SwingUtilities.invokeAndWait(() -> {
                target.dragEnter(new DragEvent(target, action, sourceActions));
                target.dragOver(new DragEvent(target, action, sourceActions));
            });
            return frame.get().awaitTitle("DRAG:", "The page did not see the drag");
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }

    // On X11, GTK sends the same event for a drag without a key as Java does for Ctrl.
    @Test
    void ctrlIsSeenInCopyOnlyWhereItIsCertain() throws Exception {
        assertEquals(OS.isWindows() ? "ctrl=true shift=false" : "ctrl=false shift=false",
                drag(DnDConstants.ACTION_COPY, ALL_ACTIONS));
    }

    @Test
    void ctrlAndShiftAreSeenInLinkOnlyWhereTheyAreCertain() throws Exception {
        assertEquals(OS.isWindows() ? "ctrl=true shift=true" : "ctrl=false shift=false",
                drag(DnDConstants.ACTION_LINK, ALL_ACTIONS));
    }

    // Everywhere, these actions are also selected when no key is held: a move if the
    // source can move, and the only action of a source that has one, as a drag out of
    // this browser has.
    @Test
    void noKeyIsSeenInMove() throws Exception {
        assertEquals("ctrl=false shift=false", drag(DnDConstants.ACTION_MOVE, ALL_ACTIONS));
    }

    @Test
    void noKeyIsSeenInCopyFromSourceThatOnlyCopies() throws Exception {
        assertEquals(
                "ctrl=false shift=false", drag(DnDConstants.ACTION_COPY, DnDConstants.ACTION_COPY));
    }

    @Test
    void noKeyIsSeenInLinkFromSourceThatOnlyLinks() throws Exception {
        assertEquals(
                "ctrl=false shift=false", drag(DnDConstants.ACTION_LINK, DnDConstants.ACTION_LINK));
    }

    @Test
    @EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void ctrlIsReleasedWhenActionChangesToMove() throws Exception {
        AtomicReference<DragFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new DragFrame()));
        try {
            frame.get().awaitTitle("READY", "The page did not load");
            frame.get().awaitMouseMove(0);
            DropTarget target = frame.get().browser_.getUIComponent().getDropTarget();
            SwingUtilities.invokeAndWait(() -> {
                target.dragEnter(new DragEvent(target, DnDConstants.ACTION_COPY, ALL_ACTIONS));
                target.dragOver(new DragEvent(target, DnDConstants.ACTION_COPY, ALL_ACTIONS));
            });
            assertEquals("ctrl=true shift=false",
                    frame.get().awaitTitle("DRAG:", "The page did not see the drag"));
            SwingUtilities.invokeAndWait(() -> {
                DragEvent move = new DragEvent(target, DnDConstants.ACTION_MOVE, ALL_ACTIONS);
                target.dropActionChanged(move);
                target.dragOver(move);
            });
            assertEquals("ctrl=false shift=false",
                    frame.get().awaitTitle("DRAG:", "The page did not see the change"));
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }

    // Control: a normal mouse move reports the keys.
    @Test
    void ctrlAndShiftAreSeenInMouseMove() throws Exception {
        AtomicReference<DragFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new DragFrame()));
        try {
            frame.get().awaitTitle("READY", "The page did not load");
            assertEquals("ctrl=true shift=true",
                    frame.get().awaitMouseMove(
                            InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }
}
