// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.security;

/** Owned SSL error metadata, safe to retain after the certificate callback. */
public final class CefSSLInfo {
    private final int certStatus;
    private final byte[][] certificateChain;

    public CefSSLInfo(int certStatus, byte[][] certificateChain) {
        this.certStatus = certStatus;
        this.certificateChain = copy(certificateChain);
    }

    /** Returns the complete CEF certificate-status bitmask. */
    public int getCertStatus() {
        return certStatus;
    }

    /**
     * Returns copied DER certificates, leaf first, followed by the issuer chain.
     * An empty entry preserves a certificate whose encoding was unavailable.
     * The chain may be empty if no certificate was supplied. Callers can parse
     * these bytes with java.security.cert.CertificateFactory; this snapshot
     * does not accept a certificate or change the application's trust policy.
     */
    public byte[][] getDEREncodedCertificateChain() {
        return copy(certificateChain);
    }

    private static byte[][] copy(byte[][] chain) {
        if (chain == null) return new byte[0][];
        byte[][] result = new byte[chain.length][];
        for (int i = 0; i < chain.length; i++)
            result[i] = chain[i] == null ? new byte[0] : chain[i].clone();
        return result;
    }
}
