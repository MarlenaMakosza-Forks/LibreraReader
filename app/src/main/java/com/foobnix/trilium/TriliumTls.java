package com.foobnix.trilium;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.OkHttpClient;

/**
 * The HTTPS client for this integration alone: the system's certificate authorities, plus - when the
 * reader added one - the private CA a home server is signed by.
 *
 * The chain is always checked, and OkHttp checks the host name against the certificate as it does
 * for any other connection; the private CA is one more authority, not an exception to the checks.
 */
public final class TriliumTls {

    private TriliumTls() {
    }

    public static List<X509Certificate> parse(final String pem) throws CertificateException {
        final CertificateFactory cf = CertificateFactory.getInstance("X.509");
        final Collection<? extends java.security.cert.Certificate> all =
                cf.generateCertificates(new ByteArrayInputStream(pem.trim().getBytes(StandardCharsets.US_ASCII)));
        final List<X509Certificate> out = new ArrayList<X509Certificate>();
        for (java.security.cert.Certificate c : all) {
            out.add((X509Certificate) c);
        }
        if (out.isEmpty()) {
            throw new CertificateException("Brak certyfikatu w pliku");
        }
        return out;
    }

    /** "CN=..., SHA-256 AB:CD:..." - what the settings show for the CA in use. */
    public static String describe(final String pem) {
        try {
            final X509Certificate c = parse(pem).get(0);
            final byte[] d = MessageDigest.getInstance("SHA-256").digest(c.getEncoded());
            final StringBuilder fp = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                fp.append(String.format("%02X", d[i] & 0xff)).append(i < 7 ? ":" : "…");
            }
            return c.getSubjectX500Principal().getName() + "\nSHA-256 " + fp;
        } catch (Exception e) {
            return "?";
        }
    }

    public static OkHttpClient client(final String caPem) throws Exception {
        final X509TrustManager system = systemTrust();
        X509TrustManager trust = system;
        if (caPem != null && caPem.trim().length() > 0) {
            final KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            int i = 0;
            for (X509Certificate c : parse(caPem)) {
                ks.setCertificateEntry("trilium-ca-" + i++, c);
            }
            final TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            trust = new Either(system, (X509TrustManager) tmf.getTrustManagers()[0]);
        }
        final SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null, new TrustManager[]{trust}, null);
        return new OkHttpClient.Builder().sslSocketFactory(ssl.getSocketFactory(), trust).build();
    }

    private static X509TrustManager systemTrust() throws Exception {
        final TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init((KeyStore) null);
        return (X509TrustManager) tmf.getTrustManagers()[0];
    }

    /** A chain one of the two trusts accepts; both refusing is the private CA's refusal. */
    private static final class Either implements X509TrustManager {
        private final X509TrustManager system;
        private final X509TrustManager own;

        Either(X509TrustManager system, X509TrustManager own) {
            this.system = system;
            this.own = own;
        }

        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("Client certificates are not used");
        }

        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            try {
                own.checkServerTrusted(chain, authType);
            } catch (CertificateException e) {
                system.checkServerTrusted(chain, authType);
            }
        }

        @Override public X509Certificate[] getAcceptedIssuers() {
            final X509Certificate[] a = system.getAcceptedIssuers();
            final X509Certificate[] b = own.getAcceptedIssuers();
            final X509Certificate[] all = Arrays.copyOf(a, a.length + b.length);
            System.arraycopy(b, 0, all, a.length, b.length);
            return all;
        }
    }
}
