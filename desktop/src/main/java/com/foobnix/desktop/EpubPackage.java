package com.foobnix.desktop;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;

import java.io.File;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * An EPUB's spine - MuPDF's chapters are its items, in order - and EPUB CFIs for a selection.
 *
 * A CFI names characters in the chapter's XHTML, so it stays the same however the book is laid
 * out: at any font size or window width the same words give the same CFI, and so the same quote
 * in Trilium. It is the location the Android app keeps too when it can name one.
 */
public final class EpubPackage {

    private static final Map<String, EpubPackage> CACHE = new ConcurrentHashMap<String, EpubPackage>();

    final File file;
    final List<String> idrefs = new ArrayList<String>();
    final List<String> hrefs = new ArrayList<String>();
    /** Index of the spine element among the package's element children, for the CFI's /6. */
    int spineStep = 6;

    private EpubPackage(final File file) {
        this.file = file;
    }

    public static EpubPackage of(final File file) {
        final String key = file.getAbsolutePath() + "|" + file.length() + "|" + file.lastModified();
        return CACHE.computeIfAbsent(key, k -> load(file));
    }

    private static EpubPackage load(final File file) {
        final EpubPackage p = new EpubPackage(file);
        try (ZipFile zip = new ZipFile(file)) {
            final Document c = parse(zip, zip.getEntry("META-INF/container.xml"));
            final String opfPath = c.selectFirst("rootfile").attr("full-path");
            final Document opf = parse(zip, zip.getEntry(opfPath));
            final String base = opfPath.contains("/") ? opfPath.substring(0, opfPath.lastIndexOf('/') + 1) : "";
            final Element pkg = opf.selectFirst("package");
            final Element spine = opf.selectFirst("spine");
            if (pkg != null && spine != null) {
                p.spineStep = 2 * (pkg.children().indexOf(spine) + 1);
                for (Element ref : spine.getElementsByTag("itemref")) {
                    final String idref = ref.attr("idref");
                    final Element item = opf.selectFirst("manifest > item[id=" + idref + "]");
                    p.idrefs.add(idref);
                    p.hrefs.add(item == null ? "" : base + URLDecoder.decode(item.attr("href"), "UTF-8"));
                }
            }
        } catch (Exception ignored) {
            // not an EPUB MuPDF and this agree on: no CFIs, the text location is used
        }
        return p;
    }

    private static Document parse(final ZipFile zip, final ZipEntry entry) throws Exception {
        try (InputStream in = zip.getInputStream(entry)) {
            return Jsoup.parse(in, "UTF-8", "", Parser.xmlParser());
        }
    }

    public String href(final int chapter) {
        return chapter >= 0 && chapter < hrefs.size() ? hrefs.get(chapter) : "";
    }

    /**
     * The range CFI of the occurrence-th (0-based) appearance of this text in the chapter, compared
     * without white space; null when the chapter's markup does not hold it (MuPDF and the XHTML
     * disagree, e.g. generated list numbers), so the caller falls back to the text location.
     */
    public String cfi(final int chapter, final String strippedText, final int occurrence) {
        if (chapter < 0 || chapter >= hrefs.size() || strippedText.isEmpty()) {
            return null;
        }
        try (ZipFile zip = new ZipFile(file)) {
            final ZipEntry e = zip.getEntry(hrefs.get(chapter));
            if (e == null) {
                return null;
            }
            final Document html = parse(zip, e);
            final Element root = html.children().isEmpty() ? null : html.child(0);
            final Element body = html.selectFirst("body");
            if (root == null || body == null) {
                return null;
            }
            // the chapter's text nodes, and where each starts in the text without white space
            final List<TextNode> nodes = new ArrayList<TextNode>();
            final StringBuilder all = new StringBuilder();
            final List<Integer> starts = new ArrayList<Integer>();
            collect(body, nodes, starts, all);
            int at = -1;
            for (int i = 0; i <= occurrence; i++) {
                at = all.indexOf(strippedText, at + 1);
                if (at < 0) {
                    return null;
                }
            }
            final String[] start = point(root, nodes, starts, at, false);
            final String[] end = point(root, nodes, starts, at + strippedText.length(), true);
            final String base = "/" + spineStep + "/" + 2 * (chapter + 1) + "[" + idrefs.get(chapter) + "]!";
            // common steps, then the two ends from there, as epubcfi(parent,start,end)
            final String[] a = start[0].split("(?=/)"), b = end[0].split("(?=/)");
            int common = 0;
            while (common < a.length - 1 && common < b.length - 1 && a[common].equals(b[common])) {
                common++;
            }
            final StringBuilder parent = new StringBuilder(), s = new StringBuilder(), t = new StringBuilder();
            for (int i = 0; i < common; i++) {
                parent.append(a[i]);
            }
            for (int i = common; i < a.length; i++) {
                s.append(a[i]);
            }
            for (int i = common; i < b.length; i++) {
                t.append(b[i]);
            }
            return "epubcfi(" + base + parent + "," + s + ":" + start[1] + "," + t + ":" + end[1] + ")";
        } catch (Exception ex) {
            return null;
        }
    }

    private static void collect(final Node n, final List<TextNode> nodes, final List<Integer> starts, final StringBuilder all) {
        for (Node c : n.childNodes()) {
            if (c instanceof TextNode) {
                nodes.add((TextNode) c);
                starts.add(all.length());
                all.append(PageText.stripped(((TextNode) c).getWholeText()));
            } else if (c instanceof Element) {
                final String tag = ((Element) c).tagName().toLowerCase(java.util.Locale.ROOT);
                if (!tag.equals("script") && !tag.equals("style")) {
                    collect(c, nodes, starts, all);
                }
            }
        }
    }

    /** {path to the text node, character offset in it} for an offset in the stripped text. */
    private static String[] point(final Element root, final List<TextNode> nodes, final List<Integer> starts,
                                  final int offset, final boolean end) {
        int i = 0;
        while (i + 1 < nodes.size() && (end ? starts.get(i + 1) < offset : starts.get(i + 1) <= offset)) {
            i++;
        }
        final TextNode node = nodes.get(i);
        final String raw = node.getWholeText();
        int need = offset - starts.get(i), pos = 0;
        while (pos < raw.length() && (need > 0 || (!end && isSkipped(raw.charAt(pos))))) {
            if (!isSkipped(raw.charAt(pos))) {
                need--;
            }
            pos++;
        }
        return new String[]{path(root, node), "" + pos};
    }

    private static boolean isSkipped(final char c) {
        return Character.isWhitespace(c) || c == '\u00AD' || c == '\u00A0';
    }

    /** "/4/2/1": element steps even, the text node's odd step, from the root element down. */
    private static String path(final Element root, final Node node) {
        final StringBuilder out = new StringBuilder();
        Node n = node;
        while (n != null && n != root) {
            final Node parent = n.parent();
            if (parent == null) {
                break;
            }
            int elements = 0;
            int step = 0;
            for (Node c : parent.childNodes()) {
                if (c instanceof Element) {
                    elements++;
                }
                if (c == n) {
                    step = n instanceof Element ? 2 * elements : 2 * elements + 1;
                    break;
                }
            }
            String id = n instanceof Element ? ((Element) n).id() : "";
            out.insert(0, "/" + step + (id.isEmpty() ? "" : "[" + id + "]"));
            n = parent;
        }
        return out.toString();
    }
}
