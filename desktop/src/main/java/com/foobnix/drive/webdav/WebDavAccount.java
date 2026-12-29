package com.foobnix.drive.webdav;

import com.foobnix.desktop.Json;
import com.foobnix.desktop.Xdg;
import com.foobnix.trilium.DeskSecrets;

import org.json.JSONObject;

import java.io.File;

/**
 * The desktop's WebDAV / Nextcloud account: the app's WebDavAccount fields, kept in the profile's
 * config folder, the password (an app password) in KWallet and never in the file.
 */
public class WebDavAccount {

    public String davRoot = "";
    public String user = "";
    public String password = "";
    public String display = "";
    public boolean isNextcloud;

    static File file() {
        return new File(Xdg.config(), "webdav.json");
    }

    /** The account, or null when there is none. */
    public static WebDavAccount get() {
        final JSONObject o = Json.read(file());
        if (o.optString("davRoot").isEmpty()) {
            return null;
        }
        final WebDavAccount a = new WebDavAccount();
        a.davRoot = o.optString("davRoot");
        a.user = o.optString("user");
        a.display = o.optString("display");
        a.isNextcloud = o.optBoolean("isNextcloud");
        a.password = DeskSecrets.get(DeskSecrets.WEBDAV);
        return a;
    }

    /** @return false when the password could be kept for this session only */
    public boolean save() throws Exception {
        final JSONObject o = new JSONObject();
        o.put("davRoot", davRoot);
        o.put("user", user);
        o.put("display", display);
        o.put("isNextcloud", isNextcloud);
        Json.write(file(), o);
        return DeskSecrets.set(DeskSecrets.WEBDAV, "Librera Desktop Dev: WebDAV " + display, password);
    }

    /** Signs out: the account, its password and what was synced with it. */
    public static void clear() {
        file().delete();
        DeskSecrets.set(DeskSecrets.WEBDAV, "", "");
        DeskWebDav.stateFile().delete();
    }

    public WebDavClient libreraClient() {
        return new WebDavClient(davRoot + WebDavSync.REMOTE_FOLDER + "/", user, password);
    }

    public WebDavClient rootClient() {
        return new WebDavClient(davRoot, user, password);
    }
}
