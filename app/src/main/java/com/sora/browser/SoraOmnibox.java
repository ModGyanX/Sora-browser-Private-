package com.sora.browser;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** v8 smart omnibox: offline calculator + unit conversions, pure Java, 0ms. */
final class SoraOmnibox {
    private SoraOmnibox() {}

    static final class Answer {
        final String title; final String value;
        Answer(String t, String v) { title = t; value = v; }
    }

    private static final Pattern PERCENT_OF = Pattern.compile(
            "^\\s*(-?[0-9]*\\.?[0-9]+)\\s*%\\s+(?:of|ka)\\s+(-?[0-9]*\\.?[0-9]+)\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CONVERT = Pattern.compile(
            "^\\s*(-?[0-9]*\\.?[0-9]+)\\s*([a-z°]+)\\s+(?:to|in|me|=)\\s*([a-z°]+)\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MATH_CHARS = Pattern.compile("^[0-9+\\-*/().%\\s^]+$");

    static Answer instant(String raw) {
        if (raw == null) return null;
        String q = raw.trim();
        if (q.length() < 3 || q.length() > 80) return null;
        try {
            Matcher pm = PERCENT_OF.matcher(q);
            if (pm.matches()) {
                double pct = Double.parseDouble(pm.group(1));
                double of = Double.parseDouble(pm.group(2));
                return new Answer(q + " =", fmt(pct * of / 100.0));
            }
            Matcher cm = CONVERT.matcher(q.toLowerCase(Locale.US));
            if (cm.matches()) {
                Answer a = convert(Double.parseDouble(cm.group(1)), cm.group(2), cm.group(3));
                if (a != null) return a;
            }
            // Math: sirf tab jab operator ho aur expression pura numeric ho
            if (MATH_CHARS.matcher(q).matches()
                    && q.matches(".*[+\\-*/^%].*") && q.matches(".*[0-9].*")) {
                Parser p = new Parser(q.replace("^", "^"));
                double v = p.parse();
                if (p.atEnd() && !Double.isNaN(v) && !Double.isInfinite(v))
                    return new Answer(q + " =", fmt(v));
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static Answer convert(double v, String from, String to) {
        String f = norm(from), t = norm(to);
        if (f.equals(t)) return null;
        // Temperature
        if (isTemp(f) && isTemp(t)) {
            double c = f.equals("c") ? v : f.equals("f") ? (v - 32) * 5 / 9 : v - 273.15;
            double out = t.equals("c") ? c : t.equals("f") ? c * 9 / 5 + 32 : c + 273.15;
            return new Answer(fmt(v) + " " + label(f) + " =", fmt(out) + " " + label(t));
        }
        Double baseF = toBase(f), baseT = toBase(t);
        if (baseF == null || baseT == null || group(f) != group(t)) return null;
        double out = v * baseF / baseT;
        return new Answer(fmt(v) + " " + label(f) + " =", fmt(out) + " " + label(t));
    }
    private static String norm(String u) {
        u = u.replace("°", "");
        switch (u) {
            case "kilometer": case "kilometers": case "kilometre": case "kilometres": return "km";
            case "mile": case "miles": return "mi";
            case "meter": case "meters": case "metre": case "metres": return "m";
            case "feet": case "foot": return "ft";
            case "inch": case "inches": return "in";
            case "centimeter": case "centimeters": return "cm";
            case "kilogram": case "kilograms": case "kgs": return "kg";
            case "pound": case "pounds": case "lbs": return "lb";
            case "gram": case "grams": return "g";
            case "liter": case "liters": case "litre": case "litres": return "l";
            case "gallon": case "gallons": return "gal";
            case "celsius": return "c"; case "fahrenheit": return "f"; case "kelvin": return "k";
            default: return u;
        }
    }
    private static boolean isTemp(String u) { return u.equals("c") || u.equals("f") || u.equals("k"); }
    private static int group(String u) {
        switch (u) {
            case "km": case "mi": case "m": case "ft": case "in": case "cm": return 1;
            case "kg": case "lb": case "g": return 2;
            case "l": case "gal": case "ml": return 3;
            default: return 0;
        }
    }
    private static Double toBase(String u) { // base: m / kg / l
        switch (u) {
            case "km": return 1000.0; case "mi": return 1609.344; case "m": return 1.0;
            case "ft": return 0.3048; case "in": return 0.0254; case "cm": return 0.01;
            case "kg": return 1.0; case "lb": return 0.45359237; case "g": return 0.001;
            case "l": return 1.0; case "gal": return 3.785411784; case "ml": return 0.001;
            default: return null;
        }
    }
    private static String label(String u) {
        switch (u) {
            case "c": return "°C"; case "f": return "°F"; case "k": return "K";
            case "mi": return "miles"; case "lb": return "lbs";
            default: return u;
        }
    }
    static String fmt(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15)
            return String.format(Locale.US, "%,.0f", v);
        String s = String.format(Locale.US, "%,.6f", v);
        while (s.contains(".") && s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Recursive descent: + - * / % ^ parentheses unary. */
    private static final class Parser {
        private final String s; private int pos;
        Parser(String s) { this.s = s; }
        boolean atEnd() { skip(); return pos >= s.length(); }
        private void skip() { while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++; }
        private boolean eat(char c) { skip(); if (pos < s.length() && s.charAt(pos) == c) { pos++; return true; } return false; }
        double parse() { return expr(); }
        private double expr() {
            double v = term();
            while (true) {
                if (eat('+')) v += term();
                else if (eat('-')) v -= term();
                else return v;
            }
        }
        private double term() {
            double v = factor();
            while (true) {
                if (eat('*')) v *= factor();
                else if (eat('/')) { double d = factor(); v = d == 0 ? Double.NaN : v / d; }
                else if (eat('%')) { double d = factor(); v = d == 0 ? Double.NaN : v % d; }
                else return v;
            }
        }
        private double factor() {
            double v = unary();
            if (eat('^')) v = Math.pow(v, factor());
            return v;
        }
        private double unary() {
            if (eat('+')) return unary();
            if (eat('-')) return -unary();
            return primary();
        }
        private double primary() {
            skip();
            if (eat('(')) { double v = expr(); if (!eat(')')) throw new IllegalArgumentException(); return v; }
            int start = pos;
            boolean dot = false;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (Character.isDigit(c)) pos++;
                else if (c == '.' && !dot) { dot = true; pos++; }
                else break;
            }
            if (start == pos) throw new IllegalArgumentException();
            return Double.parseDouble(s.substring(start, pos));
        }
    }
}
