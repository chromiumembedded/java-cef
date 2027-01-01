// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import javax.swing.SwingUtilities;

// A drop-down list in an off-screen browser must be drawn at its <select> element.
@ExtendWith(TestSetupExtension.class)
class OsrPopupPositionTest {
    private static final String TEST_URL = "https://osr-popup-position.test/";

    private static class PopupFrame extends TestFrame {
        PopupFrame() {
            // The list is red.
            addResource(TEST_URL,
                    "<html><head><title>READY</title></head><body style='margin:0;background:#0f0'>"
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

    @Test
    void listIsBelowSelect() throws Exception {
        Robot robot = new Robot();
        AtomicReference<PopupFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new PopupFrame()));
        try {
            CefBrowser browser = frame.get().browser_;
            Component component = browser.getUIComponent();
            awaitImage(robot, component,
                    image -> find(image, Color.GREEN) != null, "The page was not drawn");
            SwingUtilities.invokeAndWait(() -> {
                browser.setFocus(true);
                click(component, 400, 215);
            });
            BufferedImage image = awaitImage(robot, component,
                    img -> find(img, Color.RED) != null, "The list was not drawn");
            Rectangle list = find(image, Color.RED);
            Rectangle expected = new Rectangle(295, 225, 210, 200);
            assertTrue(expected.contains(list),
                    "The list is not below its <select> element but at " + list);

            // The list must stay there when the page is painted again. The page gets two colors,
            // to see that the parts around the list are drawn correctly.
            browser.executeJavaScript(
                    "document.body.style.background='linear-gradient(90deg, #00f 250px, #0ff 250px)'",
                    TEST_URL, 0);
            image = awaitImage(robot, component,
                    img -> find(img, Color.BLUE) != null, "The page was not drawn again");
            assertEquals(list, find(image, Color.RED), "The list was erased by the page");
            assertEquals(new Rectangle(0, 0, 250, image.getHeight()), find(image, Color.BLUE),
                    "left part of the page");
            assertEquals(250, find(image, Color.CYAN).x, "right part of the page");
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }
}
