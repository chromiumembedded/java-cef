// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

// An onPrintDialog() or onPrintJob() that runs its callback and then returns
// false or throws must not crash the JVM.
@EnabledOnOs(OS.LINUX) // CEF only uses CefPrintHandler there.
class PrintDialogCallbackTest {
    @Test
    void dialogCanceledAndRefused() throws Exception {
        assertTrue(runChild("false").contains("RESULT finished"), "Printing did not finish");
    }

    @Test
    void dialogCanceledAndThrows() throws Exception {
        assertTrue(runChild("throw").contains("RESULT finished"), "Printing did not finish");
    }

    // CEF has not handled the callback yet when the handler returns false, so false counts.
    @Test
    void dialogContinuedOnThreadAndRefused() throws Exception {
        String output = runChild("thread");
        assertTrue(output.contains("RESULT finished"), "Printing did not finish");
        assertFalse(output.contains("onPrintJob"), "The page was printed");
    }

    @Test
    void jobCompletedAndRefused() throws Exception {
        String output = runChild("job-false");
        assertTrue(output.contains("RESULT finished"), "Printing did not finish");
        assertFalse(output.contains("The job ended twice"), "The job ended twice");
        assertTrue(output.contains("onPrintJob executed the callback"), "No error was logged");
    }

    @Test
    void jobCompletedAndThrows() throws Exception {
        String output = runChild("job-throw");
        assertTrue(output.contains("RESULT finished"), "Printing did not finish");
        assertFalse(output.contains("The job ended twice"), "The job ended twice");
        assertTrue(output.contains("onPrintJob executed the callback"), "No error was logged");
    }

    @Test
    void jobCompletedOnThreadAndRefused() throws Exception {
        assertTrue(runChild("job-thread").contains("RESULT finished"), "Printing did not finish");
    }

    // Control: the callback is not used, so the job ends without it.
    @Test
    void jobRefused() throws Exception {
        String output = runChild("job-refuse");
        assertTrue(output.contains("RESULT finished"), "Printing did not finish");
        assertFalse(output.contains("executed the callback"), "An error was logged");
    }

    // Control: the callback is not used, so the dialog ends without it.
    @Test
    void dialogRefused() throws Exception {
        String output = runChild("refuse");
        assertTrue(output.contains("RESULT finished"), "Printing did not finish");
        assertFalse(output.contains("executed the callback"), "An error was logged");
    }

    // Control: cancel the dialog and return true.
    @Test
    void dialogCanceled() throws Exception {
        assertTrue(runChild("true").contains("RESULT finished"), "Printing did not finish");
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
            if (text.contains("RESULT finished")) assertEquals(0, child.exitValue(), "exit code");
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
        private static final CountDownLatch printed_ = new CountDownLatch(1);
        private static final CountDownLatch closed_ = new CountDownLatch(1);
        private static final CountDownLatch terminated_ = new CountDownLatch(1);
        private static CefBrowser browser_;
        private static Path firstPdf_;
        private static Path pdf_;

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
            run(args[0]);
            printed_.await();
            // Shut CEF down, so that an abort at the end of the process is noticed.
            SwingUtilities.invokeAndWait(() -> browser_.close(true));
            closed_.await();
            // On the EDT, because that is where the close still has to finish.
            SwingUtilities.invokeAndWait(() -> {
                CefRequestContext.getGlobalContext().dispose();
                CefApp.getInstance().dispose();
            });
            terminated_.await();
            if (pdf_ != null && !Files.deleteIfExists(pdf_))
                System.out.println("The job ended twice");
            System.out.println("RESULT finished");
            System.out.flush();
            Runtime.getRuntime().halt(0);
        }

        // CEF deletes the PDF file when the job ends. Puts a new file in its place, which is
        // deleted too if the job ends a second time.
        private static void replaceDeletedFile(Path pdf) {
            waitUntilDeleted(pdf);
            try {
                pdf_ = Files.createFile(pdf);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        private static void waitUntilDeleted(Path file) {
            try {
                while (Files.exists(file)) Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        private static void run(String mode) throws Exception {
            CefClient client = CefApp.getInstance().createClient();
            client.addPrintHandler(new CefPrintHandlerAdapter() {
                @Override
                public void onPrintSettings(
                        CefBrowser browser, CefPrintSettings settings, boolean getDefaults) {
                    System.out.println("onPrintSettings " + getDefaults);
                    setPage(settings);
                }

                @Override
                public boolean onPrintDialog(
                        CefBrowser browser, boolean hasSelection, CefPrintDialogCallback callback) {
                    System.out.println("onPrintDialog");
                    System.out.flush();
                    if (mode.equals("refuse")) return false;
                    CefPrintSettings settings = CefPrintSettings.create();
                    setPage(settings);
                    if (mode.equals("thread")) {
                        runOnThread(() -> callback.Continue(settings));
                        return false;
                    }
                    if (mode.startsWith("job-")) {
                        callback.Continue(settings);
                        return true;
                    }
                    callback.cancel();
                    if (mode.equals("throw")) throw new IllegalStateException("test exception");
                    return mode.equals("true");
                }

                @Override
                public boolean onPrintJob(CefBrowser browser, String documentName,
                        String pdfFilePath, CefPrintJobCallback callback) {
                    System.out.println("onPrintJob");
                    System.out.flush();
                    if (mode.equals("job-refuse")) return false;
                    if (mode.equals("job-thread")) {
                        runOnThread(callback::Continue);
                        return false;
                    }
                    Path pdf = Paths.get(pdfFilePath);
                    callback.Continue();
                    if (firstPdf_ == null) {
                        // Print a page without a mistake first.
                        firstPdf_ = pdf;
                        return true;
                    }
                    replaceDeletedFile(pdf);
                    if (mode.equals("job-throw")) throw new IllegalStateException("test exception");
                    return false;
                }

                @Override
                public void onPrintReset(CefBrowser browser) {
                    System.out.println("onPrintReset");
                    if (firstPdf_ == null || pdf_ != null) {
                        printed_.countDown();
                        return;
                    }
                    // CEF deletes no files until its startup has finished, so wait for that.
                    new Thread(() -> {
                        waitUntilDeleted(firstPdf_);
                        SwingUtilities.invokeLater(browser::print);
                    }).start();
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
            SwingUtilities.invokeAndWait(() -> {
                browser_ = client.createBrowser("data:text/html,test", true, false);
                JFrame window = new JFrame();
                window.add(browser_.getUIComponent());
                window.setSize(400, 300);
                window.setVisible(true);
            });
        }

        private static void runOnThread(Runnable code) {
            Thread thread = new Thread(code);
            thread.start();
            try {
                thread.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        // A4 at 300 DPI.
        private static void setPage(CefPrintSettings settings) {
            settings.setDPI(300);
            settings.setPrinterPrintableArea(
                    new Dimension(2480, 3508), new Rectangle(100, 100, 2280, 3308), false);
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
