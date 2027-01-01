// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(TestSetupExtension.class)
class ExecuteJavaScriptTest {
    private static final String URL = "https://execute-javascript.test/";

    private boolean gotTitle_ = false;

    // An empty script does nothing. CEF checks for it in Debug builds and would end the process.
    @Test
    void emptyScriptIsIgnored() {
        TestFrame frame = new TestFrame() {
            // TestFrame is the load handler of its client.
            @Override
            public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                for (String script : new String[] {"", null}) {
                    browser.executeJavaScript(script, URL, 0);
                    frame.executeJavaScript(script, URL, 0);
                }
                frame.executeJavaScript("document.title = 'done';", URL, 0);
            }

            @Override
            protected void setupTest() {
                client_.addDisplayHandler(new CefDisplayHandlerAdapter() {
                    @Override
                    public void onTitleChange(CefBrowser browser, String title) {
                        if (gotTitle_ || !title.equals("done")) return;
                        gotTitle_ = true;
                        terminateTest();
                    }
                });

                addResource(URL, "<html><head><title>start</title></head></html>", "text/html");
                createBrowser(URL);
                super.setupTest();
            }
        };

        frame.awaitCompletion();

        assertTrue(gotTitle_, "The script after the empty ones did not run");
    }
}
