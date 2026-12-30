package com.clover.ask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One page of the wiki as plain lines: its opening, the facts in the box at the side, and its sections.
 * Pictures, recipe grids, footnotes and the link tables at the bottom are left out.
 */
final class WikiPage {

    /** A paragraph or a point ({@code text}), or a row of a table with what its other columns say in {@code sub}. */
    record Line(String text, String sub) {
        String all() { return sub.isEmpty() ? text : text + " " + sub; }
    }

    /** {@code depth} is 2 for a main heading, and more for one inside it. */
    record Part(String heading, int depth, List<Line> lines) { }

    record Fact(String name, String value) { }

    final String title;
    final List<Line> opening = new ArrayList<>();
    final List<Fact> facts = new ArrayList<>();
    final List<Part> parts = new ArrayList<>();

    private WikiPage(String title) { this.title = title; }

    // ── reading ──────────────────────────────────────────────────────────────

    /** A tag with what is in it, or words when {@code tag} is null. */
    private static final class Node {
        final String tag, attrs;
        final Node parent;
        final List<Node> in = new ArrayList<>();
        String words;

        Node(String tag, String attrs, Node parent) {
            this.tag = tag;
            this.attrs = attrs;
            this.parent = parent;
        }

        String attr(String name) {
            int i = attrs.indexOf(name + "=\"");
            if (i < 0) return "";
            int from = i + name.length() + 2, to = attrs.indexOf('"', from);
            return to < 0 ? "" : attrs.substring(from, to);
        }

        boolean is(String cls) { return (" " + attr("class") + " ").contains(" " + cls + " "); }
    }

    private static final Set<String> EMPTY = Set.of("br", "img", "hr", "wbr", "input", "link", "meta", "source", "track", "col", "area", "base", "embed"),
            SKIP = Set.of("style", "script", "sup", "figure", "figcaption", "noscript", "svg", "audio", "video", "button", "form", "math");
    private static final Set<String> SKIP_CLASS = Set.of("navbox", "infobox", "invslot", "mcui", "mcui-row", "hatnote", "msgbox", "gallery", "gallerytext", "reference", "references", "reflist",
            "mw-cite-backlink", "hidden", "toc", "mw-editsection", "noprint", "quotebox", "thumb", "navigation-not-searchable", "mw-empty-elt", "animated", "mw-broken-media", "navbar");
    /** Headings that say nothing about the game itself. */
    private static final Set<String> SKIP_PART = Set.of("navigation", "gallery", "references", "see also", "external links", "footnotes", "notes and references", "sounds", "in-game references", "videos");

    static WikiPage read(String title, String html) {
        WikiPage page = new WikiPage(title);
        Node root = tree(html);
        boxes(root, page);
        page.walk(root, new Walk());
        page.parts.removeIf(p -> SKIP_PART.contains(p.heading().toLowerCase(Locale.ROOT)));
        return page;
    }

    private static Node tree(String html) {
        Node root = new Node("root", "", null), at = root;
        int i = 0, n = html.length();
        while (i < n) {
            int lt = html.indexOf('<', i);
            if (lt < 0) lt = n;
            if (lt > i) {
                Node t = new Node(null, "", at);
                t.words = unescape(html.substring(i, lt));
                at.in.add(t);
            }
            if (lt == n) break;
            if (html.startsWith("<!--", lt)) {
                int end = html.indexOf("-->", lt);
                i = end < 0 ? n : end + 3;
                continue;
            }
            int gt = close(html, lt);
            if (gt < 0) break;
            String inside = html.substring(lt + 1, gt);
            i = gt + 1;
            if (inside.startsWith("/")) {
                String name = inside.substring(1).trim().toLowerCase(Locale.ROOT);
                // Closes the nearest one that is open. A stray one closes nothing.
                for (Node o = at; o != root; o = o.parent) if (o.tag.equals(name)) {
                    at = o.parent;
                    break;
                }
                continue;
            }
            int space = 0;
            while (space < inside.length() && (Character.isLetterOrDigit(inside.charAt(space)) || inside.charAt(space) == '-')) space++;
            String name = inside.substring(0, space).toLowerCase(Locale.ROOT);
            if (name.isEmpty()) continue;
            Node node = new Node(name, inside.substring(space), at);
            at.in.add(node);
            if (name.equals("style") || name.equals("script")) {
                int end = html.indexOf("</" + name, i);
                i = end < 0 ? n : html.indexOf('>', end) + 1;
                if (i <= 0) break;
            } else if (!EMPTY.contains(name) && !inside.endsWith("/")) at = node;
        }
        return root;
    }

    /** Where a tag ends, since a value in quotes may hold a ">". */
    private static int close(String s, int from) {
        char quote = 0;
        for (int i = from + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) { if (c == quote) quote = 0; }
            else if (c == '"' || c == '\'') quote = c;
            else if (c == '>') return i;
        }
        return -1;
    }

    private static final Map<String, String> NAMED = Map.of("amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", " ", "ndash", "-", "mdash", "-", "times", "x", "hellip", "...");

    static String unescape(String s) {
        if (s.indexOf('&') < 0) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int end = c == '&' ? s.indexOf(';', i) : -1;
            if (end < 0 || end - i > 10) { b.append(c); continue; }
            String name = s.substring(i + 1, end), known = NAMED.get(name);
            if (known != null) b.append(known);
            else if (name.startsWith("#")) try {
                int cp = name.startsWith("#x") ? Integer.parseInt(name.substring(2), 16) : Integer.parseInt(name.substring(1));
                if (Character.isValidCodePoint(cp)) b.appendCodePoint(cp);
            } catch (NumberFormatException e) { b.append(c); continue; }
            else { b.append(c); continue; }
            i = end;
        }
        return b.toString();
    }

    private static boolean skipped(Node n) {
        if (n.tag == null) return false;
        if (SKIP.contains(n.tag) || n.attrs.contains("aria-hidden=\"true\"")) return true;
        String cls = n.attr("class");
        if (cls.isEmpty()) return false;
        for (String c : cls.split("\\s+")) if (SKIP_CLASS.contains(c)) return true;
        return false;
    }

    /** What a tag says, on one line. {@code lists} is false to stop at a list inside it, whose points are read on their own. */
    private static void say(Node n, StringBuilder b, boolean lists) {
        if (n.tag == null) { b.append(n.words); return; }
        if (skipped(n) || !lists && (n.tag.equals("ul") || n.tag.equals("ol") || n.tag.equals("table") || n.tag.equals("dl"))) return;
        if (n.tag.equals("br")) { b.append(", "); return; }
        boolean block = n.tag.equals("li") || n.tag.equals("p") || n.tag.equals("div") || n.tag.equals("tr") || n.tag.equals("dd");
        if (n.tag.equals("li") && !b.isEmpty() && !b.toString().endsWith(", ")) b.append(", ");
        else if (block) b.append(' ');
        for (Node c : n.in) say(c, b, lists);
        if (block) b.append(' ');
    }

    /** The wiki's icons are letters of its own font, which would show here as boxes. */
    static String clean(CharSequence s) {
        StringBuilder b = new StringBuilder();
        s.chars().forEach(c -> {
            if (c >= 0xE000 && c <= 0xF8FF || c == 0x200B || c == 0x200C || c == 0x200D || c == 0xFEFF || c == 0xAD || c == 0xFE0E || c == 0xFE0F) return;
            b.append(Character.isWhitespace(c) || c == 0xA0 || c == 0x202F || c >= 0x2000 && c <= 0x200A ? ' ' : c == 0x2013 || c == 0x2014 ? '-' : c == 0x2019 ? '\'' : (char) c);
        });
        return b.toString().replaceAll(" +", " ").replaceAll("(?:, )+(?=, )", "").replaceAll("([.:;,!?]) ?,(?= )", "$1").replaceAll(" ([,.;:)!?%])", "$1").replaceAll("\\( ", "(").replaceAll("\\(\\)", "").replaceAll("^[\\s,]+|[\\s,]+$", "").trim();
    }

    private static String said(Node n, boolean lists) {
        StringBuilder b = new StringBuilder();
        for (Node c : n.in) say(c, b, lists);
        return clean(b);
    }

    private static void boxes(Node n, WikiPage page) {
        if (n.tag != null && n.is("infobox-row-container")) {
            String name = "", value = "";
            for (Node c : n.in) {
                if (c.is("infobox-row-label")) name = said(c, true);
                if (c.is("infobox-row-value")) value = said(c, true);
            }
            String key = name, is = value;
            if (!name.isEmpty() && !value.isEmpty() && value.length() < 160 && page.facts.size() < 24 && page.facts.stream().noneMatch(f -> f.name().equals(key) && f.value().equals(is))) page.facts.add(new Fact(name, value));
            return;
        }
        if (n.tag != null && n.is("navbox")) return;
        for (Node c : n.in) boxes(c, page);
    }

    private static final class Walk { List<Line> into; }

    private void walk(Node n, Walk w) {
        if (w.into == null) w.into = opening;
        for (Node c : n.in) {
            if (c.tag == null) {
                // Words on their own between blocks.
                String loose = clean(c.words);
                if (loose.length() > 30) add(w, loose, "");
                continue;
            }
            if (skipped(c)) continue;
            switch (c.tag) {
                case "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    String heading = said(c, true);
                    if (heading.isEmpty()) break;
                    List<Line> lines = new ArrayList<>();
                    parts.add(new Part(heading, c.tag.charAt(1) - '0', lines));
                    w.into = lines;
                }
                case "p", "dd", "dt", "blockquote" -> {
                    add(w, said(c, false), "");
                    lists(c, w);
                }
                case "li" -> {
                    add(w, said(c, false), "");
                    lists(c, w);
                }
                case "table" -> table(c, w);
                default -> walk(c, w);
            }
        }
    }

    private void lists(Node n, Walk w) {
        for (Node c : n.in) {
            if (c.tag == null || skipped(c)) continue;
            if (c.tag.equals("ul") || c.tag.equals("ol") || c.tag.equals("dl")) walk(c, w);
            else if (c.tag.equals("table")) table(c, w);
            else lists(c, w);
        }
    }

    /** Notes from the wiki's editors about the page. */
    private static final Pattern NOTICE = Pattern.compile("^(?:This (?:article|section|page) (?:needs|is a disambiguation|is a stub|may|has been)|See more stubs|Dates and times based|If an? .*link led|led you here|Please help)");

    private static void add(Walk w, String text, String sub) {
        if (text.length() < 2 || w.into.size() > 400 || NOTICE.matcher(text).find()) return;
        Line line = new Line(text, sub);
        if (!w.into.contains(line)) w.into.add(line);
    }

    private static void rows(Node n, List<Node> out) {
        for (Node c : n.in) {
            if (c.tag == null) continue;
            if (c.tag.equals("tr")) out.add(c);
            else if (!c.tag.equals("table")) rows(c, out);
        }
    }

    private static int span(Node cell, String name) {
        try { return Math.clamp(Integer.parseInt(cell.attr(name).trim()), 1, 60); } catch (NumberFormatException e) { return 1; }
    }

    /** Each row becomes a line: its first column, then the others with their headings. */
    private void table(Node table, Walk w) {
        List<Node> rows = new ArrayList<>();
        rows(table, rows);
        // A table used only to set things side by side has nothing to line up.
        if (rows.stream().allMatch(r -> r.in.stream().filter(c -> c.tag != null).count() < 2)) { for (Node r : rows) for (Node c : r.in) if (c.tag != null) walk(c, w); return; }
        Map<Integer, String> heads = new HashMap<>(), down = new HashMap<>();
        Map<Integer, Integer> left = new HashMap<>();
        for (Node r : rows) {
            List<String> cells = new ArrayList<>();
            boolean head = true;
            int col = 0;
            for (Node c : r.in) {
                if (c.tag == null || !c.tag.equals("td") && !c.tag.equals("th")) continue;
                while (left.getOrDefault(col, 0) > 0) {
                    cells.add(down.get(col));
                    left.merge(col, -1, Integer::sum);
                    col++;
                }
                String text = said(c, true);
                head &= c.tag.equals("th");
                int wide = span(c, "colspan"), tall = span(c, "rowspan");
                for (int k = 0; k < wide; k++, col++) {
                    cells.add(k == 0 ? text : "");
                    if (tall > 1) {
                        down.put(col, k == 0 ? text : "");
                        left.put(col, tall - 1);
                    }
                }
            }
            for (; left.getOrDefault(col, 0) > 0; col++) {
                cells.add(down.get(col));
                left.merge(col, -1, Integer::sum);
            }
            if (head) {
                if (cells.stream().filter(s -> !s.isEmpty()).count() > 1) for (int i = 0; i < cells.size(); i++) heads.put(i, cells.get(i));
                else if (!cells.isEmpty()) add(w, clean(String.join(" ", cells)), "");
                continue;
            }
            // Its headings again, at the bottom of a long table.
            int same = 0, full = 0;
            for (int i = 0; i < cells.size(); i++) if (!cells.get(i).isEmpty()) {
                full++;
                if (cells.get(i).equals(heads.get(i))) same++;
            }
            if (same > 1 && same * 2 >= full) continue;
            String first = "";
            StringBuilder rest = new StringBuilder();
            for (int i = 0; i < cells.size(); i++) {
                String cell = cells.get(i);
                if (cell.isEmpty()) continue;
                if (first.isEmpty()) {
                    // "5" alone says little without what it counts.
                    first = cell.length() < 4 && !heads.getOrDefault(i, "").isEmpty() ? heads.get(i) + " " + cell : cell;
                    continue;
                }
                if (!rest.isEmpty()) rest.append(" · ");
                String head_ = heads.getOrDefault(i, "");
                rest.append(head_.isEmpty() || head_.length() > 40 ? cell : head_ + ": " + cell);
            }
            add(w, first, rest.toString());
        }
    }
}
