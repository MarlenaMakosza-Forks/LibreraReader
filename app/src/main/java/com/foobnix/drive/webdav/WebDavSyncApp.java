package com.foobnix.drive.webdav;

import android.content.Context;

import com.foobnix.drive.GFile;
import com.foobnix.model.AppProfile;
import com.foobnix.model.TagData;

import org.ebookdroid.common.settings.books.SharedBooks;

import java.io.File;

/** {@link WebDavSync} in the app: its record in the app's private files, and what a sync tells the app. */
public final class WebDavSyncApp {

    private WebDavSyncApp() {
    }

    private static File stateFile(Context c) {
        return new File(c.getFilesDir(), WebDavSync.STATE_FILE);
    }

    public static void clearState(Context c) {
        stateFile(c).delete();
    }

    static final WebDavSync.Hooks APP = new WebDavSync.Hooks() {
        @Override public void log(String text) {
            GFile.debug(text);
        }

        @Override public void downloaded(File file) {
            GFile.afterDownload(file);
        }

        @Override public void localChanged() {
            GFile.isNeedUpdate = true;
            SharedBooks.cache.clear();
            TagData.restoreTags();
        }
    };

    public static synchronized void syncAll(Context c) throws Exception {
        final WebDavAccount account = WebDavAccount.get(c);
        if (account == null) {
            return;
        }
        // The record belongs to this account AND this local folder. The app's Librera folder can
        // move (all-files access granted or taken away switches between /sdcard/Librera and the
        // app's own copy); a record of the old folder would read every file missing from the new
        // one as deleted here, and delete it on the server. A new folder starts with no record:
        // a merge, nothing deleted.
        final File localRoot = AppProfile.SYNC_FOLDER_ROOT;
        WebDavSync.sync(account.rootClient(), account.libreraClient(), account.isNextcloud,
                stateFile(c), account.davRoot + "|" + account.user + "|" + localRoot.getAbsolutePath(), localRoot, APP);
    }
}
