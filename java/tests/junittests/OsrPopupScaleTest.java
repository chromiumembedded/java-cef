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
import org.cef.handler.CefAppHandlerAdapter;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

// A drop-down list in an off-screen browser must be drawn at its <select> element on
// scaled displays too. The scale is fixed when AWT starts, so each test needs its own
// JVM.
class OsrPopupScaleTest {
    private static final Rectangle BELOW_SELECT = new Rectangle(145, 125, 210, 150);

    // Control
    @Test
    void listIsBelowSelectWithoutScale() throws Exception {
        checkList(runChild(1));
    }

    @Test
    void listIsBelowSelectAtDoubleScale() throws Exception {
        checkList(runChild(2));
    }

    private static void checkList(String output) {
        Matcher match = Pattern.compile("RESULT list (\\d+) (\\d+) (\\d+) (\\d+)").matcher(output);
        assertTrue(match.find(), "The list was not found");
        Rectangle list =
                new Rectangle(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                        Integer.parseInt(match.group(3)), Integer.parseInt(match.group(4)));
        assertTrue(BELOW_SELECT.contains(list),
                "The list is not below its <select> element but at " + list);
    }

    // Runs the child with a display scale of |scale| and returns its output.
    private static String runChild(int scale) throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        File output = dir.resolve("output.txt").toFile();
        List<String> command = new ArrayList<>();
        command.add(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        // JOGL needs this package on Java 9 and later.
        if (!System.getProperty("java.version").startsWith("1."))
            command.add("--add-exports=java.desktop/sun.awt=ALL-UNNAMED");
        command.add("-Dsun.java2d.uiScale=" + scale);
        command.add("-Djava.library.path=" + System.getProperty("java.library.path"));
        command.add("-cp");
        command.add(location(CefApp.class) + File.pathSeparator + location(Child.class)
                + File.pathSeparator + location(GlueGenVersion.class) + File.pathSeparator
                + location(GLProfile.class) + File.pathSeparator + location(Assertions.class));
        command.add(Child.class.getName());
        command.add(String.valueOf(scale));
        command.add(dir.resolve("cache").toString());
        ProcessBuilder builder = new ProcessBuilder(command);
        // Without hardware OpenGL the position of the list is not used at all. This makes
        // Mesa hide that it is a software renderer.
        builder.environment().put("force_gl_renderer", "Test renderer");
        // Use a file, not a pipe: CEF helper processes inherit the stream.
        Process child = builder.redirectErrorStream(true).redirectOutput(output).start();
        try {
            assertTrue(child.waitFor(60, TimeUnit.SECONDS), "The child did not exit");
            String text = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
            System.out.println(text);
            return text;
        } finally {
            child.destroyForcibly();
            delete(dir.toFile());
        }
    }

    // CEF helper processes can still write to |file| for a moment.
    private static void delete(File file) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!deleteTree(file) && System.nanoTime() < deadline) Thread.sleep(50);
    }

    private static boolean deleteTree(File file) {
        File[] children = Files.isSymbolicLink(file.toPath()) ? null : file.listFiles();
        if (children != null)
            for (File child : children) deleteTree(child);
        return file.delete();
    }

    private static String location(Class<?> cls) throws Exception {
        return new File(cls.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    // Child process entry point.
    public static class Child {
        private static final String PAGE = "data:text/html,<body style='margin:0;background:lime'>"
                + "<select style='position:absolute;left:150px;top:100px;width:200px;height:30px'>"
                + "<option style='background:red;color:red'>one"
                + "<option style='background:red;color:red'>two"
                + "<option style='background:red;color:red'>three</select>";

        public static void main(String[] args) throws Exception {
            int scale = Integer.parseInt(args[0]);
            startWatchdog();
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                error.printStackTrace();
                finish("exception");
            });
            if (!CefApp.startup(new String[0])) throw new IllegalStateException("startup failed");
            // CEF does not know the scale that was given to Java.
            CefApp.addAppHandler(new CefAppHandlerAdapter(
                    new String[] {"--force-device-scale-factor=" + scale}) {});
            CefSettings settings = new CefSettings();
            settings.windowless_rendering_enabled = true;
            settings.root_cache_path = args[1];
            CefClient client = CefApp.getInstance(settings).createClient();
            AtomicReference<CefBrowser> browser = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                browser.set(client.createBrowser(PAGE, true, false));
                JFrame window = new JFrame();
                window.add(browser.get().getUIComponent());
                window.setSize(500, 400);
                window.setVisible(true);
                window.toFront();
            });
            Component component = browser.get().getUIComponent();
            Robot robot = new Robot();
            Rectangle page = new Rectangle();
            awaitImage(robot, component, image -> {
                Rectangle found = find(image, Color.GREEN);
                if (found != null) page.setBounds(found);
                return found != null;
            }, "The page was not drawn");
            System.out.println("page at " + page + " in " + component.getSize());
            SwingUtilities.invokeAndWait(() -> {
                browser.get().setFocus(true);
                click(component, 250, 115);
            });
            Rectangle list =
                    find(awaitImage(robot, component,
                                 image -> find(image, Color.RED) != null, "The list was not drawn"),
                            Color.RED);
            finish("list " + list.x + " " + list.y + " " + list.width + " " + list.height);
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
                    Thread.sleep(40000);
                } catch (InterruptedException e) {
                    return;
                }
                finish("timeout");
            });
            watchdog.setDaemon(true);
            watchdog.start();
        }
    }

    // Returns the bounds of all pixels with |color| in |image|, or null if there are
    // fewer than 1000.
    private static Rectangle find(BufferedImage image, Color color) {
        int count = 0;
        Rectangle bounds = new Rectangle(-1, -1);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) != color.getRGB()) continue;
                count++;
                bounds.add(new Rectangle(x, y, 1, 1));
            }
        }
        return count < 1000 ? null : bounds;
    }

    // Takes pictures of |component| on the screen until |condition| is met.
    private static BufferedImage awaitImage(Robot robot, Component component,
            Predicate<BufferedImage> condition, String message) throws Exception {
        Rectangle area = new Rectangle();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        for (;;) {
            SwingUtilities.invokeAndWait(
                    ()
                            -> area.setBounds(new Rectangle(
                                    component.getLocationOnScreen(), component.getSize())));
            BufferedImage image = robot.createScreenCapture(area);
            if (condition.test(image)) return image;
            assertTrue(System.nanoTime() < deadline, message);
            robot.delay(50);
        }
    }

    private static void click(Component component, int x, int y) {
        MouseEvent pressed =
                new MouseEvent(component, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                        InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1);
        MouseEvent released = new MouseEvent(component, MouseEvent.MOUSE_RELEASED,
                System.currentTimeMillis(), 0, x, y, 1, false, MouseEvent.BUTTON1);
        for (MouseListener listener : component.getMouseListeners()) {
            listener.mousePressed(pressed);
            listener.mouseReleased(released);
        }
    }
}
