// Copyright (c) 2013 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.browser;

import com.jogamp.opengl.GL2;

import org.cef.OS;
import org.cef.handler.CefAcceleratedPaintInfo;
import org.cef.handler.CefAcceleratedPaintInfoLinux;
import org.cef.handler.CefAcceleratedPaintInfoMac;
import org.cef.handler.CefAcceleratedPaintInfoWin;
import org.cef.handler.CefMacOsIOSurface;

import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.SwingUtilities;

class CefRenderer {
    private static final int CEF_COLOR_TYPE_BGRA_8888 = 1;

    private boolean transparent_;
    private GL2 initialized_context_ = null;
    private int[] texture_id_ = new int[1];
    private int view_width_ = 0;
    private int view_height_ = 0;
    private float spin_x_ = 0f;
    private float spin_y_ = 0f;
    private Rectangle popup_rect_ = new Rectangle(0, 0, 0, 0);
    private Rectangle original_popup_rect_ = new Rectangle(0, 0, 0, 0);
    private boolean use_draw_pixels_ = false;
    private int[] framebuffer_id_ = new int[2];
    private boolean swap_red_blue_ = false;
    private boolean accelerated_paint_error_logged_ = false;

    protected CefRenderer(boolean transparent) {
        transparent_ = transparent;
    }

    protected boolean isTransparent() {
        return transparent_;
    }

    protected int getTextureID() {
        return texture_id_[0];
    }

    @SuppressWarnings("static-access")
    protected void initialize(GL2 gl2) {
        if (initialized_context_ == gl2) return;

        initialized_context_ = gl2;
        framebuffer_id_[0] = framebuffer_id_[1] = 0;
        view_width_ = view_height_ = 0;
        swap_red_blue_ = false;
        accelerated_paint_error_logged_ = false;
        use_draw_pixels_ = false;

        if (!gl2.getContext().isHardwareRasterizer()) {
            // Workaround for Windows Remote Desktop which requires pot textures.
            System.out.println(
                    "opengl rendering may be slow as hardware rendering isn't available");
            use_draw_pixels_ = true;
            return;
        }

        gl2.glHint(gl2.GL_POLYGON_SMOOTH_HINT, gl2.GL_NICEST);

        gl2.glClearColor(0.0f, 0.0f, 0.0f, 1.0f);

        // Necessary for non-power-of-2 textures to render correctly.
        gl2.glPixelStorei(gl2.GL_UNPACK_ALIGNMENT, 1);

        // Create the texture.
        gl2.glGenTextures(1, texture_id_, 0);
        assert (texture_id_[0] != 0);

        gl2.glBindTexture(gl2.GL_TEXTURE_2D, texture_id_[0]);
        gl2.glTexParameteri(gl2.GL_TEXTURE_2D, gl2.GL_TEXTURE_MIN_FILTER, gl2.GL_NEAREST);
        gl2.glTexParameteri(gl2.GL_TEXTURE_2D, gl2.GL_TEXTURE_MAG_FILTER, gl2.GL_NEAREST);
        gl2.glTexEnvf(gl2.GL_TEXTURE_ENV, gl2.GL_TEXTURE_ENV_MODE, gl2.GL_MODULATE);
    }

    protected void cleanup(GL2 gl2) {
        if (texture_id_[0] != 0) gl2.glDeleteTextures(1, texture_id_, 0);
        texture_id_[0] = 0;
        if (framebuffer_id_[0] != 0) {
            gl2.glDeleteFramebuffers(2, framebuffer_id_, 0);
            framebuffer_id_[0] = framebuffer_id_[1] = 0;
        }
        view_width_ = view_height_ = 0;
        swap_red_blue_ = false;
        accelerated_paint_error_logged_ = false;
        initialized_context_ = null;
    }

    @SuppressWarnings("static-access")
    protected void render(GL2 gl2) {
        if (use_draw_pixels_ || view_width_ == 0 || view_height_ == 0) return;

        assert (initialized_context_ != null);

        final float[] vertex_data = {// tu,   tv,     x,     y,    z
                0.0f, 1.0f, -1.0f, -1.0f, 0.0f, 1.0f, 1.0f, 1.0f, -1.0f, 0.0f, 1.0f, 0.0f, 1.0f,
                1.0f, 0.0f, 0.0f, 0.0f, -1.0f, 1.0f, 0.0f};
        FloatBuffer vertices = FloatBuffer.wrap(vertex_data);

        gl2.glClear(gl2.GL_COLOR_BUFFER_BIT | gl2.GL_DEPTH_BUFFER_BIT);

        gl2.glMatrixMode(gl2.GL_MODELVIEW);
        gl2.glLoadIdentity();

        // Match GL units to screen coordinates.
        gl2.glViewport(0, 0, view_width_, view_height_);
        gl2.glMatrixMode(gl2.GL_PROJECTION);
        gl2.glLoadIdentity();

        // Draw the background gradient.
        gl2.glPushAttrib(gl2.GL_ALL_ATTRIB_BITS);
        gl2.glBegin(gl2.GL_QUADS);
        gl2.glColor4f(1.0f, 0.0f, 0.0f, 1.0f); // red
        gl2.glVertex2f(-1.0f, -1.0f);
        gl2.glVertex2f(1.0f, -1.0f);
        gl2.glColor4f(0.0f, 0.0f, 1.0f, 1.0f); // blue
        gl2.glVertex2f(1.0f, 1.0f);
        gl2.glVertex2f(-1.0f, 1.0f);
        gl2.glEnd();
        gl2.glPopAttrib();

        // Rotate the view based on the mouse spin.
        if (spin_x_ != 0) gl2.glRotatef(-spin_x_, 1.0f, 0.0f, 0.0f);
        if (spin_y_ != 0) gl2.glRotatef(-spin_y_, 0.0f, 1.0f, 0.0f);

        if (transparent_) {
            // Alpha blending style. Texture values have premultiplied alpha.
            gl2.glBlendFunc(gl2.GL_ONE, gl2.GL_ONE_MINUS_SRC_ALPHA);

            // Enable alpha blending.
            gl2.glEnable(gl2.GL_BLEND);
        }

        // Enable 2D textures.
        gl2.glEnable(gl2.GL_TEXTURE_2D);

        // Draw the facets with the texture.
        assert (texture_id_[0] != 0);
        gl2.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);
        gl2.glBindTexture(gl2.GL_TEXTURE_2D, texture_id_[0]);
        gl2.glInterleavedArrays(gl2.GL_T2F_V3F, 0, vertices);
        gl2.glDrawArrays(gl2.GL_QUADS, 0, 4);

        // Disable 2D textures.
        gl2.glDisable(gl2.GL_TEXTURE_2D);

        if (transparent_) {
            // Disable alpha blending.
            gl2.glDisable(gl2.GL_BLEND);
        }
    }

    protected void onPopupSize(Rectangle rect) {
        if (rect.width <= 0 || rect.height <= 0) return;
        original_popup_rect_ = rect;
        popup_rect_ = getPopupRectInWebView(original_popup_rect_);
    }

    protected Rectangle getPopupRect() {
        return (Rectangle) popup_rect_.clone();
    }

    protected Rectangle getPopupRectInWebView(Rectangle original_rect) {
        Rectangle rc = original_rect;
        // if x or y are negative, move them to 0.
        if (rc.x < 0) rc.x = 0;
        if (rc.y < 0) rc.y = 0;
        // if popup goes outside the view, try to reposition origin
        if (rc.x + rc.width > view_width_) rc.x = view_width_ - rc.width;
        if (rc.y + rc.height > view_height_) rc.y = view_height_ - rc.height;
        // if x or y became negative, move them to 0 again.
        if (rc.x < 0) rc.x = 0;
        if (rc.y < 0) rc.y = 0;
        return rc;
    }

    protected void clearPopupRects() {
        popup_rect_.setBounds(0, 0, 0, 0);
        original_popup_rect_.setBounds(0, 0, 0, 0);
    }

    // Returns the parts of the page to copy for |rects|. An open popup is left out, as CEF paints
    // it only when the popup itself changes. Closing it repaints the whole page.
    private Rectangle[] excludePopup(Rectangle[] rects) {
        List<Rectangle> parts = new ArrayList<>();
        for (Rectangle rect : rects) {
            if (rect.intersects(popup_rect_)) {
                parts.addAll(Arrays.asList(SwingUtilities.computeDifference(rect, popup_rect_)));
            } else {
                parts.add(rect); // computeDifference() would return nothing.
            }
        }
        return parts.toArray(new Rectangle[0]);
    }

    private void drawPixels(GL2 gl2, boolean popup, ByteBuffer buffer, int width, int height) {
        Rectangle[] rects = {new Rectangle(0, 0, width, height)};
        int offset_x = 0, offset_y = 0;
        if (popup) {
            if (popup_rect_.isEmpty()) return; // The popup is closed.
            offset_x = popup_rect_.x;
            offset_y = popup_rect_.y;
        } else if (view_width_ == width && view_height_ == height) {
            rects = excludePopup(rects);
        } else {
            view_width_ = width;
            view_height_ = height;
        }

        gl2.glPixelZoom(1, -1);
        gl2.glPixelStorei(GL2.GL_UNPACK_ROW_LENGTH, width);
        for (Rectangle rect : rects) {
            gl2.glPixelStorei(GL2.GL_UNPACK_SKIP_PIXELS, rect.x);
            gl2.glPixelStorei(GL2.GL_UNPACK_SKIP_ROWS, rect.y);
            // Start in the top left corner. Without a bitmap glBitmap() only moves the raster
            // position, with y pointing up.
            gl2.glRasterPos2f(-1, 1);
            gl2.glBitmap(0, 0, 0, 0, offset_x + rect.x, -(offset_y + rect.y), null);
            gl2.glDrawPixels(rect.width, rect.height, GL2.GL_BGRA, GL2.GL_UNSIGNED_BYTE, buffer);
        }
    }

    @SuppressWarnings("static-access")
    protected void onPaint(GL2 gl2, boolean popup, Rectangle[] dirtyRects, ByteBuffer buffer,
            int width, int height) {
        initialize(gl2);

        if (use_draw_pixels_) {
            drawPixels(gl2, popup, buffer, width, height);
            return;
        }

        setSwapRedBlue(gl2, false);

        if (transparent_) {
            // Enable alpha blending.
            gl2.glEnable(gl2.GL_BLEND);
        }

        // Enable 2D textures.
        gl2.glEnable(gl2.GL_TEXTURE_2D);

        assert (texture_id_[0] != 0);
        gl2.glBindTexture(gl2.GL_TEXTURE_2D, texture_id_[0]);

        if (!popup) {
            int old_width = view_width_;
            int old_height = view_height_;

            view_width_ = width;
            view_height_ = height;

            gl2.glPixelStorei(gl2.GL_UNPACK_ROW_LENGTH, view_width_);

            if (old_width != view_width_ || old_height != view_height_) {
                // Update/resize the whole texture.
                gl2.glPixelStorei(gl2.GL_UNPACK_SKIP_PIXELS, 0);
                gl2.glPixelStorei(gl2.GL_UNPACK_SKIP_ROWS, 0);
                gl2.glTexImage2D(gl2.GL_TEXTURE_2D, 0, gl2.GL_RGBA, view_width_, view_height_, 0,
                        gl2.GL_BGRA, gl2.GL_UNSIGNED_INT_8_8_8_8_REV, buffer);
            } else {
                // Update just the dirty rectangles.
                for (Rectangle rect : excludePopup(dirtyRects)) {
                    gl2.glPixelStorei(gl2.GL_UNPACK_SKIP_PIXELS, rect.x);
                    gl2.glPixelStorei(gl2.GL_UNPACK_SKIP_ROWS, rect.y);
                    gl2.glTexSubImage2D(gl2.GL_TEXTURE_2D, 0, rect.x, rect.y, rect.width,
                            rect.height, gl2.GL_BGRA, gl2.GL_UNSIGNED_INT_8_8_8_8_REV, buffer);
                }
            }
        } else if (popup && popup_rect_.width > 0 && popup_rect_.height > 0) {
            int skip_pixels = 0, x = popup_rect_.x;
            int skip_rows = 0, y = popup_rect_.y;
            int w = width;
            int h = height;

            // Adjust the popup to fit inside the view.
            if (x < 0) {
                skip_pixels = -x;
                x = 0;
            }
            if (y < 0) {
                skip_rows = -y;
                y = 0;
            }
            if (x + w > view_width_) w -= x + w - view_width_;
            if (y + h > view_height_) h -= y + h - view_height_;

            // Update the popup rectangle.
            gl2.glPixelStorei(gl2.GL_UNPACK_ROW_LENGTH, width);
            gl2.glPixelStorei(gl2.GL_UNPACK_SKIP_PIXELS, skip_pixels);
            gl2.glPixelStorei(gl2.GL_UNPACK_SKIP_ROWS, skip_rows);
            gl2.glTexSubImage2D(gl2.GL_TEXTURE_2D, 0, x, y, w, h, gl2.GL_BGRA,
                    gl2.GL_UNSIGNED_INT_8_8_8_8_REV, buffer);
        }

        // Disable 2D textures.
        gl2.glDisable(gl2.GL_TEXTURE_2D);

        if (transparent_) {
            // Disable alpha blending.
            gl2.glDisable(gl2.GL_BLEND);
        }
    }

    @SuppressWarnings("static-access")
    protected void onAcceleratedPaint(
            GL2 gl2, boolean popup, Rectangle[] dirtyRects, CefAcceleratedPaintInfo info) {
        initialize(gl2);

        if (use_draw_pixels_ || info.width <= 0 || info.height <= 0) {
            return;
        }

        Rectangle frame = new Rectangle(0, 0, info.width, info.height);
        Rectangle[] rects;
        int offset_x = 0, offset_y = 0;
        if (!popup) {
            if (view_width_ != frame.width || view_height_ != frame.height) {
                view_width_ = frame.width;
                view_height_ = frame.height;
                gl2.glBindTexture(gl2.GL_TEXTURE_2D, texture_id_[0]);
                gl2.glTexImage2D(gl2.GL_TEXTURE_2D, 0, gl2.GL_RGBA, view_width_, view_height_, 0,
                        gl2.GL_BGRA, gl2.GL_UNSIGNED_INT_8_8_8_8_REV, null);
                rects = new Rectangle[] {frame};
            } else {
                rects = excludePopup(dirtyRects);
                for (int i = 0; i < rects.length; ++i) {
                    rects[i] = frame.intersection(rects[i]);
                }
            }
        } else if (popup_rect_.width > 0 && popup_rect_.height > 0) {
            offset_x = popup_rect_.x;
            offset_y = popup_rect_.y;
            rects = new Rectangle[] {frame.intersection(
                    new Rectangle(-offset_x, -offset_y, view_width_, view_height_))};
        } else {
            return;
        }

        int target = OS.isMacintosh() ? gl2.GL_TEXTURE_RECTANGLE : gl2.GL_TEXTURE_2D;
        int[] source = new int[1];
        gl2.glGenTextures(1, source, 0);
        long dmaBuf = 0;
        try {
            gl2.glBindTexture(target, source[0]);
            gl2.glTexParameteri(target, gl2.GL_TEXTURE_MIN_FILTER, gl2.GL_NEAREST);
            gl2.glTexParameteri(target, gl2.GL_TEXTURE_MAG_FILTER, gl2.GL_NEAREST);
            String error = null;
            try {
                if (info instanceof CefAcceleratedPaintInfoWin) {
                    int result = CefSharedTexture_N.N_BindD3D11Texture(
                            ((CefAcceleratedPaintInfoWin) info).shared_texture_handle, info.width,
                            info.height);
                    if (result != 0) error = "EXT_memory_object_win32 import failed: " + result;
                } else if (info instanceof CefAcceleratedPaintInfoMac) {
                    int result = CefMacOsIOSurface.bindToCurrentTexture(
                            ((CefAcceleratedPaintInfoMac) info).shared_texture_io_surface,
                            info.width, info.height);
                    if (result != 0) error = "CGLTexImageIOSurface2D failed: " + result;
                } else if (info instanceof CefAcceleratedPaintInfoLinux
                        && ((CefAcceleratedPaintInfoLinux) info).hasDmaBufPlanes()) {
                    CefAcceleratedPaintInfoLinux linuxInfo = (CefAcceleratedPaintInfoLinux) info;
                    dmaBuf = CefSharedTexture_N.N_BindDmaBuf(info.width, info.height,
                            linuxInfo.plane_count, linuxInfo.plane_fds, linuxInfo.plane_strides,
                            linuxInfo.plane_offsets, linuxInfo.modifier);
                    if (dmaBuf == 0) error = "dmabuf import failed";
                } else {
                    error = "unsupported " + info.getClass().getSimpleName();
                }
            } catch (UnsatisfiedLinkError e) {
                error = e.toString();
            }
            if (error == null) {
                copyTexture(gl2, target, source[0], rects, offset_x, offset_y);
                setSwapRedBlue(gl2, isRedBlueSwapped(info));
                accelerated_paint_error_logged_ = false;
            } else if (!accelerated_paint_error_logged_) {
                accelerated_paint_error_logged_ = true;
                System.err.println("Accelerated paint skipped, " + error);
            }
        } finally {
            try {
                // Finish partial copies before CEF reuses the shared texture.
                gl2.glFinish();
            } finally {
                try {
                    if (dmaBuf != 0) CefSharedTexture_N.N_ReleaseDmaBuf(dmaBuf);
                } finally {
                    gl2.glDeleteTextures(1, source, 0);
                }
            }
        }
    }

    @SuppressWarnings("static-access")
    private void copyTexture(
            GL2 gl2, int target, int source, Rectangle[] rects, int offsetX, int offsetY) {
        if (framebuffer_id_[0] == 0) gl2.glGenFramebuffers(2, framebuffer_id_, 0);

        gl2.glBindFramebuffer(gl2.GL_READ_FRAMEBUFFER, framebuffer_id_[0]);
        try {
            gl2.glFramebufferTexture2D(
                    gl2.GL_READ_FRAMEBUFFER, gl2.GL_COLOR_ATTACHMENT0, target, source, 0);
            gl2.glBindFramebuffer(gl2.GL_DRAW_FRAMEBUFFER, framebuffer_id_[1]);
            gl2.glFramebufferTexture2D(gl2.GL_DRAW_FRAMEBUFFER, gl2.GL_COLOR_ATTACHMENT0,
                    gl2.GL_TEXTURE_2D, texture_id_[0], 0);
            for (Rectangle r : rects) {
                if (r.isEmpty()) continue;
                gl2.glBlitFramebuffer(r.x, r.y, r.x + r.width, r.y + r.height, r.x + offsetX,
                        r.y + offsetY, r.x + r.width + offsetX, r.y + r.height + offsetY,
                        gl2.GL_COLOR_BUFFER_BIT, gl2.GL_NEAREST);
            }
        } finally {
            try {
                gl2.glFramebufferTexture2D(
                        gl2.GL_READ_FRAMEBUFFER, gl2.GL_COLOR_ATTACHMENT0, target, 0, 0);
            } finally {
                // JOGL may back the canvas with its own FBO on macOS.
                gl2.glBindFramebuffer(gl2.GL_READ_FRAMEBUFFER, gl2.getDefaultReadFramebuffer());
                gl2.glBindFramebuffer(gl2.GL_DRAW_FRAMEBUFFER, gl2.getDefaultDrawFramebuffer());
            }
        }
    }

    // Shared textures are bound as RGBA. On Windows the D3D11 texture is BGRA in memory; the
    // Linux pixmap and the macOS IOSurface are interpreted as BGRA already.
    private static boolean isRedBlueSwapped(CefAcceleratedPaintInfo info) {
        boolean bgra = info.format == CEF_COLOR_TYPE_BGRA_8888;
        return info instanceof CefAcceleratedPaintInfoWin ? bgra : !bgra;
    }

    @SuppressWarnings("static-access")
    private void setSwapRedBlue(GL2 gl2, boolean swap) {
        if (swap_red_blue_ == swap) return;
        swap_red_blue_ = swap;
        gl2.glBindTexture(gl2.GL_TEXTURE_2D, texture_id_[0]);
        gl2.glTexParameteri(
                gl2.GL_TEXTURE_2D, gl2.GL_TEXTURE_SWIZZLE_R, swap ? gl2.GL_BLUE : gl2.GL_RED);
        gl2.glTexParameteri(
                gl2.GL_TEXTURE_2D, gl2.GL_TEXTURE_SWIZZLE_B, swap ? gl2.GL_RED : gl2.GL_BLUE);
    }

    protected void setSpin(float spinX, float spinY) {
        spin_x_ = spinX;
        spin_y_ = spinY;
    }

    protected void incrementSpin(float spinDX, float spinDY) {
        spin_x_ -= spinDX;
        spin_y_ -= spinDY;
    }
}
