// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefApp.CefAppState;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.handler.CefAppHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.AWTEvent;
import java.awt.EventQueue;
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
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

// Starting CefApp on one thread while the event dispatch thread (EDT) also uses it must not
// deadlock. "windowed" uses CEF's own UI thread, "osr" uses the EDT as CEF's UI thread.
@DisabledOnOs(OS.MAC) // The child JVM would need the app bundle.
class CefAppStartDeadlockTest {
    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void getInstanceWhileEdtCallsGetInstance(String rendering) throws Exception {
        assertContains(runChild("getInstance", rendering), "RESULT INITIALIZED");
    }

    // The EDT has to initialize CEF before its own createClient() call returns.
    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void createClientWhileEdtCallsCreateClient(String rendering) throws Exception {
        String output = runChild("createClient", rendering);
        assertContains(output, "EDT got a client, state=INITIALIZED");
        assertContains(output, "RESULT INITIALIZED");
    }

    // CEF doesn't start, because it has not started yet when the EDT calls dispose().
    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void createClientWhileEdtCallsDispose(String rendering) throws Exception {
        String output = runChild("dispose", rendering);
        assertEquals(0, starts(output), "CEF started after dispose()");
        assertContains(output, "client disposed");
        assertContains(output, "RESULT [NEW, INITIALIZING, SHUTTING_DOWN, TERMINATED]");
    }

    // dispose() on another thread waits until the client is created.
    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void createClientWhileThreadCallsDispose(String rendering) throws Exception {
        String output = runChild("threadDispose", rendering);
        assertContains(output, "client disposed");
        assertContains(
                output, "RESULT [NEW, INITIALIZING, INITIALIZED, SHUTTING_DOWN, TERMINATED]");
    }

    // dispose() while an application handler runs a nested event loop must wait with the
    // shutdown until initialization is over, and the end of initialization must not undo it.
    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void disposeInNestedEventLoop(String rendering) throws Exception {
        String output = runChild("nested", rendering);
        assertContains(output, "nested loop left, state=SHUTTING_DOWN");
        assertContains(output, "SHUTTING_DOWN, TERMINATED]");
        // CefApp prints this if CEF was running.
        assertContains(output, "shutdown on");
    }

    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void disposeInHandler(String rendering) throws Exception {
        String output = runChild("handlerDispose", rendering);
        assertContains(output, "EDT got a client");
        assertContains(output, "SHUTTING_DOWN, TERMINATED]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void createClientInHandler(String rendering) throws Exception {
        String output = runChild("handler", rendering);
        assertContains(output, "handler created a client");
        assertContains(output, "RESULT INITIALIZED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void secondCreateClientWaits(String rendering) throws Exception {
        assertContains(runChild("second", rendering), "RESULT INITIALIZED");
    }

    // An interrupt ends in getInstance(). It must not end the next createClient() as well.
    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void getInstanceInterrupted(String rendering) throws Exception {
        String output = runChild("interruptedGetInstance", rendering);
        assertContains(output, "interrupted=false version=true");
        assertContains(output, "RESULT INITIALIZED");
    }

    // An interrupted createClient() doesn't wait for the EDT, and neither do later ones on
    // the same thread.
    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void createClientInterrupted(String rendering) throws Exception {
        String output = runChild("interruptedCreateClient", rendering);
        assertContains(output, "interrupted=false state=INITIALIZING");
        assertContains(output, "EDT got a client, state=INITIALIZED");
        assertContains(output, ", TERMINATED]");
    }

    // The first createClient() returns a client also if CEF failed to initialize.
    @ParameterizedTest
    @ValueSource(strings = {"osr", "windowed"})
    void createClientWithFailedStart(String rendering) throws Exception {
        // A process that uses the same root_cache_path makes CefInitialize() fail.
        Path dir = Files.createTempDirectory("jcef");
        File holderOutput = dir.resolve("holder.txt").toFile();
        // Windows only refuses a second process if the first one answers it. That needs a CEF UI
        // thread that always runs, as with windowed rendering.
        Process holder = startChild(dir, "hold", "windowed", holderOutput);
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (holder.isAlive() && System.nanoTime() < deadline
                    && !new String(Files.readAllBytes(holderOutput.toPath())).contains("HOLDING"))
                Thread.sleep(50);
            String output = runChild(dir, "failed", rendering);
            assertContains(output, "got a client, state=INITIALIZATION_FAILED");
            assertContains(output, "INITIALIZATION_FAILED, SHUTTING_DOWN, TERMINATED]");
        } finally {
            holder.destroyForcibly();
            read(holderOutput);
            delete(dir);
        }
    }

    // CefApp.startup() loads the library, except on Windows. An application can call it
    // late and try again.
    @Test
    @DisabledOnOs({OS.MAC, OS.WINDOWS})
    void getInstanceBeforeStartup() throws Exception {
        String output = runChild("lateStartup", "osr");
        assertContains(output, "getInstance threw java.lang.UnsatisfiedLinkError");
        assertContains(output, "RESULT INITIALIZED");
    }

    // The same start sequence with an EDT that is busy but does not use CefApp.
    @Test
    void startWhileEdtIsBusy() throws Exception {
        assertContains(runChild("busy", "osr"), "RESULT INITIALIZED");
    }

    private static void assertContains(String output, String text) {
        assertTrue(output.contains(text), "Missing in the output: " + text);
    }

    private static int starts(String output) {
        return output.split("initialize on", -1).length - 1;
    }

    // Runs |mode| in a child JVM, which ends by itself, and returns its output.
    private static String runChild(String mode, String rendering) throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        try {
            return runChild(dir, mode, rendering);
        } finally {
            delete(dir);
        }
    }

    private static String runChild(Path dir, String mode, String rendering) throws Exception {
        File output = dir.resolve("output.txt").toFile();
        Process child = startChild(dir, mode, rendering, output);
        try {
            if (!child.waitFor(120, TimeUnit.SECONDS)) System.out.println("Child did not exit");
            String text = read(output);
            assertTrue(starts(text) <= 1, "CEF was initialized twice");
            return text;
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

    private static Process startChild(Path dir, String mode, String rendering, File output)
            throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "-XX:+IgnoreUnrecognizedVMOptions",
                "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
                "-Djava.library.path=" + System.getProperty("java.library.path"),
                "-XX:ErrorFile=" + dir.resolve("hs_err.log"), "-cp",
                location(CefApp.class) + File.pathSeparator + location(Child.class),
                Child.class.getName(), mode, dir.resolve("cache").toString(), rendering);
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
        private static final CountDownLatch handled_ = new CountDownLatch(1);
        private static final List<CefAppState> states_ = new CopyOnWriteArrayList<>();
        private static String mode_;

        public static void main(String[] args) throws Exception {
            mode_ = args[0];
            startWatchdog();
            if (mode_.equals("lateStartup")) {
                try {
                    CefApp.getInstance();
                } catch (UnsatisfiedLinkError e) {
                    System.out.println("getInstance threw " + e);
                }
            }
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefApp.addAppHandler(new CefAppHandlerAdapter(null) {
                @Override
                public void stateHasChanged(CefAppState state) {
                    states_.add(state);
                    if (state == CefAppState.TERMINATED) terminated_.countDown();
                }

                @Override
                public void onContextInitialized() {
                    handleContextInitialized();
                }
            });
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = args[2].equals("osr");
            settings.root_cache_path = args[1];

            CountDownLatch gotInstance = new CountDownLatch(1);
            if (mode_.equals("getInstance"))
                occupyEdt(gotInstance, () -> CefApp.getInstance().getVersion());
            if (mode_.equals("interruptedGetInstance")) {
                SwingUtilities.invokeLater(() -> await(gotInstance));
                Thread.currentThread().interrupt();
            }
            CefApp app = CefApp.getInstance(settings);
            if (mode_.equals("interruptedGetInstance"))
                System.out.println("interrupted=" + Thread.currentThread().isInterrupted()
                        + " version=" + (app.getVersion() != null));
            gotInstance.countDown();
            run(app);
        }

        // On the EDT in mode "osr", otherwise on CEF's UI thread.
        private static void handleContextInitialized() {
            switch (mode_) {
                case "nested":
                    SecondaryLoop loop =
                            Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
                    SwingUtilities.invokeLater(() -> {
                        CefApp.getInstance().dispose();
                        // Runs after the shutdown that dispose() has queued.
                        SwingUtilities.invokeLater(loop::exit);
                    });
                    loop.enter();
                    System.out.println("nested loop left, state=" + CefApp.getState());
                    break;
                case "handlerDispose":
                    CefApp.getInstance().dispose();
                    break;
                case "handler":
                    CefApp.getInstance().createClient();
                    System.out.println("handler created a client");
                    handled_.countDown();
                    break;
            }
        }

        private static void run(CefApp app) throws Exception {
            CountDownLatch release = new CountDownLatch(1);
            switch (mode_) {
                case "createClient":
                    occupyEdt(null, () -> createClientOnEdt(app));
                    app.createClient();
                    break;
                case "dispose":
                    occupyEdt(null, app::dispose);
                    useAfterDispose(app.createClient());
                    break;
                case "threadDispose":
                    // Runs before the EDT starts CEF.
                    occupyEdt(null, () -> startAndWaitUntilStuck(app::dispose));
                    useAfterDispose(app.createClient());
                    break;
                case "nested":
                    app.createClient();
                    finishWhenTerminated();
                    break;
                case "handlerDispose":
                    SwingUtilities.invokeAndWait(() -> createClientOnEdt(app));
                    finishWhenTerminated();
                    break;
                case "handler":
                    app.createClient();
                    await(handled_);
                    break;
                case "second":
                    SwingUtilities.invokeLater(() -> await(release));
                    startAndWaitUntilStuck(app::createClient);
                    startAndWaitUntilStuck(() -> {
                        app.createClient();
                        finish("" + CefApp.getState());
                    });
                    release.countDown();
                    terminated_.await(); // The second thread ends the process.
                    break;
                case "interruptedCreateClient":
                    SwingUtilities.invokeLater(() -> {
                        await(release);
                        createClientOnEdt(app);
                    });
                    Thread.currentThread().interrupt();
                    app.createClient();
                    System.out.println("interrupted=" + Thread.currentThread().isInterrupted()
                            + " state=" + CefApp.getState());
                    app.createClient();
                    release.countDown();
                    waitForEdt();
                    app.dispose();
                    finishWhenTerminated();
                    break;
                case "failed":
                    app.createClient();
                    System.out.println("got a client, state=" + CefApp.getState());
                    app.dispose();
                    finishWhenTerminated();
                    break;
                case "busy":
                    occupyEdt(null, () -> {});
                    app.createClient();
                    break;
                default:
                    app.createClient();
                    break;
            }
            if (mode_.equals("hold")) {
                System.out.println("HOLDING");
                System.out.flush();
                terminated_.await(); // The parent ends this process.
            }
            finish("" + CefApp.getState());
        }

        private static void createClientOnEdt(CefApp app) {
            app.createClient();
            System.out.println("EDT got a client, state=" + CefApp.getState());
        }

        private static void useAfterDispose(CefClient client) throws Exception {
            terminated_.await();
            try {
                client.createBrowser("about:blank", true, false);
            } catch (IllegalStateException e) {
                System.out.println("client disposed");
            }
            finishWhenTerminated();
        }

        private static void finishWhenTerminated() throws Exception {
            terminated_.await();
            finish("" + states_);
        }

        private static void waitForEdt() {
            try {
                SwingUtilities.invokeAndWait(() -> {});
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        private static void await(CountDownLatch latch) {
            try {
                latch.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        // Runs |action| on a new thread. Returns when it has ended or waits in CefApp.
        private static void startAndWaitUntilStuck(Runnable action) {
            Thread thread = new Thread(action);
            thread.start();
            while (thread.isAlive() && !isWaitingInCefApp(thread)) Thread.yield();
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

        // Runs |action| on the EDT once the calling thread waits in CefApp, or once |returned|
        // is counted down.
        private static void occupyEdt(CountDownLatch returned, Runnable action) {
            Thread caller = Thread.currentThread();
            CountDownLatch started = new CountDownLatch(1);
            SwingUtilities.invokeLater(() -> {
                started.countDown();
                while (!isWaitingInCefApp(caller) && (returned == null || returned.getCount() > 0))
                    Thread.yield();
                action.run();
            });
            await(started);
        }

        private static boolean isWaitingInCefApp(Thread thread) {
            Thread.State state = thread.getState();
            if (state != Thread.State.WAITING && state != Thread.State.BLOCKED) return false;
            for (StackTraceElement frame : thread.getStackTrace())
                if (frame.getClassName().equals(CefApp.class.getName())) return true;
            return false;
        }
    }
}
