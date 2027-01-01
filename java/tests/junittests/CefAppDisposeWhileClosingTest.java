// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jogamp.common.GlueGenVersion;
import com.jogamp.opengl.GLProfile;

import org.cef.CefApp;
import org.cef.CefApp.CefAppState;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefRequestContext;
import org.cef.handler.CefAppHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.awt.DefaultKeyboardFocusManager;
import java.awt.KeyboardFocusManager;
import java.beans.PropertyChangeListener;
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
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.SwingUtilities;

// CefApp.dispose() on one thread must not deadlock with the close of a client's
// last browser on the CEF UI thread, and must finish each client exactly once.
@DisabledOnOs(OS.MAC) // The child JVM would need the app bundle.
class CefAppDisposeWhileClosingTest {
    @Test
    void disposeWhileLastBrowserCloses() throws Exception {
        assertFinishedOnce(runChild("during"));
    }

    // The browser closes inside CefClient.dispose(), which then still holds the
    // client's lock when the client finishes.
    @Test
    void disposeWhileClientClosesItsBrowser() throws Exception {
        assertFinishedOnce(runChild("nested"));
    }

    @Test
    void disposeWithOpenBrowser() throws Exception {
        assertFinishedOnce(runChild("open"));
    }

    @Test
    void disposeAfterLastBrowserClosed() throws Exception {
        assertFinishedOnce(runChild("after"));
    }

    // Clients without a browser finish inside the loop of CefApp.dispose().
    @Test
    void disposeSeveralClients() throws Exception {
        String output = runChild("several");
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
        assertTrue(output.contains("finished=3 "), "clients were not finished exactly once");
    }

    private static void assertFinishedOnce(String output) {
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
        assertTrue(output.contains("finished=1 "), "client was not finished exactly once");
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
                "-XX:+IgnoreUnrecognizedVMOptions",
                "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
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

    // Child process entry point. CefApp is a per-process singleton, so each
    // scenario needs its own JVM.
    public static class Child {
        private static final CountDownLatch terminated_ = new CountDownLatch(1);

        public static void main(String[] args) throws Exception {
            String mode = args[0];
            startWatchdog();
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefApp.addAppHandler(new CefAppHandlerAdapter(null) {
                @Override
                public void stateHasChanged(CefAppState state) {
                    if (state == CefAppState.TERMINATED) terminated_.countDown();
                }
            });
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[1];
            boolean during = mode.equals("during") || mode.equals("nested");
            PausingFocusManager focusManager = new PausingFocusManager(Thread.currentThread());
            KeyboardFocusManager.setCurrentKeyboardFocusManager(focusManager);
            CefApp app = CefApp.getInstance(settings);
            CefClient client = app.createClient();
            CountDownLatch created = new CountDownLatch(1);
            client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
                @Override
                public void onAfterCreated(CefBrowser browser) {
                    created.countDown();
                }
            });
            client.createBrowser("about:blank", true, false).createImmediately();
            created.await();

            if (mode.equals("several")) {
                app.createClient();
                app.createClient();
            }
            focusManager.armed_ = during;
            if (mode.equals("nested"))
                SwingUtilities.invokeLater(client::dispose);
            else if (!mode.equals("open") && !mode.equals("several"))
                client.dispose();
            if (during) focusManager.paused_.await();
            if (mode.equals("after")) {
                // The client finishes on the EDT, so it is done once the EDT runs another
                // task.
                while (focusManager.finished_.get() == 0) Thread.sleep(10);
                SwingUtilities.invokeAndWait(() -> {});
            }
            // Browser creation caches the global context.
            CefRequestContext.getGlobalContext().dispose();
            app.dispose();
            terminated_.await();
            System.out.println("finished=" + focusManager.finished_.get() + " time(s)");
            // Disposing the client again must be harmless, even now. The controls leave
            // this out.
            if (during) client.dispose();
            finish("terminated");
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

        // CefClient removes its focus listener while it cleans up after its last
        // browser. Count that, and pause that step until |disposer| is blocked, to
        // make the timing repeatable.
        private static class PausingFocusManager extends DefaultKeyboardFocusManager {
            private final CountDownLatch paused_ = new CountDownLatch(1);
            private final AtomicInteger finished_ = new AtomicInteger();
            private final Thread disposer_;
            private volatile boolean armed_ = false;

            PausingFocusManager(Thread disposer) {
                disposer_ = disposer;
            }

            @Override
            public void removePropertyChangeListener(PropertyChangeListener listener) {
                super.removePropertyChangeListener(listener);
                if (listener == null || !listener.getClass().getName().startsWith("org.cef."))
                    return;
                finished_.incrementAndGet();
                if (!armed_ || paused_.getCount() == 0) return;
                paused_.countDown();
                // Give up after 5 seconds, in case the disposer is never blocked.
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (disposer_.getState() != Thread.State.BLOCKED && System.nanoTime() < deadline)
                    Thread.yield();
            }
        }
    }
}
