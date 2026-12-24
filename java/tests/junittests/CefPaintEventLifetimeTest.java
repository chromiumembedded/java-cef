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
import org.cef.handler.CefAppHandlerAdapter;
import org.junit.jupiter.api.Test;

import java.awt.Rectangle;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

// Reading the frame of a CefPaintEvent after the paint listener has returned must
// not crash the JVM.
class CefPaintEventLifetimeTest {
    @Test
    void frameIsReadableAfterNextPaint() throws Exception {
        // The next paint can overwrite the frame, so it does not matter what is in it.
        assertTrue(runChild("repaint").contains("RESULT "), "The frame was not readable");
    }

    @Test
    void frameSurvivesPopupPaint() throws Exception {
        assertTrue(runChild("popup").contains("RESULT same"), "The frame was lost");
    }

    // A listener that reads to the end of the buffer must not disturb the next paint.
    @Test
    void nextFrameStartsAtZero() throws Exception {
        assertTrue(runChild("position").contains("RESULT position 0"), "The position was kept");
    }

    @Test
    void frameSurvivesResize() throws Exception {
        assertTrue(runChild("resize").contains("RESULT same"), "The frame was lost");
    }

    // The frame has no bytes after the pixels when the view gets smaller.
    @Test
    void frameHasSizeOfSmallerView() throws Exception {
        assertTrue(runChild("shrink").contains("RESULT size true"), "The frame has a wrong size");
    }

    // Control: read the frame twice inside the listener.
    @Test
    void frameIsReadableInListener() throws Exception {
        assertTrue(runChild("inside").contains("RESULT same"), "The frame was lost");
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
            CefClient client = CefApp.getInstance(settings).createClient();
            AtomicReference<CefBrowser> browser = new AtomicReference<>();
            AtomicReference<JFrame> window = new AtomicReference<>();
            AtomicReference<ByteBuffer> frame = new AtomicReference<>();
            AtomicReference<byte[]> expected = new AtomicReference<>();
            CountDownLatch painted = new CountDownLatch(1);
            CountDownLatch replaced = new CountDownLatch(1);
            SwingUtilities.invokeAndWait(() -> {
                browser.set(client.createBrowser(
                        "data:text/html,<body style='background:red'>", true, false));
                browser.get().getRenderHandler().addOnPaintListener(event -> {
                    ByteBuffer pixels = event.getRenderedFrame();
                    // The pixel format is BGRA.
                    boolean red = pixels.get(0) == 0 && pixels.get(2) == (byte) 255;
                    boolean blue = pixels.get(0) == (byte) 255 && pixels.get(2) == 0;
                    if (frame.get() == null) {
                        if (!red) return;
                        expected.set(copy(pixels));
                        if (mode.equals("inside")) finish(compare(pixels, expected.get()));
                        frame.set(pixels);
                        if (mode.equals("position")) pixels.position(pixels.limit());
                        painted.countDown();
                    } else if (mode.equals("shrink")) {
                        int size = event.getWidth() * event.getHeight() * 4;
                        if (size < expected.get().length)
                            finish("size " + (pixels.remaining() == size));
                    } else if (event.getPopup()) {
                        replaced.countDown();
                    } else if (mode.equals("position")) {
                        if (blue) finish("position " + pixels.position());
                    } else if (mode.equals("repaint") ? blue
                                                      : pixels.capacity() > expected.get().length) {
                        replaced.countDown();
                    }
                });
                window.set(new JFrame());
                window.get().add(browser.get().getUIComponent());
                window.get().setSize(400, 300);
                window.get().setVisible(true);
            });
            painted.await();
            if (mode.equals("popup")) {
                // Paint a popup as large as the view.
                int size = expected.get().length;
                SwingUtilities.invokeAndWait(
                        ()
                                -> browser.get().getRenderHandler().onPaint(browser.get(), true,
                                        new Rectangle[0], ByteBuffer.allocateDirect(size), 1,
                                        size / 4));
            } else if (mode.equals("shrink")) {
                SwingUtilities.invokeAndWait(() -> window.get().setSize(300, 200));
            } else if (!mode.equals("resize")) {
                browser.get().executeJavaScript("document.body.style.background='blue'", "", 0);
            } else {
                SwingUtilities.invokeAndWait(() -> window.get().setSize(600, 500));
            }
            replaced.await();
            // The listener runs on the EDT, so it has returned when this returns.
            SwingUtilities.invokeAndWait(() -> {});
            System.out.println("reading " + frame.get());
            System.out.flush();
            finish(compare(frame.get(), expected.get()));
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

        private static byte[] copy(ByteBuffer buffer) {
            ByteBuffer view = buffer.duplicate();
            view.rewind();
            byte[] bytes = new byte[view.remaining()];
            view.get(bytes);
            return bytes;
        }

        private static String compare(ByteBuffer buffer, byte[] expected) {
            return Arrays.equals(copy(buffer), expected) ? "same" : "different";
        }
    }
}
