// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefApp.CefAppState;
import org.cef.CefSettings;
import org.cef.callback.CefCommandLine;
import org.cef.callback.CefSchemeRegistrar;
import org.cef.handler.CefAppHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

// CEF must be shut down on the thread that initialized it. Java ends an idle event dispatch
// thread (EDT) after a second if no window is open, and creates a new one for the next event.
@DisabledOnOs(OS.MAC) // The child JVM would need the app bundle.
class CefAppShutdownThreadTest {
    @Test
    void disposeAfterIdleWindowed() throws Exception {
        assertShutDown("idle", "windowed");
    }

    @Test
    void disposeAfterIdleOffscreen() throws Exception {
        assertShutDown("idle", "offscreen");
    }

    // getInstance() uses the EDT already, a long time before CEF starts.
    @Test
    void createClientAfterIdleWindowed() throws Exception {
        assertShutDown("lateStart", "windowed");
    }

    @Test
    void createClientAfterIdleOffscreen() throws Exception {
        assertShutDown("lateStart", "offscreen");
    }

    // For a moment between two windows nothing keeps the application running.
    @Test
    void disposeAfterTwoWindows() throws Exception {
        assertShutDown("windows", "windowed");
    }

    // main() ends while the EDT is still busy with the start.
    @Test
    void disposeAfterStartOnEdt() throws Exception {
        assertShutDown("startOnEdt", "windowed");
    }

    // The application handler can use Swing and CefApp during the start.
    @Test
    void handlerDuringStart() throws Exception {
        for (String mode : new String[] {"handler", "handlerOnEdt"}) {
            for (String rendering : new String[] {"windowed", "offscreen"}) {
                String output = assertShutDown(mode, rendering);
                assertTrue(output.contains("switch value=test"), "Can't use the command line");
                assertTrue(output.contains("scheme added=true"), "Can't add a scheme");
                assertTrue(output.contains("Expected exception"), "The exception was lost");
                assertFalse(output.contains("interrupted=false"), "The interrupt was lost");
            }
        }
    }

    // An event that uses CefApp must not run before the start has finished.
    @Test
    void eventDuringStart() throws Exception {
        for (String rendering : new String[] {"windowed", "offscreen"}) {
            String output = assertShutDown("event", rendering);
            assertTrue(output.contains("event in state INITIALIZED"), "The event ran too early");
        }
    }

    // Java exits when only the EDT is left, also if the application doesn't call dispose().
    @Test
    void exitWithoutDispose() throws Exception {
        assertExits(runChild("noDispose", "windowed"));
    }

    @Test
    void exitWithoutDisposeAfterGetInstance() throws Exception {
        assertExits(runChild("noStart", "windowed"));
        assertExits(runChild("noStart", "offscreen"));
    }

    // The second context has an EDT of its own.
    @Test
    void exitWithSecondAppContext() throws Exception {
        String output = runChild("appContext", "windowed");
        assertExits(output);
        assertTrue(output.contains("second EDT") || output.contains("ClassNotFoundException"),
                "There was no second context");
    }

    private static String assertShutDown(String mode, String rendering) throws Exception {
        String output = runChild(mode, rendering);
        assertTrue(output.contains("CEF running=true"), "CEF was not running before");
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
        assertTrue(output.contains("CEF running=false"), "CEF was not shut down");
        assertTrue(output.contains("exit code 0"), "Java did not exit normally");
        return output;
    }

    private static void assertExits(String output) {
        assertTrue(output.contains("main ends"), "The child failed");
        assertFalse(output.contains("Child did not exit"), "Java did not exit");
    }

    // Runs |mode| in a child JVM, which ends by itself, and returns its output.
    private static String runChild(String mode, String rendering) throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        File output = dir.resolve("output.txt").toFile();
        ProcessBuilder builder = new ProcessBuilder(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "-XX:+IgnoreUnrecognizedVMOptions",
                "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
                "-Djava.library.path=" + System.getProperty("java.library.path"),
                "-XX:ErrorFile=" + dir.resolve("hs_err.log"), "-cp",
                location(CefApp.class) + File.pathSeparator + location(Child.class),
                Child.class.getName(), mode, rendering, dir.resolve("cache").toString());
        // Use a file, not a pipe: CEF helper processes inherit the stream.
        Process child = builder.redirectErrorStream(true).redirectOutput(output).start();
        try {
            boolean exited = child.waitFor(120, TimeUnit.SECONDS);
            String text = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
            text += exited ? "exit code " + child.exitValue() : "Child did not exit";
            System.out.println(text);
            return text;
        } finally {
            child.destroyForcibly();
            delete(dir);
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

    private static String location(Class<?> cls) throws Exception {
        return new File(cls.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    // Child process entry point. CefApp is a per-process singleton, so each
    // scenario needs its own JVM.
    public static class Child {
        private static final CountDownLatch terminated_ = new CountDownLatch(1);
        private static String[] args_;

        public static void main(String[] args) throws Exception {
            args_ = args;
            String mode = args[0];
            if (mode.equals("startOnEdt")) {
                Thread main = Thread.currentThread();
                SwingUtilities.invokeLater(() -> {
                    start().createClient();
                    join(main);
                    disposeLater();
                });
            } else if (mode.equals("handlerOnEdt")) {
                SwingUtilities.invokeAndWait(() -> {
                    start().createClient();
                    System.out.println("interrupted=" + Thread.interrupted());
                });
            } else {
                CefApp app = start();
                if (mode.equals("lateStart")) waitForEdtEnd();
                if (!mode.equals("noStart")) app.createClient();
            }
            if (mode.equals("windows")) SwingUtilities.invokeLater(() -> openFirstWindow());
            if (mode.equals("appContext")) openAppContext();
            if (mode.equals("idle") || mode.equals("lateStart")) disposeAfterIdle();
            if (mode.startsWith("handler")) dispose();
            if (mode.equals("event") || mode.startsWith("handler")) waitForTermination();
            System.out.println("main ends");
        }

        private static CefApp start() {
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefApp.addAppHandler(new Handler());
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = args_[1].equals("offscreen");
            settings.root_cache_path = args_[2];
            return CefApp.getInstance(settings);
        }

        private static class Handler extends CefAppHandlerAdapter {
            Handler() {
                super(null);
            }

            @Override
            public void stateHasChanged(CefAppState state) {
                if (state == CefAppState.TERMINATED) terminated_.countDown();
            }

            @Override
            public void onBeforeCommandLineProcessing(String processType, CefCommandLine line) {
                if (args_[0].equals("event"))
                    SwingUtilities.invokeLater(() -> {
                        System.out.println("event in state " + CefApp.getState());
                        dispose();
                    });
                if (!args_[0].startsWith("handler")) return;
                // The dialog needs the EDT, which is waiting for the start.
                JDialog dialog = new JDialog((JFrame) null, true);
                SwingUtilities.invokeLater(() -> dialog.dispose());
                dialog.setVisible(true);
                // createClient() holds the lock of CefApp.
                if (args_[0].equals("handlerOnEdt")) {
                    CefApp.getInstance().createClient().dispose();
                    Thread.currentThread().interrupt();
                }
                line.appendSwitchWithValue("jcef-test", "test");
                System.out.println("switch value=" + line.getSwitchValue("jcef-test"));
            }

            @Override
            public void onRegisterCustomSchemes(CefSchemeRegistrar registrar) {
                if (!args_[0].startsWith("handler")) return;
                System.out.println("scheme added="
                        + registrar.addCustomScheme(
                                "test", true, false, false, false, false, false, false));
                throw new IllegalStateException("Expected exception");
            }
        }

        private static void openFirstWindow() {
            JFrame first = openWindow();
            SwingUtilities.invokeLater(() -> {
                first.dispose();
                // This is not a wait: Java exits after a second without a window.
                Timer timer = new Timer(500, event -> {
                    JFrame second = openWindow();
                    disposeLater();
                    second.dispose();
                });
                timer.setRepeats(false);
                timer.start();
            });
        }

        private static JFrame openWindow() {
            JFrame frame = new JFrame();
            frame.setSize(200, 100);
            frame.setVisible(true);
            return frame;
        }

        // Has no public API, and not every Java version has it.
        private static void openAppContext() throws Exception {
            Thread thread = new Thread(new ThreadGroup("second"), () -> {
                try {
                    Class.forName("sun.awt.SunToolkit")
                            .getMethod("createNewAppContext")
                            .invoke(null);
                    SwingUtilities.invokeAndWait(() -> System.out.println("second EDT"));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
            thread.start();
            thread.join();
        }

        private static void join(Thread thread) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        private static void waitForEdtEnd() {
            Thread[] edt = new Thread[1];
            try {
                SwingUtilities.invokeAndWait(() -> edt[0] = Thread.currentThread());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            join(edt[0]);
        }

        private static void disposeLater() {
            new Thread(() -> disposeAfterIdle()).start();
        }

        private static void disposeAfterIdle() {
            if (args_[1].equals("windowed")) {
                waitForEdtEnd();
            } else {
                // The message loop uses the EDT all the time, so it doesn't end. If it did, that
                // would take about a second. There is no event to wait for.
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            dispose();
            waitForTermination();
        }

        private static void dispose() {
            printRunning();
            CefApp.getInstance().dispose();
        }

        private static void waitForTermination() {
            try {
                terminated_.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            System.out.println("RESULT terminated");
            printRunning();
        }

        // CEF has a lock file while it is running. On Linux that is a symbolic link.
        private static void printRunning() {
            File cache = new File(args_[2]);
            System.out.println("CEF running="
                    + (Files.isSymbolicLink(cache.toPath().resolve("SingletonLock"))
                            || new File(cache, "lockfile").exists()));
        }
    }
}
