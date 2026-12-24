// Copyright (c) 2024 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.browser;

import java.awt.*;
import java.nio.ByteBuffer;

public class CefPaintEvent {
    private final CefBrowser browser;
    private final boolean popup;
    private final Rectangle[] dirtyRects;
    private final ByteBuffer renderedFrame;
    private final int width;
    private final int height;

    public CefPaintEvent(CefBrowser browser, boolean popup, Rectangle[] dirtyRects,
            ByteBuffer renderedFrame, int width, int height) {
        this.browser = browser;
        this.popup = popup;
        this.dirtyRects = dirtyRects;
        this.renderedFrame = renderedFrame;
        this.width = width;
        this.height = height;
    }

    public CefBrowser getBrowser() {
        return browser;
    }

    public boolean getPopup() {
        return popup;
    }

    public Rectangle[] getDirtyRects() {
        return dirtyRects;
    }

    /**
     * Returns the pixels of the whole view or popup, 4 bytes per pixel in BGRA order. All listeners
     * get the same buffer. A later paint can overwrite the pixels as soon as the listener returns.
     * Copy them in the listener to keep the frame or to read it on another thread.
     */
    public ByteBuffer getRenderedFrame() {
        return renderedFrame;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }
}