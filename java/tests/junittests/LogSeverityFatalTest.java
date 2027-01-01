// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jogamp.common.GlueGenVersion;
import com.jogamp.opengl.GLProfile;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.CefSettings.LogSeverity;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefLoadHandlerAdapter;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

// The log level FATAL must not log more than the level ERROR.
class LogSeverityFatalTest {
    private static final String LOG_LINE = ":INFO:";

    @Test
    void fatal() throws Exception {
        assertFalse(
                log(LogSeverity.LOGSEVERITY_FATAL).contains(LOG_LINE), "INFO messages were logged");
    }

    // Controls: ERROR leaves out the INFO messages that the default level logs.
    @Test
    void errorAndDefault() throws Exception {
        assertFalse(
                log(LogSeverity.LOGSEVERITY_ERROR).contains(LOG_LINE), "INFO messages were logged");
        assertTrue(log(LogSeverity.LOGSEVERITY_DEFAULT).contains(LOG_LINE),
                "INFO messages were not logged");
    }

    private static String log(LogSeverity severity) throws Exception {
        String output = runChild(severity.name());
        assertTrue(output.contains("RESULT log"), "The page did not load");
        return output.substring(output.indexOf("RESULT log"));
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
                boolean exited = child.waitFor(120, TimeUnit.SECONDS);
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
        public static void main(String[] args) throws Exception {
            startWatchdog();
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            Path log = new File(args[1], "cef.log").toPath();
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[1] + File.separator + "cache";
            settings.log_file = log.toString();
            settings.log_severity = LogSeverity.valueOf(args[0]);
            CefClient client = CefApp.getInstance(settings).createClient();
            client.addLoadHandler(new CefLoadHandlerAdapter() {
                @Override
                public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                    try {
                        String text = !Files.exists(log)
                                ? ""
                                : new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
                        finish("log\n" + text);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });
            // CEF logs console messages at the level INFO.
            String url = "data:text/html,<script>console.log('test')</script>";
            client.createBrowser(url, true, false).createImmediately();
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
                    Thread.sleep(60000);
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
