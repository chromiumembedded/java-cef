// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.cef.OS;
import org.cef.browser.CefBrowser;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefKeyboardHandler.CefKeyEvent;
import org.cef.handler.CefKeyboardHandler.CefKeyEvent.EventType;
import org.cef.handler.CefKeyboardHandlerAdapter;
import org.cef.misc.BoolRef;
import org.cef.misc.EventFlags;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

// Exercise the real OSR KeyListener/JNI/CEF path without Robot or physical focus.
@ExtendWith(TestSetupExtension.class)
class KeyboardInputTest {
    private static final String URL = "https://jcef.test/keyboard-input.html";
    private static final long SYNTHETIC_TIME = 120100448L;
    private static final int DOM_LOCATION_LEFT = 1;
    private static final int DOM_LOCATION_RIGHT = 2;
    private static final int DOM_LOCATION_NUMPAD = 3;
    private static final int DOM_ENTER_KEY_CODE = 13;
    // CEF's EVENTFLAG_ALTGR_DOWN, not yet named in the Java EventFlags class.
    private static final int ALTGR_DOWN = 1 << 12;
    private static final String PAGE = "<html><head><style>body{margin:0}"
            + "textarea{box-sizing:border-box;position:absolute;left:0;top:0;width:200px;height:80px}"
            + "input{position:absolute;left:0;top:100px}"
            + "button{position:absolute;left:220px;top:0;width:100px;height:40px}"
            + "</style></head><body><textarea id='editor'></textarea>"
            + "<input id='next'><button id='finish'>Report</button><script>"
            + "const editor=document.getElementById('editor');let tag=0,downs=[],ups=[],presses=[],trace=[];"
            + "const hex=s=>s.split('').map(c=>c.charCodeAt(0).toString(16)).join(',');"
            + "const record=e=>[e.keyCode,e.location,+e.shiftKey,+e.ctrlKey,+e.altKey,+e.metaKey,"
            + "+e.getModifierState('AltGraph')]"
            + ".join(',')+':'+hex(e.key)+':'+hex(e.code);"
            + "document.addEventListener('keydown',e=>downs.push(record(e)));"
            + "document.addEventListener('keyup',e=>ups.push(record(e)));"
            + "document.addEventListener('keypress',e=>presses.push(hex(e.key)+':'+e.charCode));"
            + "window.report=()=>{document.title='RESULT:'+tag+':'+[hex(editor.value),"
            + "editor.selectionStart,editor.selectionEnd,document.activeElement.id,"
            + "downs.join(';'),ups.join(';'),presses.join(';')].join('|');};"
            + "document.addEventListener('mousedown',e=>e.preventDefault());"
            + "let inputReady=false;editor.addEventListener('click',e=>{e.preventDefault();"
            + "if(!inputReady){editor.focus();if(document.hasFocus()&&document.activeElement===editor){"
            + "inputReady=true;document.title='INPUT_READY';}}});"
            + "document.getElementById('finish').addEventListener('click',report);"
            + "for(const type of ['keydown','keypress','keyup','beforeinput','input','selectionchange','focusin','focusout'])"
            + "document.addEventListener(type,e=>{if(trace.length<256)trace.push([e.type,"
            + "e.target.id||'',hex(e.key||''),hex(e.data||''),e.inputType||'',hex(editor.value),"
            + "editor.selectionStart,editor.selectionEnd,+document.hasFocus()]);},true);"
            + "window.keyboardDiagnostic=()=>JSON.stringify({tag,inputReady,focus:document.hasFocus(),"
            + "active:document.activeElement.id,value:hex(editor.value),start:editor.selectionStart,"
            + "end:editor.selectionEnd,downs,ups,presses,trace});"
            + "window.prepare=(n,setup)=>{tag=n;downs=[];ups=[];presses=[];trace=[];editor.value='';editor.focus();"
            + "setup();document.title='ARMED:'+tag;};"
            + "editor.addEventListener('select',()=>{if(editor.value.length>0&&"
            + "editor.selectionStart===0&&editor.selectionEnd===editor.value.length)"
            + "document.title='SELECTED:'+tag;});"
            + "window.onerror=message=>document.title='FAIL:'+message;"
            + "window.onload=()=>{editor.focus();document.title='READY';};"
            + "</script></body></html>";

    private static String hex(String text) {
        StringBuilder result = new StringBuilder();
        for (char value : text.toCharArray()) {
            if (result.length() != 0) result.append(',');
            result.append(Integer.toHexString(value));
        }
        return result.toString();
    }

    private static final class Result {
        final String[] fields;

        Result(String value) {
            fields = value.split("\\|", -1);
            assertEquals(7, fields.length, value);
        }

        void text(String expected) {
            assertEquals(hex(expected), fields[0], "textarea UTF-16 units");
        }

        boolean hasKey(int code, int location, boolean pressed) {
            String events = fields[pressed ? 4 : 5];
            for (String event : events.split(";")) {
                if (event.startsWith(code + "," + location + ",")) return true;
            }
            return false;
        }

        boolean hasLogicalKey(String key, boolean pressed) {
            for (String event : fields[pressed ? 4 : 5].split(";")) {
                String[] parts = event.split(":", -1);
                if (parts.length == 3 && parts[1].equals(hex(key))) return true;
            }
            return false;
        }

        void altGraphKey(String key, boolean controlAndAlt) {
            for (String event : fields[4].split(";")) {
                String[] parts = event.split(":", -1);
                if (parts.length == 3 && parts[1].equals(hex(key))) {
                    String[] metadata = parts[0].split(",");
                    assertEquals("1", metadata[6], "renderer AltGraph state");
                    if (!controlAndAlt) {
                        assertEquals("0", metadata[3], "AltGraph alone is not Control");
                        assertEquals("0", metadata[4], "AltGraph alone is not Alt");
                    }
                    return;
                }
            }
            throw new AssertionError("Missing AltGraph key " + key);
        }

        void syntheticCodeIsEmpty(int code, int location) {
            for (String event : fields[4].split(";")) {
                if (event.startsWith(code + "," + location + ",")) {
                    assertEquals("", event.split(":", -1)[2],
                            "synthetic input must not invent a physical DOM code");
                    return;
                }
            }
            throw new AssertionError("Missing keydown " + code + " location " + location);
        }
    }

    private static final class KeyboardFrame extends TestFrame implements AutoCloseable {
        final CompletableFuture<Void> ready = new CompletableFuture<>();
        final CompletableFuture<Void> inputReady = new CompletableFuture<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        final Map<String, CompletableFuture<String>> titles = new ConcurrentHashMap<>();
        final Queue<CefKeyEvent> nativeEvents = new ConcurrentLinkedQueue<>();
        final Queue<CefKeyEvent> postEvents = new ConcurrentLinkedQueue<>();
        final Queue<String> injectedEvents = new ConcurrentLinkedQueue<>();
        final AtomicInteger canceled = new AtomicInteger();
        final AtomicInteger sampleHandled = new AtomicInteger();
        final CompletableFuture<Void> sampleHandledSignal = new CompletableFuture<>();
        private int sequence;
        private Timer inputReadyTimer;

        KeyboardFrame(boolean cancelShortcut, boolean sampleShortcuts) {
            // Native browser focus is set directly; this window need not take the user's focus.
            setAutoRequestFocus(false);
            setFocusableWindowState(false);
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    if (title.equals("READY")) ready.complete(null);
                    if (title.equals("INPUT_READY")) inputReady.complete(null);
                    if (title.startsWith("DIAG:")) System.out.println("KeyboardInputTest " + title);
                    if (title.startsWith("FAIL:")) {
                        AssertionError failure = new AssertionError(title);
                        ready.completeExceptionally(failure);
                        inputReady.completeExceptionally(failure);
                        for (CompletableFuture<String> result : titles.values())
                            result.completeExceptionally(failure);
                    }
                    for (Map.Entry<String, CompletableFuture<String>> entry : titles.entrySet()) {
                        if (title.startsWith(entry.getKey()))
                            entry.getValue().complete(title.substring(entry.getKey().length()));
                    }
                }
            });
            final tests.detailed.handler.KeyboardHandler sampleHandler =
                    sampleShortcuts ? new tests.detailed.handler.KeyboardHandler() : null;
            client_.addKeyboardHandler(new CefKeyboardHandlerAdapter() {
                @Override
                public boolean onPreKeyEvent(
                        CefBrowser browser, CefKeyEvent event, BoolRef shortcut) {
                    nativeEvents.add(event);
                    if (cancelShortcut && event.type != EventType.KEYEVENT_KEYUP
                            && (event.modifiers & EventFlags.EVENTFLAG_CONTROL_DOWN) != 0
                            && (event.windows_key_code == KeyEvent.VK_Q
                                    || event.character == '\u0011')) {
                        canceled.incrementAndGet();
                        return true;
                    }
                    return false;
                }

                @Override
                public boolean onKeyEvent(CefBrowser browser, CefKeyEvent event) {
                    postEvents.add(event);
                    boolean handled =
                            sampleHandler != null && sampleHandler.onKeyEvent(browser, event);
                    if (handled) {
                        sampleHandled.incrementAndGet();
                        sampleHandledSignal.complete(null);
                    }
                    return handled;
                }
            });
            addResource(URL, PAGE, "text/html");
            createBrowser(URL, true /* useOSR */);
            Component component = browser_.getUIComponent();
            KeyListener[] listeners = component.getKeyListeners();
            assertTrue(listeners.length > 0, "OSR native key listener is installed");
            for (KeyListener listener : listeners) component.removeKeyListener(listener);
            component.addKeyListener(new KeyAdapter() {
                private void forward(KeyEvent event) {
                    if (event.getWhen() != SYNTHETIC_TIME) return;
                    for (KeyListener listener : listeners) {
                        if (event.getID() == KeyEvent.KEY_TYPED)
                            listener.keyTyped(event);
                        else if (event.getID() == KeyEvent.KEY_PRESSED)
                            listener.keyPressed(event);
                        else
                            listener.keyReleased(event);
                    }
                }

                @Override
                public void keyTyped(KeyEvent event) {
                    forward(event);
                }

                @Override
                public void keyPressed(KeyEvent event) {
                    forward(event);
                }

                @Override
                public void keyReleased(KeyEvent event) {
                    forward(event);
                }
            });
            MouseListener[] mouseListeners = component.getMouseListeners();
            for (MouseListener listener : mouseListeners) component.removeMouseListener(listener);
            component.addMouseListener(new MouseAdapter() {
                private void forward(MouseEvent event) {
                    if (event.getWhen() != SYNTHETIC_TIME) return;
                    for (MouseListener listener : mouseListeners) {
                        if (event.getID() == MouseEvent.MOUSE_PRESSED)
                            listener.mousePressed(event);
                        else
                            listener.mouseReleased(event);
                    }
                }

                @Override
                public void mousePressed(MouseEvent event) {
                    forward(event);
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    forward(event);
                }
            });
        }

        void awaitInputReady() throws Exception {
            // Paint/DOM focus can precede renderer input activation during navigation.
            // Match CEF's keyboard tests: retry clicks until the page actually receives one.
            SwingUtilities.invokeAndWait(() -> {
                inputReadyTimer = new Timer(50, event -> {
                    if (inputReady.isDone()) {
                        inputReadyTimer.stop();
                    } else {
                        browser_.setFocus(true);
                        click(10, 10);
                    }
                });
                inputReadyTimer.setInitialDelay(0);
                inputReadyTimer.start();
            });
            try {
                inputReady.get(15, TimeUnit.SECONDS);
            } catch (TimeoutException failure) {
                diagnostic(0);
                throw failure;
            } finally {
                SwingUtilities.invokeAndWait(() -> inputReadyTimer.stop());
            }
        }

        void click(int x, int y) {
            assertTrue(SwingUtilities.isEventDispatchThread());
            Component component = browser_.getUIComponent();
            for (int type : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
                MouseEvent event = new MouseEvent(component, type, SYNTHETIC_TIME,
                        type == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0, x, y,
                        1, false, MouseEvent.BUTTON1);
                for (MouseListener listener : component.getMouseListeners()) {
                    if (type == MouseEvent.MOUSE_PRESSED)
                        listener.mousePressed(event);
                    else
                        listener.mouseReleased(event);
                }
            }
        }

        void diagnostic(int tag) {
            System.out.println("KeyboardInputTest injected " + injectedEvents);
            for (CefKeyEvent event : nativeEvents)
                System.out.println("KeyboardInputTest pre " + event);
            for (CefKeyEvent event : postEvents)
                System.out.println("KeyboardInputTest post " + event);
            CompletableFuture<String> snapshot = new CompletableFuture<>();
            titles.put("DIAG:" + tag + ":", snapshot);
            browser_.executeJavaScript(
                    "document.title='DIAG:" + tag + ":'+keyboardDiagnostic();", URL, 0);
            try {
                snapshot.get(2, TimeUnit.SECONDS);
            } catch (Exception unavailable) {
                System.out.println("KeyboardInputTest DOM diagnostic unavailable: " + unavailable);
            }
        }

        Result batch(String setup, Consumer<KeyboardFrame> input) throws Exception {
            return batch(setup, input, false);
        }

        Result batch(String setup, Consumer<KeyboardFrame> input, boolean waitForSampleSelection)
                throws Exception {
            int tag = ++sequence;
            CompletableFuture<String> armed = new CompletableFuture<>();
            CompletableFuture<String> result = new CompletableFuture<>();
            CompletableFuture<String> selected = new CompletableFuture<>();
            titles.put("ARMED:" + tag, armed);
            titles.put("RESULT:" + tag + ":", result);
            titles.put("SELECTED:" + tag, selected);
            browser_.executeJavaScript("prepare(" + tag + ",()=>{" + setup + "});", URL, 0);
            armed.get(10, TimeUnit.SECONDS);
            nativeEvents.clear();
            postEvents.clear();
            injectedEvents.clear();
            SwingUtilities.invokeAndWait(() -> {
                browser_.setFocus(true);
                input.accept(this);
                // Mouse and keyboard share the renderer input queue. A click cannot be
                // suppressed as a CHAR following a consumed keydown can be.
                if (!waitForSampleSelection) click(250, 20);
            });
            if (waitForSampleSelection) {
                // Post-renderer fallback and its resulting DOM selection precede the report.
                sampleHandledSignal.get(10, TimeUnit.SECONDS);
                selected.get(10, TimeUnit.SECONDS);
                SwingUtilities.invokeAndWait(() -> click(250, 20));
            }
            try {
                Result actual = new Result(result.get(10, TimeUnit.SECONDS));
                if (TestSetupContext.debugPrint()) diagnostic(tag);
                return actual;
            } catch (TimeoutException failure) {
                diagnostic(tag);
                throw failure;
            }
        }

        void event(int type, int code, char character, int modifiers, int location) {
            assertTrue(SwingUtilities.isEventDispatchThread());
            Component component = browser_.getUIComponent();
            KeyEvent event = new KeyEvent(
                    component, type, SYNTHETIC_TIME, modifiers, code, character, location);
            injectedEvents.add(type + ":vk=" + code + ":char=" + Integer.toHexString(character)
                    + ":mods=" + modifiers + ":location=" + location);
            for (KeyListener listener : component.getKeyListeners()) {
                if (type == KeyEvent.KEY_TYPED)
                    listener.keyTyped(event);
                else if (type == KeyEvent.KEY_PRESSED)
                    listener.keyPressed(event);
                else
                    listener.keyReleased(event);
            }
        }

        void typed(String text) {
            for (char character : text.toCharArray())
                event(KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, character, 0,
                        KeyEvent.KEY_LOCATION_UNKNOWN);
        }

        void raw(int code, char character) {
            event(KeyEvent.KEY_PRESSED, code, character, 0, KeyEvent.KEY_LOCATION_STANDARD);
            event(KeyEvent.KEY_RELEASED, code, character, 0, KeyEvent.KEY_LOCATION_STANDARD);
        }

        void key(int code, char character) {
            key(code, character, 0, KeyEvent.KEY_LOCATION_STANDARD);
        }

        void key(int code, char character, int modifiers, int location) {
            event(KeyEvent.KEY_PRESSED, code, character, modifiers, location);
            event(KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, character, modifiers,
                    KeyEvent.KEY_LOCATION_UNKNOWN);
            event(KeyEvent.KEY_RELEASED, code, character, modifiers, location);
        }

        @Override
        protected void cleanupTest() {
            super.cleanupTest();
            closed.complete(null);
        }

        @Override
        public void close() throws Exception {
            try {
                if (inputReadyTimer != null)
                    SwingUtilities.invokeAndWait(() -> inputReadyTimer.stop());
                SwingUtilities.invokeAndWait(this::terminateTest);
                closed.get(10, TimeUnit.SECONDS);
            } finally {
                SwingUtilities.invokeAndWait(this::dispose);
            }
        }
    }

    private void withFrame(boolean cancelShortcut, FrameTest test) throws Exception {
        withFrame(cancelShortcut, false, test);
    }

    private void withFrame(boolean cancelShortcut, boolean sampleShortcuts, FrameTest test)
            throws Exception {
        AtomicReference<KeyboardFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(
                () -> frame.set(new KeyboardFrame(cancelShortcut, sampleShortcuts)));
        try (KeyboardFrame current = frame.get()) {
            current.ready.get(10, TimeUnit.SECONDS);
            current.awaitInputReady();
            test.run(current);
        }
    }

    private interface FrameTest {
        void run(KeyboardFrame frame) throws Exception;
    }

    @Test
    void typedUnicodePreservesLayoutIndependentCharacters() throws Exception {
        withFrame(false,
                frame
                -> frame.batch("",
                                input
                                -> input.typed(
                                        "\u00e1\u00f1\u0416\u044f\u0e44\u0e17\u0e22\uff21\uff22"))
                           .text("\u00e1\u00f1\u0416\u044f\u0e44\u0e17\u0e22\uff21\uff22"));
    }

    @Test
    void typedSurrogateUnitsPreserveSupplementaryText() throws Exception {
        withFrame(false,
                frame
                -> frame.batch("", input -> input.typed("a\ud83d\ude00b")).text("a\ud83d\ude00b"));
    }

    @Test
    void shiftedSymbolsAndInternationalUppercaseUseAwtText() throws Exception {
        withFrame(false, frame -> {
            Result result = frame.batch("", input -> {
                input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_SHIFT, KeyEvent.CHAR_UNDEFINED,
                        InputEvent.SHIFT_DOWN_MASK, KeyEvent.KEY_LOCATION_LEFT);
                input.key(KeyEvent.VK_1, '!', InputEvent.SHIFT_DOWN_MASK,
                        KeyEvent.KEY_LOCATION_STANDARD);
                input.key(KeyEvent.VK_1, '1', InputEvent.SHIFT_DOWN_MASK,
                        KeyEvent.KEY_LOCATION_STANDARD);
                input.key(KeyEvent.VK_E, '\u00c9', InputEvent.SHIFT_DOWN_MASK,
                        KeyEvent.KEY_LOCATION_STANDARD);
                input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_SHIFT, KeyEvent.CHAR_UNDEFINED, 0,
                        KeyEvent.KEY_LOCATION_LEFT);
                input.key(KeyEvent.VK_A, 'a');
                input.key(KeyEvent.VK_A, 'A');
            });
            result.text("!1\u00c9aA");
            assertTrue(result.hasLogicalKey("!", true));
            assertTrue(result.hasLogicalKey("1", true));
            assertTrue(result.hasLogicalKey("\u00c9", true));
        });
    }

    @Test
    void altGraphTypesEmailAndCurrencyWithBothAwtModifierForms() throws Exception {
        withFrame(false, frame -> {
            for (boolean controlAndAlt : new boolean[] {false, true}) {
                int modifiers = InputEvent.ALT_GRAPH_DOWN_MASK;
                if (controlAndAlt)
                    modifiers |= InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK;
                final int held = modifiers;
                Result result = frame.batch("", input -> {
                    input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_ALT_GRAPH,
                            KeyEvent.CHAR_UNDEFINED, held, KeyEvent.KEY_LOCATION_RIGHT);
                    input.key(KeyEvent.VK_Q, '@', held, KeyEvent.KEY_LOCATION_STANDARD);
                    input.key(KeyEvent.VK_E, '\u20ac', held, KeyEvent.KEY_LOCATION_STANDARD);
                    input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_ALT_GRAPH,
                            KeyEvent.CHAR_UNDEFINED, 0, KeyEvent.KEY_LOCATION_RIGHT);
                    input.key(KeyEvent.VK_A, 'a');
                });
                result.text("@\u20aca");
                result.altGraphKey("@", controlAndAlt);
                result.altGraphKey("\u20ac", controlAndAlt);
            }
        });
    }

    @Test
    void shiftSelectionDeleteAndReverseTabPreserveEditingAndFocus() throws Exception {
        withFrame(false, frame -> {
            Result selected =
                    frame.batch("editor.value='abcd';editor.setSelectionRange(3,3);", input -> {
                        input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_SHIFT,
                                KeyEvent.CHAR_UNDEFINED, InputEvent.SHIFT_DOWN_MASK,
                                KeyEvent.KEY_LOCATION_LEFT);
                        for (int i = 0; i < 2; i++) {
                            input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_LEFT,
                                    KeyEvent.CHAR_UNDEFINED, InputEvent.SHIFT_DOWN_MASK,
                                    KeyEvent.KEY_LOCATION_STANDARD);
                            input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_LEFT,
                                    KeyEvent.CHAR_UNDEFINED, InputEvent.SHIFT_DOWN_MASK,
                                    KeyEvent.KEY_LOCATION_STANDARD);
                        }
                        input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_SHIFT,
                                KeyEvent.CHAR_UNDEFINED, 0, KeyEvent.KEY_LOCATION_LEFT);
                    });
            selected.text("abcd");
            assertEquals("1", selected.fields[1]);
            assertEquals("3", selected.fields[2]);
            Result deleted =
                    frame.batch("editor.value='abcd';editor.setSelectionRange(1,3);", input -> {
                        input.raw(KeyEvent.VK_DELETE, KeyEvent.CHAR_UNDEFINED);
                        input.key(KeyEvent.VK_TAB, '\t');
                        input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_SHIFT,
                                KeyEvent.CHAR_UNDEFINED, InputEvent.SHIFT_DOWN_MASK,
                                KeyEvent.KEY_LOCATION_LEFT);
                        input.key(KeyEvent.VK_TAB, '\t', InputEvent.SHIFT_DOWN_MASK,
                                KeyEvent.KEY_LOCATION_STANDARD);
                        input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_SHIFT,
                                KeyEvent.CHAR_UNDEFINED, 0, KeyEvent.KEY_LOCATION_LEFT);
                    });
            deleted.text("ad");
            assertEquals("editor", deleted.fields[3], "Shift+Tab returns to the editor");
            Result navigation = frame.batch("editor.value='one\\ntwo';", input -> {
                input.raw(KeyEvent.VK_HOME, KeyEvent.CHAR_UNDEFINED);
                input.raw(KeyEvent.VK_END, KeyEvent.CHAR_UNDEFINED);
                input.raw(KeyEvent.VK_PAGE_UP, KeyEvent.CHAR_UNDEFINED);
                input.raw(KeyEvent.VK_PAGE_DOWN, KeyEvent.CHAR_UNDEFINED);
            });
            navigation.text("one\ntwo");
            for (String key : new String[] {"Home", "End", "PageUp", "PageDown"})
                assertTrue(navigation.hasLogicalKey(key, true), "navigation key " + key);
        });
    }

    @Test
    void keypadEnterAndExtendedFunctionShortcutsKeepNamedIdentity() throws Exception {
        withFrame(false, frame -> {
            Result result = frame.batch("", input -> {
                input.raw(KeyEvent.VK_F13, KeyEvent.CHAR_UNDEFINED);
                input.raw(KeyEvent.VK_F24, KeyEvent.CHAR_UNDEFINED);
                input.key(KeyEvent.VK_ENTER, '\n', 0, KeyEvent.KEY_LOCATION_STANDARD);
                input.key(KeyEvent.VK_ENTER, '\r', 0, KeyEvent.KEY_LOCATION_NUMPAD);
                input.key(KeyEvent.VK_NUMPAD2, '2', 0, KeyEvent.KEY_LOCATION_NUMPAD);
            });
            result.text("\n\n2");
            assertTrue(result.hasLogicalKey("F13", true));
            assertTrue(result.hasLogicalKey("F24", true));
            assertTrue(result.hasKey(DOM_ENTER_KEY_CODE, 0, true));
            assertTrue(result.hasKey(DOM_ENTER_KEY_CODE, DOM_LOCATION_NUMPAD, true));
            int enters = 0;
            for (String press : result.fields[6].split(";"))
                if (press.equals(hex("Enter") + ":13")) enters++;
            assertEquals(2, enters, "main and keypad Enter both emit named CR keypresses");
        });
    }

    @Test
    void rawMetadataDoesNotInsertTextAndTypedInputInsertsOnce() throws Exception {
        withFrame(false, frame -> {
            Result raw = frame.batch("", input -> {
                input.raw(KeyEvent.VK_A, 'a');
                input.raw(KeyEvent.VK_B, KeyEvent.CHAR_UNDEFINED);
                input.raw(KeyEvent.VK_UNDEFINED, KeyEvent.CHAR_UNDEFINED);
            });
            raw.text("");
            assertTrue(raw.hasKey(KeyEvent.VK_A, 0, true));
            assertTrue(raw.hasKey(KeyEvent.VK_A, 0, false));
            assertTrue(raw.hasLogicalKey("a", true));
            raw.syntheticCodeIsEmpty(KeyEvent.VK_A, 0);
            frame.batch("", input -> input.key(KeyEvent.VK_A, 'a')).text("a");
            Result controlBracket = frame.batch("", input -> {
                input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED,
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.KEY_LOCATION_LEFT);
                input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_OPEN_BRACKET, '\u001b',
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.KEY_LOCATION_STANDARD);
                input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_OPEN_BRACKET, '\u001b',
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.KEY_LOCATION_STANDARD);
                input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED, 0,
                        KeyEvent.KEY_LOCATION_LEFT);
            });
            controlBracket.text("");
            assertTrue(controlBracket.hasLogicalKey("[", true));
            assertFalse(
                    controlBracket.hasLogicalKey("Escape", true), "Ctrl+[ is not Escape metadata");
        });
    }

    @Test
    void editingAndNavigationKeepCharacterAndRawEventsSeparate() throws Exception {
        withFrame(false, frame -> {
            Result result = frame.batch("", input -> {
                input.typed("ab");
                input.raw(KeyEvent.VK_LEFT, KeyEvent.CHAR_UNDEFINED);
                input.key(KeyEvent.VK_BACK_SPACE, '\b');
                input.raw(KeyEvent.VK_RIGHT, KeyEvent.CHAR_UNDEFINED);
                input.key(KeyEvent.VK_ENTER, '\n');
                input.typed("c");
                input.raw(KeyEvent.VK_UP, KeyEvent.CHAR_UNDEFINED);
                input.raw(KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED);
                input.key(KeyEvent.VK_TAB, '\t');
            });
            result.text("b\nc");
            assertEquals("next", result.fields[3], "Tab moves focus instead of inserting text");
            assertTrue(result.fields[6].contains(hex("Enter") + ":13"),
                    "typed Enter has the DOM key and CR character");
            // Browsers may omit keypress for Tab; any emitted Tab must retain its named key.
            for (String press : result.fields[6].split(";"))
                if (press.endsWith(":9")) assertEquals(hex("Tab") + ":9", press);
            for (int code : new int[] {
                         KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN})
                assertTrue(result.hasKey(code, 0, true), "DOM navigation key " + code);
        });
    }

    @Test
    void modifierLocationsAndAltGraphAreMetadataOnly() throws Exception {
        withFrame(false, frame -> {
            int[] codes = {
                    KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_META};
            int[] masks = {InputEvent.SHIFT_DOWN_MASK, InputEvent.CTRL_DOWN_MASK,
                    InputEvent.ALT_DOWN_MASK, InputEvent.META_DOWN_MASK};
            Result result = frame.batch("", input -> {
                for (int i = 0; i < codes.length; i++) {
                    for (int location :
                            new int[] {KeyEvent.KEY_LOCATION_LEFT, KeyEvent.KEY_LOCATION_RIGHT}) {
                        input.event(KeyEvent.KEY_PRESSED, codes[i], KeyEvent.CHAR_UNDEFINED,
                                masks[i], location);
                        input.event(KeyEvent.KEY_RELEASED, codes[i], KeyEvent.CHAR_UNDEFINED, 0,
                                location);
                    }
                }
                input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_ALT_GRAPH, KeyEvent.CHAR_UNDEFINED,
                        InputEvent.ALT_GRAPH_DOWN_MASK, KeyEvent.KEY_LOCATION_RIGHT);
                input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_ALT_GRAPH, KeyEvent.CHAR_UNDEFINED,
                        0, KeyEvent.KEY_LOCATION_RIGHT);
            });
            result.text("");
            List<CefKeyEvent> pressed = new ArrayList<>();
            for (CefKeyEvent event : frame.nativeEvents)
                if (event.type == EventType.KEYEVENT_RAWKEYDOWN) pressed.add(event);
            assertEquals(9, pressed.size(), "each standalone modifier reaches CEF");
            int[] flags = {EventFlags.EVENTFLAG_SHIFT_DOWN, EventFlags.EVENTFLAG_CONTROL_DOWN,
                    EventFlags.EVENTFLAG_ALT_DOWN, EventFlags.EVENTFLAG_COMMAND_DOWN};
            for (int i = 0; i < 8; i++) {
                int locationFlag =
                        (i % 2 == 0) ? EventFlags.EVENTFLAG_IS_LEFT : EventFlags.EVENTFLAG_IS_RIGHT;
                assertTrue((pressed.get(i).modifiers & locationFlag) != 0, "native key location");
                assertTrue((pressed.get(i).modifiers & flags[i / 2]) != 0, "native modifier state");
                assertEquals(0, pressed.get(i).character, "modifier must not carry typed text");
            }
            assertTrue((pressed.get(8).modifiers & ALTGR_DOWN) != 0, "AltGraph modifier state");
            assertTrue((pressed.get(8).modifiers & EventFlags.EVENTFLAG_IS_RIGHT) != 0);
            for (int code : new int[] {KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL, KeyEvent.VK_ALT}) {
                assertTrue(result.hasKey(code, DOM_LOCATION_LEFT, true));
                assertTrue(result.hasKey(code, DOM_LOCATION_RIGHT, true));
            }
        });
    }

    @Test
    void deadKeyDoesNotInsertBeforeComposedCharacter() throws Exception {
        withFrame(false, frame -> {
            Result dead = frame.batch(
                    "", input -> input.raw(KeyEvent.VK_DEAD_ACUTE, KeyEvent.CHAR_UNDEFINED));
            dead.text("");
            assertTrue(dead.hasLogicalKey("Dead", true), "dead key retains its logical identity");
            frame.batch("", input -> {
                     input.raw(KeyEvent.VK_DEAD_ACUTE, KeyEvent.CHAR_UNDEFINED);
                     input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_A, 'a', 0,
                             KeyEvent.KEY_LOCATION_STANDARD);
                     input.typed("\u00e1");
                     input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_A, 'a', 0,
                             KeyEvent.KEY_LOCATION_STANDARD);
                 }).text("\u00e1");
        });
    }

    @Test
    void namedFunctionAndKeypadInputKeepLogicalIdentity() throws Exception {
        withFrame(false, frame -> {
            Result result = frame.batch("", input -> {
                input.raw(KeyEvent.VK_F8, KeyEvent.CHAR_UNDEFINED);
                input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_NUMPAD1, '1', 0,
                        KeyEvent.KEY_LOCATION_NUMPAD);
                input.typed("1");
                input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_NUMPAD1, '1', 0,
                        KeyEvent.KEY_LOCATION_NUMPAD);
            });
            result.text("1");
            assertTrue(result.hasLogicalKey("F8", true));
            assertTrue(result.hasLogicalKey("1", true));
            assertTrue(result.hasKey(KeyEvent.VK_NUMPAD1, DOM_LOCATION_NUMPAD, true));
            result.syntheticCodeIsEmpty(KeyEvent.VK_F8, 0);
            boolean keypad = false;
            for (CefKeyEvent event : frame.nativeEvents) {
                if (event.type == EventType.KEYEVENT_RAWKEYDOWN
                        && event.windows_key_code == KeyEvent.VK_NUMPAD1) {
                    assertTrue((event.modifiers & EventFlags.EVENTFLAG_IS_KEY_PAD) != 0);
                    keypad = true;
                }
            }
            assertTrue(keypad, "keypad key reached native handler with keypad location");
        });
    }

    @Test
    void macCommandSelectAllPreservesSampleFallbackMetadata() throws Exception {
        assumeTrue(OS.isMacintosh(), "Command editing fallback is specific to macOS");
        withFrame(false, true, frame -> {
            Result result = frame.batch(
                    "editor.value='select me';editor.setSelectionRange(9,9);", input -> {
                        input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_META, KeyEvent.CHAR_UNDEFINED,
                                InputEvent.META_DOWN_MASK, KeyEvent.KEY_LOCATION_LEFT);
                        input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_A, 'a',
                                InputEvent.META_DOWN_MASK, KeyEvent.KEY_LOCATION_STANDARD);
                        input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_A, 'a',
                                InputEvent.META_DOWN_MASK, KeyEvent.KEY_LOCATION_STANDARD);
                        input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_META,
                                KeyEvent.CHAR_UNDEFINED, 0, KeyEvent.KEY_LOCATION_LEFT);
                    }, true);
            result.text("select me");
            assertEquals("0", result.fields[1]);
            assertEquals("9", result.fields[2]);
            assertTrue(frame.sampleHandled.get() > 0,
                    "actual sample handled a post-renderer callback, not a fabricated event");
            boolean observed = false;
            for (CefKeyEvent event : frame.postEvents) {
                if (event.type == EventType.KEYEVENT_RAWKEYDOWN
                        && event.windows_key_code == KeyEvent.VK_A
                        && (event.modifiers & EventFlags.EVENTFLAG_COMMAND_DOWN) != 0) {
                    assertEquals('a', event.unmodified_character);
                    observed = true;
                }
            }
            assertTrue(observed, "native post-renderer Command+A metadata reached the sample");
        });
    }

    @Test
    void preKeyHandlerCanCancelShortcutWithoutDroppingFollowingText() throws Exception {
        withFrame(true, frame -> {
            Result result = frame.batch("", input -> {
                input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED,
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.KEY_LOCATION_LEFT);
                input.event(KeyEvent.KEY_PRESSED, KeyEvent.VK_Q, '\u0011',
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.KEY_LOCATION_STANDARD);
                input.event(KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, '\u0011',
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.KEY_LOCATION_UNKNOWN);
                input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_Q, '\u0011',
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.KEY_LOCATION_STANDARD);
                input.event(KeyEvent.KEY_RELEASED, KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED, 0,
                        KeyEvent.KEY_LOCATION_LEFT);
                // A consumed keydown suppresses its related CHARs until a new keydown.
                input.key(KeyEvent.VK_N, '\u00f1');
            });
            result.text("\u00f1");
            assertTrue(frame.canceled.get() > 0, "native pre-key handler received the shortcut");
            assertFalse(result.hasKey(KeyEvent.VK_Q, 0, true), "canceled keydown reached DOM");
        });
    }
}
