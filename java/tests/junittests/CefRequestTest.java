// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.cef.network.CefPostDataElement;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.HashMap;

// Exercise empty string arguments that CEF requires to be non-empty.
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
}
