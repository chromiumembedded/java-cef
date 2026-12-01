// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE.txt file.

package tests.junittests;

import org.junit.platform.console.ConsoleLauncher;

import java.util.ArrayList;
import java.util.List;

/** Entry point for the macOS JUnit app bundle. */
public class JUnitRunner {
    public static void main(String[] args) {
        String cachePath = System.getenv("JCEF_TEST_ROOT_CACHE_PATH");
        if (cachePath != null) {
            System.setProperty("jcef.test.root_cache_path", cachePath);
        }
        List<String> junitArgs = new ArrayList<>();
        for (int i = 0; i < args.length; ++i) {
            // AppKit reads this native launch option before Java starts.
            if (args[i].equals("-ApplePersistenceIgnoreState") && i + 1 < args.length) {
                ++i;
                continue;
            }
            junitArgs.add(args[i]);
        }
        ConsoleLauncher.main(junitArgs.toArray(new String[0]));
    }
}
