// Copyright (c) 2013 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef;

import org.cef.callback.CefSchemeHandlerFactory;
import org.cef.handler.CefAppHandler;
import org.cef.handler.CefAppHandlerAdapter;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.FilenameFilter;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Exposes static methods for managing the global CEF context.
 *
 * The optional {@code jcef.library.path} system property selects a single existing
 * directory for JCEF resource discovery. It does not replace native library loading.
 * An absent or empty value retains discovery through {@code java.library.path}; an
 * invalid directory throws {@link IllegalArgumentException}. Explicit settings paths
 * and the macOS {@code --framework-dir-path} switch take precedence over derived paths.
 */
public class CefApp extends CefAppHandlerAdapter {
    public final class CefVersion {
        public final int JCEF_COMMIT_NUMBER;

        public final int CEF_VERSION_MAJOR;
        public final int CEF_VERSION_MINOR;
        public final int CEF_VERSION_PATCH;
        public final int CEF_COMMIT_NUMBER;

        public final int CHROME_VERSION_MAJOR;
        public final int CHROME_VERSION_MINOR;
        public final int CHROME_VERSION_BUILD;
        public final int CHROME_VERSION_PATCH;

        private CefVersion(int jcefCommitNo, int cefMajor, int cefMinor, int cefPatch,
                int cefCommitNo, int chrMajor, int chrMin, int chrBuild, int chrPatch) {
            JCEF_COMMIT_NUMBER = jcefCommitNo;

            CEF_VERSION_MAJOR = cefMajor;
            CEF_VERSION_MINOR = cefMinor;
            CEF_VERSION_PATCH = cefPatch;
            CEF_COMMIT_NUMBER = cefCommitNo;

            CHROME_VERSION_MAJOR = chrMajor;
            CHROME_VERSION_MINOR = chrMin;
            CHROME_VERSION_BUILD = chrBuild;
            CHROME_VERSION_PATCH = chrPatch;
        }

        public String getJcefVersion() {
            return CEF_VERSION_MAJOR + "." + CEF_VERSION_MINOR + "." + CEF_VERSION_PATCH + "."
                    + JCEF_COMMIT_NUMBER;
        }

        public String getCefVersion() {
            return CEF_VERSION_MAJOR + "." + CEF_VERSION_MINOR + "." + CEF_VERSION_PATCH;
        }

        public String getChromeVersion() {
            return CHROME_VERSION_MAJOR + "." + CHROME_VERSION_MINOR + "." + CHROME_VERSION_BUILD
                    + "." + CHROME_VERSION_PATCH;
        }

        @Override
        public String toString() {
            return "JCEF Version = " + getJcefVersion() + "\n"
                    + "CEF Version = " + getCefVersion() + "\n"
                    + "Chromium Version = " + getChromeVersion();
        }
    }

    /**
     * The CefAppState gives you a hint if the CefApp is already usable or not
     * usable any more. See values for details.
     */
    public enum CefAppState {
        /**
         * No CefApp instance was created yet. Call getInstance() to create a new
         * one.
         */
        NONE,

        /**
         * CefApp is new created but not initialized yet. No CefClient and no
         * CefBrowser was created until now.
         */
        NEW,

        /**
         * CefApp is in its initializing process. Please wait until initializing is
         * finished.
         */
        INITIALIZING,

        /**
         * CefApp is up and running. At least one CefClient was created and the
         * message loop is running. You can use all classes and methods of JCEF now.
         */
        INITIALIZED,

        /**
         * CEF initialization has failed (for example due to a second process using
         * the same root_cache_path).
         */
        INITIALIZATION_FAILED,

        /**
         * CefApp is in its shutdown process. All CefClients and CefBrowser
         * instances will be disposed. No new CefClient or CefBrowser is allowed to
         * be created. The message loop will be performed until all CefClients and
         * all CefBrowsers are disposed completely.
         */
        SHUTTING_DOWN,

        /**
         * CefApp is terminated and can't be used any more. You can shutdown the
         * application safely now.
         */
        TERMINATED
    }

    /**
     * According the singleton pattern, this attribute keeps
     * one single object of this class.
     */
    private static CefApp self = null;
    private static CefAppHandler appHandler_ = null;
    private static final Object stateLock_ = new Object();
    private static CefAppState state_ = CefAppState.NONE; // Guarded by |stateLock_|.
    private final Object startLock_ = new Object(); // See startLock().
    private Timer workTimer_ = null;
    private boolean shutdownStarted_ = false; // Accessed only on the EDT.
    private boolean initializing_ = false; // CEF is starting. Accessed only on the EDT.
    private boolean initialized_ = false; // CEF did start. Accessed only on the EDT.
    private HashSet<CefClient> clients_ = new HashSet<CefClient>();
    private CefSettings settings_ = null;

    /**
     * To get an instance of this class, use the method
     * getInstance() instead of this CTOR.
     *
     * The CTOR is called by getInstance() as needed and
     * loads all required JCEF libraries.
     *
     * @throws UnsatisfiedLinkError
     */
    private CefApp(String[] args, CefSettings settings) throws UnsatisfiedLinkError {
        super(args);
        if (settings != null) settings_ = settings.clone();
        if (OS.isWindows()) {
            SystemBootstrap.loadLibrary("jawt");
            SystemBootstrap.loadLibrary("chrome_elf");
            SystemBootstrap.loadLibrary("libcef");

            // Other platforms load this library in CefApp.startup().
            SystemBootstrap.loadLibrary("jcef");
        } else if (OS.isLinux()) {
            SystemBootstrap.loadLibrary("cef");
        }
        if (appHandler_ == null) {
            appHandler_ = this;
        }

        // Don't wait for the AWT event dispatching thread (EDT) here. It may be waiting for
        // the lock that getInstance() holds.
        try {
            // Perform native pre-initialization.
            if (!N_PreInitialize())
                throw new IllegalStateException("Failed to pre-initialize native code");
            // An earlier interrupt ends here, so that it doesn't end the wait in the
            // createClient() call that usually comes next.
            if (!SwingUtilities.isEventDispatchThread() && Thread.interrupted())
                throw new InterruptedException();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Assign an AppHandler to CefApp. The AppHandler can be used to evaluate
     * application arguments, to register your own schemes and to hook into the
     * shutdown sequence. See CefAppHandler for more details.
     *
     * This method must be called before CefApp is initialized. CefApp will be
     * initialized automatically if you call createClient() the first time.
     * @param appHandler An instance of CefAppHandler.
     *
     * @throws IllegalStateException in case of CefApp is already initialized
     */
    public static void addAppHandler(CefAppHandler appHandler) throws IllegalStateException {
        if (getState().compareTo(CefAppState.NEW) > 0)
            throw new IllegalStateException("Must be called before CefApp is initialized");
        appHandler_ = appHandler;
    }

    /**
     * Get an instance of this class.
     * @return an instance of this class
     * @throws UnsatisfiedLinkError
     */
    public static synchronized CefApp getInstance() throws UnsatisfiedLinkError {
        return getInstance(null, null);
    }

    public static synchronized CefApp getInstance(String[] args) throws UnsatisfiedLinkError {
        return getInstance(args, null);
    }

    public static synchronized CefApp getInstance(CefSettings settings)
            throws UnsatisfiedLinkError {
        return getInstance(null, settings);
    }

    public static synchronized CefApp getInstance(String[] args, CefSettings settings)
            throws UnsatisfiedLinkError {
        if (settings != null) {
            if (getState() != CefAppState.NONE && getState() != CefAppState.NEW)
                throw new IllegalStateException("Settings can only be passed to CEF"
                        + " before createClient is called the first time.");
        }
        if (self == null) {
            if (getState() == CefAppState.TERMINATED)
                throw new IllegalStateException("CefApp was terminated");
            self = new CefApp(args, settings);
            setState(CefAppState.NEW);
        }
        return self;
    }

    public final void setSettings(CefSettings settings) throws IllegalStateException {
        if (getState() != CefAppState.NONE && getState() != CefAppState.NEW)
            throw new IllegalStateException("Settings can only be passed to CEF"
                    + " before createClient is called the first time.");
        settings_ = settings.clone();
    }

    public final CefVersion getVersion() {
        try {
            return N_GetVersion();
        } catch (UnsatisfiedLinkError ule) {
            ule.printStackTrace();
        }
        return null;
    }

    /**
     * Returns the current state of CefApp.
     * @return current state.
     */
    public final static CefAppState getState() {
        synchronized (stateLock_) {
            return state_;
        }
    }

    private static final void setState(final CefAppState state) {
        synchronized (stateLock_) {
            // If dispose() was called during initialization, the end of initialization must
            // not undo that.
            if (state.compareTo(state_) < 0) return;
            state_ = state;
        }
        // Execute on the AWT event dispatching thread.
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (appHandler_ != null) appHandler_.stateHasChanged(state);
            }
        });
    }

    /**
     * Returns the lock for a whole createClient() or dispose() call. The thread that starts
     * CEF holds it while it waits for the EDT, so the EDT must not wait for it. The EDT uses
     * the lock of this object instead, which nobody holds while waiting for the EDT.
     */
    private Object startLock() {
        return SwingUtilities.isEventDispatchThread() ? this : startLock_;
    }

    /**
     * To shutdown the system, it's important to call the dispose
     * method. Calling this method closes all client instances with
     * and all browser instances each client owns. After that the
     * message loop is terminated and CEF is shutdown. CefApp also ends in
     * state TERMINATED if CEF failed to initialize.
     */
    public final void dispose() {
        HashSet<CefClient> clients;
        synchronized (startLock()) {
            clients = startShutdown();
        }
        // Never call a client while holding the CefApp lock: a closing client holds its
        // own lock when it calls clientWasDisposed(). A client that finishes before its
        // turn here ignores the call.
        for (CefClient c : clients) {
            c.dispose();
        }
    }

    /**
     * Enter the shutdown state.
     * @return the clients that the caller has to dispose. Empty if there are none, or if
     *         there is nothing to shut down.
     */
    private synchronized HashSet<CefClient> startShutdown() {
        // Use a copy of the HashSet to avoid iterating during modification.
        HashSet<CefClient> clients = new HashSet<CefClient>();
        switch (getState()) {
            case NEW:
                // Nothing to do inspite of invalidating the state
                setState(CefAppState.TERMINATED);
                break;

            case INITIALIZING:
            case INITIALIZED:
            case INITIALIZATION_FAILED:
                // (3) Shutdown sequence. Close all clients and continue.
                setState(CefAppState.SHUTTING_DOWN);
                if (clients_.isEmpty()) {
                    shutdown();
                } else {
                    // shutdown() will be called from clientWasDisposed() when the last
                    // client is gone. No client can be added in this state.
                    clients.addAll(clients_);
                }
                break;

            case NONE:
            case SHUTTING_DOWN:
            case TERMINATED:
                // Ignore shutdown, CefApp is already terminated, in shutdown progress
                // or was never created (shouldn't be possible)
                break;
        }
        return clients;
    }

    /**
     * Creates a new client instance and returns it to the caller.
     * One client instance is responsible for one to many browser
     * instances
     * @return a new client instance
     */
    public CefClient createClient() {
        synchronized (startLock()) {
            String libraryPath = null;
            CefClient client;
            synchronized (this) {
                switch (getState()) {
                    case NEW:
                        libraryPath = getJcefLibPath();
                        setState(CefAppState.INITIALIZING);
                        break;

                    case INITIALIZING:
                        // Another thread may be waiting for the EDT to initialize CEF. The
                        // EDT does that now, because the caller expects it to be done.
                        if (SwingUtilities.isEventDispatchThread()) libraryPath = getJcefLibPath();
                        break;

                    case INITIALIZED:
                        break;

                    default:
                        throw new IllegalStateException("Can't crate client in state " + state_);
                }
                // Add the client before waiting for the EDT, so that a dispose() call on the
                // EDT finds it.
                client = new CefClient();
                clients_.add(client);
            }
            if (libraryPath != null) initialize(libraryPath);
            return client;
        }
    }

    /**
     * Register a scheme handler factory for the specified |scheme_name| and
     * optional |domain_name|. An empty |domain_name| value for a standard scheme
     * will cause the factory to match all domain names. The |domain_name| value
     * will be ignored for non-standard schemes. If |scheme_name| is a built-in
     * scheme and no handler is returned by |factory| then the built-in scheme
     * handler factory will be called. If |scheme_name| is a custom scheme then
     * also implement the CefApp::OnRegisterCustomSchemes() method in all
     * processes. This function may be called multiple times to change or remove
     * the factory that matches the specified |scheme_name| and optional
     * |domain_name|. Returns false if an error occurs. This function may be
     * called on any thread in the browser process.
     */
    public boolean registerSchemeHandlerFactory(
            String schemeName, String domainName, CefSchemeHandlerFactory factory) {
        try {
            return N_RegisterSchemeHandlerFactory(schemeName, domainName, factory);
        } catch (Exception err) {
            err.printStackTrace();
        }
        return false;
    }

    /**
     * Clear all registered scheme handler factories. Returns false on error. This
     * function may be called on any thread in the browser process.
     */
    public boolean clearSchemeHandlerFactories() {
        try {
            return N_ClearSchemeHandlerFactories();
        } catch (Exception err) {
            err.printStackTrace();
        }
        return false;
    }

    /**
     * This method is called by a CefClient if it was disposed. This causes
     * CefApp to clean up its list of available client instances. If all clients
     * are disposed, CefApp will be shutdown.
     * @param client the disposed client.
     */
    protected final synchronized void clientWasDisposed(CefClient client) {
        clients_.remove(client);
        if (clients_.isEmpty() && getState().compareTo(CefAppState.SHUTTING_DOWN) >= 0) {
            // Shutdown native system.
            shutdown();
        }
    }

    /**
     * Initialize the context.
     * @return true on success.
     */
    private final void initialize(final String library_path) {
        // Execute on the AWT event dispatching thread.
        try {
            Runnable r = new Runnable() {
                @Override
                public void run() {
                    // Nothing to do if the EDT has already started CEF in its own
                    // createClient() call, or if CefApp was disposed before the start.
                    if (initializing_ || getState() != CefAppState.INITIALIZING) return;

                    System.out.println("initialize on " + Thread.currentThread()
                            + " with library path " + library_path);

                    CefSettings settings = settings_ != null ? settings_ : new CefSettings();

                    // Avoid to override user values by testing on NULL
                    if (OS.isMacintosh()) {
                        if (settings.browser_subprocess_path == null) {
                            Path path = Paths.get(library_path,
                                    "../Frameworks/jcef Helper.app/Contents/MacOS/jcef Helper");
                            settings.browser_subprocess_path =
                                    path.normalize().toAbsolutePath().toString();
                        }
                    } else if (OS.isWindows()) {
                        if (settings.browser_subprocess_path == null) {
                            Path path = Paths.get(library_path, "jcef_helper.exe");
                            settings.browser_subprocess_path =
                                    path.normalize().toAbsolutePath().toString();
                        }
                    } else if (OS.isLinux()) {
                        if (settings.browser_subprocess_path == null) {
                            Path path = Paths.get(library_path, "jcef_helper");
                            settings.browser_subprocess_path =
                                    path.normalize().toAbsolutePath().toString();
                        }
                        if (settings.resources_dir_path == null) {
                            Path path = Paths.get(library_path);
                            settings.resources_dir_path =
                                    path.normalize().toAbsolutePath().toString();
                        }
                        if (settings.locales_dir_path == null) {
                            Path path = Paths.get(library_path, "locales");
                            settings.locales_dir_path =
                                    path.normalize().toAbsolutePath().toString();
                        }
                    }

                    initializing_ = true;
                    try {
                        initialized_ = N_Initialize(appHandler_, settings);
                    } finally {
                        // After a successful start handleNativeInitializeComplete() follows.
                        if (!initialized_) initializing_ = false;
                    }
                    if (initialized_) {
                        setState(CefAppState.INITIALIZED);
                    } else {
                        setState(CefAppState.INITIALIZATION_FAILED);
                    }
                }
            };
            if (SwingUtilities.isEventDispatchThread())
                r.run();
            else
                SwingUtilities.invokeAndWait(r);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // Called from native code after N_Initialize() was successful. If CEF has its own UI
    // thread, that thread calls this when it has finished its part of the initialization.
    // CEF crashes if it is shut down before that.
    private void handleNativeInitializeComplete() {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                initializing_ = false;
            }
        });
    }

    /**
     * This method is invoked by the native code (currently on Mac only) in case
     * of a termination event (e.g. someone pressed CMD+Q).
     */
    protected final void handleBeforeTerminate() {
        System.out.println("Cmd+Q termination request.");
        // Execute on the AWT event dispatching thread. Always call asynchronously
        // so the call stack has a chance to unwind.
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                CefAppHandler handler =
                        (CefAppHandler) ((appHandler_ == null) ? this : appHandler_);
                if (!handler.onBeforeTerminate()) dispose();
            }
        });
    }

    /**
     * Shut down the context.
     */
    private final void shutdown() {
        // Execute on the AWT event dispatching thread. Always call asynchronously
        // so the call stack has a chance to unwind.
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (shutdownStarted_) return;
                if (initializing_) {
                    // CEF's own UI thread has not finished yet, or an application handler
                    // runs a nested event loop during initialization. Try again soon. Don't
                    // just wait for the end of initialization: Java ends an idle EDT after a
                    // second, and CEF must be shut down on the thread that initialized it.
                    Timer timer = new Timer(50, new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent evt) {
                            shutdown();
                        }
                    });
                    timer.setRepeats(false);
                    timer.start();
                    return;
                }
                shutdownStarted_ = true;
                stopMessageLoopTimer();

                if (!initialized_) {
                    // CEF never ran, so there is nothing to shut down. Only invalidate the
                    // state, as dispose() does in state NEW.
                    setState(CefAppState.TERMINATED);
                    return;
                }

                System.out.println("shutdown on " + Thread.currentThread());
                N_Shutdown();
                if (!OS.isMacintosh()) finishShutdown();
            }
        });
    }

    // Called from AppKit after native shutdown. Destroy the context on the EDT,
    // where it was initialized, before publishing TERMINATED.
    private void handleNativeShutdownComplete() {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                finishShutdown();
            }
        });
    }

    private void finishShutdown() {
        N_FinishShutdown();
        setState(CefAppState.TERMINATED);
        CefApp.self = null;
    }

    private void stopMessageLoopTimer() {
        if (workTimer_ != null) {
            workTimer_.stop();
            workTimer_ = null;
        }
    }

    /**
     * Perform a single message loop iteration. Used on all platforms except
     * Windows with windowed rendering.
     */
    public final void doMessageLoopWork(final long delay_ms) {
        // Execute on the AWT event dispatching thread.
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (shutdownStarted_ || getState() == CefAppState.TERMINATED) return;
                // CEF failed to initialize, but had asked for this call before that.
                if (!initialized_ && !initializing_) return;

                // The maximum number of milliseconds we're willing to wait between
                // calls to DoMessageLoopWork().
                final long kMaxTimerDelay = 1000 / 30; // 30fps

                stopMessageLoopTimer();

                if (delay_ms <= 0) {
                    // Execute the work immediately.
                    N_DoMessageLoopWork();

                    // Schedule more work later.
                    doMessageLoopWork(kMaxTimerDelay);
                } else {
                    long timer_delay_ms = delay_ms;
                    // Never wait longer than the maximum allowed time.
                    if (timer_delay_ms > kMaxTimerDelay) timer_delay_ms = kMaxTimerDelay;

                    workTimer_ = new Timer((int) timer_delay_ms, new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent evt) {
                            if (shutdownStarted_) return;
                            stopMessageLoopTimer();

                            N_DoMessageLoopWork();

                            // Schedule more work later.
                            doMessageLoopWork(kMaxTimerDelay);
                        }
                    });
                    workTimer_.start();
                }
            }
        });
    }

    /**
     * This method must be called at the beginning of the main() method to perform platform-
     * specific startup initialization. On Linux this initializes Xlib multithreading and on
     * macOS this dynamically loads the CEF framework.
     * @param args Command-line arguments massed to main().
     * @return True on successful startup.
     */
    public static final boolean startup(String[] args) {
        // Validate the configured resource directory before loading native code.
        getJcefLibPath();
        if (OS.isLinux() || OS.isMacintosh()) {
            SystemBootstrap.loadLibrary("jcef");
            return N_Startup(OS.isMacintosh() ? getCefFrameworkPath(args) : null);
        }
        return true;
    }

    /**
     * Get the path which contains the jcef library
     * @return The path to the jcef library
     */
    private static final String getJcefLibPath() {
        String override = System.getProperty("jcef.library.path");
        if (override != null && !override.isEmpty()) {
            File directory = new File(override);
            if (!directory.isDirectory()) {
                throw new IllegalArgumentException(
                        "jcef.library.path is not an existing directory: " + override);
            }
            return directory.toPath().toAbsolutePath().normalize().toString();
        }
        String library_path = System.getProperty("java.library.path");
        String[] paths = library_path.split(System.getProperty("path.separator"));
        for (String path : paths) {
            File dir = new File(path);
            String[] found = dir.list(new FilenameFilter() {
                @Override
                public boolean accept(File dir, String name) {
                    return (name.equalsIgnoreCase("libjcef.dylib")
                            || name.equalsIgnoreCase("libjcef.so")
                            || name.equalsIgnoreCase("jcef.dll"));
                }
            });
            if (found != null && found.length != 0) return path;
        }
        return library_path;
    }

    /**
     * Get the path that contains the CEF Framework on macOS.
     * @return The path to the CEF Framework.
     */
    private static final String getCefFrameworkPath(String[] args) {
        // Check for the path on the command-line.
        String switchPrefix = "--framework-dir-path=";
        for (String arg : args) {
            if (arg.startsWith(switchPrefix)) {
                return new File(arg.substring(switchPrefix.length())).getAbsolutePath();
            }
        }

        // Determine the path relative to the JCEF lib location in the app bundle.
        return new File(getJcefLibPath() + "/../Frameworks/Chromium Embedded Framework.framework")
                .getAbsolutePath();
    }

    private final static native boolean N_Startup(String pathToCefFramework);
    private final native boolean N_PreInitialize();
    private final native boolean N_Initialize(CefAppHandler appHandler, CefSettings settings);
    private final native void N_Shutdown();
    private final native void N_FinishShutdown();
    private final native void N_DoMessageLoopWork();
    private final native CefVersion N_GetVersion();
    private final native boolean N_RegisterSchemeHandlerFactory(
            String schemeName, String domainName, CefSchemeHandlerFactory factory);
    private final native boolean N_ClearSchemeHandlerFactories();
}
