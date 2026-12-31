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
import org.cef.CefRequestContextSettings;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefRequestContext;
import org.cef.callback.CefNative;
import org.cef.handler.CefAppHandlerAdapter;
import org.cef.handler.CefClientHandler;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefLoadHandlerAdapter;
import org.cef.handler.CefRequestContextHandlerAdapter;
import org.cef.handler.CefResourceRequestHandler;
import org.cef.misc.BoolRef;
import org.cef.network.CefRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

// CefClient.dispose() must not lose a browser that is still being created.
@DisabledOnOs(OS.MAC) // The child JVM would need the app bundle.
class CefClientDisposePendingBrowserTest {
    @Test
    void pendingOffscreenBrowser() throws Exception {
        assertTerminates("alone-pending", 0);
    }

    @Test
    void pendingBrowserNextToOpenBrowser() throws Exception {
        assertTerminates("second-pending", 1);
    }

    // The browser is not created, but its request context is still released.
    @Test
    void pendingBrowserWithOwnContext() throws Exception {
        String output = assertTerminates("context-pending", 0);
        assertTrue(output.contains("context released: true"), "Context not released");
    }

    // Another thread disposes the client after creation has started.
    @Test
    void disposeDuringCreation() throws Exception {
        assertTerminates("during-creation", 1);
    }

    // The same for a browser in a window, in an application without off-screen browsers.
    @Test
    void disposeDuringCreationInWindow() throws Exception {
        assertTerminates("window-during-creation", 1);
    }

    // A browser uses its own new context, even if the application disposes the Java
    // object at once. Also requests the creation twice.
    @Test
    void contextDisposedWhilePending() throws Exception {
        String output = assertTerminates("context-disposed", 1);
        assertTrue(output.contains("own context used: true"), "Wrong request context");
        assertTrue(output.contains("DevTools client: true"), "No DevTools client");
    }

    // The second request for a browser runs when its client is already disposed, but the
    // browser is still open and must keep its request context.
    @Test
    void secondRequestForOpenBrowser() throws Exception {
        String output = assertTerminates("requested-twice", 1);
        assertTrue(output.contains("context kept until close: true"), "Context released early");
    }

    // Requests that come after the end of CEF are ignored.
    @Test
    void createAfterShutdown() throws Exception {
        assertTerminates("after-shutdown", 0);
    }

    // Control: the client is disposed after both browsers were created.
    @Test
    void createdBrowserNextToOpenBrowser() throws Exception {
        assertTerminates("second-created", 2);
    }

    // Returns the output of the child.
    private static String assertTerminates(String mode, int browsers) throws Exception {
        String output = runChild(mode);
        assertTrue(output.contains("RESULT terminated"), "CefApp did not terminate");
        assertEquals(browsers, output.split("onAfterCreated ", -1).length - 1, "created");
        assertEquals(browsers, output.split("onBeforeClose ", -1).length - 1, "closed");
        return output;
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
            // The watchdog of the child ends it earlier.
            boolean exited = child.waitFor(120, TimeUnit.SECONDS);
            File crash = dir.resolve("hs_err.log").toFile();
            if (crash.exists()) {
                // The start of the file has the crash location and stacks.
                String text = new String(Files.readAllBytes(crash.toPath()));
                System.out.println(text.split("siginfo:")[0]);
            }
            String text = read(output);
            assertTrue(exited, "Child did not exit");
            assertEquals(0, child.exitValue(), "Exit code of the child");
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
                "-XX:+IgnoreUnrecognizedVMOptions",
                "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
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
        private static volatile CefRequestContext ownContext_ = null;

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
            settings.windowless_rendering_enabled = !mode.equals("window-during-creation");
            settings.root_cache_path = args[1];
            CefApp app = CefApp.getInstance(settings);
            CefClient client = app.createClient();
            CountDownLatch firstCreated = new CountDownLatch(1);
            CountDownLatch bothCreated = new CountDownLatch(2);
            CountDownLatch closed = new CountDownLatch(1);
            client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
                @Override
                public void onAfterCreated(CefBrowser browser) {
                    System.out.println("onAfterCreated " + browser.getIdentifier());
                    System.out.println("DevTools client: " + (browser.getDevToolsClient() != null));
                    if (mode.equals("requested-twice") || mode.equals("window-during-creation"))
                        disposeOnOtherThread(client);
                    firstCreated.countDown();
                    bothCreated.countDown();
                }

                @Override
                public void onBeforeClose(CefBrowser browser) {
                    System.out.println("onBeforeClose " + browser.getIdentifier());
                    if (ownContext_ != null)
                        System.out.println("context kept until close: " + isAlive(ownContext_));
                    closed.countDown();
                }
            });
            if (mode.startsWith("second")) {
                // The first browser is open in a window.
                SwingUtilities.invokeAndWait(() -> {
                    JFrame window = new JFrame();
                    window.add(client.createBrowser("about:blank", false, false).getUIComponent());
                    window.setSize(400, 300);
                    window.setVisible(true);
                });
                firstCreated.await();
            }
            CefBrowser late = null;
            switch (mode) {
                case "during-creation":
                    disposeDuringCreation(client);
                    // Disposing |client| or |app| before this could hide a lost browser.
                    closed.await();
                    break;
                case "context-pending":
                    disposeWithOwnContext(client, args[1]);
                    break;
                case "context-disposed":
                    loadWithDisposedContext(client, args[1]);
                    client.dispose();
                    break;
                case "requested-twice":
                    // onAfterCreated() disposes the client, so the second request finds a
                    // disposed client and an open browser.
                    SwingUtilities.invokeAndWait(() -> {
                        ownContext_ =
                                createContext(args[1], new CefRequestContextHandlerAdapter() {});
                        CefBrowser browser =
                                client.createBrowser("about:blank", true, false, ownContext_);
                        browser.createImmediately();
                        browser.createImmediately();
                    });
                    closed.await();
                    break;
                case "window-during-creation":
                    SwingUtilities.invokeAndWait(() -> {
                        CefBrowser browser = client.createBrowser("about:blank", false, false);
                        JFrame window = new JFrame();
                        window.add(browser.getUIComponent());
                        window.setSize(400, 300);
                        window.setVisible(true);
                        browser.createImmediately();
                    });
                    closed.await();
                    // Without off-screen browsers onBeforeClose() is not called on the EDT.
                    // app.dispose() can deadlock with the rest of the close, so wait for it.
                    while (hasClient(app, client)) Thread.sleep(10);
                    break;
                case "after-shutdown":
                    CefRequestContext context =
                            createContext(args[1], new CefRequestContextHandlerAdapter() {});
                    late = client.createBrowser("about:blank", true, false, context);
                    // CEF cannot shut down with a live context.
                    context.dispose();
                    client.dispose();
                    break;
                case "alone-pending":
                case "second-pending":
                    SwingUtilities.invokeAndWait(() -> {
                        // CEF creates the browser in a later EDT task.
                        client.createBrowser("about:blank", true, false).createImmediately();
                        client.dispose();
                    });
                    break;
                default:
                    client.createBrowser("about:blank", true, false).createImmediately();
                    bothCreated.await();
                    client.dispose();
            }
            // Browser creation caches the global context.
            CefRequestContext.getGlobalContext().dispose();
            // On the EDT, so that it cannot overlap with the end of a browser close.
            SwingUtilities.invokeAndWait(app::dispose);
            terminated_.await();
            if (ownContext_ != null)
                System.out.println("context released: " + !isAlive(ownContext_));
            if (late != null) SwingUtilities.invokeAndWait(late::createImmediately);
            finish("terminated");
        }

        // Creating a browser reads the native handlers of |client| from a map. Holding its lock
        // stops the creation there until |client| is disposed.
        private static void disposeDuringCreation(CefClient client) throws Exception {
            Field handlers = CefClientHandler.class.getDeclaredField("N_CefHandle");
            handlers.setAccessible(true);
            CefBrowser browser = client.createBrowser("about:blank", true, false);
            synchronized (handlers.get(client)) {
                browser.createImmediately();
                while (!isBlockingAnotherThread()) Thread.sleep(1);
                client.dispose();
            }
        }

        private static boolean isBlockingAnotherThread() {
            for (ThreadInfo info : ManagementFactory.getThreadMXBean().dumpAllThreads(false, false))
                if (info.getLockOwnerId() == Thread.currentThread().getId()) return true;
            return false;
        }

        private static void disposeWithOwnContext(CefClient client, String root) throws Exception {
            SwingUtilities.invokeAndWait(() -> {
                ownContext_ = createContext(root, new CefRequestContextHandlerAdapter() {});
                client.createBrowser("about:blank", true, false, ownContext_).createImmediately();
                client.dispose();
            });
        }

        private static void loadWithDisposedContext(CefClient client, String root)
                throws Exception {
            CountDownLatch contextUsed = new CountDownLatch(1);
            CountDownLatch loaded = new CountDownLatch(1);
            client.addLoadHandler(new CefLoadHandlerAdapter() {
                @Override
                public void onLoadingStateChange(CefBrowser browser, boolean isLoading,
                        boolean canGoBack, boolean canGoForward) {
                    if (!isLoading) loaded.countDown();
                }
            });
            SwingUtilities.invokeAndWait(() -> {
                CefRequestContext context =
                        createContext(root, new CefRequestContextHandlerAdapter() {
                            @Override
                            public CefResourceRequestHandler getResourceRequestHandler(
                                    CefBrowser browser, CefFrame frame, CefRequest request,
                                    boolean isNavigation, boolean isDownload,
                                    String requestInitiator, BoolRef disableDefaultHandling) {
                                contextUsed.countDown();
                                return null;
                            }
                        });
                CefBrowser browser =
                        client.createBrowser("http://127.0.0.1:1/", true, false, context);
                browser.createImmediately();
                browser.createImmediately();
                context.dispose();
            });
            // The load fails without network access, but only after the handler was asked.
            loaded.await();
            System.out.println("own context used: " + (contextUsed.getCount() == 0));
        }

        // Returns after the client was disposed. CEF closes the browser in a later task.
        private static void disposeOnOtherThread(CefClient client) {
            Thread thread = new Thread(client::dispose);
            thread.start();
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private static boolean hasClient(CefApp app, CefClient client) throws Exception {
            Field clients = CefApp.class.getDeclaredField("clients_");
            clients.setAccessible(true);
            synchronized (app) {
                return ((Set<?>) clients.get(app)).contains(client);
            }
        }

        private static boolean isAlive(CefRequestContext context) {
            return ((CefNative) context).getNativeRef("CefRequestContext") != 0;
        }

        private static CefRequestContext createContext(
                String root, CefRequestContextHandlerAdapter handler) {
            CefRequestContextSettings settings = new CefRequestContextSettings();
            settings.cache_path = root + File.separator + "own";
            return CefRequestContext.createContext(settings, handler);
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
                    Thread.sleep(60000);
                } catch (InterruptedException e) {
                    return;
                }
                System.out.println("HANG state=" + CefApp.getState());
                ThreadMXBean threads = ManagementFactory.getThreadMXBean();
                System.out.println(
                        "deadlocked=" + Arrays.toString(threads.findDeadlockedThreads()));
                for (ThreadInfo info : threads.dumpAllThreads(true, true)) System.out.println(info);
                System.out.flush();
                Runtime.getRuntime().halt(3);
            }, "watchdog");
            watchdog.setDaemon(true);
            watchdog.start();
        }
    }
}
