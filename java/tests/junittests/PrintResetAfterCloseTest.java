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
import org.cef.callback.CefPrintDialogCallback;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

// Every onPrintStart() must be followed by an onPrintReset(), even if the browser
// closes while the print dialog is open.
@EnabledOnOs(OS.LINUX) // CefPrintHandler is only used there.
class PrintResetAfterCloseTest {
    @Test
    void browserClosesBeforeDialog() throws Exception {
        assertTrue(runChild("closeFirst").contains("RESULT starts=1 resets=1"),
                "onPrintReset() was not called with the browser of onPrintStart()");
    }

    // Control: cancel the dialog, then close the browser.
    @Test
    void dialogClosesBeforeBrowser() throws Exception {
        assertTrue(runChild("cancelFirst").contains("RESULT starts=1 resets=1"),
                "onPrintReset() was not called with the browser of onPrintStart()");
    }

    // Runs |mode| in a child JVM, which ends by itself, and returns its output.
    // CefApp is a per-process singleton, so each scenario needs its own JVM.
    private static String runChild(String mode) throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        try {
            File output = dir.resolve("output.txt").toFile();
            List<String> command = new ArrayList<>();
            command.add(System.getProperty("java.home") + File.separator + "bin" + File.separator
                    + "java");
            // JOGL needs this package on Java 9 and later.
            if (!System.getProperty("java.version").startsWith("1."))
                command.add("--add-exports=java.desktop/sun.awt=ALL-UNNAMED");
            command.add("-Djava.library.path=" + System.getProperty("java.library.path"));
            command.add("-XX:ErrorFile=" + dir.resolve("hs_err.log"));
            command.add("-cp");
            command.add(System.getProperty("java.class.path") + File.pathSeparator
                    + location(CefApp.class) + File.pathSeparator + location(Child.class)
                    + File.pathSeparator + location(GlueGenVersion.class) + File.pathSeparator
                    + location(GLProfile.class));
            command.add(Child.class.getName());
            command.add(mode);
            command.add(dir.toString());
            // Use a file, not a pipe: CEF helper processes inherit the stream.
            Process child = new ProcessBuilder(command)
                                    .redirectErrorStream(true)
                                    .redirectOutput(output)
                                    .start();
            try {
                boolean exited = child.waitFor(60, TimeUnit.SECONDS);
                String text =
                        new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
                System.out.println("--- " + mode + ", exit code "
                        + (exited ? child.exitValue() : "none") + "\n" + text);
                return text;
            } finally {
                child.destroyForcibly();
            }
        } finally {
            // CEF helper processes can still write to |dir| for a moment.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!deleteTree(dir.toFile()) && System.nanoTime() < deadline) Thread.sleep(50);
        }
    }

    private static String location(Class<?> cls) throws Exception {
        return new File(cls.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    private static boolean deleteTree(File file) {
        File[] children = Files.isSymbolicLink(file.toPath()) ? null : file.listFiles();
        if (children != null)
            for (File child : children) deleteTree(child);
        return file.delete();
    }

    public static class Child {
        private static int starts_ = 0;
        private static int resets_ = 0;
        private static CefBrowser printing_;

        public static void main(String[] args) throws Exception {
            startWatchdog();
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[1] + File.separator + "cache";
            // CEF needs in-process printing to run a CefPrintHandler.
            CefApp.getInstance(new String[] {"--disable-features=EnableOopPrintDrivers"}, settings);
            print(args[0].equals("closeFirst"));
        }

        private static void print(boolean closeFirst) throws Exception {
            CefClient client = CefApp.getInstance().createClient();
            AtomicReference<CefPrintDialogCallback> dialog = new AtomicReference<>();
            client.addPrintHandler(new CefPrintHandlerAdapter() {
                @Override
                public void onPrintStart(CefBrowser browser) {
                    System.out.println("onPrintStart");
                    starts_++;
                    printing_ = browser;
                }

                @Override
                public void onPrintSettings(
                        CefBrowser browser, CefPrintSettings settings, boolean getDefaults) {
                    // A4 at 300 DPI.
                    settings.setDPI(300);
                    settings.setPrinterPrintableArea(
                            new Dimension(2480, 3508), new Rectangle(100, 100, 2280, 3308), false);
                }

                @Override
                public boolean onPrintDialog(
                        CefBrowser browser, boolean hasSelection, CefPrintDialogCallback callback) {
                    System.out.println("onPrintDialog");
                    dialog.set(callback);
                    // Let the print code return to its caller first.
                    SwingUtilities.invokeLater(() -> {
                        if (closeFirst)
                            close(browser);
                        else
                            callback.cancel();
                    });
                    return true;
                }

                @Override
                public void onPrintReset(CefBrowser browser) {
                    System.out.println("onPrintReset");
                    // It must be the browser that onPrintStart() received.
                    if (browser == printing_) resets_++;
                    if (!closeFirst) SwingUtilities.invokeLater(() -> close(browser));
                }
            });
            client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
                @Override
                public void onBeforeClose(CefBrowser browser) {
                    System.out.println("onBeforeClose");
                    // The user dismisses the dialog after the browser is gone.
                    if (closeFirst) SwingUtilities.invokeLater(() -> dialog.get().cancel());
                    Timer timer = new Timer(
                            2000, e -> finish("starts=" + starts_ + " resets=" + resets_));
                    timer.setRepeats(false);
                    timer.start();
                }
            });
            client.addLoadHandler(new CefLoadHandlerAdapter() {
                @Override
                public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                    browser.print();
                }
            });
            SwingUtilities.invokeAndWait(() -> {
                CefBrowser browser = client.createBrowser("data:text/html,test", true, false);
                JFrame window = new JFrame();
                window.add(browser.getUIComponent());
                window.setSize(400, 300);
                window.setVisible(true);
            });
        }

        private static void close(CefBrowser browser) {
            browser.setCloseAllowed();
            browser.close(true);
        }

        private static void finish(String result) {
            System.out.println("RESULT " + result);
            System.out.flush();
            Runtime.getRuntime().halt(0);
        }

        // Ends a child that hangs.
        private static void startWatchdog() {
            Thread watchdog = new Thread(() -> {
                try {
                    Thread.sleep(30000);
                } catch (InterruptedException e) {
                    return;
                }
                finish("timeout, state=" + CefApp.getState());
            }, "watchdog");
            watchdog.setDaemon(true);
            watchdog.start();
        }
    }
}
