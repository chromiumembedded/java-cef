// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef;

/**
 * Settings copied when creating a request context. Null strings and false
 * booleans retain CEF defaults.
 */
public class CefRequestContextSettings {
    /**
     * Absolute cache directory equal to or beneath {@link CefSettings#root_cache_path}.
     * Empty uses an in-memory incognito cache; installation data may still be stored
     * in root_cache_path. HTML5 storage persists across sessions only with a cache
     * path. Use the effective global profile path to share its cache and
     * configuration. CEF normalizes a nonempty global cache path to the default
     * profile beneath root_cache_path; an arbitrary child path supplied in
     * {@link CefSettings#cache_path} is not the effective global profile path.
     */
    public String cache_path = null;

    /**
     * Persist session cookies. Ignored when cache_path is empty or matches the
     * effective global profile path.
     */
    public boolean persist_session_cookies = false;

    /**
     * Comma-delimited ordered language codes without whitespace, used for
     * Accept-Language and navigator.language. Falls back to the global setting,
     * then en-US,en. Ignored when cache_path matches the effective global profile path.
     */
    public String accept_language_list = null;

    /**
     * Comma-delimited schemes whose cookies are supported. Defaults also include
     * http, https, ws and wss unless cookieable_schemes_exclude_defaults is true.
     * Ignored when cache_path matches the effective global profile path.
     */
    public String cookieable_schemes_list = null;

    /**
     * Exclude the default cookieable schemes. If true with an empty scheme list,
     * all cookie loading and saving is disabled. Ignored when cache_path matches
     * the effective global profile path.
     */
    public boolean cookieable_schemes_exclude_defaults = false;
}
