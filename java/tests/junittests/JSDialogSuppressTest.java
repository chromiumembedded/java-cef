// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.callback.CefJSDialogCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefJSDialogHandlerAdapter;
import org.cef.misc.BoolRef;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

// Tests the result of CefJSDialogHandler.onJSDialog().
@ExtendWith(TestSetupExtension.class)
class JSDialogSuppressTest {
    private static final String TEST_URL = "https://js-dialog.test/test.html";
    private static final String TEST_CONTENT =
            "<html><body><script>document.title='DONE '+prompt('x')</script></body></html>";

    private enum Answer { NONE, AT_ONCE, LATER }

    // Stores |suppress| when the page opens a prompt. Returns true if there is an
    // |answer|. Checks what the page gets.
    private static void runPrompt(Answer answer, boolean suppress, String expected) {
        int[] dialogs = {0};
        String[] title = {null};
        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                client_.addJSDialogHandler(new CefJSDialogHandlerAdapter() {
                    @Override
                    public boolean onJSDialog(CefBrowser browser, String origin_url,
                            JSDialogType dialog_type, String message_text,
                            String default_prompt_text, CefJSDialogCallback callback,
                            BoolRef suppress_message) {
                        dialogs[0]++;
                        suppress_message.set(suppress);
                        if (answer == Answer.AT_ONCE) callback.Continue(true, "answer");
                        // From another thread, CEF gets the answer after this method returns.
                        if (answer == Answer.LATER)
                            new Thread(() -> callback.Continue(true, "answer")).start();
                        return answer != Answer.NONE;
                    }
                });
                client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                    @Override
                    public void onTitleChange(CefBrowser browser, String newTitle) {
                        if (!newTitle.startsWith("DONE")) return;
                        title[0] = newTitle;
                        terminateTest();
                    }
                });
                addResource(TEST_URL, TEST_CONTENT, "text/html");
                createBrowser(TEST_URL);
                super.setupTest();
            }
        };
        frame.awaitCompletion();
        assertEquals(1, dialogs[0]);
        assertEquals("DONE " + expected, title[0]);
    }

    @Test
    void handledDialog() {
        runPrompt(Answer.AT_ONCE, false, "answer");
    }

    // The return value counts and suppress_message is ignored, with an error in the
    // log. Runs in a child JVM to have a log file of its own, and because
    // the process ends if CEF gets both values.
    @Test
    @DisabledOnOs(OS.MAC) // The child JVM would need the app bundle.
    void handledDialogWithSuppressMessage() throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        File output = dir.resolve("output.txt").toFile();
        File log = dir.resolve("cef.log").toFile();
        // Use a file, not a pipe: CEF helper processes inherit the stream.
        Process child = new ProcessBuilder(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "-XX:+IgnoreUnrecognizedVMOptions",
                "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
                "-Djava.library.path=" + System.getProperty("java.library.path"),
                "-XX:ErrorFile=" + dir.resolve("hs_err.log"), "-cp",
                System.getProperty("java.class.path") + File.pathSeparator + location(CefApp.class)
                        + File.pathSeparator + location(Child.class),
                Child.class.getName(), dir.resolve("cache").toString(), log.toString())
                                .redirectErrorStream(true)
                                .redirectOutput(output)
                                .start();
        try {
            child.waitFor(60, TimeUnit.SECONDS);
            String text = read(output);
            System.out.println(text);
            assertTrue(text.contains("RESULT passed"), "The child did not finish");
            // One error for each of the two dialogs with both values set.
            assertEquals(2, read(log).split("CefJSDialogHandler.onJSDialog", -1).length - 1);
        } finally {
            child.destroyForcibly();
            // CEF helper processes can still write to |dir| for a moment.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!deleteTree(dir.toFile()) && System.nanoTime() < deadline) Thread.sleep(50);
        }
    }

    @Test
    void suppressedDialog() {
        runPrompt(Answer.NONE, true, "null");
    }

    private static String location(Class<?> cls) throws Exception {
        return new File(cls.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static boolean deleteTree(File file) {
        File[] children = Files.isSymbolicLink(file.toPath()) ? null : file.listFiles();
        if (children != null)
            for (File child : children) deleteTree(child);
        return file.delete();
    }

    public static class Child {
        public static void main(String[] args) {
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[0];
            settings.log_file = args[1];
            CefApp.getInstance(settings);
            runPrompt(Answer.AT_ONCE, false, "answer");
            runPrompt(Answer.AT_ONCE, true, "answer");
            runPrompt(Answer.LATER, true, "answer");
            System.out.println("RESULT passed");
            System.out.flush();
            Runtime.getRuntime().halt(0);
        }
    }
}
