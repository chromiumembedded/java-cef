// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

// CefApp is a per-process singleton, so each scenario runs in a child JVM
// (CefAppLifecycleChild).
class CefAppLifecycleTest {
    private static final long TIMEOUT_SECONDS = 120;

    private static ProcessBuilder child(Path home, String mode, String cachePath) throws Exception {
        String cp =
                new File(CefApp.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                        .getPath()
                + File.pathSeparator
                + new File(CefAppLifecycleChild.class.getProtectionDomain()
                                   .getCodeSource()
                                   .getLocation()
                                   .toURI())
                          .getPath();
        String java =
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        ProcessBuilder pb = new ProcessBuilder(java,
                "-Djava.library.path=" + System.getProperty("java.library.path"), "-cp", cp,
                CefAppLifecycleChild.class.getName(), mode, cachePath);
        // Keep CEF's default user data directory out of the real home.
        pb.environment().put("HOME", home.toString());
        pb.environment().put("XDG_CONFIG_HOME", home.resolve("config").toString());
        pb.redirectErrorStream(true);
        return pb;
    }

    // Runs the child to completion and returns its output. This goes to a file, as
    // reading from a child that hangs would not end.
    private static List<String> run(Path tmp, ProcessBuilder builder) throws Exception {
        Path output = tmp.resolve("output.txt");
        Process child = builder.redirectOutput(output.toFile()).start();
        try {
            assertTrue(child.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS), "child timed out");
        } finally {
            child.destroyForcibly();
        }
        return Arrays.asList(
                new String(Files.readAllBytes(output), StandardCharsets.UTF_8).split("\\R"));
    }

    private static String find(List<String> lines, String prefix) {
        for (String l : lines)
            if (l.startsWith(prefix)) return l.substring(prefix.length());
        return "<missing> output=" + String.join("\n", lines);
    }

    @Test
    void argsPassedAfterGetInstanceAreApplied(@TempDir Path tmp) throws Exception {
        List<String> out = run(tmp, child(tmp, "late-args", tmp.resolve("cache").toString()));
        assertEquals("[late-switch]", find(out, "RESULT "));
    }

    @Test
    void settingsPassedAfterGetInstanceAreApplied(@TempDir Path tmp) throws Exception {
        Path cache = tmp.resolve("cache");
        Path home = tmp.resolve("home");
        home.toFile().mkdirs();
        List<String> out = run(tmp, child(home, "late-settings", cache.toString()));
        assertEquals("INITIALIZED", find(out, "RESULT "));
        String[] entries = cache.toFile().list();
        assertTrue(entries != null && entries.length > 0,
                "root_cache_path from getInstance(settings) was not used; home has "
                        + Arrays.toString(home.resolve("config").toFile().list()));
    }
}
