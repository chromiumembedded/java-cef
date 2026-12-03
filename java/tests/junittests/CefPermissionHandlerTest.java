// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE.txt file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;

import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefMediaAccessCallback;
import org.cef.callback.CefPermissionPromptCallback;
import org.cef.handler.CefPermissionHandlerAdapter;
import org.cef.handler.CefPermissionRequestResult;
import org.cef.handler.CefPermissionRequestType;
import org.junit.jupiter.api.Test;

class CefPermissionHandlerTest {
    @Test
    void mediaAccessAdapterLeavesDefaultHandlingToCef() {
        int requestedPermissions = 0x7;
        MediaAccessCallback callback = new MediaAccessCallback();

        boolean handled = new CefPermissionHandlerAdapter() {}.onRequestMediaAccessPermission(
                null, null, "https://example.test", requestedPermissions, callback);

        assertFalse(handled);
        assertEquals(0, callback.continueCount);
        assertEquals(0, callback.cancelCount);
    }

    @Test
    void mediaAccessCallbackCanCompleteWithGrantOrCancellation() {
        int requestedPermissions = 0x7;
        int allowedPermissions = 0x3;
        MediaAccessCallback grantCallback = new MediaAccessCallback();
        CefPermissionHandlerAdapter grantHandler = new CefPermissionHandlerAdapter() {
            @Override
            public boolean onRequestMediaAccessPermission(
                    CefBrowser browser,
                    CefFrame frame,
                    String requestingOrigin,
                    int requested,
                    CefMediaAccessCallback callback) {
                callback.Continue(allowedPermissions & requested);
                return true;
            }
        };

        assertTrue(grantHandler.onRequestMediaAccessPermission(
                null, null, "https://example.test", requestedPermissions, grantCallback));
        assertEquals(1, grantCallback.continueCount);
        assertEquals(allowedPermissions, grantCallback.allowedPermissions);
        assertEquals(0, grantCallback.cancelCount);

        MediaAccessCallback cancelCallback = new MediaAccessCallback();
        CefPermissionHandlerAdapter cancelHandler = new CefPermissionHandlerAdapter() {
            @Override
            public boolean onRequestMediaAccessPermission(
                    CefBrowser browser,
                    CefFrame frame,
                    String requestingOrigin,
                    int requested,
                    CefMediaAccessCallback callback) {
                callback.Cancel();
                return true;
            }
        };

        assertTrue(cancelHandler.onRequestMediaAccessPermission(
                null, null, "https://example.test", requestedPermissions, cancelCallback));
        assertEquals(0, cancelCallback.continueCount);
        assertEquals(1, cancelCallback.cancelCount);
    }

    @Test
    void promptPolicyDeniesRequestsByDefault() {
        CefPermissionHandlerAdapter handler = new CefPermissionHandlerAdapter() {};
        EnumSet<CefPermissionRequestType> requestedPermissions =
                EnumSet.of(CefPermissionRequestType.GEOLOCATION);
        PermissionPromptCallback callback = new PermissionPromptCallback();

        assertTrue(handler.onShowPermissionPrompt(
                null, 1, "https://example.test", requestedPermissions, callback));
        assertEquals(CefPermissionRequestResult.DENY, callback.result);
        assertEquals(1, callback.continueCount);
    }

    @Test
    void promptPolicyHonorsExplicitGrantsAndDenials() {
        CefPermissionHandlerAdapter handler = new CefPermissionHandlerAdapter() {};
        EnumSet<CefPermissionRequestType> requestedPermissions =
                EnumSet.of(CefPermissionRequestType.GEOLOCATION);
        PermissionPromptCallback callback = new PermissionPromptCallback();

        handler.setPermission(CefPermissionRequestType.GEOLOCATION, true);
        assertTrue(handler.onShowPermissionPrompt(
                null, 2, "https://example.test", requestedPermissions, callback));
        assertEquals(CefPermissionRequestResult.ACCEPT, callback.result);

        handler.setPermission(CefPermissionRequestType.GEOLOCATION, false);
        assertTrue(handler.onShowPermissionPrompt(
                null, 3, "https://example.test", requestedPermissions, callback));
        assertEquals(CefPermissionRequestResult.DENY, callback.result);
        assertEquals(2, callback.continueCount);
    }

    @Test
    void promptPolicyRequiresEveryRequestedPermissionToBeGranted() {
        CefPermissionHandlerAdapter handler = new CefPermissionHandlerAdapter() {};
        EnumSet<CefPermissionRequestType> requestedPermissions = EnumSet.of(
                CefPermissionRequestType.GEOLOCATION, CefPermissionRequestType.SENSORS);
        PermissionPromptCallback callback = new PermissionPromptCallback();

        handler.setPermission(CefPermissionRequestType.GEOLOCATION, true);
        assertTrue(handler.onShowPermissionPrompt(
                null, 1, "https://example.test", requestedPermissions, callback));
        assertEquals(CefPermissionRequestResult.DENY, callback.result);

        handler.setPermission(CefPermissionRequestType.SENSORS, true);
        assertTrue(handler.onShowPermissionPrompt(
                null, 2, "https://example.test", requestedPermissions, callback));
        assertEquals(CefPermissionRequestResult.ACCEPT, callback.result);
        assertEquals(2, callback.continueCount);
    }

    @Test
    void permissionMaskRoundTripRetainsEveryCef158Bit() {
        EnumSet<CefPermissionRequestType> expected = EnumSet.allOf(CefPermissionRequestType.class);
        expected.remove(CefPermissionRequestType.NONE);
        int mask = CefPermissionRequestType.toMask(expected);

        assertEquals(0x3fffffff, mask);
        assertEquals(expected, CefPermissionRequestType.fromMask(mask));
        assertEquals(EnumSet.of(CefPermissionRequestType.NONE), CefPermissionRequestType.fromMask(0));
        assertEquals(0, CefPermissionRequestType.toMask(EnumSet.of(CefPermissionRequestType.NONE)));

        int mixedMask = (1 << 25) | (1 << 28) | (1 << 29);
        EnumSet<CefPermissionRequestType> mixed = EnumSet.of(
                CefPermissionRequestType.LOCAL_NETWORK_ACCESS,
                CefPermissionRequestType.SENSORS,
                CefPermissionRequestType.AMBIENT_LOGIN);
        assertEquals(mixed, CefPermissionRequestType.fromMask(mixedMask));
        assertEquals(mixedMask, CefPermissionRequestType.toMask(mixed));
    }

    private static class MediaAccessCallback implements CefMediaAccessCallback {
        private int continueCount;
        private int cancelCount;
        private int allowedPermissions;

        @Override
        public void Continue(int allowedPermissions) {
            continueCount++;
            this.allowedPermissions = allowedPermissions;
        }

        @Override
        public void Cancel() {
            cancelCount++;
        }
    }

    private static class PermissionPromptCallback implements CefPermissionPromptCallback {
        private int continueCount;
        private CefPermissionRequestResult result;

        @Override
        public void Continue(CefPermissionRequestResult result) {
            continueCount++;
            this.result = result;
        }
    }
}