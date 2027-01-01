// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jogamp.common.GlueGenVersion;
import com.jogamp.opengl.GLProfile;

import org.cef.CefApp;
import org.cef.CefApp.CefAppState;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefRequestContext;
import org.cef.callback.CefPrintDialogCallback;
import org.cef.callback.CefPrintJobCallback;
import org.cef.handler.CefAppHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefLoadHandlerAdapter;
import org.cef.handler.CefPrintHandlerAdapter;
import org.cef.misc.CefPrintSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

// Using one CefPrintSettings object for two print jobs must not crash the JVM.
@EnabledOnOs(OS.LINUX) // CEF only uses CefPrintHandler there.
class PrintSettingsReuseTest {
    // The second Continue() is rejected, and the callback still works after that.
    @Test
    void sameSettingsTwice() throws Exception {
        String output = runChild("same");
        assertTrue(output.contains("rejected: Print settings"), "The settings were not rejected");
        assertTrue(output.contains("RESULT printed"), "The second job did not finish");
    }

    // A handler that does not catch the exception cancels the second job.
    @Test
    void sameSettingsTwiceNotCaught() throws Exception {
        assertTrue(runChild("uncaught").contains("RESULT not printed"), "The job did not end");
    }

    // CEF has not yet taken the settings of the first job when they are used again.
    @Test
    void sameSettingsForTwoDialogs() throws Exception {
        String output = runChild("dialogs");
        assertTrue(output.contains("rejected: Print settings"), "The settings were not rejected");
        assertTrue(output.contains("RESULT printed"), "The second job did not finish");
    }

    // Two threads continue at the same moment. Only one of them can use the settings.
    @Test
    void sameSettingsOnTwoThreads() throws Exception {
        String output = runChild("threads");
        assertTrue(output.contains("RESULT printed"), "The jobs did not finish");
        assertEquals(Child.ROUNDS, output.split("rejected: Print settings", -1).length - 1);
    }

    // The settings can be used and disposed at the same moment.
    @Test
    void disposeWhileUsed() throws Exception {
        assertTrue(runChild("dispose").contains("RESULT disposed"), "The calls did not finish");
    }

    // The callback and the settings do nothing after Continue().
    @Test
    void continueTwice() throws Exception {
        assertTrue(runChild("twice").contains("RESULT printed"), "The second job did not finish");
    }

    // The settings of onPrintSettings() belong to CEF. The dialog of another page must not take
    // them during the call.
    @Test
    void settingsOfCef() throws Exception {
        String output = runChild("cef");
        assertTrue(output.contains("rejected: Print settings belong to CEF"), "Not rejected");
        assertTrue(output.contains("RESULT printed"), "The jobs did not finish");
    }

    // The same, but another thread continues the dialog during onPrintSettings().
    @Test
    void settingsOfCefOnThread() throws Exception {
        String output = runChild("cef-thread");
        assertTrue(output.contains("rejected: Print settings belong to CEF"), "Not rejected");
        assertTrue(output.contains("RESULT printed"), "The jobs did not finish");
    }

    // Control: null settings cancel the job without an exception.
    @Test
    void nullSettings() throws Exception {
        String output = runChild("null");
        assertTrue(output.contains("null accepted"), "Null settings were rejected");
        assertTrue(output.contains("RESULT not printed"), "The job did not end");
    }

    // Control: create the settings again for the second job.
    @Test
    void newSettingsEachTime() throws Exception {
        assertTrue(runChild("new").contains("RESULT printed"), "The second job did not finish");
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
            String text = read(output);
            if (text.contains("RESULT ")) assertEquals(0, child.exitValue(), "exit code");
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
        static final int ROUNDS = 5;

        private static final CountDownLatch done_ = new CountDownLatch(1);
        private static final CountDownLatch terminated_ = new CountDownLatch(1);
        private static CountDownLatch closed_;
        private static String result_;

        public static void main(String[] args) throws Exception {
            startWatchdog();
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            // CEF needs in-process printing to run a CefPrintHandler.
            CefApp.addAppHandler(new CefAppHandlerAdapter(
                    new String[] {"--disable-features=EnableOopPrintDrivers"}) {
                @Override
                public void stateHasChanged(CefAppState state) {
                    if (state == CefAppState.TERMINATED) terminated_.countDown();
                }
            });
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[1];
            CefApp.getInstance(settings);
            if (args[0].equals("dispose")) {
                CefApp.getInstance().createClient();
                useAndDispose();
            } else {
                run(args[0]);
                done_.await();
            }
            // Shut CEF down, so that an abort at the end of the process is noticed.
            closed_ = new CountDownLatch(browsers_.size());
            SwingUtilities.invokeAndWait(() -> {
                for (CefBrowser browser : browsers_) browser.close(true);
            });
            closed_.await();
            // On the EDT, because that is where the close still has to finish.
            SwingUtilities.invokeAndWait(() -> {
                CefRequestContext.getGlobalContext().dispose();
                CefApp.getInstance().dispose();
            });
            terminated_.await();
            System.out.println("RESULT " + result_);
            System.out.flush();
            Runtime.getRuntime().halt(0);
        }

        // Another thread changes the settings while this one disposes them.
        private static void useAndDispose() throws Exception {
            CyclicBarrier start = new CyclicBarrier(2);
            CyclicBarrier end = new CyclicBarrier(2);
            CefPrintSettings[] settings = new CefPrintSettings[1];
            Thread user = new Thread(() -> {
                try {
                    for (int i = 0; i < 20000; ++i) {
                        start.await();
                        for (int copies = 1; copies < 20; ++copies) settings[0].setCopies(copies);
                        end.await();
                    }
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            user.start();
            for (int i = 0; i < 20000; ++i) {
                settings[0] = CefPrintSettings.create();
                start.await();
                settings[0].dispose();
                end.await();
            }
            user.join();
            finish("disposed");
        }

        private static final List<CefBrowser> browsers_ = new ArrayList<>();
        private static CefPrintSettings settings_;
        private static int jobs_ = 0;
        private static CefPrintDialogCallback waiting_;

        private static void run(String mode) throws Exception {
            CefClient client = CefApp.getInstance().createClient();
            settings_ = createSettings();
            client.addPrintHandler(new CefPrintHandlerAdapter() {
                private int printed_ = 0;

                @Override
                public void onPrintSettings(
                        CefBrowser browser, CefPrintSettings settings, boolean getDefaults) {
                    setPage(settings);
                    if (!mode.startsWith("cef") || waiting_ == null) return;
                    // The dialog of the first page is still open.
                    CefPrintDialogCallback first = waiting_;
                    waiting_ = null;
                    settings_ = settings;
                    if (mode.equals("cef-thread"))
                        runOnThreads(() -> continuePrinting(first));
                    else
                        continuePrinting(first);
                    settings_ = createSettings();
                }

                @Override
                public boolean onPrintDialog(
                        CefBrowser browser, boolean hasSelection, CefPrintDialogCallback callback) {
                    if (mode.matches("new|twice")) settings_ = createSettings();
                    System.out.println("onPrintDialog, settings valid: " + settings_.isValid());
                    System.out.flush();
                    if (mode.equals("null")) {
                        callback.Continue(null);
                        System.out.println("null accepted");
                    } else if (mode.equals("uncaught")) {
                        callback.Continue(settings_);
                    } else if (mode.startsWith("cef") && browsers_.size() == 1) {
                        // Leave this dialog open and print a second page.
                        waiting_ = callback;
                        SwingUtilities.invokeLater(() -> createBrowser(client));
                    } else if (mode.equals("dialogs") || mode.equals("threads")) {
                        if (waiting_ == null) {
                            // Leave this dialog open and show a second one.
                            waiting_ = callback;
                            if (browsers_.size() == 1)
                                SwingUtilities.invokeLater(() -> createBrowser(client));
                        } else {
                            CefPrintDialogCallback first = waiting_;
                            waiting_ = null;
                            settings_ = createSettings();
                            if (mode.equals("threads")) {
                                AtomicInteger started = new AtomicInteger();
                                runOnThreads(
                                        ()
                                                -> {
                                            startTogether(started);
                                            continuePrinting(first);
                                        },
                                        () -> {
                                            startTogether(started);
                                            continuePrinting(callback);
                                        });
                            } else {
                                runOnThreads(() -> {
                                    continuePrinting(first);
                                    continuePrinting(callback);
                                });
                            }
                        }
                    } else {
                        continuePrinting(callback);
                    }
                    if (mode.equals("twice")) {
                        callback.Continue(settings_);
                        callback.Continue(null);
                        settings_.setCopies(2);
                    }
                    return true;
                }

                @Override
                public boolean onPrintJob(CefBrowser browser, String documentName,
                        String pdfFilePath, CefPrintJobCallback callback) {
                    System.out.println("onPrintJob");
                    ++printed_;
                    callback.Continue();
                    return true;
                }

                @Override
                public void onPrintReset(CefBrowser browser) {
                    System.out.println("onPrintReset, printed: " + printed_);
                    boolean twoDialogs = mode.matches("dialogs|threads|cef|cef-thread");
                    if (printed_ < ++jobs_)
                        finish("not printed");
                    else if (jobs_ == (mode.equals("threads") ? 2 * ROUNDS : 2))
                        finish("printed");
                    else if (!twoDialogs)
                        SwingUtilities.invokeLater(browser::print);
                    else if (jobs_ % 2 == 0)
                        SwingUtilities.invokeLater(() -> browsers_.forEach(CefBrowser::print));
                }
            });
            client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
                @Override
                public void onBeforeClose(CefBrowser browser) {
                    closed_.countDown();
                }
            });
            client.addLoadHandler(new CefLoadHandlerAdapter() {
                @Override
                public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                    browser.print();
                }
            });
            SwingUtilities.invokeAndWait(() -> createBrowser(client));
        }

        private static void createBrowser(CefClient client) {
            CefBrowser browser = client.createBrowser("data:text/html,test", true, false);
            browsers_.add(browser);
            JFrame window = new JFrame();
            window.add(browser.getUIComponent());
            window.setSize(400, 300);
            window.setVisible(true);
        }

        private static void continuePrinting(CefPrintDialogCallback callback) {
            try {
                callback.Continue(settings_);
            } catch (IllegalArgumentException e) {
                System.out.println("rejected: " + e.getMessage());
                callback.Continue(createSettings());
            }
        }

        // Spins until two threads are here, so that they go on as close together as possible.
        private static void startTogether(AtomicInteger started) {
            started.incrementAndGet();
            while (started.get() < 2) Thread.yield();
        }

        // The UI thread waits until |code| has run on other threads, so CEF handles the calls
        // of |code| later.
        private static void runOnThreads(Runnable... code) {
            List<Thread> threads = new ArrayList<>();
            for (Runnable part : code) threads.add(new Thread(part));
            threads.forEach(Thread::start);
            try {
                for (Thread thread : threads) thread.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        private static CefPrintSettings createSettings() {
            CefPrintSettings settings = CefPrintSettings.create();
            setPage(settings);
            return settings;
        }

        // A4 at 300 DPI.
        private static void setPage(CefPrintSettings settings) {
            settings.setDPI(300);
            settings.setPrinterPrintableArea(
                    new Dimension(2480, 3508), new Rectangle(100, 100, 2280, 3308), false);
        }

        private static void finish(String result) {
            result_ = result;
            done_.countDown();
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
