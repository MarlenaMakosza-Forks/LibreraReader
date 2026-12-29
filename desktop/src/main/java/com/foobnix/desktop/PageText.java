package com.foobnix.desktop;

import com.artifex.mupdf.fitz.Rect;
import com.artifex.mupdf.fitz.StructuredText;

import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A page's words, built as the Android app builds them (MuPdfPage.getText_116): MuPDF's structured
 * text, characters joined into words at spaces, a space word between words and an empty one at the
 * end of each line, every rectangle normalized to the page (0..1). So the rectangles a selection
 * gives here are the ones the phone gives for the same words, and so is the quote's PDF location.
 */
public final class PageText {

    public static final class Word {
        public String w = "";
        public float l, t, r, b;
        public boolean empty = true;
        public int block;
        /** Offset of this word in the chapter's text without white space (EPUB anchors); set by BookDoc. */
        public int at;

        boolean isSpace() {
            return w.trim().isEmpty();
        }

        void add(float x0, float y0, float x1, float y1, int c) {
            if (empty) {
                l = x0; t = y0; r = x1; b = y1;
                empty = x1 <= x0 && y1 <= y0;
            } else {
                l = Math.min(l, x0); t = Math.min(t, y0); r = Math.max(r, x1); b = Math.max(b, y1);
            }
            w += new String(Character.toChars(c));
        }

        public Rectangle2D.Float rect() {
            return new Rectangle2D.Float(l, t, r - l, b - t);
        }
    }

    public final List<Word> words = new ArrayList<Word>();
    /** Characters of the page's text without white space or soft hyphens. */
    public int strippedLength;
    /** Where the page starts in its chapter's stripped text (EPUB), set by BookDoc. */
    public int chapterStart;
    public int chapter;

    public static PageText of(final StructuredText st, final Rect bounds) {
        final List<float[]> chars = new ArrayList<float[]>();
        final List<Integer> blocks = new ArrayList<Integer>();
        int blockNo = 0;
        for (StructuredText.TextBlock block : st.getBlocks()) {
            blockNo++;
            if (block.lines == null) {
                continue;
            }
            for (StructuredText.TextLine line : block.lines) {
                for (StructuredText.TextChar ch : line.chars) {
                    final Rect r = ch.quad.toRect();
                    chars.add(new float[]{r.x0, r.y0, r.x1, r.y1, ch.c});
                    blocks.add(blockNo);
                }
                chars.add(new float[]{0, 0, 0, 0, ' '}); // the end of the line, as the native side adds it
                blocks.add(blockNo);
            }
        }
        final PageText pt = new PageText();
        final List<Integer> keep = withoutOverprint(chars);
        final float bw = bounds.x1 - bounds.x0;
        final float bh = bounds.y1 - bounds.y0;
        Word tw = new Word();
        for (int i : keep) {
            final float[] c = chars.get(i);
            final int block = blocks.get(i);
            final boolean empty = c[2] <= c[0] && c[3] <= c[1];
            // normalized only when the rectangle is real: an empty one stays empty, as on the phone
            final float x0 = empty ? 0 : (c[0] - bounds.x0) / bw, y0 = empty ? 0 : (c[1] - bounds.y0) / bh;
            final float x1 = empty ? 0 : (c[2] - bounds.x0) / bw, y1 = empty ? 0 : (c[3] - bounds.y0) / bh;
            if ((int) c[4] == ' ') {
                if (tw.w.length() > 0) {
                    pt.words.add(tw);
                    tw = new Word();
                }
                final Word space = new Word();
                space.add(x0, y0, x1, y1, ' ');
                space.block = block;
                pt.words.add(space);
            } else {
                tw.block = block;
                tw.add(x0, y0, x1, y1, (int) c[4]);
            }
        }
        if (tw.w.length() > 0) {
            pt.words.add(tw);
        }
        for (Word w : pt.words) {
            pt.strippedLength += stripped(w.w).length();
        }
        return pt;
    }

    /** MuPdfPage.withoutOverprint: a character drawn again within a tenth of its height is a copy. */
    static List<Integer> withoutOverprint(final List<float[]> chars) {
        final Map<Integer, List<float[]>> placed = new HashMap<Integer, List<float[]>>();
        final List<Integer> res = new ArrayList<Integer>(chars.size());
        for (int i = 0; i < chars.size(); i++) {
            final float[] tc = chars.get(i);
            final float tolerance = (tc[3] - tc[1]) * 0.1f;
            if ((int) tc[4] == ' ' || tolerance <= 0) {
                res.add(i);
                continue;
            }
            final List<float[]> same = placed.computeIfAbsent((int) tc[4], k -> new ArrayList<float[]>());
            boolean copy = false;
            for (float[] before : same) {
                if (Math.abs(before[0] - tc[0]) < tolerance && Math.abs(before[3] - tc[3]) < tolerance) {
                    copy = true;
                    break;
                }
            }
            if (!copy) {
                same.add(tc);
                res.add(i);
            }
        }
        return res;
    }

    public static String stripped(final String s) {
        final StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            if (!Character.isWhitespace(c) && c != '\u00AD' && c != '\u00A0') {
                out.append(c);
            }
        }
        return out.toString();
    }

    // ---- hit testing and selection ----

    /** The word under a point of the page (0..1), or the nearest one; -1 on a page without words. */
    public int wordAt(final float x, final float y) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < words.size(); i++) {
            final Word w = words.get(i);
            if (w.empty || w.isSpace()) {
                continue;
            }
            final double dx = x < w.l ? w.l - x : x > w.r ? x - w.r : 0;
            final double dy = y < w.t ? w.t - y : y > w.b ? y - w.b : 0;
            // a line above or below is farther than any word beside the point on its own line
            final double d = dx + dy * 8;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** Whether the point is on a word itself (not just near one). */
    public boolean onWord(final float x, final float y) {
        final int i = wordAt(x, y);
        if (i < 0) {
            return false;
        }
        final Word w = words.get(i);
        return x >= w.l && x <= w.r && y >= w.t && y <= w.b;
    }

    public List<Word> range(final int a, final int b) {
        final int from = Math.max(0, Math.min(a, b)), to = Math.min(words.size() - 1, Math.max(a, b));
        return from > to ? new ArrayList<Word>() : new ArrayList<Word>(words.subList(from, to + 1));
    }

    /** The words of the block (paragraph) the word is in, as first and last index. */
    public int[] blockOf(final int i) {
        final int block = words.get(i).block;
        int a = i, b = i;
        while (a > 0 && words.get(a - 1).block == block) {
            a--;
        }
        while (b < words.size() - 1 && words.get(b + 1).block == block) {
            b++;
        }
        while (a < b && (words.get(a).isSpace())) {
            a++;
        }
        while (b > a && (words.get(b).isSpace())) {
            b--;
        }
        return new int[]{a, b};
    }

    /** The text the words spell: a word cut by a soft hyphen at a line's end is joined again. */
    public static String textOf(final List<Word> words) {
        final StringBuilder out = new StringBuilder();
        boolean joinNext = false;
        for (Word w : words) {
            if (w.isSpace()) {
                if (!joinNext && out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                    out.append(' ');
                }
                continue;
            }
            String s = w.w;
            joinNext = s.endsWith("\u00AD");
            s = s.replace("\u00AD", "");
            out.append(s);
        }
        return out.toString().replaceAll("\\s+", " ").trim();
    }

    /** AnnotationsFinder.mergeLines: the words' rectangles joined into one per line. */
    public static List<Rectangle2D.Float> mergeLines(final List<Word> words) {
        final List<Rectangle2D.Float> lines = new ArrayList<Rectangle2D.Float>();
        Rectangle2D.Float line = null;
        for (Word w : words) {
            if (w.r - w.l <= 0 && w.b - w.t <= 0) {
                continue;
            }
            if (line != null && Math.abs(line.y - w.t) < 0.001f) {
                line.add(w.rect());
            } else {
                line = w.rect();
                lines.add(line);
            }
        }
        return lines;
    }

    /** AnnotationsFinder.write: "l,t,r,b;..." with four decimals, the form marks and quotes keep. */
    public static String write(final List<Rectangle2D.Float> rects) {
        final StringBuilder out = new StringBuilder();
        for (Rectangle2D.Float r : rects) {
            if (out.length() > 0) {
                out.append(';');
            }
            out.append(round(r.x)).append(',').append(round(r.y)).append(',')
                    .append(round(r.x + r.width)).append(',').append(round(r.y + r.height));
        }
        return out.toString();
    }

    private static String round(final float value) {
        return String.valueOf(Math.round(value * 10000f) / 10000f);
    }

    public static List<Rectangle2D.Float> parse(final String text) {
        final List<Rectangle2D.Float> rects = new ArrayList<Rectangle2D.Float>();
        if (text == null || text.isEmpty()) {
            return rects;
        }
        for (String part : text.split(";")) {
            final String[] n = part.split(",");
            if (n.length == 4) {
                try {
                    final float l = Float.parseFloat(n[0]), t = Float.parseFloat(n[1]);
                    rects.add(new Rectangle2D.Float(l, t, Float.parseFloat(n[2]) - l, Float.parseFloat(n[3]) - t));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return rects;
    }

    /** The words whose chapter offsets fall in [from, to) (EPUB anchors), as first and last index. */
    public int[] wordsIn(final int from, final int to) {
        int a = -1, b = -1;
        for (int i = 0; i < words.size(); i++) {
            final Word w = words.get(i);
            if (w.isSpace()) {
                continue;
            }
            final int end = w.at + stripped(w.w).length();
            if (end > from && w.at < to) {
                if (a < 0) {
                    a = i;
                }
                b = i;
            }
        }
        return a < 0 ? null : new int[]{a, b};
    }
}
