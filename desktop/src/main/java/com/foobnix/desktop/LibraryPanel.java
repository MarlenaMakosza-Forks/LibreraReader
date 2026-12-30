package com.foobnix.desktop;

import org.json.JSONObject;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** The library: recently read, every book in the reader's folders, and the folders themselves. */
final class LibraryPanel extends JPanel {

    private final MainWindow window;
    private final JTextField filter = new JTextField(24);
    private final DefaultListModel<JSONObject> recentModel = new DefaultListModel<JSONObject>();
    private final JList<JSONObject> recent = new JList<JSONObject>(recentModel);
    private final DefaultListModel<JSONObject> allModel = new DefaultListModel<JSONObject>();
    private final JList<JSONObject> all = new JList<JSONObject>(allModel);
    private final DefaultListModel<String> folderModel = new DefaultListModel<String>();
    private final JList<String> folders = new JList<String>(folderModel);
    private final JTabbedPane tabs = new JTabbedPane();
    private List<File> scanned = new ArrayList<File>();

    LibraryPanel(final MainWindow window) {
        super(new BorderLayout());
        this.window = window;
        final JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        top.add(new JLabel(S.t("filter") + ":"));
        filter.putClientProperty("JTextField.placeholderText", S.t("filter_hint"));
        top.add(filter);
        top.add(button(S.t("open_file"), () -> {
            final File f = Main.pickFile(window);
            if (f != null) {
                window.open(f);
            }
        }));
        top.add(button(S.t("add_folder"), this::addFolder));
        top.add(button(S.t("refresh"), this::rescan));
        add(top, BorderLayout.NORTH);

        for (JList<JSONObject> l : List.of(recent, all)) {
            l.setCellRenderer(new BookRenderer());
            // one measured row for all: the list does not measure a thousand
            final JSONObject prototype = new JSONObject();
            prototype.put("title", "Ag");
            prototype.put("path", "/Ag");
            l.setPrototypeCellValue(prototype);
            l.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                        openSelected(l);
                    } else if (SwingUtilities.isRightMouseButton(e)) {
                        menu(l, e);
                    }
                }
            });
            l.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "open");
            l.getActionMap().put("open", Ui.action(() -> openSelected(l)));
        }
        recent.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "forget");
        recent.getActionMap().put("forget", Ui.action(() -> {
            if (recent.getSelectedValue() != null) {
                Library.forget(recent.getSelectedValue().optString("path"));
                refresh();
            }
        }));
        final JPanel folderTab = new JPanel(new BorderLayout());
        folderTab.add(new JScrollPane(folders), BorderLayout.CENTER);
        final JPanel fb = new JPanel(new FlowLayout(FlowLayout.LEFT));
        fb.add(button(S.t("add_folder"), this::addFolder));
        fb.add(button(S.t("remove_folder"), () -> {
            final List<String> now = Library.folders();
            now.remove(folders.getSelectedValue());
            Library.setFolders(now);
            rescan();
        }));
        folderTab.add(fb, BorderLayout.SOUTH);
        tabs.addTab(S.t("recent"), new JScrollPane(recent));
        tabs.addTab(S.t("all_books"), new JScrollPane(all));
        tabs.addTab(S.t("folders"), folderTab);
        add(tabs, BorderLayout.CENTER);
        final JLabel hint = new JLabel(S.t("drop_hint"));
        hint.setEnabled(false);
        hint.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        add(hint, BorderLayout.SOUTH);
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) {
                refresh();
            }

            @Override public void removeUpdate(DocumentEvent e) {
                refresh();
            }

            @Override public void changedUpdate(DocumentEvent e) {
                refresh();
            }
        });
        rescan();
    }

    private static JButton button(final String text, final Runnable r) {
        final JButton b = new JButton(text);
        b.addActionListener(e -> r.run());
        return b;
    }

    void addFolder() {
        final File dir = Main.pickFolder(window);
        if (dir != null) {
            addFolder(dir);
        }
    }

    void addFolder(final File dir) {
        final List<String> now = Library.folders();
        if (!now.contains(dir.getAbsolutePath())) {
            now.add(dir.getAbsolutePath());
            Library.setFolders(now);
        }
        rescan();
        tabs.setSelectedIndex(1);
    }

    void rescan() {
        new Thread(() -> {
            final List<File> found = Library.scan();
            SwingUtilities.invokeLater(() -> {
                scanned = found;
                refresh();
            });
        }, "scan").start();
    }

    void refresh() {
        final String f = filter.getText().trim().toLowerCase(Locale.ROOT);
        // each list filled in one step: element by element, every row of it was measured again on each add
        final List<JSONObject> recentRows = new ArrayList<JSONObject>();
        for (JSONObject b : Library.recent()) {
            if (matches(b, f)) {
                recentRows.add(b);
            }
        }
        recentModel.clear();
        recentModel.addAll(recentRows);
        final List<JSONObject> allRows = new ArrayList<JSONObject>();
        final java.util.Map<String, JSONObject> known = new java.util.HashMap<String, JSONObject>();
        for (JSONObject b : Library.recent()) {
            known.put(b.optString("path"), b);
        }
        for (File file : scanned) {
            JSONObject b = known.get(file.getAbsolutePath());
            if (b == null) {
                b = new JSONObject();
                b.put("path", file.getAbsolutePath());
                b.put("title", file.getName());
            }
            if (matches(b, f)) {
                allRows.add(b);
            }
        }
        allModel.clear();
        allModel.addAll(allRows);
        folderModel.clear();
        for (String d : Library.folders()) {
            folderModel.addElement(d);
        }
        tabs.setTitleAt(1, S.t("all_books") + " (" + scanned.size() + ")");
    }

    private static boolean matches(final JSONObject b, final String f) {
        return f.isEmpty() || (b.optString("title") + " " + b.optString("author") + " " + b.optString("path"))
                .toLowerCase(Locale.ROOT).contains(f);
    }

    private void openSelected(final JList<JSONObject> l) {
        final JSONObject b = l.getSelectedValue();
        if (b != null) {
            window.open(new File(b.optString("path")));
        }
    }

    private void menu(final JList<JSONObject> l, final MouseEvent e) {
        final int i = l.locationToIndex(e.getPoint());
        if (i < 0) {
            return;
        }
        l.setSelectedIndex(i);
        final JSONObject b = l.getSelectedValue();
        final JPopupMenu m = new JPopupMenu();
        final javax.swing.JMenuItem open = new javax.swing.JMenuItem(S.t("open"));
        open.addActionListener(ev -> openSelected(l));
        m.add(open);
        final javax.swing.JMenuItem folder = new javax.swing.JMenuItem(S.t("show_in_folder"));
        folder.addActionListener(ev -> {
            try {
                new ProcessBuilder("xdg-open", new File(b.optString("path")).getParent()).start();
            } catch (Exception ignored) {
            }
        });
        m.add(folder);
        if (l == recent) {
            final javax.swing.JMenuItem forget = new javax.swing.JMenuItem(S.t("forget"));
            forget.addActionListener(ev -> {
                Library.forget(b.optString("path"));
                refresh();
            });
            m.add(forget);
        }
        m.show(l, e.getX(), e.getY());
    }

    /**
     * Two plain lines - title, author and progress; the path - with no HTML: a folder of a thousand
     * books laid out as HTML a cell at a time held the window for minutes.
     */
    private static final class BookRenderer extends JPanel implements javax.swing.ListCellRenderer<JSONObject> {
        private final JLabel title = new JLabel();
        private final JLabel path = new JLabel();

        BookRenderer() {
            super(new BorderLayout());
            setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
            title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD));
            path.setFont(path.getFont().deriveFont(path.getFont().getSize2D() * 0.85f));
            add(title, BorderLayout.NORTH);
            add(path, BorderLayout.SOUTH);
        }

        @Override public Component getListCellRendererComponent(JList<? extends JSONObject> list, JSONObject b, int index,
                                                                boolean sel, boolean focus) {
            final String author = b.optString("author");
            final String pct = b.has("percent") ? "  ·  " + Math.round(b.optDouble("percent") * 100) + "%" : "";
            title.setText(b.optString("title") + (author.isEmpty() ? "" : "  —  " + author) + pct);
            final boolean missing = !new File(b.optString("path")).isFile();
            path.setText(b.optString("path") + (missing ? "  ·  " + S.t("missing") : ""));
            setBackground(sel ? list.getSelectionBackground() : list.getBackground());
            title.setForeground(sel ? list.getSelectionForeground() : list.getForeground());
            path.setForeground(sel ? list.getSelectionForeground() : java.awt.Color.GRAY);
            return this;
        }
    }
}
