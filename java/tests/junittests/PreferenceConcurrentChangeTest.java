// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefSettings;
import org.cef.browser.CefRequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.File;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import javax.swing.SwingUtilities;

// setPreference() must return when another thread changes the list or map that it
// is converting. An error or an exception is acceptable.
@DisabledOnOs(OS.MAC) // The child JVM would need the app bundle.
class PreferenceConcurrentChangeTest {
    @Test
    void listChangesDuringCall() throws Exception {
        assertTrue(runChild("list").contains("RESULT returned"), "setPreference() did not return");
    }

    @Test
    void mapChangesDuringCall() throws Exception {
        assertTrue(runChild("map").contains("RESULT returned"), "setPreference() did not return");
    }

    // Control: the same list without the change.
    @Test
    void unchangedList() throws Exception {
        assertTrue(runChild("list-control").contains("RESULT returned"),
                "setPreference() did not return");
    }

    // Control: the same map without the change.
    @Test
    void unchangedMap() throws Exception {
        assertTrue(runChild("map-control").contains("RESULT returned"),
                "setPreference() did not return");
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
        // Native code can print the same exception without end.
        if (text.length() > 20000)
            System.out.println(
                    text.substring(0, 5000) + "\n[...]\n" + text.substring(text.length() - 10000));
        else
            System.out.println(text);
        return text;
    }

    // Child process entry point. CefApp is a per-process singleton, so each
    // scenario needs its own JVM.
    public static class Child {
        public static void main(String[] args) throws Exception {
            startWatchdog();
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[1];
            CefApp.getInstance(settings);
            run(args[0]);
        }

        private static void run(String mode) throws Exception {
            CefApp.getInstance().createClient();
            boolean change = !mode.endsWith("-control");
            Object value = mode.startsWith("list") ? createList(change) : createMap(change);

            // Native code prints each exception that it drops. Count them, because
            // there is no end to them.
            AtomicLong lines = new AtomicLong();
            PrintStream console = System.err;
            OutputStream none = new OutputStream() {
                @Override
                public void write(int b) {}
            };
            System.setErr(new PrintStream(none) {
                @Override
                public void println(Object line) {
                    if (lines.incrementAndGet() <= 3) console.println(line);
                }
            });

            // On Linux the EDT is the CEF UI thread, which setPreference() needs.
            CountDownLatch returned = new CountDownLatch(1);
            SwingUtilities.invokeLater(() -> {
                CefRequestContext context = CefRequestContext.getGlobalContext();
                System.out.println("error: " + context.setPreference("jcef.test", value));
                returned.countDown();
            });
            if (!returned.await(3, TimeUnit.SECONDS)) {
                System.out.println("exception lines so far: " + lines.get());
                returned.await();
            }
            finish("returned");
        }

        private static List<Object> createList(boolean change) {
            List<Object> list = new ArrayList<>();
            list.add(new Trigger(() -> {
                if (change) list.add("new");
            }));
            list.add("last");
            return list;
        }

        private static Map<String, Object> createMap(boolean change) {
            Map<String, Object> map = new HashMap<>();
            // HashMap visits these keys in this order.
            map.put("a", new Trigger(() -> {
                if (change) map.put("c", "new");
            }));
            map.put("b", "last");
            return map;
        }

        // An empty map that runs |action| on another thread when it is converted.
        // This fixes the moment of the change.
        private static class Trigger extends AbstractMap<String, Object> {
            private final Runnable action_;

            Trigger(Runnable action) {
                action_ = action;
            }

            @Override
            public Set<Map.Entry<String, Object>> entrySet() {
                Thread thread = new Thread(action_);
                thread.start();
                try {
                    thread.join();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return new HashMap<String, Object>().entrySet();
            }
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
