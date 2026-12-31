// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jogamp.common.GlueGenVersion;
import com.jogamp.opengl.GLProfile;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefLoadHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

// A windowed browser must close and call onBeforeClose() when its frame is disposed
// directly after close(true).
class WindowedDisposeAfterCloseTest {
    @Test
    void disposeFrameAfterClose() throws Exception {
        assertTrue(runChild("direct").contains("RESULT closed"), "A browser did not close");
    }

    // Control: dispose the frame after onBeforeClose().
    @Test
    void disposeFrameAfterOnBeforeClose() throws Exception {
        assertTrue(runChild("later").contains("RESULT closed"), "A browser did not close");
    }

    // The close starts after the frame is gone.
    @DisabledOnOs(OS.WINDOWS) // Hangs on Windows, where setParent() is different.
    @Test
    void disposeFrameWhileUiThreadIsBusy() throws Exception {
        assertTrue(runChild("busy").contains("RESULT closed"), "A browser did not close");
    }

    // A browser whose component was never displayed.
    @Test
    void closeBeforeDisplay() throws Exception {
        assertTrue(runChild("hidden").contains("RESULT closed"), "A browser did not close");
    }

    // Moving a browser between frames must not lose its window.
    @DisabledOnOs(OS.WINDOWS) // Hangs on Windows, where setParent() is different.
    @Test
    void moveBetweenFrames() throws Exception {
        assertTrue(runChild("move").contains("RESULT closed"), "A browser did not close");
    }

    // Runs |mode| in a child JVM, which ends by itself, and returns its output.
    private static String runChild(String mode) throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        try {
            return runChild(dir, mode);
        } finally {
            delete(dir);
        }
    }

    private static String runChild(Path dir, String mode) throws Exception {
        File output = dir.resolve("output.txt").toFile();
        Process child = startChild(dir, mode, output);
        try {
            if (!child.waitFor(60, TimeUnit.SECONDS))
                System.out.println("Child did not exit");
            else
                System.out.println("exit code " + child.exitValue());
            File crash = dir.resolve("hs_err.log").toFile();
            if (crash.exists()) {
                // The start of the file has the crash location and stacks.
                String text = new String(Files.readAllBytes(crash.toPath()));
                System.out.println(text.split("siginfo:")[0]);
            }
            return read(output);
        } finally {
            child.destroyForcibly();
        }
    }

    // CEF helper processes can still write to |dir| for a moment.
    private static void delete(Path dir) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!deleteTree(dir.toFile()) && System.nanoTime() < deadline) Thread.sleep(50);
    }

    private static boolean deleteTree(File file) {
        File[] children = Files.isSymbolicLink(file.toPath()) ? null : file.listFiles();
        if (children != null)
            for (File child : children) deleteTree(child);
        return file.delete();
    }

    private static Process startChild(Path dir, String mode, File output) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "-Djava.library.path=" + System.getProperty("java.library.path"),
                "-XX:ErrorFile=" + dir.resolve("hs_err.log"), "-cp",
                location(CefApp.class) + File.pathSeparator + location(Child.class)
                        + File.pathSeparator + location(GlueGenVersion.class) + File.pathSeparator
                        + location(GLProfile.class),
                Child.class.getName(), mode, dir.resolve("cache").toString());
        // Use a file, not a pipe: CEF helper processes inherit the stream.
        return builder.redirectErrorStream(true).redirectOutput(output).start();
    }

    private static String location(Class<?> cls) throws Exception {
        return new File(cls.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    private static String read(File output) throws Exception {
        String text = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
        System.out.println(text);
        return text;
    }

    // Child process entry point. Applications without off-screen browsers turn off
    // windowless rendering, which the other tests in this JVM need.
    public static class Child {
        private static final int ROUNDS = 10;
        private static final int MOVES = 20;

        public static void main(String[] args) throws Exception {
            startWatchdog();
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = false;
            settings.root_cache_path = args[1];
            CefApp.getInstance(settings);
            for (int i = 1; i <= ROUNDS; i++) {
                System.out.println("browser " + i);
                System.out.flush();
                openAndClose(args[0]);
            }
            finish("closed");
        }

        // Does not return if onBeforeClose() is not called.
        private static void openAndClose(String mode) throws Exception {
            CountDownLatch loaded = new CountDownLatch(1);
            CountDownLatch disposed = new CountDownLatch(1);
            CountDownLatch closed = new CountDownLatch(1);
            CountDownLatch moved = new CountDownLatch(MOVES);
            CefClient client = CefApp.getInstance().createClient();
            client.addLoadHandler(new CefLoadHandlerAdapter() {
                @Override
                public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                    loaded.countDown();
                    if (!mode.equals("busy")) return;
                    try {
                        disposed.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
                @Override
                public void onAfterParentChanged(CefBrowser browser) {
                    moved.countDown();
                }

                @Override
                public void onBeforeClose(CefBrowser browser) {
                    closed.countDown();
                }
            });
            JFrame window = new JFrame();
            CefBrowser[] browser = {null};
            SwingUtilities.invokeAndWait(() -> {
                browser[0] = client.createBrowser("data:text/html,test", false, false);
                if (mode.equals("hidden")) {
                    browser[0].createImmediately();
                    return;
                }
                window.add(browser[0].getUIComponent());
                window.setSize(400, 300);
                window.setVisible(true);
            });
            loaded.await();
            if (mode.equals("move")) {
                JFrame other = new JFrame();
                SwingUtilities.invokeAndWait(() -> other.setVisible(true));
                for (int i = 0; i < MOVES; i++) {
                    JFrame target = i % 2 == 0 ? other : window;
                    SwingUtilities.invokeAndWait(() -> target.add(browser[0].getUIComponent()));
                }
                moved.await();
            }
            SwingUtilities.invokeAndWait(() -> {
                browser[0].close(true);
                if (mode.equals("direct") || mode.equals("busy")) window.dispose();
                disposed.countDown();
            });
            System.out.println("closing");
            System.out.flush();
            closed.await();
            System.out.println("onBeforeClose");
            if (mode.equals("later") || mode.equals("move"))
                SwingUtilities.invokeAndWait(window::dispose);
        }

        private static void finish(String result) {
            System.out.println("RESULT " + result);
            System.out.flush();
            Runtime.getRuntime().halt(0);
        }

        // Ends a child that hangs, after showing which locks its threads hold.
        private static void startWatchdog() {
            Thread watchdog = new Thread(() -> {
                try {
                    Thread.sleep(20000);
                } catch (InterruptedException e) {
                    return;
                }
                System.out.println("HANG state=" + CefApp.getState());
                ThreadMXBean threads = ManagementFactory.getThreadMXBean();
                System.out.println(
                        "deadlocked=" + Arrays.toString(threads.findDeadlockedThreads()));
                for (ThreadInfo info : threads.dumpAllThreads(true, true)) print(info);
                System.out.flush();
                Runtime.getRuntime().halt(3);
            }, "watchdog");
            watchdog.setDaemon(true);
            watchdog.start();
        }

        private static void print(ThreadInfo info) {
            StringBuilder text = new StringBuilder();
            text.append('"').append(info.getThreadName()).append("\" id=");
            text.append(info.getThreadId()).append(' ').append(info.getThreadState());
            if (info.getLockName() != null) {
                text.append(" waiting for ").append(info.getLockName());
                text.append(" held by \"").append(info.getLockOwnerName()).append('"');
            }
            StackTraceElement[] stack = info.getStackTrace();
            for (int i = 0; i < stack.length; i++) {
                text.append("\n    at ").append(stack[i]);
                for (MonitorInfo monitor : info.getLockedMonitors())
                    if (monitor.getLockedStackDepth() == i)
                        text.append("\n    - locked ").append(monitor);
            }
            // Leave out JVM and AWT service threads.
            if (info.getThreadId() == Thread.currentThread().getId()) return;
            if (text.indexOf("org.cef.") >= 0 || text.indexOf("junittests") >= 0
                    || info.getThreadName().startsWith("AWT-EventQueue"))
                System.out.println(text);
        }
    }
}
