// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.network;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

// Collects all header values of a request or response.
final class HeaderFields {
    private HeaderFields() {}

    // |getHeaderMap| calls put() once for each value, also if a name repeats.
    // A map that appends in put() therefore gets all of them.
    static Map<String, List<String>> collect(Consumer<Map<String, String>> getHeaderMap) {
        final Map<String, List<String>> fields = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        getHeaderMap.accept(new AbstractMap<String, String>() {
            @Override
            public String put(String name, String value) {
                fields.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
                return null;
            }

            @Override
            public Set<Map.Entry<String, String>> entrySet() {
                return Collections.emptySet();
            }
        });
        return fields;
    }
}
