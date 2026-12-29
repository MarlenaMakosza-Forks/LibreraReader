package com.foobnix.drive.webdav;

import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Signing in to Nextcloud or another WebDAV server, as the app's NextcloudLogin does it with a
 * user name and an app password (the browser login flow is the phone's): the same status.php
 * check, user id and DAV folder, so the desktop reaches the very "Librera" folder the phone syncs.
 */
public final class NextcloudLogin {

    public static final String USER_AGENT = "Librera Reader (Librera Desktop Dev, Linux)";

    private static final OkHttpClient BASE = new OkHttpClient();

    private NextcloudLogin() {
    }

    static OkHttpClient base() {
        return BASE;
    }

    private static OkHttpClient client() {
        return base().newBuilder()
                .cache(null)
                .authenticator(okhttp3.Authenticator.NONE)
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    /** "cloud.example.com" → "https://cloud.example.com/" */
    public static String normalize(String url) {
        String u = url == null ? "" : url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            u = "https://" + u;
        }
        if (!u.endsWith("/")) {
            u += "/";
        }
        return u;
    }

    /** The server's base URL (after any redirect) when it is a Nextcloud or ownCloud, else null. */
    public static String findNextcloud(String url) {
        final String base = normalize(url);
        final Request request = new Request.Builder().url(base + "status.php").header("User-Agent", USER_AGENT).build();
        try (Response response = client().newCall(request).execute()) {
            if (!response.isSuccessful()) {
                return null;
            }
            final JSONObject status = new JSONObject(response.body().string());
            if (!status.has("installed") || !status.has("version")) {
                return null;
            }
            final String finalUrl = response.request().url().toString();
            return finalUrl.substring(0, finalUrl.length() - "status.php".length());
        } catch (Exception e) {
            WebDavLog.d("not a Nextcloud", base, e.getMessage());
            return null;
        }
    }

    /** Sign in with a user name and a password (or app password). Checks they work. */
    public static WebDavAccount connect(String url, String user, String password) throws IOException {
        final String nextcloud = findNextcloud(url);
        final WebDavAccount account = new WebDavAccount();
        account.user = user;
        account.password = password;
        if (nextcloud != null) {
            account.isNextcloud = true;
            final String id = userId(nextcloud, user, password);
            account.davRoot = nextcloud + "remote.php/dav/files/" + WebDavClient.encode(id) + "/";
            account.display = user + " @ " + HttpUrl.parse(nextcloud).host();
        } else {
            account.isNextcloud = false;
            account.davRoot = normalize(url);
            account.display = user + " @ " + HttpUrl.parse(account.davRoot).host();
        }
        // Throws on wrong credentials or a URL that is no WebDAV folder
        account.rootClient().stat("");
        return account;
    }

    static String userId(String base, String user, String password) throws IOException {
        final Request request = new Request.Builder()
                .url(base + "ocs/v1.php/cloud/user?format=json")
                .header("Authorization", Credentials.basic(user, password, java.nio.charset.StandardCharsets.UTF_8))
                .header("OCS-APIRequest", "true")
                .header("User-Agent", USER_AGENT)
                .build();
        try (Response response = client().newCall(request).execute()) {
            if (response.code() == 401) {
                throw new WebDavClient.HttpException(401, "Unauthorized");
            }
            if (!response.isSuccessful()) {
                return user;
            }
            final JSONObject json = new JSONObject(response.body().string());
            final String id = json.getJSONObject("ocs").getJSONObject("data").optString("id", user);
            return id == null || id.isEmpty() ? user : id;
        } catch (WebDavClient.HttpException e) {
            throw e;
        } catch (Exception e) {
            WebDavLog.e(e);
            return user;
        }
    }
}
