// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.handler;

/** Copied custom cursor pixels and geometry, safe to retain after its callback. */
public final class CefCursorInfo {
    public final int width;
    public final int height;
    public final int hotspotX;
    public final int hotspotY;
    public final float imageScaleFactor;
    private final byte[] bgra;

    public CefCursorInfo(int width, int height, int hotspotX, int hotspotY, float imageScaleFactor,
            byte[] bgra) {
        if (width <= 0 || height <= 0 || (long) width * height > Integer.MAX_VALUE / 4
                || hotspotX < 0 || hotspotX >= width || hotspotY < 0 || hotspotY >= height
                || imageScaleFactor <= 0 || Float.isNaN(imageScaleFactor)
                || Float.isInfinite(imageScaleFactor) || bgra == null
                || bgra.length != (long) width * height * 4)
            throw new IllegalArgumentException("Invalid custom cursor pixels or geometry");
        this.width = width;
        this.height = height;
        this.hotspotX = hotspotX;
        this.hotspotY = hotspotY;
        this.imageScaleFactor = imageScaleFactor;
        this.bgra = bgra.clone();
    }

    /** Returns copied premultiplied BGRA pixels with an upper-left origin. */
    public byte[] getBGRA() {
        return bgra.clone();
    }
}
