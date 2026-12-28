package com.foobnix.trilium;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A key for a book that holds wherever the file is and whatever it is called, so the same edition
 * finds the same note in Trilium from any folder and any device.
 *
 * <ul>
 * <li>EPUB: the package's unique identifier (dc:identifier), the edition's own ID.</li>
 * <li>PDF: the first half of the trailer's /ID, which the PDF standard keeps unchanged when the
 *     file is saved again - an annotation written into it does not change it.</li>
 * <li>Otherwise, or with neither: the SHA-256 of the file.</li>
 * </ul>
 */
public final class TriliumBookId {

    private static final Pattern PDF_ID = Pattern.compile("/ID\\s*\\[\\s*<([0-9A-Fa-f]{8,})>");

    private TriliumBookId() {
    }

    public static String of(final File file) throws Exception {
        final String name = file.getName().toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".epub")) {
            final String id = epubIdentifier(file);
            if (id != null) {
                return "epub:" + id;
            }
        } else if (name.endsWith(".pdf")) {
            final String id = pdfId(file);
            if (id != null) {
                return "pdf:" + id.toLowerCase(java.util.Locale.ROOT);
            }
        }
        return "sha256:" + sha256(file);
    }

    static String epubIdentifier(final File file) {
        try (ZipFile zip = new ZipFile(file)) {
            final ZipEntry container = zip.getEntry("META-INF/container.xml");
            if (container == null) {
                return null;
            }
            final Document c = parse(zip, container);
            final Element rootfile = c.selectFirst("rootfile");
            if (rootfile == null) {
                return null;
            }
            final ZipEntry opfEntry = zip.getEntry(rootfile.attr("full-path"));
            if (opfEntry == null) {
                return null;
            }
            final Document opf = parse(zip, opfEntry);
            final Element pkg = opf.selectFirst("package");
            final String uid = pkg == null ? "" : pkg.attr("unique-identifier");
            Element id = null;
            for (Element e : opf.getElementsByTag("dc:identifier")) {
                if (id == null || uid.equals(e.attr("id"))) {
                    id = e;
                }
            }
            final String text = id == null ? "" : id.text().trim();
            return text.isEmpty() ? null : text;
        } catch (Exception e) {
            return null;
        }
    }

    private static Document parse(final ZipFile zip, final ZipEntry entry) throws Exception {
        try (InputStream in = zip.getInputStream(entry)) {
            return Jsoup.parse(in, "UTF-8", "", Parser.xmlParser());
        }
    }

    /** The trailer's first /ID, looked for at the end of the file and, when linearized, at the start. */
    static String pdfId(final File file) {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            final int window = 256 * 1024;
            final long len = raf.length();
            final byte[] tail = new byte[(int) Math.min(window, len)];
            raf.seek(len - tail.length);
            raf.readFully(tail);
            String found = lastMatch(new String(tail, StandardCharsets.ISO_8859_1));
            if (found == null) {
                final byte[] head = new byte[(int) Math.min(window, len)];
                raf.seek(0);
                raf.readFully(head);
                found = lastMatch(new String(head, StandardCharsets.ISO_8859_1));
            }
            return found;
        } catch (Exception e) {
            return null;
        }
    }

    private static String lastMatch(final String text) {
        final Matcher m = PDF_ID.matcher(text);
        String last = null;
        while (m.find()) {
            last = m.group(1);
        }
        return last;
    }

    static String sha256(final File file) throws Exception {
        final MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            final byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                md.update(buf, 0, r);
            }
        }
        final StringBuilder out = new StringBuilder();
        for (byte b : md.digest()) {
            out.append(String.format("%02x", b & 0xff));
        }
        return out.toString();
    }
}
