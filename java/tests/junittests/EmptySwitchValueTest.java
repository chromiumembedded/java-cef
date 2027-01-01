// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jogamp.common.GlueGenVersion;
import com.jogamp.opengl.GLProfile;

import org.cef.CefApp;
import org.cef.CefSettings;
import org.cef.callback.CefCommandLine;
import org.cef.handler.CefAppHandlerAdapter;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

// A command-line switch with an empty value must not get lost.
class EmptySwitchValueTest {
    @Test
    void emptyValueFromArguments() throws Exception {
        assertTrue(runChild("--jcef-test-switch=").contains("RESULT hasSwitch=true"),
                "The switch was lost");
    }

    @Test
    void emptyValueFromMethod() throws Exception {
        assertTrue(runChild("method").contains("RESULT hasSwitch=true"), "The switch was lost");
    }

    // Controls: a switch with a value and a switch without "=".
    @Test
    void otherSwitches() throws Exception {
        assertTrue(runChild("--jcef-test-switch=1").contains("RESULT hasSwitch=true value='1'"));
        assertTrue(runChild("--jcef-test-switch").contains("RESULT hasSwitch=true value=''"));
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
        private static final String NAME = "jcef-test-switch";

        public static void main(String[] args) throws Exception {
            startWatchdog();
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            boolean method = args[0].equals("method");
            String[] cefArgs = method ? new String[0] : new String[] {args[0]};
            CefApp.addAppHandler(new CefAppHandlerAdapter(cefArgs) {
                @Override
                public void onBeforeCommandLineProcessing(String type, CefCommandLine line) {
                    super.onBeforeCommandLineProcessing(type, line);
                    if (method) line.appendSwitchWithValue(NAME, "");
                    finish("hasSwitch=" + line.hasSwitch(NAME) + " value='"
                            + line.getSwitchValue(NAME) + "'");
                }
            });
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[1] + File.separator + "cache";
            CefApp.getInstance(settings).createClient();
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
