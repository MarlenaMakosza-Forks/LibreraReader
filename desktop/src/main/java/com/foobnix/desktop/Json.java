package com.foobnix.desktop;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** JSON files written as TriliumStore writes its own: a synced temporary file renamed over the old. */
public final class Json {

    private Json() {
    }

    public static JSONObject read(final File f) {
        try {
            return f.isFile() ? new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)) : new JSONObject();
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static synchronized void write(final File f, final JSONObject o) throws IOException {
        f.getParentFile().mkdirs();
        final File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(o.toString(1).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IOException("Cannot write " + f);
        }
    }
}
