// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefLoadHandler.ErrorCode;
import org.cef.handler.CefResourceHandler;
import org.cef.network.CefPostData;
import org.cef.network.CefPostDataElement;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Vector;

// Exercise arguments and object states that CEF rejects.
@ExtendWith(TestSetupExtension.class)
class CefRequestTest {
    private static final String URL = "https://request.test/";

    @Test
    void emptyRequestArgumentsAreIgnored() {
        CefRequest request = CefRequest.create();
        request.setURL(URL);
        request.setMethod("POST");
        request.setHeaderByName("X-Test", "value", true);

        request.setURL("");
        request.setURL(null);
        request.setMethod("");
        request.setMethod(null);
        request.setHeaderByName("", "ignored", true);
        request.setHeaderByName(null, "ignored", true);
        HashMap<String, String> headers = new HashMap<>();
        headers.put("X-Test", "value");
        request.set("", "", null, headers);
        request.setPostData(null);
        assertEquals("", request.getHeaderByName(""));

        assertEquals(URL, request.getURL());
        assertEquals("POST", request.getMethod());
        assertEquals("value", request.getHeaderByName("X-Test"));
        request.dispose();
    }

    @Test
    void emptyResponseHeaderNameIsIgnored() {
        CefResponse response = CefResponse.create();
        response.setHeaderByName("X-Test", "value", true);
        response.setHeaderByName("", "ignored", true);
        response.setHeaderByName(null, "ignored", true);
        assertEquals("", response.getHeaderByName(""));
        assertEquals("value", response.getHeaderByName("X-Test"));
        response.dispose();
    }

    @Test
    void emptyPostDataFileNameIsIgnored() {
        CefPostDataElement element = CefPostDataElement.create();
        element.setToFile("");
        element.setToFile(null);
        assertEquals(CefPostDataElement.Type.PDE_TYPE_EMPTY, element.getType());
        element.dispose();
    }

    @Test
    void readOnlyResponseIgnoresChanges() {
        HashMap<String, String> headers = new HashMap<>();
        headers.put("X-Test", "value");
        String[] before = {null};
        String[] after = {null};

        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                addResource(URL, "<html><body>read only</body></html>", "text/html", headers);
                createBrowser(URL);
                super.setupTest();
            }

            @Override
            public boolean onResourceResponse(
                    CefBrowser browser, CefFrame frame, CefRequest request, CefResponse response) {
                if (!URL.equals(request.getURL()) || before[0] != null) return false;
                before[0] = describe(response);
                response.setError(ErrorCode.ERR_FAILED);
                response.setStatus(500);
                response.setStatusText("Changed");
                response.setMimeType("text/plain");
                response.setCharset("changed");
                response.setHeaderByName("X-Test", "changed", true);
                response.setHeaderMap(new HashMap<>());
                after[0] = describe(response);
                return false;
            }

            @Override
            public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                if (frame.isMain()) terminateTest();
            }

            @Override
            public void onLoadError(CefBrowser browser, CefFrame frame, ErrorCode errorCode,
                    String errorText, String failedUrl) {
                if (frame.isMain()) terminateTest();
            }
        };
        frame.awaitCompletion();

        assertNotNull(before[0]);
        assertTrue(before[0].startsWith("true "), before[0]);
        assertEquals(before[0], after[0]);
    }

    private static String describe(CefResponse response) {
        return response.isReadOnly() + " " + response.getError() + " " + response.getStatus() + " "
                + response.getStatusText() + " " + response.getMimeType() + " "
                + response.getCharset() + " " + response.getHeaderByName("X-Test");
    }

    @Test
    void readOnlyRequestIgnoresChanges() {
        String formUrl = URL + "form.html";
        String targetUrl = URL + "target.html";
        String form = "<html><body><form method=\"post\" action=\"" + targetUrl + "\">"
                + "<input name=\"a\" value=\"1\"></form>"
                + "<script>document.forms[0].submit();</script></body></html>";
        String[] before = {null};
        String[] after = {null};

        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                addResource(formUrl, form, "text/html");
                addResource(targetUrl, "<html><body>target</body></html>", "text/html");
                createBrowser(formUrl);
                super.setupTest();
            }

            // The request and its post data are read-only here.
            @Override
            public CefResourceHandler getResourceHandler(
                    CefBrowser browser, CefFrame frame, CefRequest request) {
                if (!targetUrl.equals(request.getURL()) || before[0] != null) {
                    return super.getResourceHandler(browser, frame, request);
                }
                before[0] = describe(request);

                CefPostData postData = request.getPostData();
                Vector<CefPostDataElement> elements = new Vector<>();
                postData.getElements(elements);
                CefPostDataElement element = elements.get(0);
                element.setToBytes(1, new byte[] {'x'});
                element.setToFile("/no/such/file");
                element.setToEmpty();
                CefPostDataElement added = CefPostDataElement.create();
                added.setToBytes(1, new byte[] {'y'});
                postData.addElement(added);
                postData.removeElement(element);
                postData.removeElements();

                request.setURL(URL + "changed.html");
                request.setReferrer(URL, CefRequest.ReferrerPolicy.REFERRER_POLICY_DEFAULT);
                request.setMethod("PUT");
                request.setPostData(CefPostData.create());
                request.setHeaderByName("X-Test", "changed", true);
                request.setHeaderMap(new HashMap<>());
                request.set(URL + "changed.html", "PUT", null, new HashMap<>());
                request.setFlags(CefRequest.CefUrlRequestFlags.UR_FLAG_SKIP_CACHE);
                request.setFirstPartyForCookies(URL + "changed.html");
                after[0] = describe(request);
                return super.getResourceHandler(browser, frame, request);
            }

            @Override
            public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                if (frame.isMain() && targetUrl.equals(frame.getURL())) terminateTest();
            }

            @Override
            public void onLoadError(CefBrowser browser, CefFrame frame, ErrorCode errorCode,
                    String errorText, String failedUrl) {
                if (frame.isMain()) terminateTest();
            }
        };
        frame.awaitCompletion();

        assertNotNull(before[0]);
        assertTrue(before[0].startsWith("true true true "), before[0]);
        assertEquals(before[0], after[0]);
    }

    private static String describe(CefRequest request) {
        CefPostData postData = request.getPostData();
        Vector<CefPostDataElement> elements = new Vector<>();
        postData.getElements(elements);
        CefPostDataElement element = elements.get(0);
        byte[] bytes = new byte[element.getBytesCount()];
        element.getBytes(bytes.length, bytes);
        return request.isReadOnly() + " " + postData.isReadOnly() + " " + element.isReadOnly() + " "
                + request.getURL() + " " + request.getMethod() + " " + request.getReferrerURL()
                + " " + request.getFlags() + " " + request.getFirstPartyForCookies() + " "
                + request.getHeaderByName("Content-Type") + " " + elements.size() + " "
                + element.getType() + " " + new String(bytes, StandardCharsets.UTF_8);
    }
}
