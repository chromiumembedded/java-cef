// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.network.CefPostDataElement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

// Exercise byte-array bounds handling.
@ExtendWith(TestSetupExtension.class)
class CefPostDataElementTest {
    @Test
    void setToBytesCopiesRequestedPrefix() {
        CefPostDataElement element = CefPostDataElement.create();
        element.setToBytes(2, new byte[] {1, 2, 3});
        assertEquals(CefPostDataElement.Type.PDE_TYPE_BYTES, element.getType());
        assertEquals(2, element.getBytesCount());
        element.dispose();
    }

    @Test
    void setToBytesIgnoresSizeLargerThanArray() {
        CefPostDataElement element = CefPostDataElement.create();
        element.setToBytes(1024 * 1024, new byte[1]);
        assertEquals(CefPostDataElement.Type.PDE_TYPE_EMPTY, element.getType());
        element.dispose();
    }

    @Test
    void setToBytesIgnoresNegativeSize() {
        CefPostDataElement element = CefPostDataElement.create();
        element.setToBytes(-1, new byte[4]);
        assertEquals(CefPostDataElement.Type.PDE_TYPE_EMPTY, element.getType());
        element.dispose();
    }

    @Test
    void getBytesDoesNotWritePastArray() {
        CefPostDataElement element = CefPostDataElement.create();
        element.setToBytes(4, new byte[] {1, 2, 3, 4});
        byte[] out = new byte[2];
        assertEquals(2, element.getBytes(1024 * 1024, out));
        assertArrayEquals(new byte[] {1, 2}, out);
        element.dispose();
    }

    @Test
    void toStringHandlesEmptyBytes() {
        CefPostDataElement element = CefPostDataElement.create();
        element.setToBytes(0, new byte[0]);
        assertEquals(CefPostDataElement.Type.PDE_TYPE_BYTES, element.getType());
        assertTrue(element.toString().contains("Content-Length: 0"));
        element.dispose();
    }

    @Test
    void toStringHandlesFileAndEmptyElements() {
        CefPostDataElement element = CefPostDataElement.create();
        assertEquals("", element.toString());
        element.setToFile("/no/such/upload.bin");
        assertTrue(element.toString().contains("/no/such/upload.bin"));
        element.dispose();
    }
}
