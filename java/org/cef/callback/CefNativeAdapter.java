package org.cef.callback;

import java.util.HashMap;

public class CefNativeAdapter implements CefNative {
    // Used internally to store a pointer to the CEF object for each identifier. One object can
    // implement several handler interfaces.
    private final HashMap<String, Long> N_CefHandle = new HashMap<>();

    @Override
    public void setNativeRef(String identifer, long nativeRef) {
        synchronized (N_CefHandle) {
            // Native code releases a reference by setting it to 0.
            if (nativeRef == 0)
                N_CefHandle.remove(identifer);
            else
                N_CefHandle.put(identifer, nativeRef);
        }
    }

    @Override
    public long getNativeRef(String identifer) {
        synchronized (N_CefHandle) {
            // The *_N classes pass null because they have at most one pointer.
            if (identifer == null && !N_CefHandle.isEmpty()) {
                if (N_CefHandle.size() > 1)
                    throw new IllegalArgumentException("identifer was null");
                return N_CefHandle.values().iterator().next();
            }
            // 0 means that there is no CEF object for |identifer|. Native code then creates one
            // or does nothing.
            return N_CefHandle.getOrDefault(identifer, 0L);
        }
    }
}
