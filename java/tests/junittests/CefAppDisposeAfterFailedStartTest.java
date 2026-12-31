// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefApp.CefAppState;
import org.cef.CefSettings;
import org.cef.callback.CefCommandLine;
import org.cef.handler.CefAppHandlerAdapter;
import org.cef.network.CefCookieManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.awt.SecondaryLoop;
import java.awt.Toolkit;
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

import javax.swing.SwingUtilities;

// CefApp.dispose() must reach TERMINATED also when CEF failed to initialize.
@DisabledOnOs(OS.MAC) // The child JVM would need the app bundle.
class CefAppDisposeAfterFailedStartTest {
    @Test
    void disposeAfterFailedStart() throws Exception {
        // A process that uses the same root_cache_path makes CefInitialize() fail.
        Path dir = Files.createTempDirectory("jcef");
        File holderOutput = dir.resolve("holder.txt").toFile();
        Process holder = startChild(dir, "hold", holderOutput);
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (holder.isAlive() && System.nanoTime() < deadline
                    && !new String(Files.readAllBytes(holderOutput.toPath())).contains("HOLDING"))
                Thread.sleep(50);
            String output = runChild(dir, "dispose");
            assertTrue(output.contains("state=INITIALIZATION_FAILED"),
                    "CEF did not report a failed start");
            assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
            assertTrue(output.contains("second createClient threw java.lang.IllegalState"),
                    "a client was created after dispose()");
        } finally {
            holder.destroyForcibly();
            read(holderOutput);
            delete(dir);
        }
    }

    @Test
    void disposeAfterStart() throws Exception {
        String output = runChild("dispose");
        assertTrue(output.contains("state=INITIALIZED"), "CEF did not initialize");
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
    }

    // An application handler can run a nested event loop, for example for a dialog, while
    // CEF initializes. CEF has to work in the meantime.
    @Test
    void nestedEventLoopDuringStart() throws Exception {
        String output = runChild("nested");
        assertTrue(output.contains("flushed, state=INITIALIZING"),
                "CEF did not work during initialization");
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
    }

    // dispose() in such a nested event loop has to wait for the end of initialization, and
    // CEF has to work until then.
    @Test
    void disposeInNestedEventLoopDuringStart() throws Exception {
        String output = runChild("nestedDispose");
        assertTrue(output.contains("flushed, state=SHUTTING_DOWN"),
                "CEF did not work until the end of initialization");
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
    }

    // With windowed rendering CEF has its own UI thread, which still initializes when
    // N_Initialize() returns. The shutdown has to wait for that, but the EDT must not block:
    // a handler on the UI thread can be waiting for the EDT.
    @Test
    void disposeBeforeContextInitializedWindowed() throws Exception {
        String output = runChild("contextWindowed");
        int handlerLeft = output.indexOf("handler left, EDT alive=true");
        assertTrue(handlerLeft >= 0, "the handler could not use the EDT");
        assertTrue(output.indexOf("shutdown on") > handlerLeft,
                "CEF was shut down before it was initialized");
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
    }

    @Test
    void disposeBeforeContextInitializedOffscreen() throws Exception {
        String output = runChild("contextOffscreen");
        int handlerLeft = output.indexOf("handler left");
        assertTrue(handlerLeft >= 0, "the handler did not run");
        assertTrue(output.indexOf("shutdown on") > handlerLeft,
                "CEF was shut down before it was initialized");
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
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
            if (!child.waitFor(120, TimeUnit.SECONDS))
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
                location(CefApp.class) + File.pathSeparator + location(Child.class),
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
                private Thread edt_;
                private final SecondaryLoop loop_ =
                        Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();

                @Override
                public void stateHasChanged(CefAppState state) {
                    if (state == CefAppState.TERMINATED) terminated_.countDown();
                }

                // Runs on the EDT, inside N_Initialize(). The shutdown is due as soon as
                // N_Initialize() returns.
                @Override
                public void onBeforeCommandLineProcessing(
                        String processType, CefCommandLine commandLine) {
                    if (!mode.startsWith("context")) return;
                    edt_ = Thread.currentThread();
                    CefApp.getInstance().dispose();
                }

                @Override
                public void onContextInitialized() {
                    if (mode.equals("contextWindowed")) {
                        try {
                            edt_.join(3000); // Java ends an idle EDT after a second.
                            boolean alive = edt_.isAlive();
                            SwingUtilities.invokeAndWait(() -> {});
                            System.out.println("handler left, EDT alive=" + alive);
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    } else if (mode.equals("contextOffscreen")) {
                        System.out.println("handler left");
                    }
                    if (mode.equals("nestedDispose")) {
                        SwingUtilities.invokeLater(() -> {
                            CefApp.getInstance().dispose();
                            // Runs after the shutdown that dispose() has queued.
                            SwingUtilities.invokeLater(() -> flushStore());
                        });
                        loop_.enter();
                    } else if (mode.equals("nested")) {
                        flushStore();
                        loop_.enter();
                    }
                }

                private void flushStore() {
                    CefCookieManager.getGlobalManager().flushStore(() -> {
                        System.out.println("flushed, state=" + CefApp.getState());
                        loop_.exit();
                    });
                }
            });
            CefSettings settings = new CefSettings();
            // Windows only refuses a second process if the first one answers it. That needs a CEF
            // UI thread that always runs, as with windowed rendering.
            settings.windowless_rendering_enabled =
                    !mode.equals("hold") && !mode.equals("contextWindowed");
            settings.root_cache_path = args[1];
            CefApp app = CefApp.getInstance(settings);
            if (mode.equals("nestedDispose") || mode.startsWith("context")) {
                // Start on the EDT, so that no other thread holds a lock that dispose() needs.
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        app.createClient();
                    } catch (IllegalStateException e) {
                        System.out.println("createClient threw " + e);
                    }
                });
                terminated_.await();
                finish("terminated");
            }
            try {
                app.createClient();
            } catch (IllegalStateException e) {
                System.out.println("createClient threw " + e);
            }
            System.out.println("state=" + CefApp.getState());
            if (mode.equals("hold")) {
                System.out.println("HOLDING");
                System.out.flush();
                // The parent ends this process.
                new CountDownLatch(1).await();
            }
            app.dispose();
            boolean terminated = terminated_.await(60, TimeUnit.SECONDS);
            try {
                app.createClient();
            } catch (IllegalStateException e) {
                System.out.println("second createClient threw " + e);
            }
            finish((terminated ? "terminated" : "not terminated") + " state=" + CefApp.getState());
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
                    Thread.sleep(90000);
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
