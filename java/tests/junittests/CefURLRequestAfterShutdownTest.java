// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefApp.CefAppState;
import org.cef.CefSettings;
import org.cef.callback.CefAuthCallback;
import org.cef.callback.CefURLRequestClient;
import org.cef.handler.CefAppHandlerAdapter;
import org.cef.network.CefRequest;
import org.cef.network.CefURLRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;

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

// A CefURLRequest that outlives CefApp must not block its caller.
@DisabledOnOs(OS.MAC) // The child JVM would need the app bundle.
class CefURLRequestAfterShutdownTest {
    @Test
    void cancelAfterShutdown() {
        assertReturns("cancel", "canceled");
    }

    @Test
    void getRequestStatusAfterShutdown() {
        assertReturns("status", "status=UR_UNKNOWN");
    }

    @Test
    void getRequestErrorAfterShutdown() {
        assertReturns("error", "error=ERR_FAILED");
    }

    @Test
    void getResponseAfterShutdown() {
        assertReturns("response", "response=null");
    }

    @Test
    void createAfterShutdown() {
        assertReturns("create", "created=null");
    }

    // CEF accepts tasks for a moment after it has stopped running them.
    @Test
    void callsDuringShutdown() {
        assertReturns("during", "last status=UR_UNKNOWN");
    }

    // Control: the same calls while CefApp is running.
    @Test
    void callsBeforeShutdown() {
        assertReturns("running", "status=UR_FAILED", "error=ERR_UNSAFE_PORT", "response=present",
                "canceled");
    }

    // With off-screen rendering this is the CEF UI thread, where no task is posted.
    @Test
    void callsOnEdtBeforeShutdown() {
        assertReturns("runningOnEdt", "status=UR_FAILED", "error=ERR_UNSAFE_PORT",
                "response=present", "canceled");
    }

    // CEF has its own UI thread with windowed rendering, and uses the EDT otherwise.
    private static void assertReturns(String mode, String... expected) {
        Executable offscreen = () -> assertReturnsWith("offscreen", mode, expected);
        Executable windowed = () -> assertReturnsWith("windowed", mode, expected);
        assertAll(offscreen, windowed);
    }

    private static void assertReturnsWith(String rendering, String mode, String... expected)
            throws Exception {
        String output = runChild(mode, rendering);
        assertTrue(output.contains("RESULT returned"), rendering + ": the call did not return");
        for (String text : expected)
            assertTrue(output.contains(text), rendering + ": expected " + text);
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
            if (!child.waitFor(120, TimeUnit.SECONDS)) // The watchdog should end it before.
                System.out.println("Child did not exit");
            else
                System.out.println("exit code " + child.exitValue());
            File crash = dir.resolve("hs_err.log").toFile();
            if (crash.exists()) {
                // The start of the file has the crash location and stacks.
                String text = new String(Files.readAllBytes(crash.toPath()));
                System.out.println(text.split("siginfo:")[0]);
            }
            String text = read(output);
            if (text.contains("RESULT returned")) assertEquals(0, child.exitValue(), "exit code");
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
                Child.class.getName(), mode, rendering, dir.resolve("cache").toString());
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
            // Java ends an idle EDT if no window exists. CEF must be shut down on the EDT that
            // started it, so keep that one.
            SwingUtilities.invokeAndWait(() -> new JFrame().pack());
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefApp.addAppHandler(new CefAppHandlerAdapter(null) {
                @Override
                public void stateHasChanged(CefAppState state) {
                    if (state == CefAppState.TERMINATED) terminated_.countDown();
                }
            });
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = args[1].equals("offscreen");
            settings.root_cache_path = args[2];
            CefApp app = CefApp.getInstance(settings);
            app.createClient();
            CountDownLatch completed = new CountDownLatch(1);
            CefRequest request = CefRequest.create();
            // Fails at once, without using the network.
            request.setURL("http://127.0.0.1:1/");
            CefURLRequest urlRequest = CefURLRequest.create(request, new Client(completed));
            completed.await();
            // The results of these calls must not be returned again after the shutdown.
            urlRequest.getRequestStatus();
            urlRequest.getRequestError();
            urlRequest.getResponse();
            boolean running = mode.startsWith("running");
            if (mode.equals("during")) {
                CountDownLatch calling = new CountDownLatch(1);
                Thread caller = new Thread(() -> {
                    while (CefApp.getState() != CefAppState.TERMINATED) {
                        urlRequest.getRequestStatus();
                        calling.countDown();
                    }
                    System.out.println("last status=" + urlRequest.getRequestStatus());
                }, "caller");
                caller.start();
                calling.await();
                app.dispose();
                caller.join();
            } else if (!running) {
                app.dispose();
                terminated_.await();
            }
            if (mode.equals("runningOnEdt"))
                SwingUtilities.invokeAndWait(() -> call(mode, running, request, urlRequest));
            else
                call(mode, running, request, urlRequest);
            if (running) {
                app.dispose();
                terminated_.await();
            }
            finish("returned");
        }

        private static void call(
                String mode, boolean running, CefRequest request, CefURLRequest urlRequest) {
            System.out.println("calling, state=" + CefApp.getState());
            System.out.flush();
            if (running || mode.equals("status"))
                System.out.println("status=" + urlRequest.getRequestStatus());
            if (running || mode.equals("error"))
                System.out.println("error=" + urlRequest.getRequestError());
            if (running || mode.equals("response"))
                System.out.println(
                        "response=" + (urlRequest.getResponse() == null ? "null" : "present"));
            if (running || mode.equals("cancel")) {
                urlRequest.cancel();
                System.out.println("canceled");
            }
            if (mode.equals("create"))
                System.out.println("created="
                        + CefURLRequest.create(request, new Client(new CountDownLatch(1))));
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
                    Thread.sleep(60000);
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

        private static class Client implements CefURLRequestClient {
            private final CountDownLatch completed_;
            private long nativeRef_ = 0;

            Client(CountDownLatch completed) {
                completed_ = completed;
            }

            @Override
            public void setNativeRef(String identifier, long nativeRef) {
                nativeRef_ = nativeRef;
            }

            @Override
            public long getNativeRef(String identifier) {
                return nativeRef_;
            }

            @Override
            public void onRequestComplete(CefURLRequest request) {
                completed_.countDown();
            }

            @Override
            public void onUploadProgress(CefURLRequest request, int current, int total) {}

            @Override
            public void onDownloadProgress(CefURLRequest request, int current, int total) {}

            @Override
            public void onDownloadData(CefURLRequest request, byte[] data, int length) {}

            @Override
            public boolean getAuthCredentials(boolean isProxy, String host, int port, String realm,
                    String scheme, CefAuthCallback callback) {
                return false;
            }
        }
    }
}
