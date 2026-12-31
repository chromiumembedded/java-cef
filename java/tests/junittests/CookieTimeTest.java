// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.network.CefCookie;
import org.cef.network.CefCookieManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// Times must survive the trip to the cookie store and back.
@ExtendWith(TestSetupExtension.class)
class CookieTimeTest {
    private static final String URL = "https://cookie-time.test/";
    // The store may still have the cookies of an earlier run.
    private static final String RUN = "-" + System.currentTimeMillis();

    private static Date storeAndRead(String name, Date expires) throws InterruptedException {
        return store(name, expires).expires;
    }

    private static CefCookie store(String name, Date expires) throws InterruptedException {
        CefCookieManager manager = CefCookieManager.getGlobalManager();
        Date now = new Date();
        assertTrue(manager.setCookie(
                URL, new CefCookie(name, "1", "", "/", false, false, now, now, true, expires)));

        // Cookies are stored asynchronously, so visit until this one is there.
        BlockingQueue<CefCookie> found = new LinkedBlockingQueue<>();
        CefCookie cookie = null;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (cookie == null && System.nanoTime() < deadline) {
            assertTrue(manager.visitUrlCookies(URL, true, (visited, count, total, delete) -> {
                if (visited.name.equals(name)) found.add(visited);
                return true;
            }));
            cookie = found.poll(50, TimeUnit.MILLISECONDS);
        }
        assertNotNull(cookie, "The cookie was not stored");
        return cookie;
    }

    // One day from now, at a full second.
    private static long tomorrow() {
        return (System.currentTimeMillis() / 1000 + 24 * 60 * 60) * 1000;
    }

    @Test
    void fullSecondIsKept() throws InterruptedException {
        long time = tomorrow();
        assertEquals(time, storeAndRead("full" + RUN, new Date(time)).getTime());
    }

    @Test
    void millisecondsAreKept() throws InterruptedException {
        // Several values, because rounding a double fails only for some of them.
        for (int millis : new int[] {1, 7, 500, 789, 999}) {
            long time = tomorrow() + millis;
            assertEquals(time, storeAndRead("millis" + millis + RUN, new Date(time)).getTime());
        }
    }

    // An expiry date before 1970, not at a full second, is in the past too.
    @Test
    void pastExpiryRemovesCookie() throws Exception {
        String gone = "gone" + RUN;
        store(gone, new Date(tomorrow()));
        CefCookieManager manager = CefCookieManager.getGlobalManager();
        Date now = new Date();
        manager.setCookie(URL,
                new CefCookie(gone, "1", "", "/", false, false, now, now, true, new Date(-1500)));
        // The store works in order, so the removal is done when this one is there.
        store("marker" + RUN, new Date(tomorrow()));

        List<String> names = new ArrayList<>();
        CompletableFuture<Void> done = new CompletableFuture<>();
        assertTrue(manager.visitUrlCookies(URL, true, (visited, count, total, delete) -> {
            names.add(visited.name);
            if (count + 1 == total) done.complete(null);
            return true;
        }));
        done.get(60, TimeUnit.SECONDS);
        assertFalse(names.contains(gone), names.toString());
    }
}
