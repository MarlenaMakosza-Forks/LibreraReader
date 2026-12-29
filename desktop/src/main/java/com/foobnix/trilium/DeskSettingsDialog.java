package com.foobnix.trilium;

import com.foobnix.desktop.S;
import com.foobnix.desktop.Ui;

import org.json.JSONArray;
import org.json.JSONObject;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Settings › TriliumNext (TriliumSettingsActivity): server, token, CA, parent, categories, colours, queue. */
public final class DeskSettingsDialog {

    private final DeskConfig config = DeskConfig.load();
    private final JDialog d;
    private final JTextField server = new JTextField(36);
    private final JPasswordField token = new JPasswordField(36);
    private final JLabel caView = new JLabel();
    private final JLabel testResult = new JLabel(" ");
    private final JLabel parentView = new JLabel();
    private final JTextField parentIdEdit = new JTextField(20);
    private final JTextArea categories = new JTextArea(4, 36);
    private final Map<String, JTextField> meanings = new LinkedHashMap<String, JTextField>();
    private final JLabel queue = new JLabel();
    private String parentId, parentTitle, parentPath;

    private DeskSettingsDialog(final Window owner) {
        d = Ui.dialog(owner, S.t("trilium_settings") + " · TriliumNext");
        parentId = config.parentId;
        parentTitle = config.parentTitle;
        parentPath = config.parentPath;
    }

    public static void show(final Window owner) {
        new DeskSettingsDialog(owner).build();
    }

    private void build() {
        final JPanel box = Ui.column();
        box.add(Ui.label(S.t("trilium_server")));
        server.setText(config.server);
        box.add(server);
        box.add(Ui.label(S.t("trilium_token")));
        token.setToolTipText(DeskSecrets.get().isEmpty() ? "" : S.t("trilium_token_saved"));
        token.putClientProperty("JTextField.placeholderText", DeskSecrets.get().isEmpty() ? "" : S.t("trilium_token_saved"));
        box.add(token);
        final JLabel where = Ui.wrapped(DeskSecrets.available() ? S.t("token_in_wallet") : S.t("token_session_only"), 480);
        where.setEnabled(false);
        box.add(where);

        box.add(Ui.label(S.t("trilium_ca")));
        box.add(caView);
        box.add(buttons(button("trilium_ca_load", this::pickCa), button("trilium_ca_remove", () -> {
            config.caPem = "";
            showCa();
        })));
        showCa();

        box.add(buttons(button("trilium_test", this::test)));
        box.add(testResult);

        box.add(Ui.label(S.t("trilium_parent")));
        box.add(parentView);
        parentIdEdit.putClientProperty("JTextField.placeholderText", S.t("trilium_parent_id_hint"));
        box.add(buttons(button("trilium_parent_choose", this::searchParent), parentIdEdit,
                button("trilium_parent_use_id", () -> useParent(parentIdEdit.getText().trim()))));
        showParent();

        box.add(Ui.label(S.t("trilium_categories")));
        categories.setText(String.join("\n", config.categories));
        box.add(new JScrollPane(categories));

        box.add(Ui.label(S.t("trilium_meanings")));
        final JPanel colors = new JPanel(new GridLayout(0, 2, 8, 4));
        for (Map.Entry<String, String> m : config.meanings.entrySet()) {
            final JTextField e = new JTextField(m.getValue(), 16);
            e.getAccessibleContext().setAccessibleName(m.getKey());
            final JLabel sw = new JLabel(m.getKey(), Ui.swatch(Color.decode(m.getKey()), 16), JLabel.LEFT);
            final JPanel row = new JPanel(new BorderLayout(6, 0));
            row.add(sw, BorderLayout.WEST);
            row.add(e, BorderLayout.CENTER);
            colors.add(row);
            meanings.put(m.getKey(), e);
        }
        box.add(colors);

        box.add(Ui.label(S.t("trilium_queue")));
        box.add(queue);
        box.add(buttons(button("trilium_retry", () -> {
            DeskWorker.retry();
            showQueue();
        }), button("trilium_resolve", this::resolve)));
        showQueue();

        final JButton save = new JButton(S.t("trilium_save"));
        final JButton close = new JButton(S.t("cancel"));
        close.addActionListener(e -> d.dispose());
        save.addActionListener(e -> {
            if (save()) {
                Ui.toast(d.getOwner(), S.t("trilium_saved_settings"));
                d.dispose();
            }
        });
        for (java.awt.Component c : box.getComponents()) {
            ((javax.swing.JComponent) c).setAlignmentX(0);
        }
        final JScrollPane scroll = new JScrollPane(box, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        final JPanel content = new JPanel(new BorderLayout());
        content.add(scroll);
        content.setPreferredSize(new Dimension(Math.max(560, Math.min(640, box.getPreferredSize().width + 30)),
                Math.min(box.getPreferredSize().height + 10, 720)));
        Ui.finish(d, content, save, close, server);
    }

    private JButton button(final String text, final Runnable r) {
        final JButton b = new JButton(S.t(text));
        b.addActionListener(e -> r.run());
        return b;
    }

    private static JPanel buttons(final java.awt.Component... c) {
        final JPanel p = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 4));
        for (java.awt.Component x : c) {
            p.add(x);
            p.add(javax.swing.Box.createHorizontalStrut(6));
        }
        p.setAlignmentX(0);
        return p;
    }

    private void showCa() {
        caView.setText(config.caPem.isEmpty() ? S.t("trilium_ca_none")
                : "<html>" + Ui.html(TriliumTls.describe(config.caPem)).replace("\n", "<br>") + "</html>");
    }

    private void pickCa() {
        final JFileChooser fc = new JFileChooser();
        fc.setDialogTitle(S.t("trilium_ca_load"));
        if (fc.showOpenDialog(d) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        loadCa(fc.getSelectedFile());
    }

    void loadCa(final File f) {
        try {
            final byte[] b = Files.readAllBytes(f.toPath());
            if (b.length > 256 * 1024) {
                throw new IllegalArgumentException(f.getName());
            }
            String text = new String(b, StandardCharsets.US_ASCII);
            if (!text.contains("-----BEGIN CERTIFICATE-----")) {
                // DER, as some systems export it
                text = "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder().encodeToString(b) + "\n-----END CERTIFICATE-----\n";
            }
            TriliumTls.parse(text);
            config.caPem = text;
            showCa();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(d, S.t("trilium_ca_bad", String.valueOf(e.getMessage())));
        }
    }

    // ---- the server ----

    private TriliumClient client() throws Exception {
        final String t = token.getPassword().length > 0 ? new String(token.getPassword()) : DeskSecrets.get();
        return new TriliumClient(server.getText(), t, TriliumTls.client(config.caPem));
    }

    private interface Job {
        String run(TriliumClient c) throws Exception;
    }

    /** Runs off the window's thread: the dialog never waits for the network. */
    private void background(final Job job) {
        testResult.setText(S.t("trilium_testing"));
        new Thread(() -> {
            String text;
            try {
                text = job.run(client());
            } catch (TriliumClient.TriliumException e) {
                text = e.kind == TriliumClient.Kind.AUTH ? S.t("trilium_err_auth")
                        : e.kind == TriliumClient.Kind.TLS ? S.t("trilium_err_tls")
                        : e.kind == TriliumClient.Kind.OFFLINE ? S.t("trilium_err_offline") + "\n" + e.getMessage()
                        : e.getMessage();
            } catch (Exception e) {
                text = String.valueOf(e.getMessage());
            }
            final String shown = text;
            SwingUtilities.invokeLater(() -> testResult.setText("<html>" + Ui.html(shown).replace("\n", "<br>") + "</html>"));
        }, "Trilium settings").start();
    }

    /** Checks the token and the parent note; makes nothing. */
    private void test() {
        background(c -> {
            final JSONObject info = c.appInfo();
            final String out = S.t("trilium_test_ok", info.optString("appVersion"));
            if (parentId.isEmpty()) {
                return out + "\n" + S.t("trilium_test_no_parent");
            }
            final JSONObject parent = c.getNote(parentId);
            return out + "\n" + (parent == null ? S.t("trilium_test_parent_missing", parentId)
                    : S.t("trilium_test_parent_ok", parent.optString("title")));
        });
    }

    private void showParent() {
        parentView.setText("<html>" + Ui.html(parentId.isEmpty() ? S.t("trilium_parent_none")
                : (parentPath.isEmpty() ? parentTitle : parentPath) + "\nID " + parentId
                + ("root".equals(parentId) ? "\n" + S.t("trilium_root_warning") : "")).replace("\n", "<br>") + "</html>");
    }

    private void useParent(final String id) {
        if (id.isEmpty()) {
            return;
        }
        background(c -> {
            final JSONObject note = c.getNote(id);
            if (note == null) {
                return S.t("trilium_test_parent_missing", id);
            }
            final String path = pathOf(c, note);
            SwingUtilities.invokeLater(() -> {
                parentId = id;
                parentTitle = note.optString("title");
                parentPath = path;
                showParent();
            });
            return S.t("trilium_test_parent_ok", path);
        });
    }

    /** "Notes / Library / Books", walking the first parent up to the root. */
    static String pathOf(final TriliumClient c, JSONObject note) throws Exception {
        final List<String> parts = new ArrayList<String>();
        for (int i = 0; i < 12 && note != null; i++) {
            parts.add(0, note.optString("title"));
            final JSONArray parents = note.optJSONArray("parentNoteIds");
            final String up = parents == null || parents.length() == 0 ? "" : parents.optString(0);
            if (up.isEmpty() || "none".equals(up) || "root".equals(note.optString("noteId"))) {
                break;
            }
            note = c.getNote(up);
        }
        return String.join(" / ", parts);
    }

    private void searchParent() {
        final String q = JOptionPane.showInputDialog(d, S.t("trilium_search_hint"), S.t("trilium_parent"), JOptionPane.QUESTION_MESSAGE);
        if (q == null || q.trim().isEmpty()) {
            return;
        }
        background(c -> {
            final JSONArray found = c.search(q.trim(), null, false, 20);
            final List<JSONObject> notes = new ArrayList<JSONObject>();
            final List<String> labels = new ArrayList<String>();
            for (int i = 0; i < found.length(); i++) {
                final JSONObject n = found.getJSONObject(i);
                notes.add(n);
                labels.add(pathOf(c, n));
            }
            SwingUtilities.invokeLater(() -> {
                if (notes.isEmpty()) {
                    testResult.setText(S.t("trilium_nothing_found"));
                    return;
                }
                final Object chosen = JOptionPane.showInputDialog(d, S.t("trilium_parent"), S.t("trilium_parent"),
                        JOptionPane.PLAIN_MESSAGE, null, labels.toArray(), labels.get(0));
                final int which = labels.indexOf(chosen);
                if (which >= 0) {
                    parentId = notes.get(which).optString("noteId");
                    parentTitle = notes.get(which).optString("title");
                    parentPath = labels.get(which);
                    showParent();
                }
            });
            return " ";
        });
    }

    // ---- the queue ----

    private void showQueue() {
        final String s = DeskWorker.status();
        queue.setText("<html>" + Ui.html(s.isEmpty() ? S.t("trilium_queue_empty") : s).replace("\n", "<br>") + "</html>");
    }

    /** A category name several notes under the parent share: the reader says which one, once. */
    private void resolve() {
        final TriliumStore store = DeskConfig.store();
        for (JSONObject op : store.pending()) {
            final JSONArray candidates = op.optJSONArray("candidates");
            if (!TriliumSync.BLOCKED_AMBIGUOUS.equals(op.optString("reason")) || candidates == null) {
                continue;
            }
            final JSONObject book = op.optJSONObject("book");
            final List<String> labels = new ArrayList<String>();
            for (int i = 0; i < candidates.length(); i++) {
                final JSONObject n = candidates.optJSONObject(i);
                labels.add(n.optString("title") + " · " + n.optString("dateCreated") + " · " + n.optString("noteId"));
            }
            final Object pick = JOptionPane.showInputDialog(d, S.t("trilium_choose_candidate", book.optString("category")),
                    S.t("trilium_resolve"), JOptionPane.PLAIN_MESSAGE, null, labels.toArray(), labels.get(0));
            final int which = labels.indexOf(pick);
            if (which < 0) {
                return;
            }
            final String chosen = candidates.optJSONObject(which).optString("noteId");
            try {
                for (JSONObject other : store.pending()) {
                    final JSONObject b = other.optJSONObject("book");
                    if (b != null && b.optString("category").equals(book.optString("category"))) {
                        b.put("categoryNoteId", chosen);
                        other.remove("candidates");
                        store.update(other);
                    }
                }
                final JSONObject rec = new JSONObject();
                rec.put("categoryNoteId", chosen);
                store.merge(TriliumRunner.TABLE_BOOKS, book.optString("key"), rec);
            } catch (Exception ignored) {
            }
            DeskWorker.retry();
            showQueue();
            return;
        }
        Ui.toast(d, S.t("trilium_queue_empty"));
    }

    private boolean save() {
        final String newServer = server.getText().trim();
        if (newServer.length() > 0 && !newServer.toLowerCase(java.util.Locale.ROOT).startsWith("https://")) {
            JOptionPane.showMessageDialog(d, S.t("trilium_server"));
            return false;
        }
        final boolean changed = !newServer.equals(config.server) || token.getPassword().length > 0
                || !parentId.equals(config.parentId);
        config.server = newServer;
        config.parentId = parentId;
        config.parentTitle = parentTitle;
        config.parentPath = parentPath;
        config.categories.clear();
        for (String line : categories.getText().split("\n")) {
            if (line.trim().length() > 0 && !config.categories.contains(line.trim())) {
                config.categories.add(line.trim());
            }
        }
        for (Map.Entry<String, JTextField> m : meanings.entrySet()) {
            config.meanings.put(m.getKey(), m.getValue().getText().trim());
        }
        if (token.getPassword().length > 0) {
            if (!DeskSecrets.set(new String(token.getPassword()))) {
                JOptionPane.showMessageDialog(d, S.t("token_session_only"));
            }
        }
        try {
            config.save();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(d, String.valueOf(e.getMessage()));
            return false;
        }
        if (changed) {
            // a fixed token or address is worth a new try for what was stopped
            DeskWorker.retry();
        }
        return true;
    }
}
