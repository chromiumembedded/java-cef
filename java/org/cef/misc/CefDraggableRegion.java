// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.misc;

import java.awt.Rectangle;

/** Copied CSS draggable-region data, safe to retain after its callback. */
public final class CefDraggableRegion {
    private final Rectangle bounds;
    public final boolean draggable;

    public CefDraggableRegion(int x, int y, int width, int height, boolean draggable) {
        bounds = new Rectangle(x, y, width, height);
        this.draggable = draggable;
    }

    /** Returns a copy of the region bounds. */
    public Rectangle getBounds() {
        return new Rectangle(bounds);
    }
}
