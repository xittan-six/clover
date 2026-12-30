package com.clover.ask;

import java.util.ArrayList;
import java.util.List;

/** What the search says back: a headline, the short answer, and the rows that back it up. */
public final class Answer {

    public enum Tone { PLAIN, GOOD, BAD, DIM }

    /** Something to press. {@code value} is another question, an item's id, a command or a web address. GUIDE is the Talisman Guide, at one of them or at the top. */
    public record Act(String label, Kind kind, String value) { }

    public enum Kind { ASK, RECIPE, COMMAND, LINK, GUIDE }

    /** One line, with an item's picture if {@code icon} is its id. */
    public record Row(String icon, String text, String value, String sub, Tone tone, Act click) {
        static Row of(String icon, String text, String value, String sub) {
            return new Row(icon, text, value, sub, Tone.PLAIN, null);
        }

        Row tone(Tone t) { return new Row(icon, text, value, sub, t, click); }

        Row click(Act a) { return new Row(icon, text, value, sub, tone, a); }
    }

    public record Section(String heading, List<Row> rows) { }

    public final String title;
    /** The item it is about, or null. */
    public final String icon;
    /** The answer itself, in a sentence or two each. */
    public final List<String> says = new ArrayList<>();
    public final List<Section> sections = new ArrayList<>();
    /** What it assumes and what it leaves out, in small print. */
    public final List<String> notes = new ArrayList<>();
    public final List<Act> acts = new ArrayList<>();
    /** Prices are on their way, and the answer is worked out again when they come. */
    public boolean waiting;
    /** The wiki is being read, and what it says is added when it comes. */
    public boolean reading;
    /** Whether another kind of profile would get another answer. */
    boolean depends;
    /** False when the question was not understood. */
    public boolean found = true;

    Answer(String title, String icon) {
        this.title = title;
        this.icon = icon;
    }

    List<Row> section(String heading) {
        List<Row> rows = new ArrayList<>();
        sections.add(new Section(heading, rows));
        return rows;
    }

    /** All of it as text, for the tests and for reading aloud. */
    public String text() {
        StringBuilder b = new StringBuilder(title);
        for (String s : says) b.append("\n> ").append(s);
        for (Section s : sections) {
            if (s.rows().isEmpty()) continue;
            b.append("\n[").append(s.heading()).append(']');
            for (Row r : s.rows()) {
                b.append("\n  ").append(r.text());
                if (!r.value().isEmpty()) b.append(" = ").append(r.value());
                if (!r.sub().isEmpty()) b.append(" (").append(r.sub()).append(')');
            }
        }
        for (String s : notes) b.append("\n* ").append(s);
        for (Act a : acts) b.append("\n{").append(a.label()).append(": ").append(a.value()).append('}');
        return b.toString();
    }
}
