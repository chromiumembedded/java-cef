// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefRequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

// Regression tests for the values passed to CefRequestContext.setPreference().
@ExtendWith(TestSetupExtension.class)
class RequestContextMapPreferenceTest {
    private static final String TEST_URL = "https://jcef.test/map_preference.html";
    private static final String CONTENT = "<html><body>Map preference</body></html>";
    private static final String SENTINEL_KEY = "jcef_map_preference_test";
    // A harmless boolean preference that has its default value.
    private static final String BOOLEAN_PREF = "enable_do_not_track";

    // A java.util.Map value must store the map's contents.
    // GetCefValueFromJNIMap() used to build a populated CefDictionaryValue and
    // then return a new, empty (type NULL) CefValue without attaching it, so
    // setting a dictionary-typed preference from a Map always failed.
    @Test
    @SuppressWarnings("unchecked")
    void setPreferenceStoresMapContents() {
        String[] prefName = {null};
        String[] setError = {"not run"};
        String[] restoreError = {"not run"};
        Object[] readBack = {null};

        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                addResource(TEST_URL, CONTENT, "text/html");
                createBrowser(TEST_URL, true /* useOSR */);
                super.setupTest();
            }

            @Override
            public void onAfterCreated(CefBrowser browser) {
                super.onAfterCreated(browser);
                CefRequestContext context = CefRequestContext.getGlobalContext();
                try {
                    // Find any settable preference whose registered type is a
                    // dictionary; the specific preference doesn't matter.
                    Map<String, Object> all = context.getAllPreferences(true);
                    Object original = null;
                    for (String name : flatten(all, "").keySet()) {
                        Object value = context.getPreference(name);
                        if (value instanceof Map && context.canSetPreference(name)) {
                            prefName[0] = name;
                            original = value;
                            break;
                        }
                    }

                    if (prefName[0] != null) {
                        Map<String, Object> map = new HashMap<>();
                        map.put(SENTINEL_KEY, "value");
                        try {
                            setError[0] = context.setPreference(prefName[0], map);
                            readBack[0] = context.getPreference(prefName[0]);
                        } finally {
                            restoreError[0] = context.setPreference(prefName[0], original);
                        }
                    }
                } finally {
                    terminateTest();
                }
            }
        };

        frame.awaitCompletion();

        assertNotNull(prefName[0], "no settable dictionary-typed preference found");
        assertEquals(null, setError[0], "setPreference(" + prefName[0] + ") failed");
        assertEquals(null, restoreError[0], "restoring preference failed");
        assertTrue(readBack[0] instanceof Map, "read back " + readBack[0]);
        assertEquals("value", ((Map<String, Object>) readBack[0]).get(SENTINEL_KEY),
                "map contents were dropped by setPreference(" + prefName[0] + ")");
    }

    // A null value restores the preference to its default value.
    @Test
    void setPreferenceNullRestoresDefault() {
        String[] prefName = {null};
        Object[] defaultValue = {null};
        String[] setError = {"not run"};
        Object[] changed = {null};
        String[] resetError = {"not run"};
        Object[] reset = {null};
        boolean[] resetIsDefault = {false};

        TestFrame frame = new TestFrame() {
            @Override
            protected void setupTest() {
                addResource(TEST_URL, CONTENT, "text/html");
                createBrowser(TEST_URL, true /* useOSR */);
                super.setupTest();
            }

            @Override
            public void onAfterCreated(CefBrowser browser) {
                super.onAfterCreated(browser);
                CefRequestContext context = CefRequestContext.getGlobalContext();
                try {
                    prefName[0] = findDefaultBoolean(context);
                    if (prefName[0] == null) return;
                    defaultValue[0] = context.getPreference(prefName[0]);
                    try {
                        setError[0] =
                                context.setPreference(prefName[0], !(Boolean) defaultValue[0]);
                        changed[0] = context.getPreference(prefName[0]);
                    } finally {
                        resetError[0] = context.setPreference(prefName[0], null);
                        reset[0] = context.getPreference(prefName[0]);
                        resetIsDefault[0] = !flatten(context.getAllPreferences(false), "")
                                                     .containsKey(prefName[0]);
                    }
                } finally {
                    terminateTest();
                }
            }
        };

        frame.awaitCompletion();

        assertNotNull(prefName[0], "no settable boolean preference with its default value");
        assertEquals(null, setError[0], "setPreference(" + prefName[0] + ") failed");
        assertEquals(!(Boolean) defaultValue[0], changed[0]);
        assertEquals(null, resetError[0], "setPreference(" + prefName[0] + ", null) failed");
        assertEquals(defaultValue[0], reset[0]);
        assertTrue(resetIsDefault[0], prefName[0] + " is not at its default value");
    }

    // Returns BOOLEAN_PREF if it is settable and has its default value, or else
    // any such boolean preference.
    private static String findDefaultBoolean(CefRequestContext context) {
        Map<String, Object> changed = flatten(context.getAllPreferences(false), "");
        Map<String, Object> all = new TreeMap<>(flatten(context.getAllPreferences(true), ""));
        if (all.get(BOOLEAN_PREF) instanceof Boolean && !changed.containsKey(BOOLEAN_PREF)
                && context.canSetPreference(BOOLEAN_PREF)) {
            return BOOLEAN_PREF;
        }
        for (Map.Entry<String, Object> e : all.entrySet()) {
            if (e.getValue() instanceof Boolean && !changed.containsKey(e.getKey())
                    && context.canSetPreference(e.getKey())) {
                return e.getKey();
            }
        }
        return null;
    }

    // getAllPreferences() returns preferences nested by dotted-name segment;
    // collect the full dotted names of every node in the tree.
    @SuppressWarnings("unchecked")
    private static Map<String, Object> flatten(Map<String, Object> map, String prefix) {
        Map<String, Object> out = new HashMap<>();
        for (Map.Entry<String, Object> e : map.entrySet()) {
            String name = prefix + e.getKey();
            out.put(name, e.getValue());
            if (e.getValue() instanceof Map) {
                out.putAll(flatten((Map<String, Object>) e.getValue(), name + "."));
            }
        }
        return out;
    }
}
