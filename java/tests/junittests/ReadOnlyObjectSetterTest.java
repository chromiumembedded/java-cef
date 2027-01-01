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
import org.cef.callback.CefCommandLine;
import org.cef.callback.CefDragData;
import org.cef.handler.CefAppHandlerAdapter;
import org.cef.handler.CefDragHandler;
import org.cef.handler.CefLoadHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.awt.Point;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetDragEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

// Changing the read-only drag data or command line that CEF passes to a handler must
// not end the process.
class ReadOnlyObjectSetterTest {
    @Test
    void changeDragData() throws Exception {
        runChild("drag-change");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS) // A second start waits 20 seconds there and gets no answer.
    void changeCommandLine() throws Exception {
        runChild("relaunch-change");
    }

    // Controls: only read the objects.
    @Test
    void readDragData() throws Exception {
        runChild("drag-read");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS) // A second start waits 20 seconds there and gets no answer.
    void readCommandLine() throws Exception {
        runChild("relaunch-read");
    }

    // Runs |mode| in a child JVM, which must reach the end of the handler.
    private static void runChild(String mode) throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        Path output = dir.resolve("output.txt");
        String classPath = location(CefApp.class) + File.pathSeparator + location(Child.class)
                + File.pathSeparator + location(GlueGenVersion.class) + File.pathSeparator
                + location(GLProfile.class);
        // Use a file, not a pipe: CEF helper processes inherit the stream.
        Process child = new ProcessBuilder(javaCommand(classPath, mode, dir + "/cache"))
                                .redirectErrorStream(true)
                                .redirectOutput(output.toFile())
                                .start();
        try {
            child.waitFor(90, TimeUnit.SECONDS);
            String text = new String(Files.readAllBytes(output), StandardCharsets.UTF_8);
            System.out.println(text);
            assertTrue(text.contains("RESULT returned"), "The process ended");
        } finally {
            child.destroyForcibly();
            delete(dir.toFile());
        }
    }

    // The command that runs Child with |args|.
    private static List<String> javaCommand(String classPath, String... args) {
        List<String> command = new ArrayList<>();
        command.add(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        command.add("-Djava.library.path=" + System.getProperty("java.library.path"));
        // Java 8 has no modules and does not know the option.
        if (!System.getProperty("java.version").startsWith("1."))
            command.add("--add-exports=java.desktop/sun.awt=ALL-UNNAMED");
        Collections.addAll(command, "-cp", classPath, Child.class.getName());
        Collections.addAll(command, args);
        return command;
    }

    // Files that CEF helper processes still write are left behind.
    private static void delete(File file) {
        File[] children = Files.isSymbolicLink(file.toPath()) ? null : file.listFiles();
        if (children != null)
            for (File child : children) delete(child);
        file.delete();
    }

    private static String location(Class<?> cls) throws Exception {
        return new File(cls.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    // Child process entry point. CefApp is a per-process singleton, so each
    // scenario needs its own JVM.
    public static class Child {
        public static void main(String[] args) throws Exception {
            // Ends a child that hangs, also the second start, which no one waits for.
            Thread watchdog = new Thread(() -> {
                try {
                    Thread.sleep(60000);
                    Runtime.getRuntime().halt(3);
                } catch (InterruptedException e) {
                    e.printStackTrace();
                }
            });
            watchdog.setDaemon(true);
            watchdog.start();
            boolean change = args[0].endsWith("change");
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            CefApp.addAppHandler(new CefAppHandlerAdapter(null) {
                @Override
                public boolean onAlreadyRunningAppRelaunch(
                        CefCommandLine commandLine, String currentDirectory) {
                    if (change) commandLine.appendSwitch("added");
                    System.out.println("has the switch: " + commandLine.hasSwitch("added"));
                    finish("returned");
                    return true;
                }
            });
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[1];
            CefApp.getInstance(settings);
            openBrowser(() -> {
                if (args[0].startsWith("drag"))
                    drag(change);
                else if (args[0].startsWith("relaunch"))
                    relaunch(args[1]);
            });
        }

        private static CefBrowser browser_;

        private static void openBrowser(Runnable onLoaded) throws Exception {
            CefClient client = CefApp.getInstance().createClient();
            client.addLoadHandler(new CefLoadHandlerAdapter() {
                @Override
                public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                    SwingUtilities.invokeLater(onLoaded);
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

        private static void drag(boolean change) {
            browser_.getClient().addDragHandler(new CefDragHandler() {
                @Override
                public boolean onDragEnter(CefBrowser browser, CefDragData dragData, int mask) {
                    if (change) dragData.setFragmentText("changed");
                    System.out.println("read-only: " + dragData.isReadOnly()
                            + ", text: " + dragData.getFragmentText());
                    finish("returned");
                    return false;
                }
            });
            DropTarget target = browser_.getUIComponent().getDropTarget();
            target.dragEnter(new DropTargetDragEvent(target.getDropTargetContext(),
                    new Point(50, 50), DnDConstants.ACTION_COPY, DnDConstants.ACTION_COPY) {
                @Override
                public Transferable getTransferable() {
                    return new StringSelection("dragged");
                }
            });
        }

        // Starts the same application again, with the same cache directory.
        private static void relaunch(String cache) {
            try {
                new ProcessBuilder(
                        javaCommand(System.getProperty("java.class.path"), "second", cache))
                        .redirectErrorStream(true)
                        .redirectOutput(new File(cache, "second.txt"))
                        .start();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        private static void finish(String result) {
            System.out.println("RESULT " + result);
            System.out.flush();
            Runtime.getRuntime().halt(0);
        }
    }
}
