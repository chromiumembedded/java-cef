// Copyright (c) 2019 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.extension.ExtensionContext.Namespace.GLOBAL;

import org.cef.CefApp;
import org.cef.CefApp.CefAppState;
import org.cef.CefSettings;
import org.cef.OS;
import org.cef.browser.CefRequestContext;
import org.cef.handler.CefAppHandlerAdapter;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.util.concurrent.CountDownLatch;

// All test cases must install this extension for CEF to be properly initialized
// and shut down.
//
// For example:
//
//   @ExtendWith(TestSetupExtension.class)
//   class FooTest {
//        @Test
//        void testCaseThatRequiresCEF() {}
//   }
//
// This code is based on https://stackoverflow.com/a/51556718.
public class TestSetupExtension
        implements BeforeAllCallback, ExtensionContext.Store.CloseableResource {
    private static boolean initialized_ = false;
    private static boolean windowlessRenderingEnabled_;
    private static CountDownLatch countdown_ = new CountDownLatch(1);

    @Override
    public void beforeAll(ExtensionContext context) {
        boolean windowlessRenderingEnabled =
                !OS.isWindows() || !context.getTags().contains("windowed-input");
        if (!initialized_) {
            initialized_ = true;
            windowlessRenderingEnabled_ = windowlessRenderingEnabled;
            initialize(context);
        } else if (windowlessRenderingEnabled_ != windowlessRenderingEnabled) {
            throw new IllegalStateException(
                    "Windows windowed-input tests require a separate JVM; use tools/run_tests.bat");
        }
    }

    // Executed before any tests are run.
    private void initialize(ExtensionContext context) {
        TestSetupContext.initialize(context);

        if (TestSetupContext.debugPrint()) {
            System.out.println("TestSetupExtension.initialize");
        }

        // Register a callback hook for when the root test context is shut down.
        context.getRoot().getStore(GLOBAL).put("jcef_test_setup", this);

        // Perform startup initialization on platforms that require it.
        if (!CefApp.startup(new String[0])) {
            System.out.println("Startup initialization failed!");
            return;
        }

        CefApp.addAppHandler(new CefAppHandlerAdapter(null) {
            @Override
            public void stateHasChanged(org.cef.CefApp.CefAppState state) {
                if (state == CefAppState.TERMINATED) {
                    // Signal completion of CEF shutdown.
                    countdown_.countDown();
                }
            }
        });

        // Initialize the singleton CefApp instance.
        CefSettings settings = new CefSettings();
        settings.windowless_rendering_enabled = windowlessRenderingEnabled_;
        settings.root_cache_path = System.getProperty("jcef.test.root_cache_path");
        CefApp app = CefApp.getInstance(settings);

        // Initialize CEF before tests use native objects without a browser.
        app.createClient().dispose();
    }

    // Executed after all tests have completed.
    @Override
    public void close() {
        if (TestSetupContext.debugPrint()) {
            System.out.println("TestSetupExtension.close");
        }

        // Browser creation caches a shared global context. Release it only after
        // all tests have finished using it, before CEF checks shutdown ownership.
        CefRequestContext.getGlobalContext().dispose();
        CefApp.getInstance().dispose();

        // Wait for CEF shutdown to complete.
        try {
            countdown_.await();
        } catch (InterruptedException e) {
        }
    }
}
