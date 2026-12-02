// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE.txt file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.OS;
import org.cef.browser.CefBrowser;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JFrame;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

@ExtendWith(TestSetupExtension.class)
@Tag("windowed-input")
class WindowActivationTest {
    private static final String URL = "https://jcef.test/window-activation.html";
    private static final String PAGE = "<html><body style='margin:0'>"
            + "<textarea id='editor' style='width:100vw;height:100vh;box-sizing:border-box'></textarea>"
            + "<script>const editor=document.getElementById('editor');"
            + "editor.onclick=()=>document.title='CLICKED';"
            + "editor.oninput=()=>document.title='INPUT:'+editor.value;"
            + "window.onload=()=>document.title='READY';</script></body></html>";

    private static final class ActivationEvents extends WindowAdapter {
        final AtomicInteger activations = new AtomicInteger();
        final AtomicInteger deactivations = new AtomicInteger();
        volatile CompletableFuture<Void> activated = new CompletableFuture<>();
        volatile CompletableFuture<Void> deactivated = new CompletableFuture<>();

        @Override
        public void windowActivated(WindowEvent event) {
            activations.incrementAndGet();
            activated.complete(null);
        }

        @Override
        public void windowDeactivated(WindowEvent event) {
            deactivations.incrementAndGet();
            deactivated.complete(null);
        }
    }

    private static final class ActivationFrame extends TestFrame implements AutoCloseable {
        final Map<String, CompletableFuture<String>> titles = new ConcurrentHashMap<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        final ActivationEvents events = new ActivationEvents();
        final JTextField field = new JTextField();
        volatile CompletableFuture<Void> fieldFocused = new CompletableFuture<>();
        final CompletableFuture<Void> fieldTyped = new CompletableFuture<>();

        ActivationFrame() {
            addWindowListener(events);
            field.addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent event) {
                    fieldFocused.complete(null);
                }
            });
            field.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent event) {
                    if (field.getText().equals("c")) fieldTyped.complete(null);
                }

                @Override
                public void removeUpdate(DocumentEvent event) {}

                @Override
                public void changedUpdate(DocumentEvent event) {}
            });
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    System.out.println("WindowActivationTest title: " + title);
                    for (Map.Entry<String, CompletableFuture<String>> entry : titles.entrySet()) {
                        if (title.equals(entry.getKey())
                                || (entry.getKey().startsWith("STATE:")
                                        && title.startsWith(entry.getKey()))) {
                            entry.getValue().complete(title.substring(entry.getKey().length()));
                        }
                    }
                }
            });
            expect("READY");
            expect("CLICKED");
            addResource(URL, PAGE, "text/html");
            add(field, BorderLayout.NORTH);
            createBrowser(URL, false);
            setLocation(80, 100);
            toFront();
        }

        CompletableFuture<String> expect(String title) {
            return titles.computeIfAbsent(title, key -> new CompletableFuture<>());
        }

        void state(int sequence, String expected) throws Exception {
            String prefix = "STATE:" + sequence + ":";
            CompletableFuture<String> state = expect(prefix);
            browser_.executeJavaScript(
                    "document.title='" + prefix + "'+document.hasFocus()+':'+editor.value;", URL,
                    0);
            assertEquals(expected, state.get(10, TimeUnit.SECONDS));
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

    private static void click(Robot robot, Component component) throws Exception {
        click(robot, component, 0);
    }

    private static void click(Robot robot, Component component, int offsetX) throws Exception {
        Point point = new Point();
        SwingUtilities.invokeAndWait(() -> {
            point.setLocation(component.getLocationOnScreen());
            point.translate(component.getWidth() / 2 + offsetX, component.getHeight() / 2);
        });
        robot.mouseMove(point.x, point.y);
        try {
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        } finally {
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        }
        robot.waitForIdle();
    }

    private static void type(Robot robot, int code) {
        try {
            robot.keyPress(code);
        } finally {
            robot.keyRelease(code);
        }
        robot.waitForIdle();
    }

    private static void assertStable(ActivationFrame frame, int activated, int deactivated)
            throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(frame.isActive(), "internal focus change must keep the frame active");
            assertEquals(activated, frame.events.activations.get(), "unexpected WINDOW_ACTIVATED");
            assertEquals(
                    deactivated, frame.events.deactivations.get(), "unexpected WINDOW_DEACTIVATED");
        });
    }

    // Disabled on Linux: a windowed browser is a foreign X client embedded in
    // the AWT frame. When it takes X input focus, XToolkit's
    // XWindowPeer.handleFocusEvent() treats the FocusOut as leaving the window
    // and deactivates the frame. AWT has no exception for embedded foreign
    // windows, so the frame cannot stay active while the browser has focus.
    @Test
    @DisabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void internalFocusChangesDoNotChangeWindowActivation() throws Exception {
        Robot robot = new Robot();
        robot.setAutoDelay(30);
        AtomicReference<ActivationFrame> created = new AtomicReference<>();
        AtomicReference<JFrame> otherWindow = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> created.set(new ActivationFrame()));
        try (ActivationFrame frame = created.get()) {
            try {
                frame.expect("READY").get(10, TimeUnit.SECONDS);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (true) {
                    click(robot, frame.browser_.getUIComponent());
                    try {
                        frame.expect("CLICKED").get(100, TimeUnit.MILLISECONDS);
                        break;
                    } catch (TimeoutException notActiveYet) {
                        if (System.nanoTime() >= deadline) throw notActiveYet;
                    }
                }
                CompletableFuture<String> first = frame.expect("INPUT:a");
                type(robot, KeyEvent.VK_A);
                first.get(10, TimeUnit.SECONDS);
                frame.state(1, "true:a");

                // Prove that genuine window switches still produce both event types.
                ActivationEvents otherEvents = new ActivationEvents();
                frame.events.deactivated = new CompletableFuture<>();
                SwingUtilities.invokeAndWait(() -> {
                    JFrame other = new JFrame("Activation positive control");
                    otherWindow.set(other);
                    other.addWindowListener(otherEvents);
                    other.add(new JTextField("Click to activate this window"));
                    other.setSize(320, 100);
                    other.setLocation(160, 150);
                    other.setVisible(true);
                    other.toFront();
                });
                click(robot, otherWindow.get().getContentPane());
                otherEvents.activated.get(10, TimeUnit.SECONDS);
                frame.events.deactivated.get(10, TimeUnit.SECONDS);
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(otherWindow.get().isActive());
                    assertTrue(!frame.isActive());
                });

                frame.events.activated = new CompletableFuture<>();
                otherEvents.deactivated = new CompletableFuture<>();
                CompletableFuture<String> returnClick = new CompletableFuture<>();
                frame.titles.put("CLICKED", returnClick);
                // Raise the main frame before clicking its browser; the other frame overlaps it.
                SwingUtilities.invokeAndWait(frame::toFront);
                // Avoid selecting the previous text as a double-click on fast window switches.
                click(robot, frame.browser_.getUIComponent(), 20);
                frame.events.activated.get(10, TimeUnit.SECONDS);
                otherEvents.deactivated.get(10, TimeUnit.SECONDS);
                returnClick.get(10, TimeUnit.SECONDS);
                CompletableFuture<String> returned = frame.expect("INPUT:ab");
                type(robot, KeyEvent.VK_B);
                returned.get(10, TimeUnit.SECONDS);
                frame.state(2, "true:ab");
                robot.waitForIdle();
                int activations = frame.events.activations.get();
                int deactivations = frame.events.deactivations.get();
                assertStable(frame, activations, deactivations);

                if (OS.isWindows()) {
                    SwingUtilities.invokeAndWait(
                            ()
                                    -> assertTrue(frame.browser_.getUIComponent().isFocusOwner(),
                                            "native browser clicks must synchronize AWT focus before leaving it"));
                }

                frame.fieldFocused = new CompletableFuture<>();
                click(robot, frame.field);
                frame.fieldFocused.get(10, TimeUnit.SECONDS);
                frame.state(3, "false:ab");
                type(robot, KeyEvent.VK_C);
                frame.fieldTyped.get(10, TimeUnit.SECONDS);
                frame.state(4, "false:ab");
                assertStable(frame, activations, deactivations);

                CompletableFuture<String> browserClick = new CompletableFuture<>();
                frame.titles.put("CLICKED", browserClick);
                click(robot, frame.browser_.getUIComponent());
                browserClick.get(10, TimeUnit.SECONDS);
                CompletableFuture<String> finalInput = frame.expect("INPUT:abd");
                type(robot, KeyEvent.VK_D);
                finalInput.get(10, TimeUnit.SECONDS);
                frame.state(5, "true:abd");
                assertStable(frame, activations, deactivations);
            } finally {
                if (otherWindow.get() != null)
                    SwingUtilities.invokeAndWait(() -> otherWindow.get().dispose());
            }
        }
    }
}
