package com.foobnix.trilium;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Against a real TriliumNext, never a private one: TRILIUM_TEST_URL, TRILIUM_TEST_TOKEN_FILE and
 * TRILIUM_TEST_CA (the test server's private CA). Skipped without them.
 *
 * Every test works under a parent note of its own, made fresh under "root", so the data a person
 * looks at in the test instance stays apart.
 */
public class TriliumIntegrationTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private String url;
    private String token;
    private String ca;
    private OkHttpClient http;
    private TriliumClient client;
    private String parent;

    @Before public void setUp() throws Exception {
        url = System.getenv("TRILIUM_TEST_URL");
        Assume.assumeTrue("no test Trilium", url != null && !url.isEmpty());
        token = new String(Files.readAllBytes(Paths.get(System.getenv("TRILIUM_TEST_TOKEN_FILE"))), StandardCharsets.UTF_8).trim();
        ca = new String(Files.readAllBytes(Paths.get(System.getenv("TRILIUM_TEST_CA"))), StandardCharsets.US_ASCII);
        http = TriliumTls.client(ca);
        client = new TriliumClient(url, token, http);
        parent = "lbit" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        client.createNote(parent, "root", "Test integracyjny " + parent, "");
    }

    @After public void tearDown() throws Exception {
        if (parent != null) {
            final okhttp3.Request delete = new okhttp3.Request.Builder()
                    .url(HttpUrl.parse(TriliumClient.normalizeServer(url) + "/etapi/notes/" + parent))
                    .header("Authorization", token).delete().build();
            http.newCall(delete).execute().close();
        }
    }

    private JSONObject op(final String bookKey, final String category, final String chapterKey, final String locKey,
                          final String text, final String comment, final String label) throws Exception {
        final JSONObject op = new JSONObject();
        op.put("opId", UUID.randomUUID().toString());
        op.put("type", "quote");
        op.put("server", TriliumClient.normalizeServer(url));
        op.put("parentId", parent);
        op.put("quoteKey", TriliumNotes.quoteId(parent, bookKey, locKey));
        op.put("book", new JSONObject().put("key", bookKey).put("title", "Książka testowa").put("author", "Zażółć Gęślą")
                .put("category", category));
        if (chapterKey != null) {
            op.put("chapter", new JSONObject().put("key", chapterKey).put("title", "01. Rozdział pierwszy"));
        }
        op.put("quote", new JSONObject().put("locKey", locKey).put("text", text).put("comment", comment).put("label", label)
                .put("location", "PDF, strona 1").put("date", "2026-12-28 12:00").put("source", "Książka testowa — Zażółć Gęślą"));
        return op;
    }

    private List<JSONObject> children(final String noteId) throws IOException {
        final JSONObject note = client.getNote(noteId);
        final List<JSONObject> out = new ArrayList<JSONObject>();
        final JSONArray ids = note.optJSONArray("childNoteIds");
        for (int i = 0; ids != null && i < ids.length(); i++) {
            out.add(client.getNote(ids.optString(i)));
        }
        return out;
    }

    private static String label(final JSONObject note, final String name) {
        final JSONArray a = note.optJSONArray("attributes");
        for (int i = 0; a != null && i < a.length(); i++) {
            if (name.equals(a.optJSONObject(i).optString("name"))) {
                return a.optJSONObject(i).optString("value");
            }
        }
        return null;
    }

    private TriliumRunner.Outcome run(final TriliumStore store, final TriliumClient c) {
        return TriliumRunner.run(store, TriliumClient.normalizeServer(url), c, null);
    }

    @Test public void treeLabelsAndNoDuplicates() throws Exception {
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        store.enqueue(op("pdf:book1", "Inżynieria oprogramowania", "toc:0:Rozdział", "page:1:a", "Zdanie <ważne> & „cytat”", "Moja myśl", "Ważna wiedza"));
        // the same place again (a double tap that got through, a retry): one entry
        store.enqueue(op("pdf:book1", "Inżynieria oprogramowania", "toc:0:Rozdział", "page:1:a", "Zdanie <ważne> & „cytat”", "Moja myśl", "Ważna wiedza"));
        // the same words elsewhere: a second entry
        store.enqueue(op("pdf:book1", "Inżynieria oprogramowania", "toc:0:Rozdział", "page:5:a", "Zdanie <ważne> & „cytat”", "", ""));
        final TriliumRunner.Outcome out = run(store, client);
        assertEquals(3, out.sent);
        assertTrue(store.pending().isEmpty());

        final List<JSONObject> cats = children(parent);
        assertEquals(1, cats.size());
        assertEquals("Inżynieria oprogramowania", cats.get(0).optString("title"));
        final List<JSONObject> books = children(cats.get(0).optString("noteId"));
        assertEquals(1, books.size());
        assertEquals("Książka testowa — Zażółć Gęślą", books.get(0).optString("title"));
        assertEquals("pdf:book1", label(books.get(0), TriliumSync.LABEL_BOOK));
        final List<JSONObject> chapters = children(books.get(0).optString("noteId"));
        assertEquals(1, chapters.size());
        final List<JSONObject> quotes = children(chapters.get(0).optString("noteId"));
        assertEquals(2, quotes.size());
        final JSONObject first = client.getNote(TriliumNotes.quoteId(parent, "pdf:book1", "page:1:a"));
        assertEquals("Moja myśl", first.optString("title"));
        assertEquals("Ważna wiedza", label(first, TriliumSync.LABEL_MEANING));
        final String html = client.getContent(first.optString("noteId"));
        assertTrue(html, html.contains("&lt;ważne&gt; &amp; „cytat”"));
        assertTrue(html.contains("<blockquote>"));
        assertTrue(html.contains("Moja myśl"));
        final JSONObject second = client.getNote(TriliumNotes.quoteId(parent, "pdf:book1", "page:5:a"));
        assertNull(label(second, TriliumSync.LABEL_MEANING));
    }

    @Test public void lostResponseMakesNoCopy() throws Exception {
        final AtomicBoolean drop = new AtomicBoolean(true);
        // Trilium makes the note; the answer never arrives
        final TriliumClient lossy = new TriliumClient(url, token, http) {
            @Override protected JSONObject call(String method, HttpUrl u, JSONObject body, boolean raw) throws IOException {
                final JSONObject r = super.call(method, u, body, raw);
                if (drop.get() && u.encodedPath().endsWith("/create-note")
                        && body.optString("noteId").equals(TriliumNotes.quoteId(parent, "pdf:lost", "page:2:x"))) {
                    drop.set(false);
                    throw new TriliumClient.TriliumException(TriliumClient.Kind.OFFLINE, "connection reset (test)", null);
                }
                return r;
            }
        };
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        store.enqueue(op("pdf:lost", "", null, "page:2:x", "Tekst", "", "Do zastosowania"));
        TriliumRunner.Outcome out = run(store, lossy);
        assertTrue(out.retryLater);
        assertEquals(1, store.pending().size());
        out = run(store, lossy);
        assertEquals(1, out.sent);
        final JSONObject book = client.getNote(TriliumNotes.bookId(parent, "pdf:lost"));
        assertNotNull(book);
        // no category: the book is right under the parent, no chapter: the quote right under the book
        assertTrue(book.optJSONArray("parentNoteIds").toString().contains(parent));
        final List<JSONObject> quotes = children(book.optString("noteId"));
        assertEquals(1, quotes.size());
        // labels were added after the lost answer: the identity label and the meaning
        assertEquals("Do zastosowania", label(quotes.get(0), TriliumSync.LABEL_MEANING));
        assertEquals("page:2:x", label(quotes.get(0), TriliumSync.LABEL_QUOTE));
    }

    @Test public void concurrentQuotesOfANewBookOnTwoDevices() throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(8);
        final List<Future<JSONObject>> done = new ArrayList<Future<JSONObject>>();
        for (int i = 0; i < 16; i++) {
            // eight places, each sent by "two devices" at once
            final JSONObject op = op("epub:urn:uuid:wspolna", "Wspólna", "toc:1:Dwa", "cfi:/6/" + (i % 8), "Cytat " + (i % 8), "", "");
            done.add(pool.submit(() -> new TriliumSync(new TriliumClient(url, token, http)).process(op)));
        }
        for (Future<JSONObject> f : done) {
            f.get();
        }
        pool.shutdown();
        final List<JSONObject> cats = children(parent);
        assertEquals(1, cats.size());
        final List<JSONObject> books = children(cats.get(0).optString("noteId"));
        assertEquals(1, books.size());
        final List<JSONObject> chapters = children(books.get(0).optString("noteId"));
        assertEquals(1, chapters.size());
        assertEquals(8, children(chapters.get(0).optString("noteId")).size());
    }

    @Test public void laterEditsStayAndANewThoughtIsAddedBeside() throws Exception {
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        store.enqueue(op("pdf:edit", "", null, "page:3:y", "Oryginał", "Pierwsza myśl", ""));
        assertEquals(1, run(store, client).sent);
        final String qid = TriliumNotes.quoteId(parent, "pdf:edit", "page:3:y");
        // the reader edits the note in Trilium
        final okhttp3.Request put = new okhttp3.Request.Builder()
                .url(HttpUrl.parse(TriliumClient.normalizeServer(url) + "/etapi/notes/" + qid + "/content"))
                .header("Authorization", token)
                .put(okhttp3.RequestBody.create("<p>Moja edycja</p>", okhttp3.MediaType.parse("text/plain")))
                .build();
        http.newCall(put).execute().close();
        // the same quote again: nothing is written over
        store.enqueue(op("pdf:edit", "", null, "page:3:y", "Oryginał", "", ""));
        assertEquals(1, run(store, client).sent);
        assertEquals("<p>Moja edycja</p>", client.getContent(qid));
        assertTrue(children(qid).isEmpty());
        // a different thought: kept, as a note beside the quote
        store.enqueue(op("pdf:edit", "", null, "page:3:y", "Oryginał", "Druga myśl", ""));
        store.enqueue(op("pdf:edit", "", null, "page:3:y", "Oryginał", "Druga myśl", ""));
        assertEquals(2, run(store, client).sent);
        assertEquals("<p>Moja edycja</p>", client.getContent(qid));
        final List<JSONObject> comments = children(qid);
        assertEquals(1, comments.size());
        assertTrue(client.getContent(comments.get(0).optString("noteId")).contains("Druga myśl"));
    }

    @Test public void wrongTokenStopsAndKeepsTheQueue() throws Exception {
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        store.enqueue(op("pdf:tok", "", null, "page:1:z", "T", "", ""));
        final TriliumRunner.Outcome out = run(store, new TriliumClient(url, "zly-token", http));
        assertEquals(TriliumClient.Kind.AUTH, out.stoppedBy);
        assertEquals(1, store.pending().size());
        assertEquals(1, run(store, client).sent);
    }

    @Test public void unreachableServerRetriesLater() throws Exception {
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        final JSONObject op = op("pdf:off", "", null, "page:1:z", "T", "", "");
        op.put("server", TriliumClient.normalizeServer("https://127.0.0.1:1"));
        store.enqueue(op);
        final TriliumRunner.Outcome out = TriliumRunner.run(store, TriliumClient.normalizeServer("https://127.0.0.1:1"),
                new TriliumClient("https://127.0.0.1:1", token, http), null);
        assertTrue(out.retryLater);
        assertEquals(1, store.pending().size());
    }

    @Test public void certificateWithoutItsCaIsRefused() throws Exception {
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        store.enqueue(op("pdf:tls", "", null, "page:1:z", "T", "", ""));
        final TriliumRunner.Outcome out = run(store, new TriliumClient(url, token, TriliumTls.client("")));
        assertEquals(TriliumClient.Kind.TLS, out.stoppedBy);
        assertEquals(1, store.pending().size());
    }

    @Test public void hostNameIsChecked() throws Exception {
        // the right server and a trusted CA, but under a name the certificate does not carry
        final HttpUrl real = HttpUrl.parse(url);
        final OkHttpClient renamed = http.newBuilder().dns(host -> okhttp3.Dns.SYSTEM.lookup(real.host())).build();
        try {
            new TriliumClient("https://trilium.invalid:" + real.port(), token, renamed).appInfo();
            throw new AssertionError("host name not checked");
        } catch (TriliumClient.TriliumException e) {
            assertEquals(TriliumClient.Kind.TLS, e.kind);
            assertFalse(e.getMessage().contains(token));
        }
    }

    @Test public void otherServerEntriesStayQueued() throws Exception {
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        final JSONObject op = op("pdf:srv", "", null, "page:1:z", "T", "", "");
        op.put("server", "https://inny.example:443");
        store.enqueue(op);
        final TriliumRunner.Outcome out = run(store, client);
        assertEquals(0, out.sent);
        assertEquals(TriliumRunner.STATUS_OTHER_SERVER, store.pending().get(0).optString("status"));
        assertNull(client.getNote(TriliumNotes.bookId(parent, "pdf:srv")));
    }

    @Test public void missingParentBlocksAndKeeps() throws Exception {
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        final JSONObject op = op("pdf:par", "", null, "page:1:z", "T", "", "");
        op.put("parentId", "lbnieistnieje0001");
        store.enqueue(op);
        run(store, client);
        assertEquals(1, store.pending().size());
        assertEquals(TriliumRunner.STATUS_BLOCKED, store.pending().get(0).optString("status"));
        assertEquals(TriliumSync.BLOCKED_PARENT, store.pending().get(0).optString("reason"));
    }

    @Test public void existingCategoryIsUsedAndAmbiguityAsks() throws Exception {
        client.createNote("lbhand" + parent, parent, "Ręczna", "");
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        store.enqueue(op("pdf:cat1", "Ręczna", null, "page:1:z", "T", "", ""));
        assertEquals(1, run(store, client).sent);
        assertEquals(1, children(parent).size()); // used, not made again
        // two of the same name: asked, not guessed
        client.createNote("lbdup1" + parent, parent, "Podwójna", "");
        client.createNote("lbdup2" + parent, parent, "Podwójna", "");
        store.enqueue(op("pdf:cat2", "Podwójna", null, "page:1:z", "T", "", ""));
        run(store, client);
        final JSONObject blocked = store.pending().get(0);
        assertEquals(TriliumSync.BLOCKED_AMBIGUOUS, blocked.optString("reason"));
        assertEquals(2, blocked.optJSONArray("candidates").length());
        // the reader chose one
        blocked.getJSONObject("book").put("categoryNoteId", "lbdup2" + parent);
        blocked.put("status", TriliumRunner.STATUS_QUEUED);
        store.update(blocked);
        assertEquals(1, run(store, client).sent);
        assertEquals(1, children("lbdup2" + parent).size());
        assertEquals(0, children("lbdup1" + parent).size());
    }

    @Test public void moveKeepsTheBookAndItsClones() throws Exception {
        final TriliumStore store = new TriliumStore(tmp.newFolder());
        store.enqueue(op("pdf:mv", "Stara", "toc:0:R", "page:1:z", "T", "", ""));
        assertEquals(1, run(store, client).sent);
        final String book = TriliumNotes.bookId(parent, "pdf:mv");
        // the reader cloned the book somewhere else in Trilium
        client.createNote("lbelse" + parent, parent, "Gdzie indziej", "");
        client.createBranch(book, "lbelse" + parent);
        final JSONObject move = op("pdf:mv", "Stara", null, "", "", "", "");
        move.put("type", "move");
        move.put("move", new JSONObject().put("from", "Stara").put("to", "Nowa"));
        store.enqueue(move);
        assertEquals(1, run(store, client).sent);
        final JSONObject moved = client.getNote(book);
        final String parents = moved.optJSONArray("parentNoteIds").toString();
        assertTrue(parents.contains(TriliumNotes.categoryId(parent, "Nowa")));
        assertTrue(parents.contains("lbelse" + parent));
        assertFalse(parents.contains(TriliumNotes.categoryId(parent, "Stara")));
        assertEquals(1, children(book).size()); // the chapter came along
        // a quote after the move finds the book where it is now
        store.enqueue(op("pdf:mv", "Stara", "toc:0:R", "page:2:z", "T2", "", ""));
        assertEquals(1, run(store, client).sent);
        assertEquals(2, children(children(book).get(0).optString("noteId")).size());
    }
}
