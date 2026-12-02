// Copyright (c) 2014 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.detailed.handler;

import org.cef.OS;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefKeyboardHandlerAdapter;
import org.cef.misc.EventFlags;

public class KeyboardHandler extends CefKeyboardHandlerAdapter {
    @Override
    public boolean onKeyEvent(CefBrowser browser, CefKeyEvent event) {
        if (!event.focus_on_editable_field && event.windows_key_code == 0x20) {
            // Show an alert for an unhandled space key outside an editable field.
            if (event.type == CefKeyEvent.EventType.KEYEVENT_RAWKEYDOWN) {
                browser.executeJavaScript("alert('You pressed the space bar!');", "", 0);
            }
            return true;
        } else if (OS.isMacintosh() && event.type == CefKeyEvent.EventType.KEYEVENT_RAWKEYDOWN
                && (event.modifiers & EventFlags.EVENTFLAG_COMMAND_DOWN) != 0
                && (event.modifiers
                           & (EventFlags.EVENTFLAG_CONTROL_DOWN | EventFlags.EVENTFLAG_ALT_DOWN))
                        == 0) {
            // Handle unconsumed macOS editing shortcuts after renderer handling.
            char key = Character.toLowerCase(event.unmodified_character);
            boolean shift = (event.modifiers & EventFlags.EVENTFLAG_SHIFT_DOWN) != 0;
            if (shift && key != 'z') return false;
            if (key != 'a' && key != 'c' && key != 'v' && key != 'x' && key != 'z') return false;
            CefFrame frame = browser.getFocusedFrame();
            if (frame == null) return false;
            try {
                switch (key) {
                    case 'a':
                        frame.selectAll();
                        break;
                    case 'c':
                        frame.copy();
                        break;
                    case 'v':
                        frame.paste();
                        break;
                    case 'x':
                        frame.cut();
                        break;
                    case 'z':
                        if (shift)
                            frame.redo();
                        else
                            frame.undo();
                        break;
                    default:
                        return false;
                }
            } finally {
                frame.dispose();
            }
            return true;
        }
        return false;
    }
}
