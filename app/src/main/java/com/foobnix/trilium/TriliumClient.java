package com.foobnix.trilium;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.security.cert.CertificateException;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * The few ETAPI calls the quotes need (docs.triliumnotes.org, ETAPI reference).
 *
 * The token goes only into the Authorization header and is never part of a message, a log line or
 * an exception: whatever this class throws can be shown to the reader as it is.
 */
public class TriliumClient {

    public enum Kind {
        /** No answer: no network, server down, wrong address. Worth trying again later. */
        OFFLINE,
        /** The certificate or host name did not check out. Trying again changes nothing. */
        TLS,
        /** The token was refused. */
        AUTH,
        NOT_FOUND,
        CONFLICT,
        /** The server failed; a later try may work. */
        SERVER,
        /** The request itself was wrong; a later try will not work either. */
        REJECTED
    }

    public static class TriliumException extends IOException {
        public final Kind kind;
        public final int code;

        public TriliumException(Kind kind, int code, String message) {
            super(message);
            this.kind = kind;
            this.code = code;
        }

        public TriliumException(Kind kind, String message, Throwable cause) {
            super(message, cause);
            this.kind = kind;
            this.code = 0;
        }
    }

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final HttpUrl base;
    private final String token;
    private final OkHttpClient http;

    /**
     * @param server the server's address, "https://host:port" (an "/etapi" at the end is fine)
     * @param http   a client carrying the TLS trust for this server, see {@link TriliumTls}
     */
    public TriliumClient(final String server, final String token, final OkHttpClient http) throws TriliumException {
        String s = server == null ? "" : server.trim().replaceAll("/+$", "");
        if (s.endsWith("/etapi")) {
            s = s.substring(0, s.length() - "/etapi".length());
        }
        final HttpUrl url = HttpUrl.parse(s + "/etapi/");
        if (url == null) {
            throw new TriliumException(Kind.REJECTED, 0, "Nieprawidłowy adres serwera");
        }
        this.base = url;
        this.token = token == null ? "" : token.trim();
        this.http = http.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build();
    }

    /** The server's own name for itself, the same however the address was written. */
    public static String normalizeServer(final String server) {
        String s = server == null ? "" : server.trim().replaceAll("/+$", "");
        if (s.endsWith("/etapi")) {
            s = s.substring(0, s.length() - "/etapi".length());
        }
        final HttpUrl url = HttpUrl.parse(s);
        return url == null ? s : url.scheme() + "://" + url.host() + ":" + url.port();
    }

    public JSONObject appInfo() throws IOException {
        return call("GET", base.resolve("app-info"), null);
    }

    /** The note, or null when there is no note with this ID. */
    public JSONObject getNote(final String noteId) throws IOException {
        try {
            return call("GET", base.newBuilder().addPathSegment("notes").addPathSegment(noteId).build(), null);
        } catch (TriliumException e) {
            if (e.kind == Kind.NOT_FOUND) {
                return null;
            }
            throw e;
        }
    }

    /** The note's HTML, as it is now in Trilium (the reader may have edited it). */
    public String getContent(final String noteId) throws IOException {
        final JSONObject raw = call("GET", base.newBuilder().addPathSegment("notes").addPathSegment(noteId)
                .addPathSegment("content").build(), null, true);
        return raw.optString("text");
    }

    public JSONObject createNote(final String noteId, final String parentId, final String title,
                                 final String html) throws IOException {
        final JSONObject body = new JSONObject();
        put(body, "noteId", noteId);
        put(body, "parentNoteId", parentId);
        put(body, "title", title);
        put(body, "type", "text");
        put(body, "content", html == null ? "" : html);
        return call("POST", base.resolve("create-note"), body);
    }

    public JSONObject createLabel(final String attributeId, final String noteId, final String name,
                                  final String value) throws IOException {
        final JSONObject body = new JSONObject();
        put(body, "attributeId", attributeId);
        put(body, "noteId", noteId);
        put(body, "type", "label");
        put(body, "name", name);
        put(body, "value", value == null ? "" : value);
        return call("POST", base.resolve("attributes"), body);
    }

    /** Notes matching a Trilium search, below a note when one is given. */
    public JSONArray search(final String query, final String ancestorId, final boolean childrenOnly,
                            final int limit) throws IOException {
        final HttpUrl.Builder u = base.newBuilder().addPathSegment("notes").addQueryParameter("search", query)
                .addQueryParameter("limit", "" + limit);
        if (ancestorId != null) {
            u.addQueryParameter("ancestorNoteId", ancestorId);
            if (childrenOnly) {
                u.addQueryParameter("ancestorDepth", "eq1");
            }
        }
        final JSONObject res = call("GET", u.build(), null);
        final JSONArray results = res.optJSONArray("results");
        return results == null ? new JSONArray() : results;
    }

    public JSONObject getBranch(final String branchId) throws IOException {
        return call("GET", base.newBuilder().addPathSegment("branches").addPathSegment(branchId).build(), null);
    }

    /** Puts the note under another parent too; Trilium answers with the branch if it is there already. */
    public JSONObject createBranch(final String noteId, final String parentId) throws IOException {
        final JSONObject body = new JSONObject();
        put(body, "noteId", noteId);
        put(body, "parentNoteId", parentId);
        return call("POST", base.resolve("branches"), body);
    }

    public void deleteBranch(final String branchId) throws IOException {
        call("DELETE", base.newBuilder().addPathSegment("branches").addPathSegment(branchId).build(), null);
    }

    private static void put(final JSONObject o, final String k, final Object v) {
        try {
            o.put(k, v);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    protected JSONObject call(final String method, final HttpUrl url, final JSONObject body) throws IOException {
        return call(method, url, body, false);
    }

    /** @param raw the answer is not JSON: it comes back as {"text": answer} */
    protected JSONObject call(final String method, final HttpUrl url, final JSONObject body, final boolean raw)
            throws IOException {
        final Request request = new Request.Builder()
                .url(url)
                .header("Authorization", token)
                .method(method, body == null ? (method.equals("GET") ? null : RequestBody.create(new byte[0], JSON))
                        : RequestBody.create(body.toString(), JSON))
                .build();
        final Response response;
        try {
            response = http.newCall(request).execute();
        } catch (SSLHandshakeException | SSLPeerUnverifiedException e) {
            throw new TriliumException(Kind.TLS, "Certyfikat serwera nie został zaakceptowany: " + e.getMessage(), e);
        } catch (SSLException e) {
            if (e.getCause() instanceof CertificateException) {
                throw new TriliumException(Kind.TLS, "Certyfikat serwera nie został zaakceptowany", e);
            }
            throw new TriliumException(Kind.OFFLINE, "Połączenie przerwane: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new TriliumException(Kind.OFFLINE, "Serwer niedostępny: " + e.getMessage(), e);
        }
        try {
            final String text = response.body() == null ? "" : response.body().string();
            final int code = response.code();
            if (code >= 200 && code < 300) {
                if (raw) {
                    final JSONObject o = new JSONObject();
                    put(o, "text", text);
                    return o;
                }
                if (text.trim().isEmpty()) {
                    return new JSONObject();
                }
                try {
                    return new JSONObject(text);
                } catch (Exception e) {
                    // a page in front of Trilium (a login portal, a proxy) answering instead of it
                    throw new TriliumException(Kind.REJECTED, code, "Odpowiedź nie pochodzi z ETAPI");
                }
            }
            String message = "HTTP " + code;
            try {
                final JSONObject err = new JSONObject(text);
                message = err.optString("message", message);
            } catch (Exception ignored) {
            }
            if (code == 401 || code == 403) {
                throw new TriliumException(Kind.AUTH, code, "Token ETAPI odrzucony (" + code + ")");
            }
            if (code == 404) {
                throw new TriliumException(Kind.NOT_FOUND, code, message);
            }
            if (code == 409) {
                throw new TriliumException(Kind.CONFLICT, code, message);
            }
            if (code >= 500 || code == 408 || code == 429) {
                throw new TriliumException(Kind.SERVER, code, message);
            }
            throw new TriliumException(Kind.REJECTED, code, message);
        } finally {
            response.close();
        }
    }
}
