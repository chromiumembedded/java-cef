// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import org.cef.browser.CefBrowser;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.Component;
import java.awt.Dimension;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;

// Tests resizing the component of an off-screen browser.
@ExtendWith(TestSetupExtension.class)
class OsrResizeTest {
    private static final String TEST_URL = "https://osr-resize.test/test.html";
    // The page repaints all the time, so that the component is redrawn, and its new
    // size reaches CEF, at any size. The title is the size that CEF uses.
    private static final String TEST_CONTENT = "<html><head><title>READY</title></head><body>"
            + "<script>onresize=()=>document.title=innerWidth+'x'+innerHeight;"
            + "let n=0;setInterval(()=>document.body.style.background=++n%2?'red':'blue',20);"
            + "</script></body></html>";

    // An off-screen browser in the top or left half of a split pane.
    private static class SplitFrame extends TestFrame {
        final BlockingQueue<String> titles_ = new LinkedBlockingQueue<>();
        JSplitPane split_;

        @Override
        protected void setupTest() {
            client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onTitleChange(CefBrowser browser, String title) {
                    titles_.add(title);
                }
            });
            addResource(TEST_URL, TEST_CONTENT, "text/html");

            browser_ = client_.createBrowser(TEST_URL, true /* useOSR */, false);
            Component component = browser_.getUIComponent();
            component.setMinimumSize(new Dimension(0, 0));
            split_ = new JSplitPane(JSplitPane.VERTICAL_SPLIT, component, new JPanel());
            split_.setBorder(null);
            split_.setDividerLocation(300);
            getContentPane().add(split_);
            setSize(800, 600);
            setVisible(true);
            super.setupTest();
        }

        void awaitTitle(String regex) throws InterruptedException {
            String last = null;
            for (;;) {
                String title = titles_.poll(20, TimeUnit.SECONDS);
                if (title == null) break;
                last = title;
                if (title.matches(regex)) return;
            }
            fail("page title is " + last + ", expected " + regex);
        }

        // Sets the height (VERTICAL_SPLIT) or the width (HORIZONTAL_SPLIT) of the
        // browser and waits until the page has the size |expected|.
        void resizeBrowser(int orientation, int size, int expected) throws Exception {
            int[] actual = {-1};
            SwingUtilities.invokeAndWait(() -> {
                split_.setOrientation(orientation);
                split_.setDividerLocation(size);
                split_.validate();
                Dimension dimension = browser_.getUIComponent().getSize();
                actual[0] = orientation == JSplitPane.VERTICAL_SPLIT ? dimension.height
                                                                     : dimension.width;
            });
            assertEquals(size, actual[0], "component size");
            awaitTitle(orientation == JSplitPane.VERTICAL_SPLIT ? "\\d+x" + expected
                                                                : expected + "x\\d+");
        }
    }

    // Shrinks the browser to |size|, where the page must have the size |expected|, then
    // checks that it still follows a resize.
    private void shrinkAndRestore(int orientation, int size, int expected) throws Exception {
        AtomicReference<SplitFrame> frame = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> frame.set(new SplitFrame()));
        try {
            frame.get().awaitTitle("READY");
            frame.get().resizeBrowser(orientation, 200, 200);
            frame.get().resizeBrowser(orientation, size, expected);
            frame.get().resizeBrowser(orientation, 250, 250);
        } finally {
            SwingUtilities.invokeLater(() -> frame.get().terminateTest());
            frame.get().awaitCompletion();
        }
    }

    @Test
    void shrinkToSmallHeight() throws Exception {
        shrinkAndRestore(JSplitPane.VERTICAL_SPLIT, 10, 10);
    }

    // A split pane can give the component no height at all. CEF does not accept an
    // empty view, so the page keeps one pixel.
    @Test
    void shrinkToZeroHeight() throws Exception {
        shrinkAndRestore(JSplitPane.VERTICAL_SPLIT, 0, 1);
    }

    @Test
    void shrinkToZeroWidth() throws Exception {
        shrinkAndRestore(JSplitPane.HORIZONTAL_SPLIT, 0, 1);
    }
}
