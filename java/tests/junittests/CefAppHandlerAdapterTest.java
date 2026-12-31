// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import org.cef.CefApp.CefAppState;
import org.cef.OS;
import org.cef.callback.CefCommandLine;
import org.cef.handler.CefAppHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Vector;

// Plain Java argument forwarding -- no CEF native lifecycle involved.
class CefAppHandlerAdapterTest {
    // Records the switches and arguments appended by the adapter.
    private static final class RecordingCommandLine implements CefCommandLine {
        final List<String> switches = new ArrayList<>();
        final List<String> arguments = new ArrayList<>();

        @Override
        public void reset() {}
        @Override
        public String getProgram() {
            return null;
        }
        @Override
        public void setProgram(String program) {}
        @Override
        public boolean hasSwitches() {
            return !switches.isEmpty();
        }
        @Override
        public boolean hasSwitch(String name) {
            return switches.contains(name);
        }
        @Override
        public String getSwitchValue(String name) {
            return null;
        }
        @Override
        public Map<String, String> getSwitches() {
            return null;
        }
        @Override
        public void appendSwitch(String name) {
            switches.add(name);
        }
        @Override
        public void appendSwitchWithValue(String name, String value) {
            switches.add(name + "=" + value);
        }
        @Override
        public boolean hasArguments() {
            return !arguments.isEmpty();
        }
        @Override
        public Vector<String> getArguments() {
            return new Vector<>(arguments);
        }
        @Override
        public void appendArgument(String argument) {
            arguments.add(argument);
        }
    }

    private static RecordingCommandLine forward(String... args) {
        CefAppHandlerAdapter adapter = new CefAppHandlerAdapter(args) {
            @Override
            public void stateHasChanged(CefAppState state) {}
        };
        RecordingCommandLine commandLine = new RecordingCommandLine();
        adapter.onBeforeCommandLineProcessing("", commandLine);
        return commandLine;
    }

    @Test
    void slashPrefixedArgumentIsPositionalOffWindows() {
        assumeFalse(OS.isWindows(), "'/' is a switch prefix on Windows");
        RecordingCommandLine commandLine = forward("/tmp/page.html");
        assertEquals(Collections.emptyList(), commandLine.switches);
        assertEquals(Collections.singletonList("/tmp/page.html"), commandLine.arguments);
    }

    @Test
    void dashPrefixedArgumentsAreSwitches() {
        RecordingCommandLine commandLine = forward("-single", "--double");
        assertEquals(Arrays.asList("single", "double"), commandLine.switches);
        assertEquals(Collections.emptyList(), commandLine.arguments);
    }

    @Test
    @EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void slashPrefixedArgumentIsSwitchOnWindows() {
        RecordingCommandLine commandLine = forward("/name");
        assertEquals(Collections.singletonList("name"), commandLine.switches);
        assertEquals(Collections.emptyList(), commandLine.arguments);
    }
}
