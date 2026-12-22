// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.cef.browser.CefRequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

// Preference accessors are documented to return false, null or an error string
// when not called on the browser process UI thread.
@ExtendWith(TestSetupExtension.class)
class RequestContextPreferenceThreadTest {
    // An existing preference, so the results below come from the thread check.
    private static final String NAME = "intl.accept_languages";

    @Test
    void preferenceAccessorsOffUiThreadReturnDocumentedDefaults() {
        CefRequestContext context = CefRequestContext.getGlobalContext();

        assertFalse(context.hasPreference(NAME));
        assertNull(context.getPreference(NAME));
        assertNull(context.getAllPreferences(true));
        assertFalse(context.canSetPreference(NAME));
        assertNotNull(context.setPreference(NAME, "en-US"));
    }
}
