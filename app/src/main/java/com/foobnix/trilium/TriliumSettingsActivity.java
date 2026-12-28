package com.foobnix.trilium;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.foobnix.android.utils.Dips;
import com.foobnix.pdf.info.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Settings › TriliumNext: the server, the token, the parent note, categories and colour meanings. */
public class TriliumSettingsActivity extends Activity {

    private static final int PICK_CA = 7301;

    private TriliumConfig config;
    private EditText server;
    private EditText token;
    private EditText parentIdEdit;
    private TextView parentView;
    private TextView caView;
    private TextView testResult;
    private TextView queue;
    private EditText categories;
    private final Map<String, EditText> meanings = new LinkedHashMap<String, EditText>();
    private String parentId = "";
    private String parentTitle = "";
    private String parentPath = "";

    @Override protected void attachBaseContext(android.content.Context context) {
        // the app's own language, as every other screen of it
        super.attachBaseContext(com.foobnix.ui2.MyContextWrapper.wrap(context));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.trilium_settings_title);
        config = TriliumConfig.load(this);
        parentId = config.parentId;
        parentTitle = config.parentTitle;
        parentPath = config.parentPath;

        final LinearLayout box = TriliumQuoteDialog.column(this);
        // The title is part of the page: no action bar to sit over it when the app runs edge to edge
        final TextView title = TriliumQuoteDialog.label(this, getString(R.string.trilium_settings_title));
        title.setTextAppearance(android.R.style.TextAppearance_Material_Title);
        box.addView(title);
        box.addView(TriliumQuoteDialog.label(this, getString(R.string.trilium_server)));
        server = TriliumQuoteDialog.edit(this, "https://");
        server.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        server.setText(config.server);
        box.addView(server);

        box.addView(TriliumQuoteDialog.label(this, getString(R.string.trilium_token)));
        token = TriliumQuoteDialog.edit(this, TriliumConfig.hasToken(this) ? getString(R.string.trilium_token_saved) : "");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(token);

        box.addView(TriliumQuoteDialog.label(this, getString(R.string.trilium_ca)));
        caView = TriliumQuoteDialog.label(this, "");
        box.addView(caView);
        box.addView(row(button(R.string.trilium_ca_load, v -> pickCa()), button(R.string.trilium_ca_remove, v -> {
            config.caPem = "";
            showCa();
        })));
        showCa();

        box.addView(button(R.string.trilium_test, v -> test()));
        testResult = TriliumQuoteDialog.label(this, "");
        box.addView(testResult);

        box.addView(TriliumQuoteDialog.label(this, getString(R.string.trilium_parent)));
        parentView = TriliumQuoteDialog.label(this, "");
        box.addView(parentView);
        box.addView(button(R.string.trilium_parent_choose, v -> searchParent()));
        parentIdEdit = TriliumQuoteDialog.edit(this, getString(R.string.trilium_parent_id_hint));
        box.addView(row(parentIdEdit, button(R.string.trilium_parent_use_id, v -> useParent(parentIdEdit.getText().toString().trim()))));
        showParent();

        box.addView(TriliumQuoteDialog.label(this, getString(R.string.trilium_categories)));
        categories = TriliumQuoteDialog.edit(this, "");
        categories.setSingleLine(false);
        categories.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        categories.setMinLines(3);
        categories.setText(android.text.TextUtils.join("\n", config.categories));
        box.addView(categories);

        box.addView(TriliumQuoteDialog.label(this, getString(R.string.trilium_meanings)));
        for (Map.Entry<String, String> m : config.meanings.entrySet()) {
            final View swatch = new View(this);
            final GradientDrawable round = new GradientDrawable();
            round.setShape(GradientDrawable.OVAL);
            round.setColor(Color.parseColor(m.getKey()));
            swatch.setBackground(round);
            swatch.setContentDescription(m.getKey());
            final int s = Dips.dpToPx(24);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
            lp.rightMargin = Dips.dpToPx(8);
            swatch.setLayoutParams(lp);
            final EditText e = TriliumQuoteDialog.edit(this, m.getKey());
            e.setText(m.getValue());
            e.setContentDescription(m.getKey());
            meanings.put(m.getKey(), e);
            box.addView(row(swatch, e));
        }

        box.addView(TriliumQuoteDialog.label(this, getString(R.string.trilium_queue)));
        queue = TriliumQuoteDialog.label(this, "");
        box.addView(queue);
        box.addView(row(button(R.string.trilium_retry, v -> {
            TriliumWorker.retry(this);
            showQueue();
        }), button(R.string.trilium_resolve, v -> resolve())));

        final Button save = button(R.string.trilium_save, v -> {
            if (save()) {
                Toast.makeText(this, R.string.trilium_saved_settings, Toast.LENGTH_SHORT).show();
                finish();
            }
        });
        box.addView(save);
        final View root = TriliumQuoteDialog.scroll(this, box);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            // Autofill would offer to keep the token in a password manager, synced off the device
            root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        // Android 15+ lays the window under the status bar, the buttons and the keyboard:
        // the page keeps clear of all three itself
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        showQueue();
    }

    private boolean save() {
        final String newServer = server.getText().toString().trim();
        if (newServer.length() > 0 && !newServer.toLowerCase(java.util.Locale.ROOT).startsWith("https://")) {
            Toast.makeText(this, R.string.trilium_server, Toast.LENGTH_LONG).show();
            return false;
        }
        final boolean changed = !newServer.equals(config.server) || token.getText().length() > 0
                || !parentId.equals(config.parentId);
        config.server = newServer;
        config.parentId = parentId;
        config.parentTitle = parentTitle;
        config.parentPath = parentPath;
        config.categories.clear();
        for (String line : categories.getText().toString().split("\n")) {
            if (line.trim().length() > 0 && !config.categories.contains(line.trim())) {
                config.categories.add(line.trim());
            }
        }
        for (Map.Entry<String, EditText> m : meanings.entrySet()) {
            config.meanings.put(m.getKey(), m.getValue().getText().toString().trim());
        }
        try {
            if (token.getText().length() > 0) {
                TriliumConfig.setToken(this, token.getText().toString());
            }
        } catch (Exception e) {
            Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
            return false;
        }
        config.save(this);
        if (changed) {
            // a fixed token or address is worth a new try for what was stopped
            TriliumWorker.retry(this);
        }
        return true;
    }

    // ---- the CA ----

    private void showCa() {
        caView.setText(config.caPem.isEmpty() ? getString(R.string.trilium_ca_none) : TriliumTls.describe(config.caPem));
    }

    private void pickCa() {
        final Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, PICK_CA);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_CA || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        loadCa(data.getData());
    }

    void loadCa(final Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] b = new byte[8192];
            int r;
            while ((r = in.read(b)) > 0 && out.size() < 256 * 1024) {
                out.write(b, 0, r);
            }
            String text = new String(out.toByteArray(), StandardCharsets.US_ASCII);
            if (!text.contains("-----BEGIN CERTIFICATE-----")) {
                // DER, as some systems export it
                text = "-----BEGIN CERTIFICATE-----\n"
                        + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.DEFAULT)
                        + "-----END CERTIFICATE-----\n";
            }
            TriliumTls.parse(text);
            config.caPem = text;
            showCa();
        } catch (Exception e) {
            Toast.makeText(this, getString(R.string.trilium_ca_bad, String.valueOf(e.getMessage())), Toast.LENGTH_LONG).show();
        }
    }

    // ---- the server ----

    private TriliumClient client() throws Exception {
        final String t = token.getText().length() > 0 ? token.getText().toString() : TriliumConfig.getToken(this);
        return new TriliumClient(server.getText().toString(), t, TriliumTls.client(config.caPem));
    }

    private interface Job {
        String run(TriliumClient c) throws Exception;
    }

    private void background(final Job job, final TextView into) {
        into.setText(R.string.trilium_testing);
        new Thread("@T Trilium settings") {
            @Override public void run() {
                String text;
                try {
                    text = job.run(client());
                } catch (TriliumClient.TriliumException e) {
                    text = e.kind == TriliumClient.Kind.AUTH ? getString(R.string.trilium_err_auth)
                            : e.kind == TriliumClient.Kind.TLS ? getString(R.string.trilium_err_tls)
                            : e.kind == TriliumClient.Kind.OFFLINE ? getString(R.string.trilium_err_offline) + "\n" + e.getMessage()
                            : e.getMessage();
                } catch (Exception e) {
                    text = String.valueOf(e.getMessage());
                }
                final String shown = text;
                runOnUiThread(() -> into.setText(shown));
            }
        }.start();
    }

    /** Checks the token and the parent note; makes nothing. */
    private void test() {
        background(c -> {
            final JSONObject info = c.appInfo();
            String out = getString(R.string.trilium_test_ok, info.optString("appVersion"));
            if (parentId.isEmpty()) {
                return out + "\n" + getString(R.string.trilium_test_no_parent);
            }
            final JSONObject parent = c.getNote(parentId);
            return out + "\n" + (parent == null ? getString(R.string.trilium_test_parent_missing, parentId)
                    : getString(R.string.trilium_test_parent_ok, parent.optString("title")));
        }, testResult);
    }

    private void showParent() {
        parentView.setText(parentId.isEmpty() ? getString(R.string.trilium_parent_none)
                : (parentPath.isEmpty() ? parentTitle : parentPath) + "\nID " + parentId
                + ("root".equals(parentId) ? "\n" + getString(R.string.trilium_root_warning) : ""));
    }

    private void useParent(final String id) {
        if (id.isEmpty()) {
            return;
        }
        background(c -> {
            final JSONObject note = c.getNote(id);
            if (note == null) {
                return getString(R.string.trilium_test_parent_missing, id);
            }
            final String path = pathOf(c, note);
            runOnUiThread(() -> {
                parentId = id;
                parentTitle = note.optString("title");
                parentPath = path;
                showParent();
            });
            return getString(R.string.trilium_test_parent_ok, path);
        }, testResult);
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
        return android.text.TextUtils.join(" / ", parts);
    }

    private void searchParent() {
        final EditText query = TriliumQuoteDialog.edit(this, getString(R.string.trilium_search_hint));
        new AlertDialog.Builder(this).setTitle(R.string.trilium_parent).setView(TriliumQuoteDialog.pad(this, query))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.trilium_search, (d, w) -> {
                    final String q = query.getText().toString().trim();
                    background(c -> {
                        final JSONArray found = c.search(q, null, false, 20);
                        final List<JSONObject> notes = new ArrayList<JSONObject>();
                        final List<String> labels = new ArrayList<String>();
                        for (int i = 0; i < found.length(); i++) {
                            final JSONObject n = found.getJSONObject(i);
                            notes.add(n);
                            labels.add(pathOf(c, n));
                        }
                        runOnUiThread(() -> {
                            if (notes.isEmpty()) {
                                Toast.makeText(this, R.string.trilium_nothing_found, Toast.LENGTH_SHORT).show();
                                return;
                            }
                            new AlertDialog.Builder(this).setTitle(R.string.trilium_parent)
                                    .setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels),
                                            (dd, which) -> {
                                                parentId = notes.get(which).optString("noteId");
                                                parentTitle = notes.get(which).optString("title");
                                                parentPath = labels.get(which);
                                                showParent();
                                            })
                                    .show();
                        });
                        return "";
                    }, testResult);
                })
                .show();
    }

    // ---- the queue ----

    private void showQueue() {
        final String s = TriliumWorker.status(this);
        queue.setText(s.isEmpty() ? getString(R.string.trilium_queue_empty) : s);
    }

    /** A category name several notes under the parent share: the reader says which one, once. */
    private void resolve() {
        final TriliumStore store = TriliumConfig.store(this);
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
            new AlertDialog.Builder(this)
                    .setTitle(getString(R.string.trilium_choose_candidate, book.optString("category")))
                    .setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels), (d, which) -> {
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
                        TriliumWorker.retry(this);
                        showQueue();
                    })
                    .show();
            return;
        }
        Toast.makeText(this, R.string.trilium_queue_empty, Toast.LENGTH_SHORT).show();
    }

    // ---- small views ----

    private Button button(final int text, final View.OnClickListener click) {
        final Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(click);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout row(final View... views) {
        final LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(android.view.Gravity.CENTER_VERTICAL);
        for (View v : views) {
            if (v instanceof EditText) {
                v.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            }
            l.addView(v);
        }
        return l;
    }
}
