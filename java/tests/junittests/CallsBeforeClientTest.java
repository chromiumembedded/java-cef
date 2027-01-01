// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefApp;
import org.cef.CefApp.CefAppState;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.OS;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.browser.CefRequestContext;
import org.cef.callback.CefDragData;
import org.cef.callback.CefQueryCallback;
import org.cef.callback.CefSchemeRegistrar;
import org.cef.handler.CefAppHandlerAdapter;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefMessageRouterHandler;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.cef.handler.CefRequestContextHandlerAdapter;
import org.cef.misc.CefPrintSettings;
import org.cef.network.CefPostData;
import org.cef.network.CefPostDataElement;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.function.Executable;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

// CEF starts with the first CefApp.createClient(). A call that needs CEF before
// that must throw instead of ending the process. Each case needs its own JVM
// because CEF starts once per process.
@DisabledOnOs(org.junit.jupiter.api.condition.OS.MAC) // The child JVM would need the app bundle.
class CallsBeforeClientTest {
    private static final String URL = "https://jcef.test/early-router.html";

    @Test
    void callsThrowUntilCefStarts() throws Exception {
        assertResult("calls", "done");
    }

    @Test
    void handlerAddedAfterClient() throws Exception {
        assertResult("late-handler", "answer");
    }

    @Test
    void routerAndHandlerAfterClient() throws Exception {
        assertResult("late", "answer");
    }

    private static void assertResult(String mode, String expected) throws Exception {
        assertTrue(runChild(mode).contains("RESULT " + expected),
                "Unexpected result, see the output of the child JVM");
    }

    // Runs |mode| in a child JVM and returns its output.
    private static String runChild(String mode) throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        // Use a file, not a pipe: CEF helper processes inherit the stream.
        File output = dir.resolve("output.txt").toFile();
        ProcessBuilder builder = new ProcessBuilder(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "-Djava.library.path=" + System.getProperty("java.library.path"),
                "-XX:ErrorFile=" + dir.resolve("hs_err.log"), "-cp",
                location(CefApp.class) + File.pathSeparator + location(Child.class)
                        + File.pathSeparator + location(Assertions.class),
                Child.class.getName(), mode, dir.resolve("cache").toString());
        Process child = builder.redirectErrorStream(true).redirectOutput(output).start();
        try {
            assertTrue(child.waitFor(180, TimeUnit.SECONDS), "The child JVM did not exit");
            String text = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
            System.out.println("mode " + mode + " exit code " + child.exitValue() + "\n" + text);
            return text;
        } finally {
            child.destroyForcibly();
            delete(dir);
        }
    }

    private static String location(Class<?> cls) throws Exception {
        return new File(cls.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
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

    // Child process entry point.
    public static class Child {
        public static void main(String[] args) {
            try {
                finish(run(args[0], args[1]));
            } catch (Throwable error) {
                error.printStackTrace(System.out);
                finish("error");
            }
        }

        private static String run(String mode, String cachePath) throws Exception {
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefSettings settings = new CefSettings();
            settings.root_cache_path = cachePath;
            if (mode.equals("calls")) return runCalls(settings);

            CefApp app = CefApp.getInstance(settings);
            ReplyHandler handler = new ReplyHandler("answer");
            CefMessageRouter router = null;
            if (mode.equals("late-handler")) router = CefMessageRouter.create();
            // Keeps CEF running, and starts it.
            app.createClient();
            if (mode.equals("late")) router = CefMessageRouter.create(handler);
            if (mode.equals("late-handler")) assertTrue(router.addHandler(handler, true));

            Page page = Page.create();
            page.client().addMessageRouter(router);
            page.open(URL);
            return page.ask("cefQuery", "request");
        }

        private static String runCalls(CefSettings settings) throws Exception {
            Map<String, Callable<Object>> calls = new LinkedHashMap<>();
            calls.put("CefRequest", CefRequest::create);
            calls.put("CefResponse", CefResponse::create);
            calls.put("CefPostData", CefPostData::create);
            calls.put("CefPostDataElement", CefPostDataElement::create);
            calls.put("CefPrintSettings", CefPrintSettings::create);
            calls.put("CefDragData", CefDragData::create);
            calls.put("getGlobalContext", CefRequestContext::getGlobalContext);
            calls.put("createContext", () -> CefRequestContext.createContext(null));
            calls.put("createContext with handler",
                    () -> CefRequestContext.createContext(new CefRequestContextHandlerAdapter() {
                    }));
            // Windows loads the native library later, in getInstance().
            if (!OS.isWindows()) assertThrow("without CefApp", calls);

            CountDownLatch initialized = new CountDownLatch(1);
            Queue<Throwable> errors = new ConcurrentLinkedQueue<>();
            CefApp.addAppHandler(new CefAppHandlerAdapter(null) {
                @Override
                public void stateHasChanged(CefAppState state) {
                    // This can arrive before CEF starts.
                    if (state != CefAppState.INITIALIZING) return;
                    try {
                        CefRequest.create();
                    } catch (IllegalStateException e) {
                        check(() -> assertAdvice("stateHasChanged", e));
                    }
                }

                @Override
                public void onRegisterCustomSchemes(CefSchemeRegistrar registrar) {
                    check(() -> assertNotNull(CefRequest.create(), "onRegisterCustomSchemes"));
                }

                @Override
                public void onContextInitialized() {
                    check(() -> assertSucceed("onContextInitialized", calls));
                    initialized.countDown();
                }

                private void check(Executable check) {
                    try {
                        check.execute();
                    } catch (Throwable e) {
                        errors.add(e);
                    }
                }
            });

            CefApp app = CefApp.getInstance(settings);
            CefMessageRouter router = CefMessageRouter.create();
            CefMessageRouterHandler handler = new ReplyHandler("");
            calls.put("CefMessageRouter with handler", () -> CefMessageRouter.create(handler));
            calls.put("addHandler", () -> router.addHandler(handler, true));
            calls.put("cancelPending", () -> {
                router.cancelPending(null, null);
                return true;
            });
            calls.put("registerSchemeHandlerFactory",
                    ()
                            -> app.registerSchemeHandlerFactory("https", "early.test",
                                    (browser, frame, scheme, request) -> null));
            assertThrow("without a client", calls);
            // These did not need CEF and still don't throw.
            assertFalse(router.addHandler(null, true));
            assertFalse(router.removeHandler(handler));

            app.createClient();
            assertTrue(initialized.await(60, TimeUnit.SECONDS), "CEF did not start");
            for (Throwable error : errors) throw new AssertionError(error);
            assertSucceed("with a client", calls);
            return "done";
        }

        private static void assertThrow(String when, Map<String, Callable<Object>> calls) {
            calls.forEach((name, call) -> {
                // If the process ends here, the last line names the call.
                System.out.println(name + " " + when);
                assertAdvice(name, assertThrows(IllegalStateException.class, call::call, name));
            });
        }

        private static void assertAdvice(String name, IllegalStateException error) {
            assertTrue(error.getMessage().contains("CefApp.createClient()"), name + ": " + error);
        }

        private static void assertSucceed(String when, Map<String, Callable<Object>> calls)
                throws Exception {
            for (Map.Entry<String, Callable<Object>> call : calls.entrySet()) {
                Object result = call.getValue().call();
                assertTrue(result != null && !result.equals(false), call.getKey() + " " + when);
            }
        }

        private static void finish(String result) {
            System.out.println("RESULT " + result);
            System.out.flush();
            Runtime.getRuntime().halt(0);
        }
    }

    private static final class ReplyHandler extends CefMessageRouterHandlerAdapter {
        private final String reply_;

        ReplyHandler(String reply) {
            reply_ = reply;
        }

        @Override
        public boolean onQuery(CefBrowser browser, CefFrame frame, long queryId, String request,
                boolean persistent, CefQueryCallback callback) {
            callback.success(reply_);
            return true;
        }
    }

    // A window with one browser. Scripts report their result through the title.
    private static final class Page extends TestFrame {
        private final BlockingQueue<String> titles_ = new LinkedBlockingQueue<>();
        private final BlockingQueue<String> loads_ = new LinkedBlockingQueue<>();
        private int evaluations_ = 0;

        static Page create() throws Exception {
            AtomicReference<Page> page = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> page.set(new Page()));
            return page.get();
        }

        @Override
        protected void setupTest() {
            addResource(URL, "<html></html>", "text/html");
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    titles_.add(title);
                }
            });
        }

        CefClient client() {
            return client_;
        }

        void open(String url) throws Exception {
            SwingUtilities.invokeAndWait(() -> createBrowser(url));
            awaitItem(loads_, url);
        }

        @Override
        public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
            if (frame.isMain()) loads_.add(frame.getURL());
        }

        // Returns the value of |expression|, or of the promise it returns.
        String evaluate(String expression) throws Exception {
            String tag = "result" + ++evaluations_ + "=";
            browser_.executeJavaScript("(async()=>" + expression + ")().then(v=>document.title='"
                            + tag + "'+v,e=>document.title='" + tag + "error '+e)",
                    "", 0);
            return awaitItem(titles_, tag).substring(tag.length());
        }

        // Sends |request| to |function| and returns the answer.
        String ask(String function, String request) throws Exception {
            return evaluate("new Promise((ok,bad)=>window." + function + "({request:'" + request
                    + "',onSuccess:ok,onFailure:code=>bad(code)}))");
        }

        // Returns the next item that starts with |prefix|.
        private static String awaitItem(BlockingQueue<String> queue, String prefix)
                throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (true) {
                String item = queue.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                assertNotNull(item, "Timed out waiting for " + prefix);
                if (item.startsWith(prefix)) return item;
            }
        }
    }
}
