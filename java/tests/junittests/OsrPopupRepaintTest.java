// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jogamp.common.GlueGenVersion;
import com.jogamp.opengl.GLProfile;

import org.cef.CefApp;
import org.cef.browser.CefBrowser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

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
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.SwingUtilities;

// An open drop-down list in an off-screen browser must stay visible when the page
// behind it is painted again.
class OsrPopupRepaintTest {
    @Test
    void listStaysVisible() throws Exception {
        runChild("listStaysVisible");
    }

    // Control: the page is blue from the start, so nothing is painted again.
    @Test
    void listIsVisibleWithoutRepaint() throws Exception {
        runChild("listIsVisibleWithoutRepaint");
    }

    // Runs a test of the Child class in its own JVM. Mesa is made to hide that it is a
    // software renderer, because JCEF does not use a texture with one.
    private static void runChild(String test) throws Exception {
        Path dir = Files.createTempDirectory("jcef");
        File output = dir.resolve("output.txt").toFile();
        List<String> command = new ArrayList<>();
        command.add(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        // JOGL needs this package on Java 9 and later.
        if (!System.getProperty("java.version").startsWith("1."))
            command.add("--add-exports=java.desktop/sun.awt=ALL-UNNAMED");
        command.addAll(
                Arrays.asList("-Djava.library.path=" + System.getProperty("java.library.path"),
                        "-Djcef.test.root_cache_path=" + dir.resolve("cache"), "-jar",
                        location(Assertions.class), "-cp",
                        location(CefApp.class) + File.pathSeparator + location(Child.class)
                                + File.pathSeparator + location(GlueGenVersion.class)
                                + File.pathSeparator + location(GLProfile.class),
                        "--disable-banner", "--include-classname=.*", "--select-method",
                        Child.class.getName() + "#" + test));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("force_gl_renderer", "Test renderer");
        // Use a file, not a pipe: CEF helper processes inherit the stream.
        Process child = builder.redirectErrorStream(true).redirectOutput(output).start();
        try {
            assertTrue(child.waitFor(180, TimeUnit.SECONDS), "The child did not exit");
            String text = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
            System.out.println(text);
            Matcher failure = Pattern.compile("(?m)^ *=> (.*)").matcher(text);
            assertFalse(failure.find(), () -> failure.group(1));
            assertTrue(text.contains(" 1 tests successful "), "The test did not run");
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

    @ExtendWith(TestSetupExtension.class)
    static class Child {
        private static final String TEST_URL = "https://osr-popup-repaint.test/";

        private static class PopupFrame extends TestFrame {
            PopupFrame(String background) {
                // The list is red.
                addResource(TEST_URL,
                        "<html><head><title>READY</title></head><body style='margin:0;background:"
                                + background + "'>"
                                + "<select style='position:absolute;left:300px;top:200px;width:200px;height:30px'>"
                                + "<option style='background:#f00;color:#f00'>one"
                                + "<option style='background:#f00;color:#f00'>two"
                                + "<option style='background:#f00;color:#f00'>three</select></body></html>",
                        "text/html");
                createBrowser(TEST_URL, true /* useOSR */);
                toFront();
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
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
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

        // Opens the list over a page with |background|, then makes the page blue.
        private static void openAndRepaint(String background, Color color) throws Exception {
            Robot robot = new Robot();
            AtomicReference<PopupFrame> frame = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> frame.set(new PopupFrame(background)));
            try {
                CefBrowser browser = frame.get().browser_;
                Component component = browser.getUIComponent();
                awaitImage(robot, component,
                        img -> find(img, color) != null, "The page was not drawn");
                SwingUtilities.invokeAndWait(() -> {
                    browser.setFocus(true);
                    click(component, 400, 215);
                });
                BufferedImage image = awaitImage(robot, component,
                        img -> find(img, Color.RED) != null, "The list was not drawn");
                Rectangle list = find(image, Color.RED);
                browser.executeJavaScript("document.body.style.background='blue'", TEST_URL, 0);
                awaitImage(robot, component,
                        img -> find(img, Color.BLUE) != null, "The page was not drawn again");
                // The whole list, not only a part of it.
                awaitImage(robot, component,
                        img
                        -> find(img, Color.BLUE) != null && list.equals(find(img, Color.RED)),
                        "The list was erased by the page");
            } finally {
                SwingUtilities.invokeLater(() -> frame.get().terminateTest());
                frame.get().awaitCompletion();
            }
        }

        @Test
        void listStaysVisible() throws Exception {
            openAndRepaint("#0f0", Color.GREEN);
        }

        // Control: the page is blue from the start, so nothing is painted again.
        @Test
        void listIsVisibleWithoutRepaint() throws Exception {
            openAndRepaint("blue", Color.BLUE);
        }
    }
}
