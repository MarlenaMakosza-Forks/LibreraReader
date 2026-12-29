package com.foobnix.desktop;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The phone's Librera folder, read and written as the phone does (SharedBooks, BookmarksData, AnnotationsData). */
public class LibreraFolderTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    /** A record as the phone's Objects.toJSONObject(AppBook) writes it. */
    static final String PHONE_PROGRESS = "{\"Ksiazka.epub\":{\"z\":100,\"sp\":false,\"cp\":false,\"dp\":false,\"dc\":false,"
            + "\"lk\":0,\"x\":0,\"y\":0,\"s\":10,\"d\":0,\"p\":0.5,\"pt\":\"Akapit 2.1 o temacie\",\"t\":%d,\"pc\":10,\"rtl\":false}}";

    private void phone(final File root, final String file, final String json) throws Exception {
        final File f = new File(root, "profile.Librera/device.Pixel_8/" + file);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), json.getBytes(StandardCharsets.UTF_8));
    }

    @Test public void newestPositionWinsAcrossDevices() throws Exception {
        final File root = tmp.newFolder("Librera");
        final LibreraFolder pc = new LibreraFolder(root, "Librera", "Librera Desktop PC");
        final File book = new File("/home/x/książki/Ksiazka.epub");
        final long now = System.currentTimeMillis();
        phone(root, LibreraFolder.PROGRESS, String.format(PHONE_PROGRESS, now - 60_000));
        JSONObject best = pc.newestProgress(book);
        assertEquals("device.Pixel_8", best.optString("_device"));
        assertEquals(0.5, best.optDouble("p"), 1e-6);
        assertEquals(4, LibreraFolder.pageOf((float) best.optDouble("p"), 10)); // AppBook.getCurrentPage

        pc.writeProgress(book, 6, 10, "Akapit 3.1");
        best = pc.newestProgress(book);
        assertTrue(best.optBoolean("_own"));
        assertEquals(0.7, best.optDouble("p"), 1e-6);
        // the phone reads the desktop's record by the book's file name, in its own field names
        final JSONObject mine = Json.read(new File(root, "profile.Librera/device.Librera_Desktop_PC/app-Progress.json"))
                .getJSONObject("Ksiazka.epub");
        assertEquals(10, mine.optInt("pc"));
        assertEquals("Akapit 3.1", mine.optString("pt"));
        assertTrue(mine.optLong("t") >= now);

        // a phone whose clock is a year ahead does not win every book for good
        phone(root, LibreraFolder.PROGRESS, String.format(PHONE_PROGRESS, now + 365L * 24 * 3600 * 1000));
        assertTrue(pc.newestProgress(book).optBoolean("_own"));
        assertNull(pc.newestProgress(new File("/other.pdf")));
    }

    @Test public void marksAreTheUnionAndGoEverywhere() throws Exception {
        final File root = tmp.newFolder("Librera");
        final LibreraFolder pc = new LibreraFolder(root, "Librera", "PC");
        final File book = new File("/home/x/Ksiazka.pdf");
        // a mark the phone made, copied onto the desktop's file too (as an old sync could)
        final String mark = "{\"path\":\"internal-storage:/Books/Ksiazka.pdf\",\"t\":1000,\"type\":0,\"color\":\"#FFEB3B\","
                + "\"text\":\"Zażółć\",\"page\":3,\"p\":0.4,\"rects\":\"0.1,0.2,0.3,0.4\",\"cfi\":\"\",\"pt\":\"\"}";
        phone(root, LibreraFolder.ANNOTATIONS, "{\"1000\":" + mark + ",\"2000\":{\"path\":\"/x/Inna.pdf\",\"t\":2000}}");
        final JSONObject own = new JSONObject(mark);
        own.put("t", 3000);
        own.put("text", "Gęślą");
        pc.put(LibreraFolder.ANNOTATIONS, own);
        final JSONObject copy = new JSONObject(mark);
        pc.put(LibreraFolder.ANNOTATIONS, copy);

        final List<JSONObject> marks = pc.records(LibreraFolder.ANNOTATIONS, book);
        assertEquals("one mark per t, other books left out", 2, marks.size());
        assertEquals("Zażółć", marks.get(0).optString("text"));

        pc.remove(LibreraFolder.ANNOTATIONS, marks.get(0));
        assertEquals(1, pc.records(LibreraFolder.ANNOTATIONS, book).size());
        final JSONObject phoneFile = Json.read(new File(root, "profile.Librera/device.Pixel_8/app-Annotations.json"));
        assertFalse("removed from the phone's file too", phoneFile.has("1000"));
        assertTrue("another book's mark of the phone stays", phoneFile.has("2000"));
    }
}
