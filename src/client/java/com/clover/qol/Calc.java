package com.clover.qol;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * The calculator's arithmetic: a line of text in, a number out.
 *
 * Reads what people type rather than one strict form: 2pi and 3(4+1) multiply, 1,234,567 is one
 * number, 12.5m and 40k are SkyBlock prices, and 200+10% is 220 as on any pocket calculator.
 */
public final class Calc {
    /** What is wrong, in words for the player. */
    public static final class Mistake extends RuntimeException {
        Mistake(String message) { super(message, null, false, false); }
    }

    private static final int DEEPEST = 200;

    private final String s;
    private final boolean degrees;
    private final double ans;
    private int at, depth;
    /** Whether the value just read was a bare percentage, which + and - take of what is before it. */
    private boolean percent;

    private Calc(String s, boolean degrees, double ans) {
        this.s = s;
        this.degrees = degrees;
        this.ans = ans;
    }

    public static double solve(String text, boolean degrees, double ans) {
        String s = text.replaceAll("(?<=\\d),(?=\\d{3}(\\D|$))", "").replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) throw new Mistake("Type something first");
        Calc c = new Calc(s, degrees, ans);
        double v = c.sum();
        c.space();
        if (c.at < s.length()) throw new Mistake(s.charAt(c.at) == ')' ? "One ) too many" : "Can't read \"" + c.rest() + "\"");
        if (Double.isNaN(v)) throw new Mistake("No real answer");
        if (Double.isInfinite(v)) throw new Mistake("Too big");
        return v == 0 ? 0 : v;
    }

    private String rest() { return s.length() - at > 10 ? s.substring(at, at + 10) + "..." : s.substring(at); }

    private void space() { while (at < s.length() && s.charAt(at) == ' ') at++; }

    private char peek() {
        space();
        return at < s.length() ? s.charAt(at) : 0;
    }

    private boolean take(String any) {
        char c = peek();
        if (c == 0 || any.indexOf(c) < 0) return false;
        at++;
        return true;
    }

    private double sum() {
        if (++depth > DEEPEST) throw new Mistake("Too many brackets");
        double v = product();
        while (true) {
            boolean plus = take("+");
            if (!plus && !take("-−–")) break;
            double r = product();
            if (percent) r *= v;
            v = plus ? v + r : v - r;
            percent = false;
        }
        depth--;
        return v;
    }

    private double product() {
        double v = signed();
        while (true) {
            if (take("*×·xX")) v *= signed();
            else if (take("/÷")) {
                double by = signed();
                if (by == 0) throw new Mistake("Can't divide by zero");
                v /= by;
            } else if (starts(peek())) {
                // 1.2.3 and 1 2 are slips, not a multiplication.
                String before = s.substring(0, at).stripTrailing();
                if ((Character.isDigit(peek()) || peek() == '.') && ".0123456789".indexOf(before.charAt(before.length() - 1)) >= 0)
                    throw new Mistake("Can't read \"" + rest() + "\"");
                v *= power();
            } else return v;
            percent = false;
        }
    }

    /** What can follow a value with nothing between them, and multiplies it. */
    private static boolean starts(char c) { return c == '(' || c == '√' || c == 'π' || Character.isLetterOrDigit(c) || c == '.'; }

    /** Below powers, so -2^2 is -4. */
    private double signed() {
        boolean minus = false;
        while (true) {
            if (take("-−–")) minus = !minus;
            else if (!take("+")) break;
        }
        double v = power();
        return minus ? -v : v;
    }

    private double power() {
        double v = after(value());
        if (!take("^")) return v;
        // From the right: 2^3^2 is 2^9.
        if (++depth > DEEPEST) throw new Mistake("Too many powers");
        double by = signed();
        depth--;
        percent = false;
        if (v == 0 && by < 0) throw new Mistake("Can't divide by zero");
        return Math.pow(v, by);
    }

    private double after(double v) {
        percent = false;
        while (true) {
            if (take("!")) {
                if (v < 0 || v != Math.rint(v)) throw new Mistake("! needs a whole number");
                if (v > 170) throw new Mistake("Too big");
                double f = 1;
                for (int i = 2; i <= v; i++) f *= i;
                v = f;
                percent = false;
            } else if (take("%")) {
                v /= 100;
                percent = true;
            } else if (take("²")) v *= v;
            else if (take("³")) v = v * v * v;
            else return v;
        }
    }

    private double value() {
        char c = peek();
        if (c == 0) throw new Mistake("Not finished");
        if (take("(")) return inside();
        if (take("√")) return Math.sqrt(root("√"));
        if (take("π")) return Math.PI;
        if (Character.isDigit(c) || c == '.') return number();
        if (Character.isLetter(c)) return word();
        throw new Mistake("Something is missing before \"" + c + "\"");
    }

    /** After an opening bracket. The last ones may be left out, as on a real calculator. */
    private double inside() {
        double v = sum();
        if (!take(")") && peek() != 0) throw new Mistake("Can't read \"" + rest() + "\"");
        percent = false;
        return v;
    }

    private double root(String name) {
        double v = argument(name);
        if (v < 0) throw new Mistake("No real answer");
        return v;
    }

    private double argument(String name) {
        if (take("(")) return inside();
        if (peek() == 0) throw new Mistake("Not finished");
        // sin 30 and √9 without brackets take just the next value.
        if (++depth > DEEPEST) throw new Mistake("Too many brackets");
        double v = take("-−–") ? -power() : power();
        depth--;
        return v;
    }

    private double number() {
        int from = at;
        while (at < s.length() && Character.isDigit(s.charAt(at))) at++;
        if (at < s.length() && s.charAt(at) == '.') {
            at++;
            while (at < s.length() && Character.isDigit(s.charAt(at))) at++;
        }
        // 1.5E9 and 1.5e9. With a sign it has to be a capital, because 2e-1 may be twice e less one.
        if (at + 1 < s.length() && (s.charAt(at) == 'E' || s.charAt(at) == 'e')) {
            int d = at + 1;
            if (s.charAt(at) == 'E' && "+-−".indexOf(s.charAt(d)) >= 0) d++;
            if (d < s.length() && Character.isDigit(s.charAt(d))) {
                at = d;
                while (at < s.length() && Character.isDigit(s.charAt(at))) at++;
            }
        }
        double v;
        try {
            v = Double.parseDouble(s.substring(from, at).replace('−', '-'));
        } catch (NumberFormatException e) {
            throw new Mistake("Can't read \"" + s.substring(from, at) + "\"");
        }
        // 40k, 12.5m, 1.2b, when no other letter follows.
        if (at < s.length() && (at + 1 == s.length() || !Character.isLetter(s.charAt(at + 1)))) {
            double times = switch (Character.toLowerCase(s.charAt(at))) { case 'k' -> 1e3; case 'm' -> 1e6; case 'b' -> 1e9; case 't' -> 1e12; default -> 0; };
            if (times > 0) {
                at++;
                v *= times;
            }
        }
        return v;
    }

    private static final String[] WORDS = {"asinh", "acosh", "atanh", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "asin", "acos", "atan",
            "sqrt", "cbrt", "sin", "cos", "tan", "log", "exp", "abs", "ans", "ln", "pi", "e"};

    /** The longest name that fits, so pie is pi times e. */
    private double word() {
        String low = s.substring(at).toLowerCase(Locale.ROOT);
        for (String w : WORDS) {
            if (!low.startsWith(w)) continue;
            at += w.length();
            return switch (w) {
                case "pi" -> Math.PI;
                case "e" -> Math.E;
                case "ans" -> ans;
                case "sqrt" -> Math.sqrt(root(w));
                case "cbrt" -> Math.cbrt(argument(w));
                case "abs" -> Math.abs(argument(w));
                case "exp" -> Math.exp(argument(w));
                case "ln" -> Math.log(positive(argument(w)));
                case "log" -> Math.log10(positive(argument(w)));
                case "sin" -> neat(Math.sin(in(argument(w))));
                case "cos" -> neat(Math.cos(in(argument(w))));
                case "tan" -> {
                    double a = in(argument(w));
                    if (neat(Math.cos(a)) == 0) throw new Mistake("tan has no answer there");
                    yield neat(Math.tan(a));
                }
                case "asin", "arcsin" -> out(Math.asin(argument(w)));
                case "acos", "arccos" -> out(Math.acos(argument(w)));
                case "atan", "arctan" -> out(Math.atan(argument(w)));
                case "sinh" -> Math.sinh(argument(w));
                case "cosh" -> Math.cosh(argument(w));
                case "tanh" -> Math.tanh(argument(w));
                case "asinh" -> { double x = argument(w); yield Math.signum(x) * Math.log(Math.abs(x) + Math.sqrt(x * x + 1)); }
                case "acosh" -> { double x = argument(w); yield Math.log(x + Math.sqrt(x * x - 1)); }
                default -> { double x = argument(w); yield .5 * Math.log((1 + x) / (1 - x)); }
            };
        }
        throw new Mistake("Can't read \"" + rest() + "\"");
    }

    private static double positive(double v) {
        if (v <= 0) throw new Mistake("Logs need more than zero");
        return v;
    }

    private double in(double v) { return degrees ? Math.toRadians(v) : v; }
    private double out(double v) { return degrees ? Math.toDegrees(v) : v; }

    /** sin 180° is 0, not the last bit of a rounding error. */
    private static double neat(double v) { return Math.abs(v) < 1e-15 ? 0 : v; }

    /** Up to twelve digits, or all of a whole number; very large and small ones as 1.5E20. */
    public static String show(double v, boolean commas) {
        if (v == 0) return "0";
        double size = Math.abs(v);
        if (v == Math.rint(v) && size < 1e15) return String.format(Locale.ROOT, commas ? "%,d" : "%d", (long) v);
        BigDecimal d = new BigDecimal(v).round(new MathContext(12, RoundingMode.HALF_UP)).stripTrailingZeros();
        if (size >= 1e15 || size < 1e-6) {
            int power = d.precision() - d.scale() - 1;
            return d.movePointLeft(power).stripTrailingZeros().toPlainString() + "E" + power;
        }
        String plain = d.toPlainString();
        if (!commas) return plain;
        int dot = plain.indexOf('.');
        String whole = dot < 0 ? plain : plain.substring(0, dot);
        return whole.replaceAll("(?<=\\d)(?=(\\d{3})+$)", ",") + (dot < 0 ? "" : plain.substring(dot));
    }
}
