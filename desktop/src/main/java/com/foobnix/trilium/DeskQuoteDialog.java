package com.foobnix.trilium;

import com.foobnix.desktop.S;
import com.foobnix.desktop.Ui;

import org.json.JSONObject;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * "Dodaj do Trilium" on the desktop: the phone's dialogs (TriliumQuoteDialog) as windows over the
 * book - the quote, an optional thought, the quote's category and where it goes - and Save, which
 * only writes the queue on the disk. Cancel writes nothing.
 */
public final class DeskQuoteDialog {

    private DeskQuoteDialog() {
    }

    /** @param done told on the window's thread whether something was saved */
    public static void show(final Window owner, final DeskQuote.Selection s, final List<DeskQuote.Toc> outline,
                            final java.util.function.Consumer<Boolean> done) {
        if (s == null || s.text.isEmpty() || s.page < 0) {
            Ui.toast(owner, S.t("trilium_no_selection"));
            return;
        }
        final DeskConfig config = DeskConfig.load();
        if (!config.isReady()) {
            Ui.toast(owner, S.t("trilium_not_configured"));
            DeskSettingsDialog.show(owner);
            if (!DeskConfig.load().isReady()) {
                return;
            }
        }
        new Thread(() -> {
            try {
                final DeskQuote.Quote q = DeskQuote.prepare(s, outline);
                SwingUtilities.invokeLater(() -> withBook(owner, q, () -> done.accept(quoteDialog(owner, q))));
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> Ui.toast(owner, String.valueOf(e.getMessage())));
            }
        }, "Trilium prepare").start();
    }

    private static void withBook(final Window owner, final DeskQuote.Quote q, final Runnable then) {
        final JSONObject b = DeskQuote.book(q.bookKey);
        if (b != null && b.optBoolean("decided")) {
            then.run();
        } else {
            bookDialog(owner, q, then);
        }
    }

    /** Asked once a book: title, author and the book's category in Trilium. */
    static void bookDialog(final Window owner, final DeskQuote.Quote q, final Runnable then) {
        final DeskConfig config = DeskConfig.load();
        final JSONObject old = DeskQuote.book(q.bookKey);
        final String name = new File(q.s.path).getName();
        final String fileName = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
        final JTextField title = new JTextField(old != null ? old.optString("title") : q.s.metaTitle.isEmpty() ? fileName : q.s.metaTitle, 36);
        final JTextField author = new JTextField(old != null ? old.optString("author") : q.s.metaAuthor, 36);
        final List<String> items = new ArrayList<String>();
        items.add(S.t("trilium_no_category"));
        items.addAll(config.categories);
        items.add(S.t("trilium_new_category"));
        final DefaultComboBoxModel<String> model = new DefaultComboBoxModel<String>(items.toArray(new String[0]));
        final JComboBox<String> category = new JComboBox<String>(model);
        final String oldCategory = old == null ? "" : old.optString("category");
        final int at = config.categories.indexOf(oldCategory);
        category.setSelectedIndex(at >= 0 ? at + 1 : 0);
        category.addActionListener(e -> {
            if (category.getSelectedIndex() == model.getSize() - 1) {
                final String n = JOptionPane.showInputDialog(category, S.t("trilium_new_category"));
                if (n == null || n.trim().isEmpty()) {
                    category.setSelectedIndex(0);
                    return;
                }
                if (!config.categories.contains(n.trim())) {
                    config.categories.add(n.trim());
                    try {
                        config.save();
                    } catch (Exception ignored) {
                    }
                    model.insertElementAt(n.trim(), model.getSize() - 1);
                }
                category.setSelectedItem(n.trim());
            }
        });
        final JPanel box = Ui.column();
        box.add(Ui.label(S.t("trilium_book_title")));
        box.add(title);
        box.add(Ui.label(S.t("trilium_book_author")));
        box.add(author);
        box.add(Ui.label(S.t("trilium_book_category")));
        box.add(category);
        final JLabel hint = Ui.wrapped(S.t("trilium_book_hint"), 380);
        hint.setEnabled(false);
        box.add(hint);

        final JDialog d = Ui.dialog(owner, S.t("trilium_book"));
        final JButton save = new JButton(S.t("trilium_save"));
        final JButton cancel = new JButton(S.t("cancel"));
        cancel.addActionListener(e -> d.dispose());
        save.addActionListener(e -> {
            final int pos = category.getSelectedIndex();
            final String chosen = pos <= 0 || pos >= model.getSize() - 1 ? "" : model.getElementAt(pos);
            final String bookTitle = title.getText().trim().isEmpty() ? fileName : title.getText().trim();
            final Runnable keep = () -> {
                try {
                    DeskQuote.saveBook(q, bookTitle, author.getText().trim(), chosen, oldCategory);
                } catch (Exception ex) {
                    Ui.toast(owner, String.valueOf(ex.getMessage()));
                }
                d.dispose();
                then.run();
            };
            // The book is in Trilium already: say what moves before anything does
            if (old != null && old.optString("bookNoteId").length() > 0 && !chosen.equals(oldCategory)) {
                confirmMove(d, q, old, chosen, keep);
            } else {
                keep.run();
            }
        });
        Ui.finish(d, box, save, cancel, title);
    }

    private static void confirmMove(final Window owner, final DeskQuote.Quote q, final JSONObject old, final String to,
                                    final Runnable keep) {
        final DeskConfig config = DeskConfig.load();
        final String parent = config.parentTitle.isEmpty() ? config.parentId : config.parentTitle;
        final String from = old.optString("category").isEmpty() ? parent : old.optString("category");
        final String target = to.isEmpty() ? parent : to;
        final String msg = S.t("trilium_move_msg", TriliumNotes.bookTitle(old.optString("title"), old.optString("author")),
                from, target, DeskQuote.quotesOf(q.bookKey));
        final Object[] options = {S.t("trilium_move"), S.t("cancel")};
        final int r = JOptionPane.showOptionDialog(owner, Ui.wrapped(msg, 380), S.t("trilium_move_title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        if (r != 0) {
            return;
        }
        try {
            DeskQuote.enqueueMove(config, q, old, to);
            DeskWorker.start();
        } catch (Exception e) {
            Ui.toast(owner, String.valueOf(e.getMessage()));
        }
        keep.run();
    }

    /** @return whether the quote was saved to the queue */
    static boolean quoteDialog(final Window owner, final DeskQuote.Quote q) {
        final DeskConfig config = DeskConfig.load();
        final TriliumStore store = DeskConfig.store();
        final String quoteKey = DeskQuote.quoteKey(config, q);
        final JSONObject known = store.get(TriliumRunner.TABLE_QUOTES, quoteKey);

        final JPanel box = Ui.column();
        final JTextArea snippet = new JTextArea("„" + q.s.text + "”", Math.min(5, 1 + q.s.text.length() / 60), 48);
        snippet.setLineWrap(true);
        snippet.setWrapStyleWord(true);
        snippet.setEditable(false);
        snippet.setFocusable(false);
        snippet.setOpaque(false);
        snippet.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        box.add(Ui.left(snippet.getLineCount() > 5 ? new JScrollPane(snippet) : snippet));

        if (known != null) {
            final JLabel exists = Ui.wrapped(S.t(TriliumRunner.STATUS_SAVED.equals(known.optString("status"))
                    ? "trilium_exists_saved" : "trilium_exists_queued"), 420);
            exists.setForeground(new Color(0xE65100));
            box.add(exists);
        }

        box.add(Ui.label(S.t("trilium_comment_hint")));
        final JTextArea comment = new JTextArea(4, 48);
        comment.setLineWrap(true);
        comment.setWrapStyleWord(true);
        comment.getAccessibleContext().setAccessibleName(S.t("trilium_comment_hint"));
        // Tab and Shift+Tab move on, as in any form; Enter is a new line of the thought
        comment.setFocusTraversalKeys(java.awt.KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        comment.setFocusTraversalKeys(java.awt.KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        box.add(Ui.left(new JScrollPane(comment)));

        box.add(Ui.label(S.t("trilium_meaning")));
        final List<String> meanings = new ArrayList<String>();
        meanings.add(S.t("trilium_no_label"));
        for (String m : config.meanings.values()) {
            if (m.trim().length() > 0 && !meanings.contains(m.trim())) {
                meanings.add(m.trim());
            }
        }
        final JComboBox<String> meaning = new JComboBox<String>(meanings.toArray(new String[0]));
        meaning.setRenderer(new MeaningRenderer(config));
        meaning.setSelectedIndex(Math.max(0, meanings.indexOf(config.meaningOf(q.s.color))));
        meaning.getAccessibleContext().setAccessibleName(S.t("trilium_meaning"));
        box.add(Ui.left(meaning));

        final JLabel path = new JLabel();
        path.setEnabled(false);
        final JButton change = new JButton(S.t("trilium_change"));
        final JPanel where = new JPanel(new BorderLayout(8, 0));
        where.setOpaque(false);
        where.add(path, BorderLayout.CENTER);
        where.add(change, BorderLayout.EAST);
        where.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        box.add(Ui.left(where));

        final JLabel status = new JLabel();
        status.setEnabled(false);
        box.add(status);

        final Runnable refresh = () -> {
            final String p = S.t("trilium_target") + ": " + DeskQuote.targetPath(DeskConfig.load(), q);
            path.setText("<html><div style='width:360px'>" + Ui.html(p) + "</div></html>");
            final String st = DeskWorker.status();
            status.setText(st.isEmpty() ? "" : "<html>" + Ui.html(st).replace("\n", "<br>") + "</html>");
            status.setVisible(!st.isEmpty());
        };
        refresh.run();

        final JDialog d = Ui.dialog(owner, S.t("trilium_add"));
        final boolean[] saved = {false};
        final JButton save = new JButton(S.t("trilium_save"));
        final JButton cancel = new JButton(S.t("cancel"));
        final JButton settings = new JButton(S.t("trilium_settings"));
        cancel.addActionListener(e -> d.dispose());
        settings.addActionListener(e -> {
            DeskSettingsDialog.show(d);
            refresh.run();
        });
        change.addActionListener(e -> bookDialog(d, q, refresh));
        save.addActionListener(e -> {
            // one click, one entry: the button is gone before a second click lands
            save.setEnabled(false);
            final int pos = meaning.getSelectedIndex();
            final String label = pos <= 0 ? "" : meanings.get(pos);
            try {
                DeskQuote.enqueueQuote(DeskConfig.load(), q, quoteKey, comment.getText(), label);
                saved[0] = true;
                d.dispose();
                Ui.toast(owner, S.t("trilium_queued"));
                DeskWorker.start();
            } catch (Exception ex) {
                save.setEnabled(true);
                Ui.toast(owner, String.valueOf(ex.getMessage()));
            }
        });
        // Ctrl+Enter saves from inside the thought
        comment.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), "save");
        comment.getActionMap().put("save", Ui.action(save::doClick));
        final JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.add(settings);
        Ui.finish(d, box, save, cancel, comment, left);
        return saved[0];
    }

    /** The quote categories with the colour they come from. */
    static final class MeaningRenderer extends javax.swing.DefaultListCellRenderer {
        private final DeskConfig config;

        MeaningRenderer(DeskConfig config) {
            this.config = config;
        }

        @Override public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                                                                boolean isSelected, boolean cellHasFocus) {
            final JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            String color = null;
            for (java.util.Map.Entry<String, String> e : config.meanings.entrySet()) {
                if (e.getValue().trim().equals(value)) {
                    color = e.getKey();
                    break;
                }
            }
            l.setIcon(color == null ? Ui.swatch(null, 12) : Ui.swatch(Color.decode(color), 12));
            return l;
        }
    }
}
