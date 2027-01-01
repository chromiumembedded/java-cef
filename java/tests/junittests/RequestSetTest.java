// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.cef.network.CefRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Collections;

// CefRequest.set() must change all values or none.
@ExtendWith(TestSetupExtension.class)
class RequestSetTest {
    private static CefRequest createRequest() {
        CefRequest request = CefRequest.create();
        request.set("https://first.test/", "GET", null, Collections.singletonMap("X-Test", "old"));
        return request;
    }

    @Test
    void validSetReplacesHeaders() {
        CefRequest request = createRequest();
        request.set("https://second.test/", "GET", null, Collections.singletonMap("X-Test", "new"));
        assertEquals("https://second.test/", request.getURL());
        assertEquals("new", request.getHeaderByName("X-Test"));
        request.dispose();
    }

    @Test
    void rejectedSetKeepsHeaders() {
        CefRequest request = createRequest();
        // CEF requires a method, so this call has no effect on the URL.
        request.set("https://second.test/", null, null, Collections.singletonMap("X-Test", "new"));
        assertEquals("https://first.test/", request.getURL());
        assertEquals("old", request.getHeaderByName("X-Test"));
        request.dispose();
    }
}
