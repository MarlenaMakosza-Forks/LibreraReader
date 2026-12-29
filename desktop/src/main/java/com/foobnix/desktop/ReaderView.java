package com.foobnix.desktop;

import com.foobnix.trilium.DeskConfig;
import com.foobnix.trilium.DeskQuote;

import org.json.JSONArray;
import org.json.JSONObject;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

/**
 * The book: its pages one under the other, as Librera's vertical mode shows them. A PDF is scaled
 * to the window's width (and zoomed from there); an EPUB is laid out again by MuPDF for the
 * window and the font size, and keeps its place by its words, not its page number.
 *
 * Selecting is by words, as on the phone: from the word pressed on to the word under the mouse,
 * on one page. The selection, a highlight clicked on and the quote sent to Trilium all name the
 * same words with the same rectangles the phone would.
 */
public final class ReaderView extends JComponent {

    public interface Listener {
        void positionChanged();

        void marksChanged();

        void addToTrilium(DeskQuote.Selection s);

        void searchFor(String text);
    }

    /** Librera's mark colours (AppState.ANNOTATION_COLORS). */
    public static final String[] COLORS = {"#FFEB3B", "#76FF03", "#40C4FF", "#FF4081", "#FF9100", "#E53935", "#AA00FF", "#000000"};
    static final float EPUB_SCALE = 96f / 72f;
    static final int GAP = 14;

    public final BookDoc doc;
    public final JSONObject state;
    private final Listener listener;
    private boolean night;

    // geometry of the current layout, in this component's pixels
    private int[] pageX = new int[0], pageY = new int[0], pageW = new int[0], pageH = new int[0];
    private float scale = 1;
    private int generation = -1;
    private boolean laying;
    private Dimension lastViewport = new Dimension();
    private final Timer relayoutTimer;

    // the pages, drawn and read off this thread
    private final ExecutorService loader = Executors.newSingleThreadExecutor(r -> {
        final Thread t = new Thread(r, "pages");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, BufferedImage> images = new LinkedHashMap<String, BufferedImage>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
            return size() > 14;
        }
    };
    private final Set<String> pending = Collections.synchronizedSet(new HashSet<String>());
    private final Map<Integer, PageText> texts = new HashMap<Integer, PageText>();
    private volatile int firstVisible, lastVisible;

    // the selection, a mark clicked on, search hits
    private int selPage = -1, selA = -1, selB = -1;
    private JSONObject activeMark;
    private List<BookDoc.Hit> hits = new ArrayList<BookDoc.Hit>();
    private int hitIndex = -1;
    private final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 2));
    private boolean dragging;
    private JSONObject restoreTo;

    public ReaderView(final BookDoc doc, final JSONObject state, final boolean night, final Listener listener) {
        this.doc = doc;
        this.state = state;
        this.night = night;
        this.listener = listener;
        setLayout(null);
        setFocusable(true);
        setAutoscrolls(true);
        setOpaque(true);
        bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0x3949AB), 1),
                BorderFactory.createEmptyBorder(2, 4, 2, 4)));
        bar.setVisible(false);
        add(bar);
        restoreTo = state.optJSONObject("pos");
        relayoutTimer = new Timer(180, e -> relayout());
        relayoutTimer.setRepeats(false);
        final MouseAdapter mouse = new Mouse();
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
        keys();
        getAccessibleContext().setAccessibleName(doc.file.getName());
        reloadMarks();
    }

    @Override public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                @Override public javax.accessibility.AccessibleRole getAccessibleRole() {
                    return javax.accessibility.AccessibleRole.PANEL;
                }

                @Override public String getAccessibleDescription() {
                    return selectedText();
                }
            };
        }
        return accessibleContext;
    }

    // ---- layout ----

    private JViewport viewport() {
        return getParent() instanceof JViewport ? (JViewport) getParent() : null;
    }

    /** Called when the window or the zoom changed: lays the pages out again, keeping the place. */
    public void viewportChanged() {
        final JViewport vp = viewport();
        if (vp == null || vp.getWidth() <= 0) {
            return;
        }
        if (!vp.getExtentSize().equals(lastViewport) || generation < 0) {
            relayoutTimer.restart();
        }
    }

    public float zoom() {
        return (float) state.optDouble("zoom", 1);
    }

    public float em() {
        return (float) state.optDouble("em", 14);
    }

    public void setZoom(final float z) {
        if (doc.reflowable) {
            state.put("em", Math.max(7, Math.min(40, z)));
        } else {
            state.put("zoom", Math.max(0.25, Math.min(6, z)));
        }
        relayout();
    }

    public void zoomBy(final int steps) {
        if (doc.reflowable) {
            setZoom(em() + steps);
        } else {
            setZoom((float) (zoom() * Math.pow(1.15, steps)));
        }
    }

    public void resetZoom() {
        setZoom(doc.reflowable ? 14 : 1);
    }

    private void relayout() {
        final JViewport vp = viewport();
        if (vp == null || vp.getWidth() <= 0 || laying) {
            return;
        }
        final JSONObject keep = generation < 0 ? restoreTo : position();
        lastViewport = vp.getExtentSize();
        final int vw = lastViewport.width, vh = lastViewport.height;
        if (doc.reflowable) {
            laying = true;
            final float em = em();
            final float colPx = Math.min(vw - 48, em * EPUB_SCALE * 40);
            final float wPt = Math.max(160, colPx / EPUB_SCALE), hPt = Math.max(200, (vh - GAP * 2) / EPUB_SCALE);
            repaint();
            loader.submit(() -> {
                try {
                    doc.layout(wPt, hPt, em);
                } catch (Exception e) {
                    e.printStackTrace();
                }
                SwingUtilities.invokeLater(() -> {
                    laying = false;
                    geometry(EPUB_SCALE, keep);
                });
            });
        } else {
            float maxW = 1;
            for (int i = 0; i < doc.pageCount(); i++) {
                maxW = Math.max(maxW, doc.bounds(i).x1 - doc.bounds(i).x0);
            }
            geometry((vw - 32) / maxW * zoom(), keep);
        }
    }

    private void geometry(final float s, final JSONObject keep) {
        scale = s;
        final int n = doc.pageCount();
        pageX = new int[n];
        pageY = new int[n];
        pageW = new int[n];
        pageH = new int[n];
        int y = GAP, maxW = 0;
        for (int i = 0; i < n; i++) {
            final com.artifex.mupdf.fitz.Rect b = doc.bounds(i);
            pageW[i] = Math.round((b.x1 - b.x0) * s);
            pageH[i] = Math.round((b.y1 - b.y0) * s);
            pageY[i] = y;
            y += pageH[i] + GAP;
            maxW = Math.max(maxW, pageW[i]);
        }
        final int vw = viewport() == null ? maxW : viewport().getExtentSize().width;
        final int width = Math.max(vw, maxW + 32);
        for (int i = 0; i < n; i++) {
            pageX[i] = (width - pageW[i]) / 2;
        }
        final boolean first = generation < 0;
        if (generation != doc.generation()) {
            synchronized (texts) {
                texts.clear();
            }
            if (doc.reflowable) {
                hits = new ArrayList<BookDoc.Hit>(); // EPUB pages moved: the search is run again by the window
                hitIndex = -1;
            }
        }
        generation = doc.generation();
        images.clear();
        clearSelection();
        setPreferredSize(new Dimension(width, y));
        revalidate();
        if (viewport() != null) {
            viewport().setViewSize(getPreferredSize());
        }
        if (first && remote != null) {
            goToRemote(remote);
        } else if (keep != null) {
            goTo(keep);
        }
        resolveInBackground();
        repaint();
        listener.positionChanged();
    }

    private JSONObject remote;

    /** Open at this other device's place instead of the one kept here (it is newer). */
    public void startAt(final JSONObject rec) {
        remote = rec;
    }

    public boolean isLaidOut() {
        return generation >= 0 && !laying;
    }

    // ---- the place ----

    /** The page at the top of the window, 0-based. */
    public int currentPage() {
        final JViewport vp = viewport();
        if (vp == null || pageY.length == 0) {
            return 0;
        }
        final int y = vp.getViewPosition().y + GAP;
        for (int i = pageY.length - 1; i >= 0; i--) {
            if (pageY[i] <= y) {
                return i;
            }
        }
        return 0;
    }

    public float percent() {
        return pageY.length == 0 ? 0 : (currentPage() + 1f) / pageY.length;
    }

    /** Where reading is: page and how far down it; for an EPUB also the first word's anchor. */
    public JSONObject position() {
        final JSONObject p = new JSONObject();
        if (pageY.length == 0 || viewport() == null) {
            return restoreTo == null ? p : restoreTo;
        }
        final int page = currentPage();
        final int y = viewport().getViewPosition().y;
        final float frac = Math.max(0, (y - pageY[page]) / (float) pageH[page]);
        p.put("page", page);
        p.put("frac", frac);
        p.put("percent", percent());
        if (doc.reflowable) {
            final PageText pt = text(page);
            if (pt != null) {
                p.put("chapter", pt.chapter);
                int at = pt.chapterStart;
                for (PageText.Word w : pt.words) {
                    if (!w.isSpace() && !w.empty && w.b >= frac) {
                        at = w.at;
                        break;
                    }
                }
                p.put("at", at);
            }
        }
        return p;
    }

    public void goTo(final JSONObject p) {
        if (p == null || pageY.length == 0) {
            return;
        }
        int page = Math.max(0, Math.min(pageY.length - 1, p.optInt("page")));
        float frac = (float) p.optDouble("frac", 0);
        if (doc.reflowable && p.has("chapter")) {
            try {
                final int found = doc.pageOf(p.optInt("chapter"), p.optInt("at"));
                if (found >= 0) {
                    page = found;
                    frac = 0;
                    final PageText pt = text(page);
                    for (PageText.Word w : pt == null ? new ArrayList<PageText.Word>() : pt.words) {
                        if (!w.isSpace() && !w.empty && w.at >= p.optInt("at")) {
                            frac = Math.max(0, w.t - 0.01f);
                            break;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        scrollToY(pageY[page] + Math.round(frac * pageH[page]) - (frac == 0 ? GAP / 2 : 0));
    }

    public void goToPage(final int page) {
        if (page >= 0 && page < pageY.length) {
            scrollToY(pageY[page] - GAP / 2);
        }
    }

    private void scrollToY(final int y) {
        final JViewport vp = viewport();
        if (vp == null) {
            return;
        }
        final int max = Math.max(0, getPreferredSize().height - vp.getExtentSize().height);
        vp.setViewPosition(new Point(vp.getViewPosition().x, Math.max(0, Math.min(max, y))));
        repaint();
    }

    public void scrollBy(final int dy) {
        final JViewport vp = viewport();
        if (vp != null) {
            scrollToY(vp.getViewPosition().y + dy);
        }
    }

    // ---- pages ----

    public PageText text(final int page) {
        synchronized (texts) {
            final PageText pt = texts.get(page);
            if (pt != null) {
                return pt;
            }
        }
        try {
            final PageText pt = doc.text(page);
            synchronized (texts) {
                texts.put(page, pt);
            }
            return pt;
        } catch (Exception e) {
            return null;
        }
    }

    private PageText cachedText(final int page) {
        synchronized (texts) {
            return texts.get(page);
        }
    }

    private float deviceScale(final Graphics2D g) {
        return (float) g.getTransform().getScaleX();
    }

    private void request(final int page, final float renderScale, final String key) {
        if (!pending.add(key)) {
            return;
        }
        final int gen = generation;
        loader.submit(() -> {
            try {
                if (gen != generation || page < firstVisible - 1 || page > lastVisible + 1) {
                    return; // scrolled away or laid out again before its turn
                }
                final BufferedImage img = doc.render(page, renderScale, night);
                final PageText pt = doc.text(page);
                SwingUtilities.invokeLater(() -> {
                    if (gen == generation) {
                        images.put(key, img);
                        synchronized (texts) {
                            texts.put(page, pt);
                        }
                        repaint();
                    }
                });
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                pending.remove(key);
            }
        });
    }

    public void setNight(final boolean night) {
        this.night = night;
        images.clear();
        repaint();
    }

    @Override protected void paintComponent(final Graphics g0) {
        final Graphics2D g = (Graphics2D) g0.create();
        final Color bg = UIManager.getColor("Panel.background");
        g.setColor(night ? new Color(0x202020) : bg == null ? new Color(0xE0E0E0) : bg.darker());
        final Rectangle clip = g.getClipBounds();
        g.fillRect(clip.x, clip.y, clip.width, clip.height);
        if (laying || generation < 0) {
            g.setColor(Color.GRAY);
            g.drawString(S.t("laying_out"), 24, (viewport() == null ? 0 : viewport().getViewPosition().y) + 40);
            g.dispose();
            return;
        }
        final float ds = deviceScale(g);
        final float renderScale = scale * ds;
        int first = -1, last = -1;
        for (int i = 0; i < pageY.length; i++) {
            if (pageY[i] + pageH[i] < clip.y || pageY[i] > clip.y + clip.height) {
                continue;
            }
            if (first < 0) {
                first = i;
            }
            last = i;
            final String key = i + "@" + renderScale + "@" + night + "@" + generation;
            final BufferedImage img = images.get(key);
            g.setColor(night ? new Color(0x3A3A3A) : Color.WHITE);
            g.fillRect(pageX[i], pageY[i], pageW[i], pageH[i]);
            if (img != null) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(img, pageX[i], pageY[i], pageW[i], pageH[i], null);
            } else {
                request(i, renderScale, key);
            }
            overlays(g, i);
        }
        if (first >= 0) {
            firstVisible = first;
            lastVisible = last;
        }
        g.dispose();
    }

    private Rectangle toView(final int page, final Rectangle2D.Float r) {
        return new Rectangle(pageX[page] + Math.round(r.x * pageW[page]), pageY[page] + Math.round(r.y * pageH[page]),
                Math.max(1, Math.round(r.width * pageW[page])), Math.max(1, Math.round(r.height * pageH[page])));
    }

    private void overlays(final Graphics2D g, final int page) {
        // highlights, as Librera paints them: the colour over the words
        for (JSONObject m : marks()) {
            final List<Rectangle2D.Float> rects = markRects(m, page, false);
            if (rects.isEmpty()) {
                continue;
            }
            final Color c = Color.decode(m.optString("color", "#FFEB3B"));
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, night ? 0.45f : 0.38f));
            g.setColor(c);
            for (Rectangle2D.Float r : rects) {
                g.fill(toView(page, r));
            }
            g.setComposite(AlphaComposite.SrcOver);
            if (m == activeMark) {
                g.setColor(c.darker());
                g.setStroke(new BasicStroke(2));
                for (Rectangle2D.Float r : rects) {
                    g.draw(toView(page, r));
                }
            }
        }
        for (int i = 0; i < hits.size(); i++) {
            final BookDoc.Hit h = hits.get(i);
            if (h.page != page) {
                continue;
            }
            g.setColor(i == hitIndex ? new Color(0xFF9100) : new Color(0xFF9100, false).brighter());
            g.setStroke(new BasicStroke(i == hitIndex ? 2.5f : 1.2f));
            for (Rectangle2D.Float r : h.rects) {
                final Rectangle v = toView(page, r);
                v.grow(1, 1);
                g.draw(v);
            }
        }
        if (selPage == page && selA >= 0) {
            final PageText pt = cachedText(page);
            if (pt != null) {
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.35f));
                g.setColor(new Color(0x3949AB));
                for (Rectangle2D.Float r : PageText.mergeLines(pt.range(selA, selB))) {
                    g.fill(toView(page, r));
                }
                g.setComposite(AlphaComposite.SrcOver);
            }
        }
        if (isBookmarked(page)) {
            g.setColor(new Color(0xE53935));
            final int x = pageX[page] + pageW[page] - 22, y = pageY[page];
            g.fillPolygon(new int[]{x, x + 12, x + 12, x + 6, x}, new int[]{y, y, y + 20, y + 15, y + 20}, 5);
        }
    }

    // ---- marks and bookmarks: the Librera folder's, the phone's format (LibreraFolder) ----

    private final LibreraFolder folder = LibreraFolder.get();
    private List<JSONObject> marks = new ArrayList<JSONObject>();
    private List<JSONObject> bookmarks = new ArrayList<JSONObject>();

    /** Reads the marks and bookmarks of every device again (at opening, after a sync). */
    public void reloadMarks() {
        migrateOld();
        marks = folder.records(LibreraFolder.ANNOTATIONS, doc.file);
        bookmarks = folder.records(LibreraFolder.BOOKMARKS, doc.file);
        bookmarkPages.clear();
        if (activeMark != null) {
            activeMark = null;
            hideBar();
        }
        listener.marksChanged();
        resolveInBackground();
        repaint();
    }

    /** Marks and bookmarks an earlier desktop build kept in the book's own state, moved to the folder once. */
    private void migrateOld() {
        final JSONArray old = state.optJSONArray("marks"), oldB = state.optJSONArray("bookmarks");
        if ((old == null || old.length() == 0) && (oldB == null || oldB.length() == 0)) {
            return;
        }
        long t = System.currentTimeMillis();
        for (int i = 0; old != null && i < old.length(); i++) {
            final JSONObject m = old.getJSONObject(i);
            m.put("t", m.optLong("time", t++));
            m.put("path", doc.file.getAbsolutePath());
            m.put("type", 0);
            m.put("p", (m.optInt("page") + 1f) / Math.max(1, doc.pageCount()));
            m.remove("id");
            folder.put(LibreraFolder.ANNOTATIONS, m);
        }
        for (int i = 0; oldB != null && i < oldB.length(); i++) {
            final JSONObject b = oldB.getJSONObject(i);
            b.put("t", b.optLong("time", t++));
            b.put("path", doc.file.getAbsolutePath());
            b.put("text", b.optString("label"));
            b.put("p", b.optDouble("percent", 0));
            b.put("isF", false);
            b.remove("id");
            folder.put(LibreraFolder.BOOKMARKS, b);
        }
        state.remove("marks");
        state.remove("bookmarks");
        Library.saveState(doc.file, state);
    }

    public List<JSONObject> marks() {
        return marks;
    }

    public List<JSONObject> bookmarks() {
        return bookmarks;
    }

    /**
     * An EPUB mark's words in the chapter (chapter, from, to). The desktop's own marks carry them;
     * a phone's mark is found as the phone finds it - the page its CFI's chapter or its page text
     * points to, then its words there - in the background, after each layout.
     */
    private boolean resolved(final JSONObject m) {
        return m.has("chapter") && m.has("from") && m.optInt("from", -1) >= 0;
    }

    private void resolveInBackground() {
        if (!doc.reflowable) {
            return;
        }
        final List<JSONObject> todo = new ArrayList<JSONObject>();
        for (JSONObject m : marks) {
            if (!resolved(m)) {
                todo.add(m);
            }
        }
        if (todo.isEmpty() || !isLaidOut()) {
            return;
        }
        loader.submit(() -> {
            for (JSONObject m : todo) {
                resolve(m);
            }
            SwingUtilities.invokeLater(this::repaint);
        });
    }

    /** Finds a phone's EPUB mark in this layout; the anchor it gets stays in memory only. */
    void resolve(final JSONObject m) {
        final String needle = PageText.stripped(m.optString("text"));
        if (needle.isEmpty() || doc.pageCount() == 0) {
            return;
        }
        final List<Integer> pages = new ArrayList<Integer>();
        final String cfi = m.optString("cfi");
        final java.util.regex.Matcher spine = java.util.regex.Pattern.compile("^epubcfi\\(/6/(\\d+)").matcher(cfi);
        try {
            if (spine.find()) {
                // the CFI names the chapter: its pages, nearest to the mark's percentage first
                final int chapter = Integer.parseInt(spine.group(1)) / 2 - 1;
                final int first = doc.pageOf(chapter, 0);
                for (int p = first; p >= 0 && p < doc.pageCount() && text(p).chapter == chapter; p++) {
                    pages.add(p);
                }
                final int near = LibreraFolder.pageOf((float) m.optDouble("p"), doc.pageCount());
                pages.sort((a, b) -> Integer.compare(Math.abs(a - near), Math.abs(b - near)));
            } else {
                int page = LibreraFolder.pageOf((float) m.optDouble("p"), doc.pageCount());
                final int found = doc.findBookmarkPage(page + 1, m.optString("pt"), null, 10);
                if (found > 0) {
                    page = found - 1;
                }
                for (int d = 0; d <= 3; d++) {
                    for (int q : new int[]{page + d, page - d}) {
                        if (q >= 0 && q < doc.pageCount() && !pages.contains(q)) {
                            pages.add(q);
                        }
                    }
                }
            }
            for (int q : pages) {
                final PageText pt = text(q);
                final StringBuilder here = new StringBuilder();
                for (PageText.Word w : pt.words) {
                    here.append(PageText.stripped(w.w));
                }
                // the words may go on to the next page of the chapter
                if (q + 1 < doc.pageCount() && text(q + 1).chapter == pt.chapter) {
                    for (PageText.Word w : text(q + 1).words) {
                        here.append(PageText.stripped(w.w));
                    }
                }
                final int at = here.indexOf(needle);
                if (at >= 0 && at < pt.strippedLength) {
                    m.put("chapter", pt.chapter);
                    m.put("from", pt.chapterStart + at);
                    m.put("to", pt.chapterStart + at + needle.length());
                    return;
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        m.put("from", -1); // not found in this book's text: shown in the list, not on a page
    }

    /** A mark's lines on a page: kept rectangles in a PDF, its words found again in an EPUB. */
    List<Rectangle2D.Float> markRects(final JSONObject m, final int page, final boolean fetch) {
        if (!doc.reflowable) {
            return m.optInt("page") == page ? PageText.parse(m.optString("rects")) : new ArrayList<Rectangle2D.Float>();
        }
        if (!resolved(m)) {
            return new ArrayList<Rectangle2D.Float>();
        }
        final PageText pt = fetch ? text(page) : cachedText(page);
        if (pt == null || pt.chapter != m.optInt("chapter")) {
            return new ArrayList<Rectangle2D.Float>();
        }
        final int[] w = pt.wordsIn(m.optInt("from"), m.optInt("to"));
        return w == null ? new ArrayList<Rectangle2D.Float>() : PageText.mergeLines(pt.range(w[0], w[1]));
    }

    /** The page a mark is on in this layout, -1 when it cannot be found. */
    public int pageOf(final JSONObject m) {
        if (!doc.reflowable) {
            return m.optInt("page");
        }
        if (!resolved(m)) {
            resolve(m);
        }
        if (!resolved(m)) {
            return -1;
        }
        try {
            return doc.pageOf(m.optInt("chapter"), m.optInt("from"));
        } catch (Exception e) {
            return -1;
        }
    }

    public void showMark(final JSONObject m) {
        final int page = pageOf(m);
        if (page < 0) {
            Ui.toast(this, S.t("mark_not_found"));
            return;
        }
        final List<Rectangle2D.Float> rects = markRects(m, page, true);
        final int y = rects.isEmpty() ? pageY[page] : toView(page, rects.get(0)).y - 80;
        scrollToY(y);
        activeMark = m;
        selA = selB = selPage = -1;
        showBar();
        repaint();
    }

    private JSONObject markAt(final int page, final Point p) {
        for (JSONObject m : marks) {
            for (Rectangle2D.Float r : markRects(m, page, true)) {
                final Rectangle v = toView(page, r);
                v.grow(2, 2);
                if (v.contains(p)) {
                    return m;
                }
            }
        }
        return null;
    }

    /** Highlights the selection in a colour, as the phone makes a mark (DocumentController.createAnnotation). */
    public void highlight(final String color) {
        if (activeMark != null) {
            activeMark.put("color", color);
            folder.put(LibreraFolder.ANNOTATIONS, activeMark);
            saveMarks();
            return;
        }
        final List<PageText.Word> words = selectedWords();
        if (words.isEmpty()) {
            return;
        }
        final JSONObject m = new JSONObject();
        m.put("path", doc.file.getAbsolutePath());
        m.put("t", System.currentTimeMillis());
        m.put("type", 0);
        m.put("color", color);
        m.put("text", PageText.textOf(words));
        final float percent = (selPage + 1f) / Math.max(1, doc.pageCount());
        m.put("page", selPage);
        m.put("p", percent);
        if (doc.reflowable) {
            // As the phone's MuPDF engine makes a mark: the page text, no CFI - the phone asks only
            // foliate-js about a CFI, and MuPDF, its usual engine, would never draw the mark. The
            // page is where the phone starts looking (10 pages either way): in its own layout.
            m.put("pt", doc.bookmarkText(selPage));
            final int phonePages = folder.otherDevicesPages(doc.file);
            if (phonePages > 0) {
                m.put("page", LibreraFolder.pageOf(percent, phonePages));
            }
            final PageText pt = text(selPage);
            m.put("chapter", pt.chapter);
            final int[] range = anchorRange(words);
            m.put("from", range[0]);
            m.put("to", range[1]);
        } else {
            m.put("rects", PageText.write(PageText.mergeLines(words)));
        }
        folder.put(LibreraFolder.ANNOTATIONS, m);
        marks.add(m);
        activeMark = m;
        selA = selB = selPage = -1;
        saveMarks();
        showBar();
    }

    private static int[] anchorRange(final List<PageText.Word> words) {
        int from = -1, to = -1;
        for (PageText.Word w : words) {
            if (!w.isSpace()) {
                if (from < 0) {
                    from = w.at;
                }
                to = w.at + PageText.stripped(w.w).length();
            }
        }
        return new int[]{from, to};
    }

    public void deleteMark(final JSONObject m) {
        folder.remove(LibreraFolder.ANNOTATIONS, m);
        marks.remove(m);
        if (activeMark == m) {
            activeMark = null;
        }
        saveMarks();
        hideBar();
    }

    private void saveMarks() {
        listener.marksChanged();
        repaint();
    }

    // ---- bookmarks ----

    public boolean isBookmarked(final int page) {
        for (JSONObject b : bookmarks) {
            if (bookmarkPage(b) == page) {
                return true;
            }
        }
        return false;
    }

    final Map<String, Integer> bookmarkPages = new HashMap<String, Integer>();

    /** The page a bookmark is on now: the desktop's exact place, or the phone's percentage and page text. */
    public int bookmarkPage(final JSONObject b) {
        final String k = b.optLong("t") + "@" + generation;
        Integer p = bookmarkPages.get(k);
        if (p == null) {
            try {
                if (doc.reflowable && b.has("chapter") && b.has("at")) {
                    p = doc.pageOf(b.optInt("chapter"), b.optInt("at"));
                } else if (!doc.reflowable && b.has("page")) {
                    p = b.optInt("page");
                } else {
                    // AppBookmark.getPage, then the page its text is on, as the phone looks for it
                    final int page1 = Math.max(1, Math.round((float) b.optDouble("p") * doc.pageCount()));
                    final int found = doc.findBookmarkPage(page1, b.optString("pt"), null, 10);
                    p = Math.min(doc.pageCount() - 1, (found > 0 ? found : page1) - 1);
                }
            } catch (Exception e) {
                p = -1;
            }
            bookmarkPages.put(k, p);
        }
        return p;
    }

    public void goToBookmark(final JSONObject b) {
        if (b.has("frac") && (doc.reflowable ? b.has("chapter") : b.has("page"))) {
            goTo(b);
        } else {
            goToPage(bookmarkPage(b));
        }
    }

    public void deleteBookmark(final JSONObject b) {
        folder.remove(LibreraFolder.BOOKMARKS, b);
        bookmarks.remove(b);
        saveMarks();
    }

    /** A bookmark at the place now, named by its first words; a second one on the page takes it away. */
    public void toggleBookmark() {
        final int page = currentPage();
        for (JSONObject b : new ArrayList<JSONObject>(bookmarks)) {
            if (bookmarkPage(b) == page) {
                deleteBookmark(b);
                return;
            }
        }
        final JSONObject b = position();
        final PageText pt = text(page);
        final String words = pt == null ? "" : PageText.textOf(pt.words);
        b.put("path", doc.file.getAbsolutePath());
        b.put("text", words.length() > 70 ? words.substring(0, 70) + "…" : words);
        b.put("pt", doc.bookmarkText(page));
        b.put("p", (page + 1f) / Math.max(1, doc.pageCount()));
        b.put("t", System.currentTimeMillis());
        b.put("isF", false);
        b.remove("percent");
        folder.put(LibreraFolder.BOOKMARKS, b);
        bookmarks.add(b);
        saveMarks();
    }

    // ---- where reading is, for the other devices ----

    /** This device's progress record, in the phone's form; called when the place is saved. */
    public void writeProgress() {
        if (!isLaidOut()) {
            return;
        }
        final int page = currentPage();
        folder.writeProgress(doc.file, page, doc.pageCount(), doc.bookmarkText(page));
    }

    /** Opened at another device's newer place: its percentage, then its page text nearby. */
    public void goToRemote(final JSONObject rec) {
        int page = LibreraFolder.pageOf((float) rec.optDouble("p"), doc.pageCount());
        final int found = doc.findBookmarkPage(page + 1, rec.optString("pt"), null, 10);
        if (found > 0) {
            page = found - 1;
        }
        goToPage(page);
    }

    // ---- selection ----

    public boolean hasSelection() {
        return selA >= 0 || activeMark != null;
    }

    List<PageText.Word> selectedWords() {
        if (selPage < 0 || selA < 0) {
            return new ArrayList<PageText.Word>();
        }
        final PageText pt = text(selPage);
        return pt == null ? new ArrayList<PageText.Word>() : pt.range(selA, selB);
    }

    public String selectedText() {
        if (activeMark != null) {
            return activeMark.optString("text");
        }
        return PageText.textOf(selectedWords());
    }

    public void clearSelection() {
        selA = selB = selPage = -1;
        activeMark = null;
        hideBar();
        repaint();
    }

    public void copy() {
        final String t = selectedText();
        if (t.isEmpty()) {
            return;
        }
        final StringSelection s = new StringSelection(t);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(s, null);
        if (Toolkit.getDefaultToolkit().getSystemSelection() != null) {
            Toolkit.getDefaultToolkit().getSystemSelection().setContents(new StringSelection(t), null);
        }
        Ui.toast(this, S.t("copied"));
    }

    /** Opens the selection in Google Translate in the browser: only on this click does the text leave. */
    public void translate() {
        final String t = selectedText();
        if (t.isEmpty()) {
            return;
        }
        final String url = "https://translate.google.com/?sl=auto&tl=" + S.lang() + "&op=translate&text="
                + java.net.URLEncoder.encode(t.length() > 4500 ? t.substring(0, 4500) : t, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
        try {
            new ProcessBuilder("xdg-open", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (Exception e) {
            Ui.toast(this, String.valueOf(e.getMessage()));
        }
    }

    /** What "Dodaj do Trilium" sends: the selection, or the mark with its colour. */
    public DeskQuote.Selection forTrilium() {
        final DeskQuote.Selection s = new DeskQuote.Selection();
        s.path = doc.file.getAbsolutePath();
        s.textFormat = doc.reflowable;
        s.metaTitle = doc.meta("info:Title");
        s.metaAuthor = doc.meta("info:Author");
        List<PageText.Word> words;
        int page;
        if (activeMark != null) {
            s.text = activeMark.optString("text");
            s.color = activeMark.optString("color");
            page = pageOf(activeMark);
            if (!doc.reflowable) {
                s.rects = activeMark.optString("rects");
                s.page = page;
                s.percent = (page + 1f) / doc.pageCount();
                return s;
            }
            final PageText pt = text(page);
            final int[] w = pt == null ? null : pt.wordsIn(activeMark.optInt("from"), activeMark.optInt("to"));
            words = w == null ? new ArrayList<PageText.Word>() : pt.range(w[0], w[1]);
        } else {
            words = selectedWords();
            page = selPage;
            s.text = PageText.textOf(words);
        }
        s.page = page;
        s.percent = (page + 1f) / Math.max(1, doc.pageCount());
        if (words.isEmpty()) {
            return s;
        }
        if (!doc.reflowable) {
            s.rects = PageText.write(PageText.mergeLines(words));
            return s;
        }
        try {
            final PageText pt = text(page);
            final String stripped = PageText.stripped(PageText.textOf(words));
            final int start = anchorRange(words)[0];
            final String chapter = doc.chapterTextUpTo(page);
            int occurrence = 0;
            for (int i = chapter.indexOf(stripped); i >= 0 && i < start; i = chapter.indexOf(stripped, i + 1)) {
                occurrence++;
            }
            final String cfi = EpubPackage.of(doc.file).cfi(pt.chapter, stripped, occurrence);
            s.cfi = cfi == null ? "" : cfi;
            if (s.cfi.isEmpty()) {
                // the phone's text location: the page's text as getBookmarkText gives it, and the occurrence on it
                s.pt = doc.bookmarkText(page);
                final String pageStripped = PageText.stripped(PageText.textOf(pt.words));
                int occ = 0;
                final int startOnPage = start - pt.chapterStart;
                for (int i = pageStripped.indexOf(stripped); i >= 0 && i < startOnPage; i = pageStripped.indexOf(stripped, i + 1)) {
                    occ++;
                }
                s.occurrence = occ;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return s;
    }

    private void showBar() {
        bar.removeAll();
        final boolean mark = activeMark != null;
        bar.add(barButton(S.t("trilium_add"), () -> listener.addToTrilium(forTrilium())));
        bar.add(barButton(S.t("copy"), this::copy));
        bar.add(barButton(S.t("translate"), this::translate));
        for (String c : COLORS) {
            final JButton b = barButton("", () -> highlight(c));
            b.setIcon(Ui.swatch(Color.decode(c), 14));
            b.setToolTipText(S.t("highlight") + " " + c);
            b.getAccessibleContext().setAccessibleName(S.t("highlight") + " " + c);
            bar.add(b);
        }
        if (mark) {
            bar.add(barButton(S.t("delete"), () -> deleteMark(activeMark)));
        } else {
            bar.add(barButton(S.t("search"), () -> listener.searchFor(selectedText())));
        }
        bar.setSize(bar.getPreferredSize());
        final Rectangle sel = selectionBounds();
        if (sel == null) {
            bar.setVisible(false);
            return;
        }
        int x = Math.max(4, Math.min(sel.x, getWidth() - bar.getWidth() - 4));
        int y = sel.y - bar.getHeight() - 6;
        final JViewport vp = viewport();
        if (vp != null && y < vp.getViewPosition().y) {
            y = sel.y + sel.height + 6;
        }
        bar.setLocation(x, y);
        bar.setVisible(true);
        bar.revalidate();
        repaint();
    }

    private JButton barButton(final String text, final Runnable r) {
        final JButton b = new JButton(text);
        b.setFocusable(false);
        b.setMargin(new java.awt.Insets(2, 6, 2, 6));
        b.addActionListener(e -> r.run());
        return b;
    }

    private void hideBar() {
        bar.setVisible(false);
    }

    private Rectangle selectionBounds() {
        Rectangle out = null;
        final List<Rectangle2D.Float> rects;
        final int page;
        if (activeMark != null) {
            page = pageOf(activeMark);
            rects = page < 0 ? new ArrayList<Rectangle2D.Float>() : markRects(activeMark, page, true);
        } else {
            page = selPage;
            rects = PageText.mergeLines(selectedWords());
        }
        for (Rectangle2D.Float r : rects) {
            out = out == null ? toView(page, r) : out.union(toView(page, r));
        }
        return out;
    }

    // ---- search hits ----

    public void setHits(final List<BookDoc.Hit> hits) {
        this.hits = hits;
        hitIndex = hits.isEmpty() ? -1 : 0;
        repaint();
    }

    public List<BookDoc.Hit> hits() {
        return hits;
    }

    public void showHit(final int i) {
        if (i < 0 || i >= hits.size()) {
            return;
        }
        hitIndex = i;
        final BookDoc.Hit h = hits.get(i);
        final Rectangle r = toView(h.page, h.rects.get(0));
        final JViewport vp = viewport();
        if (vp != null && (r.y < vp.getViewPosition().y || r.y > vp.getViewPosition().y + vp.getExtentSize().height - 40)) {
            scrollToY(r.y - vp.getExtentSize().height / 3);
        }
        repaint();
    }

    public int hitIndex() {
        return hitIndex;
    }

    // ---- mouse and keys ----

    /** Where a point of this component is on a page: {page, x, y} with x, y normalized; null off pages. */
    private float[] onPage(final Point p, final int forcePage) {
        for (int i = 0; i < pageY.length; i++) {
            if (forcePage >= 0 ? i == forcePage : p.y >= pageY[i] && p.y <= pageY[i] + pageH[i] && p.x >= pageX[i] && p.x <= pageX[i] + pageW[i]) {
                return new float[]{i, (p.x - pageX[i]) / (float) pageW[i], (p.y - pageY[i]) / (float) pageH[i]};
            }
        }
        return null;
    }

    private final class Mouse extends MouseAdapter {
        private int anchorWord = -1;

        @Override public void mousePressed(final MouseEvent e) {
            requestFocusInWindow();
            if (!isLaidOut()) {
                return;
            }
            if (SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger()) {
                popup(e);
                return;
            }
            if (!SwingUtilities.isLeftMouseButton(e)) {
                return;
            }
            final float[] at = onPage(e.getPoint(), -1);
            dragging = false;
            if (at == null) {
                clearSelection();
                return;
            }
            final int page = (int) at[0];
            final PageText pt = text(page);
            if (pt == null) {
                return;
            }
            if (e.getClickCount() == 1) {
                final JSONObject m = markAt(page, e.getPoint());
                if (m != null && !e.isShiftDown()) {
                    selA = selB = selPage = -1;
                    activeMark = m;
                    anchorWord = -1;
                    showBar();
                    repaint();
                    return;
                }
            }
            activeMark = null;
            final int w = pt.wordAt(at[1], at[2]);
            if (w < 0 || !pt.onWord(at[1], at[2]) && e.getClickCount() == 1 && !e.isShiftDown()) {
                clearSelection();
                anchorWord = w;
                selPage = page;
                return;
            }
            if (e.getClickCount() >= 3) {
                final int[] b = pt.blockOf(w);
                select(page, b[0], b[1]);
            } else if (e.getClickCount() == 2) {
                select(page, w, w);
            } else if (e.isShiftDown() && selPage == page && selA >= 0) {
                select(page, selA, w);
            } else {
                anchorWord = w;
                select(page, w, w);
                hideBar();
            }
        }

        @Override public void mouseDragged(final MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e) || selPage < 0 || anchorWord < 0) {
                return;
            }
            final float[] at = onPage(e.getPoint(), selPage);
            final PageText pt = text(selPage);
            if (at == null || pt == null) {
                return;
            }
            dragging = true;
            final int w = pt.wordAt(Math.max(0, Math.min(1, at[1])), Math.max(0, Math.min(1, at[2])));
            if (w >= 0) {
                select(selPage, anchorWord, w);
                hideBar();
            }
            scrollRectToVisible(new Rectangle(e.getX(), e.getY(), 1, 1));
        }

        @Override public void mouseReleased(final MouseEvent e) {
            if (e.isPopupTrigger()) {
                popup(e);
                return;
            }
            if (SwingUtilities.isLeftMouseButton(e) && selA >= 0) {
                showBar();
            }
            dragging = false;
        }

        @Override public void mouseMoved(final MouseEvent e) {
            final float[] at = onPage(e.getPoint(), -1);
            final PageText pt = at == null ? null : cachedText((int) at[0]);
            setCursor(pt != null && pt.onWord(at[1], at[2]) ? Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR) : Cursor.getDefaultCursor());
        }

        @Override public void mouseWheelMoved(final MouseWheelEvent e) {
            if (e.isControlDown()) {
                zoomBy(e.getWheelRotation() < 0 ? 1 : -1);
                e.consume();
            } else if (getParent() != null) {
                getParent().dispatchEvent(SwingUtilities.convertMouseEvent(ReaderView.this, e, getParent().getParent()));
            }
        }
    }

    private void select(final int page, final int a, final int b) {
        selPage = page;
        selA = Math.min(a, b);
        selB = Math.max(a, b);
        repaint();
    }

    private void popup(final MouseEvent e) {
        final JPopupMenu menu = new JPopupMenu();
        if (!hasSelection()) {
            final float[] at = onPage(e.getPoint(), -1);
            if (at != null) {
                final JSONObject m = markAt((int) at[0], e.getPoint());
                if (m != null) {
                    activeMark = m;
                    repaint();
                }
            }
        }
        if (hasSelection()) {
            menu.add(item(S.t("trilium_add"), "ctrl T", () -> listener.addToTrilium(forTrilium())));
            menu.add(item(S.t("copy"), "ctrl C", this::copy));
            menu.add(item(S.t("translate"), "ctrl shift T", this::translate));
            final JMenu colors = new JMenu(S.t("highlight"));
            for (String c : COLORS) {
                final JMenuItem i = item(meaningLabel(c), null, () -> highlight(c));
                i.setIcon(Ui.swatch(Color.decode(c), 14));
                colors.add(i);
            }
            menu.add(colors);
            if (activeMark != null) {
                menu.add(item(S.t("delete"), "DELETE", () -> deleteMark(activeMark)));
            } else {
                menu.add(item(S.t("search"), null, () -> listener.searchFor(selectedText())));
            }
            menu.addSeparator();
        }
        menu.add(item(isBookmarked(currentPage()) ? S.t("bookmark_remove") : S.t("bookmark_add"), "ctrl D", this::toggleBookmark));
        menu.show(this, e.getX(), e.getY());
    }

    private static String meaningLabel(final String c) {
        final String m = DeskConfig.load().meaningOf(c);
        return m.isEmpty() ? c : m;
    }

    private static JMenuItem item(final String text, final String key, final Runnable r) {
        final JMenuItem i = new JMenuItem(text);
        if (key != null) {
            i.setAccelerator(KeyStroke.getKeyStroke(key));
        }
        i.addActionListener(e -> r.run());
        return i;
    }

    private void keys() {
        bind("ctrl C", this::copy);
        bind("ctrl INSERT", this::copy);
        bind("ctrl shift T", this::translate);
        bind("ctrl T", () -> {
            if (hasSelection()) {
                listener.addToTrilium(forTrilium());
            }
        });
        bind("DELETE", () -> {
            if (activeMark != null) {
                deleteMark(activeMark);
            }
        });
        bind("ctrl A", () -> {
            final PageText pt = text(currentPage());
            if (pt != null && !pt.words.isEmpty()) {
                select(currentPage(), 0, pt.words.size() - 1);
                showBar();
            }
        });
        final int line = 48;
        bind("DOWN", () -> scrollBy(line));
        bind("UP", () -> scrollBy(-line));
        bind("PAGE_DOWN", () -> scrollBy(page()));
        bind("SPACE", () -> scrollBy(page()));
        bind("PAGE_UP", () -> scrollBy(-page()));
        bind("shift SPACE", () -> scrollBy(-page()));
        bind("HOME", () -> goToPage(0));
        bind("ctrl HOME", () -> goToPage(0));
        bind("END", () -> goToPage(pageY.length - 1));
        bind("ctrl END", () -> goToPage(pageY.length - 1));
        bind("RIGHT", () -> goToPage(currentPage() + 1));
        bind("LEFT", () -> goToPage(currentPage() - 1));
    }

    private int page() {
        return viewport() == null ? 400 : viewport().getExtentSize().height - 48;
    }

    private void bind(final String key, final Runnable r) {
        getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, Ui.action(r));
    }

    /** Esc: the selection goes first; true when there was one. */
    public boolean escape() {
        if (hasSelection()) {
            clearSelection();
            return true;
        }
        return false;
    }

    public void dispose() {
        relayoutTimer.stop();
        loader.shutdownNow();
    }

}
