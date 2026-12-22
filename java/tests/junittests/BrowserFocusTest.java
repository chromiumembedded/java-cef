// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE.txt file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.cef.browser.CefBrowser;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

// Native first-responder ownership requires real window-system input, not OSR callbacks.
@ExtendWith(TestSetupExtension.class)
@Tag("windowed-input")
class BrowserFocusTest {
    private static final String URL = "https://jcef.test/browser-focus.html";
    private static final String PAGE = "<html><body style='margin:0'>"
            + "<textarea id='editor' style='width:100vw;height:100vh;box-sizing:border-box'></textarea>"
            + "<script>const editor=document.getElementById('editor');"
            + "editor.addEventListener('click',()=>document.title='CLICKED');"
            + "editor.addEventListener('input',()=>document.title='INPUT:'+editor.value);"
            + "window.onload=()=>document.title='READY';</script></body></html>";

    private static final class FocusFrame extends TestFrame implements AutoCloseable {
        final Map<String, CompletableFuture<String>> titles = new ConcurrentHashMap<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        final CompletableFuture<Void> fieldFocused = new CompletableFuture<>();
        final CompletableFuture<Void> fieldTyped = new CompletableFuture<>();
        final JLabel label = new JLabel("Nonfocusable label");
        final JTextField field = new JTextField();

        FocusFrame() {
            label.setFocusable(false);
            label.setPreferredSize(new Dimension(600, 60));
            field.addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent event) {
                    fieldFocused.complete(null);
                }
            });
            field.getDocument().addDocumentListener(new DocumentListener() {
                private void changed() {
                    if (field.getText().equals("c")) fieldTyped.complete(null);
                }

                @Override
                public void insertUpdate(DocumentEvent event) {
                    changed();
                }

                @Override
                public void removeUpdate(DocumentEvent event) {
                    changed();
                }

                @Override
                public void changedUpdate(DocumentEvent event) {
                    changed();
                }
            });
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    System.out.println("BrowserFocusTest title: " + title);
                    CompletableFuture<String> result = titles.get(title);
                    if (result != null) result.complete(title);
                    for (Map.Entry<String, CompletableFuture<String>> entry : titles.entrySet()) {
                        if (entry.getKey().startsWith("STATE:")
                                && title.startsWith(entry.getKey())) {
                            entry.getValue().complete(title.substring(entry.getKey().length()));
                        }
                    }
                }
            });
            expect("READY");
            expect("CLICKED");
            addResource(URL, PAGE, "text/html");
            add(label, BorderLayout.NORTH);
            add(field, BorderLayout.SOUTH);
            createBrowser(URL, false);
            setLocation(150, 150);
            toFront();
        }

        CompletableFuture<String> expect(String title) {
            return titles.computeIfAbsent(title, key -> new CompletableFuture<>());
        }

        String state(int sequence) throws Exception {
            String prefix = "STATE:" + sequence + ":";
            CompletableFuture<String> result = expect(prefix);
            browser_.executeJavaScript(
                    "document.title='" + prefix + "'+document.hasFocus()+':'+editor.value;", URL,
                    0);
            return result.get(10, TimeUnit.SECONDS);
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

    private static final class MultipleBrowserFrame extends TestFrame implements AutoCloseable {
        final Map<String, CompletableFuture<String>> titles = new ConcurrentHashMap<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        final AtomicInteger closeCount = new AtomicInteger();
        final CefBrowser second;

        MultipleBrowserFrame() {
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    System.out.println("BrowserFocusTest multiple title: " + title);
                    for (Map.Entry<String, CompletableFuture<String>> entry : titles.entrySet()) {
                        if (title.startsWith(entry.getKey())) {
                            entry.getValue().complete(title.substring(entry.getKey().length()));
                        }
                    }
                }
            });
            expect("READY");
            expect("SECOND_READY");
            String secondUrl = "https://jcef.test/second-browser-focus.html";
            addResource(URL, PAGE, "text/html");
            addResource(secondUrl,
                    PAGE.replace("'READY'", "'SECOND_READY'")
                            .replace("'CLICKED'", "'SECOND_CLICKED'")
                            .replace("'INPUT:'", "'SECOND_INPUT:'"),
                    "text/html");
            browser_ = client_.createBrowser(URL, false, false);
            second = client_.createBrowser(secondUrl, false, false);
            setLayout(new GridLayout(1, 2));
            add(browser_.getUIComponent());
            add(second.getUIComponent());
            setSize(900, 450);
            setLocation(100, 100);
            setVisible(true);
            toFront();
        }

        CompletableFuture<String> expect(String title) {
            return titles.computeIfAbsent(title, key -> new CompletableFuture<>());
        }

        String state(CefBrowser browser, int sequence, boolean focusEditor) throws Exception {
            String prefix = "STATE:" + sequence + ":";
            CompletableFuture<String> result = expect(prefix);
            browser.executeJavaScript((focusEditor ? "editor.focus();" : "") + "document.title='"
                            + prefix
                            + "'+document.hasFocus()+':'+(document.activeElement===editor)+':'+editor.value;",
                    URL, 0);
            return result.get(10, TimeUnit.SECONDS);
        }

        void focus(Robot robot, CefBrowser browser, int sequence) throws Exception {
            clickUntilReceived(robot, browser.getUIComponent(),
                    expect(browser == second ? "SECOND_CLICKED" : "CLICKED"));
            SwingUtilities.invokeAndWait(() -> {
                browser.getUIComponent().requestFocusInWindow();
                browser.setFocus(true);
            });
            robot.waitForIdle();
            assertEquals("true:true:", state(browser, sequence, true),
                    "native browser and DOM editor must be ready before typing");
        }

        @Override
        protected void cleanupTest() {
            if (closeCount.incrementAndGet() == 2) {
                super.cleanupTest();
                closed.complete(null);
            }
        }

        @Override
        public void close() throws Exception {
            try {
                SwingUtilities.invokeAndWait(() -> {
                    browser_.setCloseAllowed();
                    second.setCloseAllowed();
                    browser_.close(true);
                    second.close(true);
                });
                closed.get(10, TimeUnit.SECONDS);
            } finally {
                SwingUtilities.invokeAndWait(this::dispose);
            }
        }
    }

    private static void click(Robot robot, Component component) throws Exception {
        Point point = new Point();
        SwingUtilities.invokeAndWait(() -> {
            point.setLocation(component.getLocationOnScreen());
            point.translate(component.getWidth() / 2, component.getHeight() / 2);
        });
        robot.mouseMove(point.x, point.y);
        try {
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        } finally {
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        }
        robot.waitForIdle();
    }

    // A DOM click proves that navigation paint holding no longer blocks native input.
    private static void clickUntilReceived(
            Robot robot, Component component, CompletableFuture<String> clicked) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (true) {
            click(robot, component);
            try {
                clicked.get(100, TimeUnit.MILLISECONDS);
                return;
            } catch (TimeoutException notActiveYet) {
                if (System.nanoTime() >= deadline) throw notActiveYet;
            }
        }
    }

    private static void type(Robot robot, int code) {
        try {
            robot.keyPress(code);
        } finally {
            robot.keyRelease(code);
        }
        robot.waitForIdle();
    }

    @Test
    void nonfocusableClickKeepsBrowserTypingAndTextFieldTakesFocus() throws Exception {
        Robot robot = new Robot();
        robot.setAutoDelay(30);
        AtomicReference<FocusFrame> created = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> created.set(new FocusFrame()));
        try (FocusFrame frame = created.get()) {
            frame.expect("READY").get(10, TimeUnit.SECONDS);
            clickUntilReceived(robot, frame.browser_.getUIComponent(), frame.expect("CLICKED"));
            CompletableFuture<String> firstInput = frame.expect("INPUT:a");
            type(robot, KeyEvent.VK_A);
            firstInput.get(10, TimeUnit.SECONDS);
            assertEquals("true:a", frame.state(1), "initial browser input must work");

            click(robot, frame.label);
            assertEquals("true:a", frame.state(2),
                    "nonfocusable label must preserve native browser focus");
            CompletableFuture<String> secondInput = frame.expect("INPUT:ab");
            type(robot, KeyEvent.VK_B);
            secondInput.get(10, TimeUnit.SECONDS);
            assertEquals("true:ab", frame.state(3), "typing after label click reaches the browser");

            click(robot, frame.field);
            frame.fieldFocused.get(10, TimeUnit.SECONDS);
            assertEquals("false:ab", frame.state(4),
                    "focusable Swing input must take native focus before typing");
            type(robot, KeyEvent.VK_C);
            frame.fieldTyped.get(10, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> assertEquals("c", frame.field.getText()));
            assertEquals("false:ab", frame.state(5),
                    "focusable Swing input must receive typing without browser focus stealing");
        }
    }

    @Test
    void clearingOtherBrowserFocusKeepsKeyboardInput() throws Exception {
        Robot robot = new Robot();
        robot.setAutoDelay(30);
        AtomicReference<MultipleBrowserFrame> created = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> created.set(new MultipleBrowserFrame()));
        try (MultipleBrowserFrame frame = created.get()) {
            frame.expect("READY").get(10, TimeUnit.SECONDS);
            frame.expect("SECOND_READY").get(10, TimeUnit.SECONDS);
            // Explicit native and DOM focus isolate ownership from mouse hit testing.
            frame.focus(robot, frame.browser_, 1);
            CompletableFuture<String> firstInput = frame.expect("INPUT:a");
            type(robot, KeyEvent.VK_A);
            firstInput.get(10, TimeUnit.SECONDS);

            frame.focus(robot, frame.second, 2);
            CompletableFuture<String> secondInput = frame.expect("SECOND_INPUT:a");
            type(robot, KeyEvent.VK_A);
            secondInput.get(10, TimeUnit.SECONDS);
            frame.browser_.setFocus(false);
            assertEquals("true:true:a", frame.state(frame.second, 3, false),
                    "clearing the other browser must preserve focused browser ownership");
            CompletableFuture<String> continuedInput = frame.expect("SECOND_INPUT:ab");
            type(robot, KeyEvent.VK_B);
            continuedInput.get(10, TimeUnit.SECONDS);
            assertEquals("true:true:ab", frame.state(frame.second, 4, false));
            assertEquals("false:true:a", frame.state(frame.browser_, 5, false),
                    "unfocused browser must not receive the other browser's keys");
        }
    }
}
