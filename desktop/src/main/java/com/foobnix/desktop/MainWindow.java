package com.foobnix.desktop;

import com.foobnix.drive.webdav.DeskWebDav;
import com.foobnix.trilium.DeskQuote;
import com.foobnix.trilium.DeskQuoteDialog;
import com.foobnix.trilium.DeskSettingsDialog;
import com.foobnix.trilium.DeskWorker;

import org.json.JSONArray;
import org.json.JSONObject;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.TransferHandler;

/** The window: the library, and the book being read with its contents, marks and search. */
public final class MainWindow extends JFrame implements ReaderView.Listener {

    private final JSONObject settings = Library.settings();
    private final CardLayout cards = new CardLayout();
    private final JPanel center = new JPanel(cards);
    private final LibraryPanel library = new LibraryPanel(this);
    private final JPanel readerPanel = new JPanel(new BorderLayout());
    private final JScrollPane scroll = new JScrollPane();
    private final JTabbedPane side = new JTabbedPane();
    private final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
    private final DefaultListModel<BookDoc.TocItem> tocModel = new DefaultListModel<BookDoc.TocItem>();
    private final JList<BookDoc.TocItem> toc = new JList<BookDoc.TocItem>(tocModel);
    private final DefaultListModel<JSONObject> bookmarkModel = new DefaultListModel<JSONObject>();
    private final JList<JSONObject> bookmarks = new JList<JSONObject>(bookmarkModel);
    private final DefaultListModel<JSONObject> markModel = new DefaultListModel<JSONObject>();
    private final JList<JSONObject> marks = new JList<JSONObject>(markModel);
    private final DefaultListModel<String> hitModel = new DefaultListModel<String>();
    private final JList<String> hitList = new JList<String>(hitModel);
    private final JPanel searchBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
    private final JTextField searchField = new JTextField(28);
    private final JLabel searchCount = new JLabel();
    private final JLabel status = new JLabel(" ");
    private final JLabel trilium = new JLabel(" ");
    private final JLabel syncStatus = new JLabel(" ");
    private final Timer savePosition;
    private final AtomicInteger searchRun = new AtomicInteger();
    private ReaderView view;
    private List<BookDoc.TocItem> outline = new ArrayList<BookDoc.TocItem>();
    private String lastSearch = "";
    private int searchedGeneration = -1;

    public MainWindow() {
        super("Librera Desktop Dev");
        try {
            setIconImage(ImageIO.read(MainWindow.class.getResource("/desktop/icon.png")));
        } catch (Exception ignored) {
        }
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                quit();
            }
        });
        savePosition = new Timer(700, e -> savePosition());
        savePosition.setRepeats(false);

        setJMenuBar(menus());
        final JToolBar tools = toolbar();

        // the reader: side panel | pages, the search bar over them
        toc.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                final BookDoc.TocItem t = (BookDoc.TocItem) v;
                final JLabel c = (JLabel) super.getListCellRendererComponent(l, t.title, i, s, f);
                c.setBorder(BorderFactory.createEmptyBorder(3, 6 + 14 * t.level, 3, 6));
                return c;
            }
        });
        bookmarks.setCellRenderer(textRenderer(b -> "<b>" + Ui.html(S.t("page_n", (view == null ? 0 : view.bookmarkPage(b)) + 1)) + "</b> " + Ui.html(b.optString("text"))));
        marks.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                final JSONObject m = (JSONObject) v;
                final String t = m.optString("text");
                final JLabel c = (JLabel) super.getListCellRendererComponent(l, "<html><div style='width:220px'>"
                        + Ui.html(t.length() > 160 ? t.substring(0, 160) + "…" : t) + "</div></html>", i, s, f);
                c.setIcon(Ui.swatch(Color.decode(m.optString("color", "#FFEB3B")), 12));
                c.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
                return c;
            }
        });
        hitList.setPrototypeCellValue(S.t("page_n", 99999));
        for (JList<?> l : new JList<?>[]{toc, bookmarks, marks, hitList}) {
            l.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            l.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        openListItem(l);
                    } else if (SwingUtilities.isRightMouseButton(e)) {
                        listMenu(l, e);
                    }
                }
            });
            l.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "open");
            l.getActionMap().put("open", Ui.action(() -> openListItem(l)));
            l.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "delete");
            l.getActionMap().put("delete", Ui.action(() -> deleteListItem(l)));
        }
        side.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        side.addTab(S.t("toc"), new JScrollPane(toc));
        side.addTab(S.t("bookmarks"), new JScrollPane(bookmarks));
        side.addTab(S.t("highlights"), new JScrollPane(marks));
        side.addTab(S.t("search"), new JScrollPane(hitList));
        side.setMinimumSize(new Dimension(160, 100));
        split.setLeftComponent(side);
        split.setRightComponent(scroll);
        split.setDividerLocation(settings.optInt("side", 280));
        split.setOneTouchExpandable(true);
        scroll.getVerticalScrollBar().setUnitIncrement(40);
        scroll.getHorizontalScrollBar().setUnitIncrement(40);
        scroll.setBorder(null);
        scroll.getViewport().addChangeListener(e -> {
            if (view != null) {
                showStatus();
                savePosition.restart();
            }
        });
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                if (view != null) {
                    view.viewportChanged();
                }
            }
        });
        searchBuild();
        readerPanel.add(searchBar, BorderLayout.NORTH);
        readerPanel.add(split, BorderLayout.CENTER);

        center.add(library, "library");
        center.add(readerPanel, "reader");

        final JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
        statusBar.add(status, BorderLayout.WEST);
        final JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 0));
        right.setOpaque(false);
        right.add(syncStatus);
        right.add(trilium);
        statusBar.add(right, BorderLayout.EAST);
        syncStatus.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        syncStatus.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                SyncDialog.show(MainWindow.this);
                showSync();
            }
        });
        DeskWebDav.listen(changed -> SwingUtilities.invokeLater(() -> {
            showSync();
            if (changed && view != null) {
                view.reloadMarks(); // the other devices' marks and bookmarks, just arrived
            }
            if (changed) {
                library.rescan();
            }
        }));
        showSync();
        trilium.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        trilium.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                DeskSettingsDialog.show(MainWindow.this);
                showTrilium();
            }
        });

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(tools, BorderLayout.NORTH);
        getContentPane().add(center, BorderLayout.CENTER);
        getContentPane().add(statusBar, BorderLayout.SOUTH);

        globalKeys();
        dropFiles();
        DeskWorker.listen(message -> SwingUtilities.invokeLater(() -> {
            showTrilium();
            if (!message.isEmpty()) {
                Ui.toast(this, message);
            }
        }));
        showTrilium();

        final JSONObject b = settings.optJSONObject("bounds");
        if (b != null) {
            setBounds(new Rectangle(b.optInt("x"), b.optInt("y"), b.optInt("w", 1200), b.optInt("h", 850)));
        } else {
            // the first start: most of the screen it opens on
            final Rectangle screen = getGraphicsConfiguration().getBounds();
            setSize(Math.max(900, screen.width * 4 / 5), Math.max(650, screen.height * 17 / 20));
            setLocationRelativeTo(null);
        }
        cards.show(center, "library");
    }

    // ---- menus and keys ----

    private JMenuBar menus() {
        final JMenuBar bar = new JMenuBar();
        final JMenu file = new JMenu(S.t("menu_file"));
        file.setMnemonic('P');
        file.add(item(S.t("open_file"), "ctrl O", this::chooseFile));
        file.add(item(S.t("add_folder"), null, library::addFolder));
        file.add(item(S.t("library"), "ctrl L", this::showLibrary));
        file.addSeparator();
        file.add(item(S.t("quit"), "ctrl Q", this::quit));
        bar.add(file);

        final JMenu book = new JMenu(S.t("menu_book"));
        book.setMnemonic('K');
        book.add(item(S.t("search"), "ctrl F", this::openSearch));
        book.add(item(S.t("bookmark_add") + " / " + S.t("bookmark_remove"), "ctrl D", () -> {
            if (view != null) {
                view.toggleBookmark();
            }
        }));
        book.add(item(S.t("copy"), null, () -> {
            if (view != null) {
                view.copy();
            }
        }));
        book.add(item(S.t("trilium_add"), null, () -> {
            if (view != null && view.hasSelection()) {
                addToTrilium(view.forTrilium());
            } else {
                Ui.toast(this, S.t("trilium_no_selection"));
            }
        }));
        bar.add(book);

        final JMenu look = new JMenu(S.t("menu_view"));
        look.setMnemonic('W');
        look.add(item(S.t("zoom_in"), "ctrl EQUALS", () -> zoom(1)));
        look.add(item(S.t("zoom_out"), "ctrl MINUS", () -> zoom(-1)));
        look.add(item(S.t("zoom_reset"), "ctrl 0", () -> {
            if (view != null) {
                view.resetZoom();
            }
        }));
        look.add(item(S.t("side_panel"), "F9", () -> {
            side.setVisible(!side.isVisible());
            split.setDividerLocation(side.isVisible() ? settings.optInt("side", 280) : 0);
        }));
        look.add(item(S.t("fullscreen"), "F11", () -> {
            setExtendedState(getExtendedState() == MAXIMIZED_BOTH ? NORMAL : MAXIMIZED_BOTH);
        }));
        look.addSeparator();
        final String theme = settings.optString("theme", "system");
        final javax.swing.ButtonGroup g = new javax.swing.ButtonGroup();
        for (String t : new String[]{"system", "light", "dark"}) {
            final JRadioButtonMenuItem r = new JRadioButtonMenuItem(S.t("theme_" + t), t.equals(theme));
            r.addActionListener(e -> setTheme(t));
            g.add(r);
            look.add(r);
        }
        final JCheckBoxMenuItem night = new JCheckBoxMenuItem(S.t("night_pages"), nightPages());
        night.setAccelerator(KeyStroke.getKeyStroke("ctrl N"));
        night.addActionListener(e -> {
            settings.put("night", night.isSelected());
            Library.saveSettings(settings);
            if (view != null) {
                view.setNight(night.isSelected());
            }
        });
        look.add(night);
        look.addSeparator();
        final JMenu lang = new JMenu(S.t("language"));
        final javax.swing.ButtonGroup lg = new javax.swing.ButtonGroup();
        for (String l : new String[]{"pl", "en", "system"}) {
            final JRadioButtonMenuItem r = new JRadioButtonMenuItem(S.t("lang_" + l), l.equals(settings.optString("lang", "pl")));
            r.addActionListener(e -> {
                settings.put("lang", l);
                Library.saveSettings(settings);
                Ui.toast(this, S.t("after_restart"));
            });
            lg.add(r);
            lang.add(r);
        }
        look.add(lang);
        bar.add(look);

        final JMenu sync = new JMenu(S.t("sync"));
        sync.add(item(S.t("sync_account") + "…", null, () -> {
            SyncDialog.show(this);
            showSync();
        }));
        sync.add(item(S.t("sync_now"), "F5", () -> {
            if (DeskWebDav.isConfigured()) {
                savePosition();
                DeskWebDav.syncNow();
            } else {
                SyncDialog.show(this);
            }
        }));
        bar.add(sync);

        final JMenu tri = new JMenu("TriliumNext");
        tri.add(item(S.t("trilium_settings") + "…", null, () -> {
            DeskSettingsDialog.show(this);
            showTrilium();
        }));
        tri.add(item(S.t("trilium_retry"), null, DeskWorker::retry));
        bar.add(tri);

        final JMenu help = new JMenu(S.t("menu_help"));
        help.add(item(S.t("shortcuts"), "F1", () -> JOptionPane.showMessageDialog(this,
                Ui.wrapped(S.t("shortcuts_text"), 420), S.t("shortcuts"), JOptionPane.INFORMATION_MESSAGE)));
        help.add(item(S.t("about"), null, () -> JOptionPane.showMessageDialog(this,
                Ui.wrapped(S.t("about_text", Xdg.config().getPath(), Xdg.data().getPath()), 460), S.t("about"),
                JOptionPane.INFORMATION_MESSAGE)));
        bar.add(help);
        return bar;
    }

    private JToolBar toolbar() {
        final JToolBar t = new JToolBar();
        t.setFloatable(false);
        t.add(tool(S.t("library"), this::showLibrary));
        t.add(tool(S.t("open_file"), this::chooseFile));
        t.addSeparator();
        t.add(tool(S.t("toc"), () -> showSide(0)));
        t.add(tool(S.t("search"), this::openSearch));
        t.add(tool(S.t("bookmarks"), () -> showSide(1)));
        t.add(tool(S.t("highlights"), () -> showSide(2)));
        t.addSeparator();
        t.add(tool("A−", () -> zoom(-1)));
        t.add(tool("A+", () -> zoom(1)));
        t.addSeparator();
        t.add(tool(S.t("trilium_add"), () -> {
            if (view != null && view.hasSelection()) {
                addToTrilium(view.forTrilium());
            } else {
                Ui.toast(this, S.t("trilium_no_selection"));
            }
        }));
        return t;
    }

    private static JButton tool(final String text, final Runnable r) {
        final JButton b = new JButton(text);
        b.setFocusable(false);
        b.addActionListener(e -> r.run());
        return b;
    }

    private static JMenuItem item(final String text, final String key, final Runnable r) {
        final JMenuItem i = new JMenuItem(text);
        if (key != null) {
            i.setAccelerator(KeyStroke.getKeyStroke(key));
        }
        i.addActionListener(e -> r.run());
        return i;
    }

    private void globalKeys() {
        final JComponent root = getRootPane();
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "esc");
        root.getActionMap().put("esc", Ui.action(this::escape));
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl PLUS"), "zoomIn");
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl ADD"), "zoomIn");
        root.getActionMap().put("zoomIn", Ui.action(() -> zoom(1)));
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl SUBTRACT"), "zoomOut");
        root.getActionMap().put("zoomOut", Ui.action(() -> zoom(-1)));
        // the window's, not the page's: they work wherever the focus went after a dialog
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl T"), "trilium");
        root.getActionMap().put("trilium", Ui.action(() -> {
            if (view != null && view.hasSelection()) {
                addToTrilium(view.forTrilium());
            }
        }));
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl shift T"), "translate");
        root.getActionMap().put("translate", Ui.action(() -> {
            if (view != null) {
                view.translate();
            }
        }));
    }

    private void escape() {
        if (view != null && view.escape()) {
            return;
        }
        if (searchBar.isVisible()) {
            closeSearch();
        }
    }

    private void zoom(final int steps) {
        if (view != null) {
            view.zoomBy(steps);
        }
    }

    private void showSide(final int tab) {
        if (view == null) {
            return;
        }
        if (!side.isVisible()) {
            side.setVisible(true);
            split.setDividerLocation(settings.optInt("side", 280));
        }
        side.setSelectedIndex(tab);
    }

    // ---- theme ----

    boolean nightPages() {
        return settings.has("night") ? settings.optBoolean("night") : Main.isDark(settings.optString("theme", "system"));
    }

    private void setTheme(final String t) {
        settings.put("theme", t);
        Library.saveSettings(settings);
        Main.applyTheme(t);
        SwingUtilities.updateComponentTreeUI(this);
        if (view != null) {
            view.setNight(nightPages());
        }
    }

    // ---- opening ----

    private void chooseFile() {
        final File f = Main.pickFile(this);
        if (f != null) {
            open(f);
        }
    }

    public void open(final File file) {
        if (file == null) {
            return;
        }
        if (!file.isFile()) {
            Ui.toast(this, S.t("not_found", file.getPath()));
            return;
        }
        if (view != null && view.doc.file.equals(file.getAbsoluteFile())) {
            cards.show(center, "reader");
            return;
        }
        status.setText(S.t("opening", file.getName()));
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new Thread(() -> {
            try {
                final BookDoc doc = BookDoc.open(file.getAbsoluteFile());
                SwingUtilities.invokeLater(() -> {
                    setCursor(Cursor.getDefaultCursor());
                    show(doc);
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> {
                    setCursor(Cursor.getDefaultCursor());
                    status.setText(" ");
                    JOptionPane.showMessageDialog(this, S.t("cannot_open", file.getName(), String.valueOf(e.getMessage())));
                });
            }
        }, "open").start();
    }

    private void show(final BookDoc doc) {
        closeBook();
        final JSONObject state = Library.state(doc.file);
        view = new ReaderView(doc, state, nightPages(), this);
        // read further on another device since it was closed here: open there, as the phone does
        final JSONObject newest = LibreraFolder.get().newestProgress(doc.file);
        final JSONObject pos = state.optJSONObject("pos");
        if (newest != null && !newest.optBoolean("_own") && newest.optLong("t") > (pos == null ? 0 : pos.optLong("time"))) {
            view.startAt(newest);
            Ui.toast(this, S.t("sync_position_from", newest.optString("_device").replaceFirst("^device\\.", "")));
        }
        scroll.setViewportView(view);
        cards.show(center, "reader");
        setTitle(titleOf(doc) + " — Librera Desktop Dev");
        closeSearch();
        hitModel.clear();
        tocModel.clear();
        outline = new ArrayList<BookDoc.TocItem>();
        marksChanged();
        SwingUtilities.invokeLater(() -> {
            view.viewportChanged();
            view.requestFocusInWindow();
        });
        Library.touch(doc.file, titleOf(doc), doc.meta("info:Author"), (float) state.optJSONObject("pos", new JSONObject()).optDouble("percent", 0));
        library.refresh();
    }

    static String titleOf(final BookDoc doc) {
        final String t = doc.meta("info:Title");
        return t.isEmpty() ? doc.file.getName() : t;
    }

    private void closeBook() {
        if (view == null) {
            return;
        }
        savePosition();
        view.dispose();
        view.doc.close();
        view = null;
        scroll.setViewportView(null);
    }

    private void showLibrary() {
        if (view != null) {
            savePosition();
        }
        library.refresh();
        cards.show(center, "library");
        setTitle("Librera Desktop Dev");
    }

    private void savePosition() {
        if (view == null || !view.isLaidOut()) {
            return;
        }
        final JSONObject pos = view.position();
        final JSONObject old = view.state.optJSONObject("pos");
        final boolean moved = old == null || old.optInt("page") != pos.optInt("page")
                || Math.abs(old.optDouble("frac") - pos.optDouble("frac")) > 0.001;
        pos.put("time", moved || old == null ? System.currentTimeMillis() : old.optLong("time"));
        view.state.put("pos", pos);
        Library.saveState(view.doc.file, view.state);
        if (moved) {
            view.writeProgress(); // the other devices' "where was I"
        }
        Library.touch(view.doc.file, titleOf(view.doc), view.doc.meta("info:Author"), view.percent());
    }

    private void quit() {
        savePosition();
        final JSONObject b = new JSONObject();
        b.put("x", getX());
        b.put("y", getY());
        b.put("w", getWidth());
        b.put("h", getHeight());
        settings.put("bounds", b);
        if (side.isVisible() && split.getDividerLocation() > 50) {
            settings.put("side", split.getDividerLocation());
        }
        Library.saveSettings(settings);
        dispose();
        // what was read here reaches the phone even when the window is closed right away
        DeskWebDav.syncBeforeQuit(20);
        System.exit(0);
    }

    // ---- ReaderView.Listener ----

    @Override public void positionChanged() {
        showStatus();
        if (view == null || !view.isLaidOut()) {
            return;
        }
        // the contents' pages change with an EPUB's layout: read them again
        if (outline.isEmpty() || view.doc.reflowable && searchedGeneration != view.doc.generation()) {
            loadOutline();
        }
        if (!lastSearch.isEmpty() && view.doc.reflowable && searchedGeneration != view.doc.generation()) {
            runSearch(lastSearch);
        }
        searchedGeneration = view.doc.generation();
        bookmarks.repaint();
    }

    private void loadOutline() {
        final ReaderView v = view;
        new Thread(() -> {
            try {
                final List<BookDoc.TocItem> items = v.doc.outline();
                SwingUtilities.invokeLater(() -> {
                    if (v != view) {
                        return;
                    }
                    outline = items;
                    tocModel.clear();
                    for (BookDoc.TocItem t : items) {
                        tocModel.addElement(t);
                    }
                    if (items.isEmpty()) {
                        side.setTitleAt(0, S.t("toc") + " (0)");
                    } else {
                        side.setTitleAt(0, S.t("toc"));
                    }
                });
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, "outline").start();
    }

    @Override public void marksChanged() {
        bookmarkModel.clear();
        markModel.clear();
        if (view == null) {
            return;
        }
        for (JSONObject b : view.bookmarks()) {
            bookmarkModel.addElement(b);
        }
        for (JSONObject m : view.marks()) {
            markModel.addElement(m);
        }
    }

    @Override public void addToTrilium(final DeskQuote.Selection s) {
        final List<DeskQuote.Toc> tocs = new ArrayList<DeskQuote.Toc>();
        for (BookDoc.TocItem t : outline) {
            tocs.add(new DeskQuote.Toc(t.page, t.title));
        }
        DeskQuoteDialog.show(this, s, tocs, saved -> {
            showTrilium();
            if (view != null) {
                view.requestFocusInWindow();
            }
        });
    }

    @Override public void searchFor(final String text) {
        openSearch();
        searchField.setText(text);
        runSearch(text);
    }

    // ---- lists ----

    private void openListItem(final JList<?> l) {
        final int i = l.getSelectedIndex();
        if (view == null || i < 0) {
            return;
        }
        if (l == toc) {
            final BookDoc.TocItem t = tocModel.get(i);
            if (t.page > 0) {
                view.goToPage(t.page - 1);
            }
        } else if (l == bookmarks) {
            view.goToBookmark(bookmarkModel.get(i));
        } else if (l == marks) {
            view.showMark(markModel.get(i));
        } else if (l == hitList) {
            view.showHit(i);
            searchCount.setText((i + 1) + " / " + view.hits().size());
        }
        view.requestFocusInWindow();
    }

    private void deleteListItem(final JList<?> l) {
        final int i = l.getSelectedIndex();
        if (view == null || i < 0) {
            return;
        }
        if (l == bookmarks) {
            view.deleteBookmark(bookmarkModel.get(i));
        } else if (l == marks) {
            view.deleteMark(markModel.get(i));
        }
    }

    private void listMenu(final JList<?> l, final MouseEvent e) {
        final int i = l.locationToIndex(e.getPoint());
        if (i < 0 || view == null) {
            return;
        }
        l.setSelectedIndex(i);
        final JPopupMenu menu = new JPopupMenu();
        menu.add(item(S.t("go_to"), "ENTER", () -> openListItem(l)));
        if (l == marks) {
            menu.add(item(S.t("trilium_add"), null, () -> {
                view.showMark(markModel.get(i));
                addToTrilium(view.forTrilium());
            }));
            menu.add(item(S.t("copy"), null, () -> {
                view.showMark(markModel.get(i));
                view.copy();
            }));
        }
        if (l == marks || l == bookmarks) {
            menu.add(item(S.t("delete"), "DELETE", () -> deleteListItem(l)));
        }
        menu.show(l, e.getX(), e.getY());
    }

    private static DefaultListCellRenderer textRenderer(final java.util.function.Function<JSONObject, String> f) {
        return new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean fo) {
                final JLabel c = (JLabel) super.getListCellRendererComponent(l, "<html><div style='width:220px'>" + f.apply((JSONObject) v)
                        + "</div></html>", i, s, fo);
                c.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
                return c;
            }
        };
    }

    // ---- search ----

    private void searchBuild() {
        searchBar.setVisible(false);
        searchBar.add(new JLabel(S.t("search") + ":"));
        searchBar.add(searchField);
        final JButton prev = tool("▲", () -> step(-1));
        final JButton next = tool("▼", () -> step(1));
        prev.setToolTipText(S.t("search_prev"));
        next.setToolTipText(S.t("search_next"));
        searchBar.add(prev);
        searchBar.add(next);
        searchBar.add(searchCount);
        searchBar.add(tool("✕", this::closeSearch));
        searchField.addActionListener(e -> {
            final String q = searchField.getText().trim();
            if (!q.equals(lastSearch) || view == null || view.hits().isEmpty()) {
                runSearch(q);
            } else {
                step(1);
            }
        });
        searchField.getInputMap().put(KeyStroke.getKeyStroke("shift ENTER"), "prev");
        searchField.getActionMap().put("prev", Ui.action(() -> step(-1)));
    }

    private void openSearch() {
        if (view == null) {
            return;
        }
        searchBar.setVisible(true);
        readerPanel.revalidate();
        searchField.requestFocusInWindow();
        searchField.selectAll();
    }

    private void closeSearch() {
        searchBar.setVisible(false);
        lastSearch = "";
        if (view != null) {
            view.setHits(new ArrayList<BookDoc.Hit>());
            view.requestFocusInWindow();
        }
        hitModel.clear();
        searchCount.setText("");
        readerPanel.revalidate();
    }

    private void runSearch(final String q) {
        if (view == null || q.isEmpty()) {
            return;
        }
        lastSearch = q;
        final ReaderView v = view;
        final int run = searchRun.incrementAndGet();
        searchCount.setText(S.t("searching"));
        new Thread(() -> {
            try {
                final List<BookDoc.Hit> found = v.doc.search(q, () -> run != searchRun.get());
                SwingUtilities.invokeLater(() -> {
                    if (v != view || run != searchRun.get()) {
                        return;
                    }
                    v.setHits(found);
                    final List<String> rows = new ArrayList<String>();
                    for (BookDoc.Hit h : found) {
                        rows.add(S.t("page_n", h.page + 1));
                    }
                    hitModel.clear();
                    hitModel.addAll(rows);
                    searchCount.setText(found.isEmpty() ? S.t("trilium_nothing_found") : "1 / " + found.size());
                    if (!found.isEmpty()) {
                        v.showHit(0);
                        side.setSelectedIndex(3);
                    }
                });
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, "search").start();
    }

    private void step(final int d) {
        if (view == null || view.hits().isEmpty()) {
            return;
        }
        final int n = view.hits().size();
        final int i = ((view.hitIndex() + d) % n + n) % n;
        view.showHit(i);
        hitList.setSelectedIndex(i);
        searchCount.setText((i + 1) + " / " + n);
    }

    // ---- status ----

    private void showStatus() {
        if (view == null || !view.isLaidOut()) {
            status.setText(" ");
            return;
        }
        final int page = view.currentPage() + 1, pages = view.doc.pageCount();
        final String size = view.doc.reflowable ? " · " + S.t("font_size", Math.round(view.em())) : " · " + Math.round(view.zoom() * 100) + "%";
        status.setText(S.t("page_of", page, pages) + " · " + Math.round(view.percent() * 100) + "%" + size);
    }

    private void showSync() {
        final String s = DeskWebDav.status();
        syncStatus.setText(DeskWebDav.isConfigured() ? S.t("sync") + ": " + (s.isEmpty() ? "…" : s) : "");
    }

    private void showTrilium() {
        final String s = DeskWorker.status();
        trilium.setText(s.isEmpty() ? "TriliumNext: " + S.t("trilium_queue_empty") : "TriliumNext: " + s.split("\n")[0]);
        trilium.setToolTipText(s.isEmpty() ? null : "<html>" + Ui.html(s).replace("\n", "<br>") + "</html>");
    }

    // ---- files dropped on the window ----

    private void dropFiles() {
        setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) {
                return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor) || s.isDataFlavorSupported(DataFlavor.stringFlavor);
            }

            @Override @SuppressWarnings("unchecked") public boolean importData(TransferSupport s) {
                try {
                    List<File> files = new ArrayList<File>();
                    if (s.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        files = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    } else {
                        for (String line : ((String) s.getTransferable().getTransferData(DataFlavor.stringFlavor)).split("\r?\n")) {
                            if (line.startsWith("file:")) {
                                files.add(new File(new URI(line.trim())));
                            }
                        }
                    }
                    for (File f : files) {
                        if (f.isDirectory()) {
                            library.addFolder(f);
                        } else if (f.isFile()) {
                            open(f);
                            return true;
                        }
                    }
                    return !files.isEmpty();
                } catch (Exception e) {
                    e.printStackTrace();
                    return false;
                }
            }
        });
    }

    public ReaderView view() {
        return view;
    }
}
