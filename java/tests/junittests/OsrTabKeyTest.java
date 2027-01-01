// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.cef.browser.CefBrowser;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefFocusHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JMenuBar;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.LayoutFocusTraversalPolicy;
import javax.swing.SwingUtilities;

// The Tab key must reach the page in an off-screen browser, as other keys do.
@ExtendWith(TestSetupExtension.class)
class OsrTabKeyTest {
    private static final String TEST_URL = "https://osr-tab.test/";

    // What else is in the window.
    private enum Content { FIELDS, NOTHING, FIELD_OUTSIDE_OF_PANEL }

    private static class TabFrame extends TestFrame {
        final BlockingQueue<String> titles_ = new LinkedBlockingQueue<>();
        // The |next| values of onTakeFocus().
        final BlockingQueue<Boolean> taken_ = new LinkedBlockingQueue<>();
        // Components before and after the browser that can take the focus.
        JTextField before_;
        JTextField after_;

        TabFrame(Content content) {
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    titles_.add(title);
                }
            });
            client_.addFocusHandler(new CefFocusHandlerAdapter() {
                @Override
                public void onTakeFocus(CefBrowser browser, boolean next) {
                    taken_.add(next);
                }
            });
            addResource(TEST_URL,
                    "<html><head><title>READY</title></head><body><input id=a autofocus><input id=b>"
                            + "<script>let n=0;onkeydown=e=>document.title="
                            + "'KEY:'+e.key+'@'+e.target.id+' focus='+document.hasFocus()+'#'"
                            + "+(++n)</script></body></html>",
                    "text/html");
            if (content == Content.FIELDS) {
                before_ = new JTextField();
                after_ = new JTextField();
                getContentPane().add(before_, BorderLayout.NORTH);
                getContentPane().add(after_, BorderLayout.SOUTH);
            } else if (content == Content.FIELD_OUTSIDE_OF_PANEL) {
                // The browser is alone in a panel with a focus traversal policy of its own.
                JPanel panel = new JPanel(new BorderLayout());
                panel.setFocusTraversalPolicyProvider(true);
                panel.setFocusTraversalPolicy(new LayoutFocusTraversalPolicy());
                setContentPane(panel);
                after_ = new JTextField();
                JMenuBar bar = new JMenuBar();
                bar.add(after_);
                setJMenuBar(bar);
            }
            createBrowser(TEST_URL, true /* useOSR */);
            toFront();
        }

        // Waits for a title that starts with |prefix|.
        void awaitTitle(String prefix, String message) throws InterruptedException {
            List<String> seen = new ArrayList<>();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            for (;;) {
                String title = titles_.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (title == null) break;
                if (title.startsWith(prefix)) return;
                seen.add(title);
            }
            fail(message + ", titles: " + seen);
        }

        static void awaitFocusOwner(Component component, String message) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
                    != component) {
                assertTrue(System.nanoTime() < deadline, message);
                Thread.sleep(20);
            }
        }

        // Gives the browser the focus and waits until the page takes input.
        void awaitInput(Robot robot) throws Exception {
            awaitTitle("READY", "The page did not load");
            Component component = browser_.getUIComponent();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (titles_.stream().noneMatch(title -> title.startsWith("KEY:a@a"))) {
                assertTrue(System.nanoTime() < deadline, "The page did not get the A key");
                SwingUtilities.invokeAndWait(() -> component.requestFocus());
                // Input is ignored until the page has been drawn.
                type(robot, KeyEvent.VK_A);
                Thread.sleep(50);
            }
        }

        void awaitTaken(boolean next, Component newOwner) throws Exception {
            assertEquals(Boolean.valueOf(next), taken_.poll(60, TimeUnit.SECONDS),
                    "onTakeFocus() was not called");
            awaitFocusOwner(newOwner, "The focus did not leave the browser");
        }
    }

    // Types the key while |modifiers| are held.
    private static void type(Robot robot, int code, int... modifiers) {
        for (int modifier : modifiers) robot.keyPress(modifier);
        robot.keyPress(code);
        robot.keyRelease(code);
        for (int modifier : modifiers) robot.keyRelease(modifier);
        robot.waitForIdle();
    }

    private interface Steps {
        void run(Robot robot, TabFrame frame) throws Exception;
    }

    private static void runInFrame(Content content, Steps steps) throws Exception {
        Robot robot = new Robot();
        AtomicReference<TabFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new TabFrame(content)));
        try {
            frame.get().awaitInput(robot);
            steps.run(robot, frame.get());
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }

    @Test
    void tabMovesThroughThePageAndThenLeavesIt() throws Exception {
        runInFrame(Content.FIELDS, (robot, frame) -> {
            type(robot, KeyEvent.VK_TAB);
            frame.awaitTitle("KEY:Tab@a", "The page did not get the Tab key");
            type(robot, KeyEvent.VK_B);
            frame.awaitTitle("KEY:b@b", "The second field did not get the focus");
            type(robot, KeyEvent.VK_TAB);
            frame.awaitTaken(true, frame.after_);
            // The browser takes keys again when it gets the focus back.
            Component component = frame.browser_.getUIComponent();
            SwingUtilities.invokeAndWait(() -> component.requestFocus());
            TabFrame.awaitFocusOwner(component, "The browser did not get the focus back");
            type(robot, KeyEvent.VK_C);
            frame.awaitTitle("KEY:c@", "The page did not get the C key");
        });
    }

    @Test
    void shiftTabLeavesThePageBackwards() throws Exception {
        runInFrame(Content.FIELDS, (robot, frame) -> {
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_SHIFT);
            frame.awaitTaken(false, frame.before_);
        });
    }

    // Moves the focus with the Tab key from |from| to the browser.
    private static void tabInto(Robot robot, TabFrame frame, Component from, int... modifiers)
            throws Exception {
        SwingUtilities.invokeAndWait(() -> from.requestFocus());
        TabFrame.awaitFocusOwner(from, "The text field did not get the focus");
        type(robot, KeyEvent.VK_TAB, modifiers);
        TabFrame.awaitFocusOwner(frame.browser_.getUIComponent(),
                "The Tab key did not move the focus to the browser");
    }

    @Test
    void tabEntersAndLeavesForwards() throws Exception {
        runInFrame(Content.FIELDS, (robot, frame) -> {
            tabInto(robot, frame, frame.before_);
            type(robot, KeyEvent.VK_C);
            frame.awaitTitle("KEY:c@a", "The first field did not keep the focus");
            type(robot, KeyEvent.VK_TAB);
            type(robot, KeyEvent.VK_D);
            frame.awaitTitle("KEY:d@b", "The second field did not get the focus");
            type(robot, KeyEvent.VK_TAB);
            frame.awaitTaken(true, frame.after_);
            // Again, now that the focus has left the page at its end.
            tabInto(robot, frame, frame.before_);
            type(robot, KeyEvent.VK_TAB);
            type(robot, KeyEvent.VK_E);
            frame.awaitTitle("KEY:e@a", "Tab did not start at the first field again");
            type(robot, KeyEvent.VK_TAB);
            type(robot, KeyEvent.VK_TAB);
            frame.awaitTaken(true, frame.after_);
        });
    }

    @Test
    void shiftTabEntersAndLeavesBackwards() throws Exception {
        runInFrame(Content.FIELDS, (robot, frame) -> {
            tabInto(robot, frame, frame.after_, KeyEvent.VK_SHIFT);
            type(robot, KeyEvent.VK_C);
            frame.awaitTitle("KEY:c@a", "The first field did not keep the focus");
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_SHIFT);
            frame.awaitTaken(false, frame.before_);
            // Again, now that the focus has left the page at its start.
            tabInto(robot, frame, frame.after_, KeyEvent.VK_SHIFT);
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_SHIFT);
            type(robot, KeyEvent.VK_D);
            frame.awaitTitle("KEY:d@b", "Shift+Tab did not start at the last field");
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_SHIFT);
            type(robot, KeyEvent.VK_E);
            frame.awaitTitle("KEY:e@a", "Shift+Tab did not go to the first field");
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_SHIFT);
            frame.awaitTaken(false, frame.before_);
        });
    }

    @Test
    void ctrlTabLeavesTheBrowser() throws Exception {
        runInFrame(Content.FIELDS, (robot, frame) -> {
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_CONTROL);
            TabFrame.awaitFocusOwner(frame.after_, "Ctrl+Tab did not leave the browser");
        });
    }

    @Test
    void ctrlShiftTabLeavesTheBrowserBackwards() throws Exception {
        runInFrame(Content.FIELDS, (robot, frame) -> {
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT);
            TabFrame.awaitFocusOwner(frame.before_, "Ctrl+Shift+Tab did not leave the browser");
        });
    }

    @Test
    void tabLeavesAPanelWithItsOwnPolicy() throws Exception {
        runInFrame(Content.FIELD_OUTSIDE_OF_PANEL, (robot, frame) -> {
            type(robot, KeyEvent.VK_TAB);
            type(robot, KeyEvent.VK_TAB);
            frame.awaitTaken(true, frame.after_);
        });
    }

    // With nothing else to take the focus, the page must keep it.
    @Test
    void pageKeepsTheFocusIfNothingElseCanTakeIt() throws Exception {
        runInFrame(Content.NOTHING, (robot, frame) -> {
            type(robot, KeyEvent.VK_TAB);
            type(robot, KeyEvent.VK_TAB);
            assertEquals(Boolean.TRUE, frame.taken_.poll(60, TimeUnit.SECONDS),
                    "onTakeFocus() was not called");
            type(robot, KeyEvent.VK_TAB);
            type(robot, KeyEvent.VK_B);
            frame.awaitTitle(
                    "KEY:b@a focus=true", "The page did not keep the focus after its last field");
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_SHIFT);
            assertEquals(Boolean.FALSE, frame.taken_.poll(60, TimeUnit.SECONDS),
                    "onTakeFocus() was not called");
            type(robot, KeyEvent.VK_TAB, KeyEvent.VK_SHIFT);
            type(robot, KeyEvent.VK_C);
            frame.awaitTitle(
                    "KEY:c@b focus=true", "The page did not keep the focus before its first field");
        });
    }
}
