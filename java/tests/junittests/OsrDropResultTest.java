// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefCallback;
import org.cef.callback.CefDragData;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefResourceHandler;
import org.cef.network.CefRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Component;
import java.awt.Point;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionListener;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

// Tests what an off-screen browser reports to the source of a drag that is
// dropped on it. A source deletes its data if a move is reported.
@ExtendWith(TestSetupExtension.class)
class OsrDropResultTest {
    private static final String TEST_URL = "https://osr-drop.test/test.html";
    private static final String BLOCK_URL = "https://osr-drop.test/block";
    private static final int TIMEOUT_SECONDS = 60;
    private static final int COPY = DnDConstants.ACTION_COPY;
    private static final int LINK = DnDConstants.ACTION_LINK;
    private static final int MOVE = DnDConstants.ACTION_MOVE;
    private static final int REJECTED = DnDConstants.ACTION_NONE;

    // Positions in the page. The pages below accept drops on the left only.
    private static final Point LEFT = new Point(100, 100);
    private static final Point RIGHT = new Point(500, 100);

    private static final String ONDROP =
            "ondrop=e=>{e.preventDefault();document.title=e.dataTransfer.getData('text')};";
    private static final String ACCEPT_MOVE = "<script>ondragover=e=>{if(e.clientX<300){"
            + "e.preventDefault();e.dataTransfer.dropEffect='move'}document.title='OVER'};" + ONDROP
            + "</script>";
    // Accepts whatever action the user selected.
    private static final String ACCEPT_ANY = "<script>ondragover=e=>{if(e.clientX<300)"
            + "e.preventDefault();document.title='OVER'};" + ONDROP + "</script>";
    private static final String TEXT_FIELD = "<textarea style='width:300px;height:300px' "
            + "oninput='document.title=value'></textarea>"
            + "<script>ondragover=()=>document.title='OVER'</script>";

    private static class DragEvent extends DropTargetDragEvent {
        DragEvent(DropTarget target, Point location, int action) {
            super(target.getDropTargetContext(), location, action, COPY | LINK | MOVE);
        }

        @Override
        public Transferable getTransferable() {
            return new StringSelection("dragged text");
        }
    }

    // Records what the drag source would be told.
    private static class DropEvent extends DropTargetDropEvent {
        private int acceptedAction_ = REJECTED;
        int result_ = REJECTED;

        DropEvent(DropTarget target, Point location, int action) {
            super(target.getDropTargetContext(), location, action, COPY | LINK | MOVE);
        }

        @Override
        public void acceptDrop(int dropAction) {
            acceptedAction_ = dropAction;
        }

        @Override
        public void rejectDrop() {}

        @Override
        public void dropComplete(boolean success) {
            if (success) result_ = acceptedAction_;
        }
    }

    private static class DropFrame extends TestFrame {
        private final BlockingQueue<String> titles_ = new LinkedBlockingQueue<>();
        private final BlockingQueue<CefCallback> blocked_ = new LinkedBlockingQueue<>();
        private int syncCount_ = 0;

        DropFrame(String body) {
            addResource(TEST_URL,
                    "<html><head><title>READY</title><script>onmousemove=()=>{onmousemove=null;"
                            + "document.title='INPUT'}</script></head>"
                            + "<body style='margin:0;height:500px'>" + body + "</body></html>",
                    "text/html");
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    titles_.add(title);
                }
            });
            createBrowser(TEST_URL, true /* useOSR */);
        }

        @Override
        public CefResourceHandler getResourceHandler(
                CefBrowser browser, CefFrame frame, CefRequest request) {
            if (!request.getURL().equals(BLOCK_URL)) {
                return super.getResourceHandler(browser, frame, request);
            }
            return new TestResourceHandler("", "text/plain", null) {
                @Override
                public boolean processRequest(CefRequest request, CefCallback callback) {
                    blocked_.add(callback);
                    return true;
                }
            };
        }

        void awaitTitle(String expected) throws InterruptedException {
            String last = null;
            for (;;) {
                String title = titles_.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (title == null) break;
                last = title;
                if (title.equals(expected)) return;
            }
            assertEquals(expected, last, "page title");
        }

        // Input is ignored until the page has been drawn. Repeat a mouse move until it arrives.
        // A repeated drag could leave events that are handled during the test.
        void awaitInput() throws Exception {
            Component component = browser_.getUIComponent();
            Timer timer = new Timer(100, event -> {
                MouseEvent moved = new MouseEvent(component, MouseEvent.MOUSE_MOVED,
                        System.currentTimeMillis(), 0, LEFT.x, LEFT.y, 0, false);
                for (MouseMotionListener listener : component.getMouseMotionListeners())
                    listener.mouseMoved(moved);
            });
            timer.start();
            try {
                awaitTitle("INPUT");
            } finally {
                timer.stop();
            }
        }

        // Stops the page, so that it can't answer, until the result is continued.
        CefCallback blockPage() throws InterruptedException {
            browser_.executeJavaScript(
                    "var x=new XMLHttpRequest();x.open('GET','" + BLOCK_URL + "',false);x.send()",
                    TEST_URL, 1);
            CefCallback callback = blocked_.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(callback, "page is not blocked");
            return callback;
        }

        DropTarget target() {
            return browser_.getUIComponent().getDropTarget();
        }

        void dragEnter(Point location, int action) throws Exception {
            SwingUtilities.invokeAndWait(
                    () -> target().dragEnter(new DragEvent(target(), location, action)));
        }

        void dragExit() throws Exception {
            DropTargetEvent event = new DropTargetEvent(target().getDropTargetContext());
            SwingUtilities.invokeAndWait(() -> target().dragExit(event));
        }

        void dragOver(Point location, int action) throws Exception {
            SwingUtilities.invokeAndWait(
                    () -> target().dragOver(new DragEvent(target(), location, action)));
        }

        void changeAction(Point location, int action) throws Exception {
            SwingUtilities.invokeAndWait(
                    () -> target().dropActionChanged(new DragEvent(target(), location, action)));
        }

        // Waits until the page has handled a dragover event. Its answer is sent before the
        // page runs the script, so it has normally arrived as well.
        void awaitAnswer() throws InterruptedException {
            awaitTitle("OVER");
            awaitScript();
        }

        void awaitScript() throws InterruptedException {
            String title = "SYNC" + ++syncCount_;
            browser_.executeJavaScript("document.title='" + title + "'", TEST_URL, 1);
            awaitTitle(title);
        }

        int drop(Point location, int action) throws Exception {
            DropEvent drop = new DropEvent(target(), location, action);
            SwingUtilities.invokeAndWait(() -> target().drop(drop));
            return drop.result_;
        }

        int dragAndDrop(Point location, int action) throws Exception {
            dragEnter(location, action);
            dragOver(location, action);
            awaitAnswer();
            return drop(location, action);
        }

        // Returns what was reported for a drop that the page accepts. Repeats a drop that
        // came before the page's answer. The page may or may not have taken that one.
        int dragAndDropAccepted(Point location, int action) throws Exception {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            int result;
            do {
                result = dragAndDrop(location, action);
                if (result == REJECTED) continue;
                awaitTitle("dragged text");
                browser_.executeJavaScript(
                        "for(let t of document.getElementsByTagName('textarea'))t.value=''",
                        TEST_URL, 1);
            } while (result == REJECTED && System.nanoTime() < end);
            return result;
        }
    }

    private interface PageTest {
        void run(DropFrame frame) throws Exception;
    }

    private static void runTest(String body, PageTest test) throws Exception {
        runTest(body, test, false);
    }

    private static void runTest(String body, PageTest test, boolean dragBeforeLoad)
            throws Exception {
        AtomicReference<DropFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            frame.set(new DropFrame(body));
            if (dragBeforeLoad) {
                DropTarget target = frame.get().target();
                target.dragEnter(new DragEvent(target, LEFT, MOVE));
                for (int i = 0; i < 10; ++i) target.dragOver(new DragEvent(target, LEFT, MOVE));
                target.dragExit(new DropTargetEvent(target.getDropTargetContext()));
            }
        });
        try {
            frame.get().awaitTitle("READY");
            frame.get().awaitInput();
            test.run(frame.get());
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }

    @Test
    void acceptedMoveIsReported() throws Exception {
        runTest(ACCEPT_MOVE, frame -> assertEquals(MOVE, frame.dragAndDropAccepted(LEFT, MOVE)));
    }

    @Test
    void refusedMoveIsNotReported() throws Exception {
        runTest(ACCEPT_MOVE, frame -> assertEquals(REJECTED, frame.dragAndDrop(RIGHT, MOVE)));
    }

    @Test
    void usersActionIsReported() throws Exception {
        runTest(ACCEPT_ANY, frame -> {
            assertEquals(COPY, frame.dragAndDropAccepted(LEFT, COPY));
            assertEquals(LINK, frame.dragAndDropAccepted(LEFT, LINK));
            assertEquals(MOVE, frame.dragAndDropAccepted(LEFT, MOVE));
        });
    }

    // A text field takes a copy of text from outside the page, but no move.
    @Test
    void textFieldTakesCopyOnly() throws Exception {
        runTest(TEXT_FIELD, frame -> {
            assertEquals(REJECTED, frame.dragAndDrop(LEFT, MOVE));
            assertEquals(COPY, frame.dragAndDropAccepted(LEFT, COPY));
        });
    }

    // CEF offers the page only the user's action, so no page can answer with a different one.
    // Give that answer in place of CEF.
    @Test
    void copyIsReportedForMove() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            frame.dragEnter(LEFT, MOVE);
            frame.dragOver(LEFT, MOVE);
            frame.awaitAnswer();
            frame.client_.updateDragCursor(
                    frame.browser_, CefDragData.DragOperations.DRAG_OPERATION_COPY);
            assertEquals(COPY, frame.drop(LEFT, MOVE));
        });
    }

    @Test
    void refusedMoveAfterAcceptedMoveIsNotReported() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            assertEquals(MOVE, frame.dragAndDropAccepted(LEFT, MOVE));
            assertEquals(REJECTED, frame.dragAndDrop(RIGHT, MOVE));
        });
    }

    // The only answer so far is the one to the previous drag.
    @Test
    void dropBeforeFirstAnswerIsNotReported() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            assertEquals(MOVE, frame.dragAndDropAccepted(LEFT, MOVE));
            CefCallback callback = frame.blockPage();
            try {
                frame.dragEnter(LEFT, MOVE);
                assertEquals(REJECTED, frame.drop(LEFT, MOVE));
            } finally {
                callback.Continue();
            }
        });
    }

    // The page accepts the old position and has not seen the new one.
    @Test
    void dropBeforeAnswerForNewPositionIsNotReported() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            frame.dragEnter(LEFT, MOVE);
            frame.dragOver(LEFT, MOVE);
            frame.awaitAnswer();
            CefCallback callback = frame.blockPage();
            try {
                frame.dragOver(RIGHT, MOVE);
                assertEquals(REJECTED, frame.drop(RIGHT, MOVE));
            } finally {
                callback.Continue();
            }
        });
    }

    // The answer for an older position arrives after the drag has moved on. CEF's own answers
    // can't be stopped between two events, so give this one in place of CEF.
    @Test
    void answerForOldPositionIsIgnored() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            frame.dragEnter(LEFT, MOVE);
            frame.dragOver(LEFT, MOVE);
            frame.awaitAnswer();
            // CEF gives an extra answer if the mouse moves into or out of a frame of another site.
            frame.client_.updateDragCursor(
                    frame.browser_, CefDragData.DragOperations.DRAG_OPERATION_MOVE);
            CefCallback callback = frame.blockPage();
            try {
                frame.dragOver(new Point(LEFT.x + 1, LEFT.y), MOVE);
                frame.dragOver(RIGHT, MOVE);
                frame.client_.updateDragCursor(
                        frame.browser_, CefDragData.DragOperations.DRAG_OPERATION_MOVE);
                assertEquals(REJECTED, frame.drop(RIGHT, MOVE));
            } finally {
                callback.Continue();
            }
        });
    }

    // CEF does not answer a drag that comes before the browser exists.
    @Test
    void moveAfterUnansweredDragIsReported() throws Exception {
        runTest(ACCEPT_MOVE,
                frame -> assertEquals(MOVE, frame.dragAndDropAccepted(LEFT, MOVE)), true);
    }

    // The page answers the first drag after the second one has started.
    @Test
    void answerForOldDragIsIgnored() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            CefCallback callback = frame.blockPage();
            try {
                frame.dragEnter(LEFT, MOVE);
                frame.dragOver(LEFT, MOVE);
                frame.dragExit();
                frame.dragEnter(RIGHT, MOVE);
                frame.client_.updateDragCursor(
                        frame.browser_, CefDragData.DragOperations.DRAG_OPERATION_MOVE);
                assertEquals(REJECTED, frame.drop(RIGHT, MOVE));
            } finally {
                callback.Continue();
            }
        });
    }

    // CEF never answers a drag that the application cancels. The pause is needed because only
    // the time shows that no answer will come.
    @Test
    void moveAfterCancelledDragIsReported() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            AtomicBoolean cancel = new AtomicBoolean(true);
            CountDownLatch cancelled = new CountDownLatch(1);
            frame.client_.addDragHandler((browser, dragData, mask) -> {
                boolean result = cancel.get();
                cancelled.countDown();
                return result;
            });
            frame.dragEnter(LEFT, MOVE);
            for (int i = 0; i < 10; ++i) frame.dragOver(LEFT, MOVE);
            frame.dragExit();
            assertTrue(cancelled.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "drag is not seen");
            cancel.set(false);
            Thread.sleep(10500);
            assertEquals(MOVE, frame.dragAndDropAccepted(LEFT, MOVE));
        });
    }

    // The source deletes nothing after a copy or link, so it need not wait for the page.
    @Test
    void copyAndLinkBeforeAnswerAreReported() throws Exception {
        runTest(ACCEPT_ANY, frame -> {
            CefCallback callback = frame.blockPage();
            try {
                frame.dragEnter(LEFT, COPY);
                assertEquals(COPY, frame.drop(LEFT, COPY));
                frame.dragEnter(LEFT, LINK);
                assertEquals(LINK, frame.drop(LEFT, LINK));
            } finally {
                callback.Continue();
            }
        });
    }

    @Test
    void refusedCopyIsNotReported() throws Exception {
        runTest(ACCEPT_ANY, frame -> {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            int result;
            do {
                result = frame.dragAndDrop(RIGHT, COPY);
            } while (result != REJECTED && System.nanoTime() < end);
            assertEquals(REJECTED, result);
        });
    }

    // The page has accepted a move at another position than that of the drop.
    @Test
    void moveWithoutDragOverAtDropPositionIsNotReported() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            frame.dragEnter(LEFT, MOVE);
            frame.dragOver(LEFT, MOVE);
            frame.awaitAnswer();
            assertEquals(REJECTED, frame.drop(RIGHT, MOVE));
        });
    }

    // The answer is for a move, but the user changed the action just before the drop.
    @Test
    void moveIsNotReportedForCopyWithoutDragOver() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            assertEquals(MOVE, frame.dragAndDropAccepted(LEFT, MOVE));
            frame.dragEnter(LEFT, MOVE);
            frame.dragOver(LEFT, MOVE);
            frame.awaitAnswer();
            assertEquals(REJECTED, frame.drop(LEFT, COPY));
        });
    }

    // AWT repeats the last dragOver just before the drop. The page has already accepted it.
    @Test
    void dropAfterRepeatedDragOverIsReported() throws Exception {
        runTest(ACCEPT_MOVE, frame -> {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            int result;
            do {
                frame.dragEnter(LEFT, MOVE);
                frame.dragOver(LEFT, MOVE);
                frame.awaitAnswer();
                CefCallback callback = frame.blockPage();
                try {
                    frame.dragOver(LEFT, MOVE);
                    result = frame.drop(LEFT, MOVE);
                } finally {
                    callback.Continue();
                }
            } while (result == REJECTED && System.nanoTime() < end);
            assertEquals(MOVE, result);
        });
    }

    // The user changes the action without moving the mouse, and then drops.
    @Test
    void changedActionIsReported() throws Exception {
        runTest(ACCEPT_ANY, frame -> {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            int result;
            do {
                frame.dragEnter(LEFT, MOVE);
                frame.dragOver(LEFT, MOVE);
                frame.awaitAnswer();
                frame.changeAction(LEFT, COPY);
                frame.awaitScript();
                result = frame.drop(LEFT, COPY);
            } while (result == REJECTED && System.nanoTime() < end);
            assertEquals(COPY, result);
        });
    }

    // The page has accepted a move, but the user wants a copy now. The source must keep its data.
    @Test
    void copyBeforeAnswerForNewActionIsReported() throws Exception {
        runTest(ACCEPT_ANY, frame -> {
            frame.dragEnter(LEFT, MOVE);
            frame.dragOver(LEFT, MOVE);
            frame.awaitAnswer();
            CefCallback callback = frame.blockPage();
            try {
                frame.changeAction(LEFT, COPY);
                assertEquals(COPY, frame.drop(LEFT, COPY));
            } finally {
                callback.Continue();
            }
        });
    }
}
