package com.foobnix.drive.webdav;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The phone's WebDavClient reads a PROPFIND answer on the desktop too (kxml2 for Android's XmlPullParser). */
public class WebDavClientParseTest {

    @Test public void nextcloudMultistatus() throws Exception {
        final WebDavClient c = new WebDavClient("https://cloud.example/remote.php/dav/files/ola/Librera/", "ola", "x",
                new okhttp3.OkHttpClient());
        final String xml = "<?xml version=\"1.0\"?><d:multistatus xmlns:d=\"DAV:\"><d:response>"
                + "<d:href>/remote.php/dav/files/ola/Librera/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/>"
                + "</d:resourcetype><d:getetag>\"root1\"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>"
                + "</d:response><d:response><d:href>/remote.php/dav/files/ola/Librera/Books/K%c5%82%c4%85b%20z%c5%82o%c5%bcono%c5%9bci.epub</d:href>"
                + "<d:propstat><d:prop><d:resourcetype/><d:getcontentlength>1234</d:getcontentlength>"
                + "<d:getlastmodified>Tue, 29 Dec 2026 10:00:00 GMT</d:getlastmodified><d:getetag>W/\"abc\"</d:getetag></d:prop>"
                + "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>";
        final List<WebDavClient.Entry> entries = c.parseMultistatus(xml);
        assertEquals(2, entries.size());
        final WebDavClient.Entry book = entries.get(1);
        assertEquals("Books/Kłąb złożoności.epub", book.path);
        assertEquals(1234, book.size);
        assertEquals("abc", book.etag);
        assertTrue(book.modified > 0);
        assertTrue(entries.get(0).isFolder);
    }
}
