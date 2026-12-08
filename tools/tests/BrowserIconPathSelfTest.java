// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Validates the encoded icon strings in {@code BrowserIconView} without loading Android classes.
 *
 * <p>{@code BrowserIconView} extends {@code View}, so it cannot be compiled on a plain JVM. The test
 * therefore reads the actual source file and re-implements the two things that can silently corrupt
 * every icon: the {@code ALPHABET} decode table and the {@code DATA} string layout. A typo there
 * either shifts an index (wrong glyph on the wrong button) or produces a coordinate the decoder
 * cannot represent.
 */
public final class BrowserIconPathSelfTest {

    /** Commands the decoder in {@code BrowserIconView.path(int)} understands. */
    private static final String COMMANDS = "MLCZ";

    /**
     * Largest absolute coordinate an icon may use, in 1/100 grid units.
     *
     * <p>The encoder maps {@code value = (alphabetIndex - 32) * .01}, so the representable range is
     * -0.32 … 0.31 (grid -32 … 31); paths are centre-relative after {@code canvas.scale(size)}, so
     * anything beyond that would paint outside the icon box. Kept as an explicit bound so the check
     * states the contract instead of relying on the alphabet's length.
     */
    private static final int MAX_ABS_COORDINATE = 32;

    /**
     * Smallest bounding-box edge a glyph may have, in 1/100 grid units.
     *
     * <p>The current glyphs span 32–58; a hand-edited string that loses half its points (the A-08
     * failure mode: a house without its bottom edge, a ring without its arrow) collapses well below
     * this and would still parse cleanly, so the size check is what actually catches it.
     */
    private static final int MIN_GLYPH_EXTENT = 24;

    public static void main(String[] args) throws IOException {
        Path source = Paths.get(args.length == 0 ?
                "app/src/main/java/com/xinyv/median/BrowserIconView.java" : args[0]);
        String text = Files.readString(source, StandardCharsets.UTF_8);

        String alphabet = extractAlphabet(text);
        require(alphabet.length() == 64, "alphabet must decode 64 values, got " + alphabet.length());
        require(alphabet.chars().distinct().count() == 64, "alphabet has duplicate characters");

        List<String> data = extractData(text);
        require(!data.isEmpty(), "DATA array not found");

        int drawn = 0;
        for (int index = 0; index < data.size(); index++) {
            String encoded = data.get(index);
            if (encoded == null) continue;
            drawn++;
            require(!encoded.isEmpty(), "DATA[" + index + "] is an empty path");
            Extent extent = decode(encoded, alphabet, index);
            require(encoded.charAt(0) == 'M',
                    "DATA[" + index + "] must start with M, got '" + encoded.charAt(0) + "'");
            require(extent.width() >= MIN_GLYPH_EXTENT && extent.height() >= MIN_GLYPH_EXTENT,
                    "DATA[" + index + "] only spans " + extent.width() + "x" + extent.height()
                            + " /100; a glyph needs at least " + MIN_GLYPH_EXTENT + " on both axes");
        }
        require(drawn >= 27, "expected at least 27 drawn icons, found " + drawn);

        // The new state icons were appended for the site-connection / private-window chrome, so
        // their indices must sit after QR with a matching DATA slot each.
        int qr = constant(text, "QR");
        int lock = constant(text, "LOCK");
        int warn = constant(text, "WARN");
        int privacy = constant(text, "PRIVATE");
        int pageTools = constant(text, "PAGE_TOOLS");
        require(qr == 27, "QR index changed to " + qr + "; MainActivity draws QR by that value");
        require(lock == qr + 1 && warn == lock + 1 && privacy == warn + 1 && pageTools == privacy + 1,
                "LOCK/WARN/PRIVATE/PAGE_TOOLS must be QR+1…QR+4, got " + lock + "," + warn + "," + privacy + "," + pageTools);
        // CHEVRON is the last appended icon (E-15); DATA must end at the last constant.
        int chevron = constant(text, "CHEVRON");
        require(chevron == pageTools + 1, "CHEVRON must follow PAGE_TOOLS, got " + chevron);
        require(data.size() == chevron + 1,
                "DATA must have one slot per icon constant, expected " + (chevron + 1) + " got " + data.size());

        // Home / reload are the two glyphs that were unreadable below 54dp; keep them present and
        // distinct so a future edit cannot drop one back to the shared placeholder shape.
        require(data.get(constant(text, "HOME")) != null, "HOME glyph missing");
        require(data.get(constant(text, "RELOAD")) != null, "RELOAD glyph missing");
        require(!data.get(constant(text, "HOME")).equals(data.get(constant(text, "RELOAD"))),
                "HOME and RELOAD must not share a glyph");
        require(data.get(lock) != null && data.get(warn) != null, "LOCK/WARN glyphs missing");
        require(data.get(privacy) != null && data.get(pageTools) != null,
                "PRIVATE/PAGE_TOOLS glyphs missing");
        require(data.get(chevron) != null, "CHEVRON glyph missing");

        System.out.println("BrowserIconPathSelfTest passed (" + drawn + " glyphs)");
    }

    /** Mirrors {@code BrowserIconView.path(int)}: M/L take one point, C three points, Z none. */
    private static Extent decode(String encoded, String alphabet, int index) {
        int cursor = 0;
        Extent extent = new Extent();
        while (cursor < encoded.length()) {
            char command = encoded.charAt(cursor++);
            require(COMMANDS.indexOf(command) >= 0,
                    "DATA[" + index + "] has unknown command '" + command + "' at " + (cursor - 1));
            int points = command == 'Z' ? 0 : command == 'C' ? 3 : 1;
            for (int i = 0; i < points * 2; i++) {
                require(cursor < encoded.length(),
                        "DATA[" + index + "] truncated after '" + command + "'");
                char symbol = encoded.charAt(cursor++);
                int position = alphabet.indexOf(symbol);
                require(position >= 0, "DATA[" + index + "] uses '" + symbol + "' outside the alphabet");
                int coordinate = position - 32;
                require(Math.abs(coordinate) <= MAX_ABS_COORDINATE,
                        "DATA[" + index + "] coordinate " + coordinate + "/100 is outside ±"
                                + MAX_ABS_COORDINATE + "/100 (symbol '" + symbol + "')");
                if (i % 2 == 0) extent.addX(coordinate); else extent.addY(coordinate);
            }
        }
        return extent;
    }

    /** Axis-aligned bounding box of one glyph, in 1/100 grid units. */
    private static final class Extent {
        private int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        private int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;

        void addX(int value) { minX = Math.min(minX, value); maxX = Math.max(maxX, value); }

        void addY(int value) { minY = Math.min(minY, value); maxY = Math.max(maxY, value); }

        int width() { return maxX - minX; }

        int height() { return maxY - minY; }
    }

    private static String extractAlphabet(String text) {
        int start = text.indexOf("ALPHABET =");
        require(start >= 0, "ALPHABET declaration not found");
        int open = text.indexOf('"', start);
        int close = text.indexOf('"', open + 1);
        require(open >= 0 && close > open, "ALPHABET literal not found");
        return text.substring(open + 1, close);
    }

    /** Returns the DATA entries in order, with {@code null} for the gaps that stay unwritten. */
    private static List<String> extractData(String text) {
        int key = text.indexOf("String[] DATA = {");
        require(key >= 0, "DATA array not found");
        int cursor = text.indexOf('{', key) + 1;
        List<String> entries = new ArrayList<>();
        StringBuilder literal = null;
        for (; cursor < text.length(); cursor++) {
            char c = text.charAt(cursor);
            if (literal != null) {
                if (c == '"') {
                    entries.add(literal.toString());
                    literal = null;
                } else {
                    literal.append(c);
                }
                continue;
            }
            if (c == '"') {
                literal = new StringBuilder();
            } else if (c == 'n' && text.startsWith("null", cursor)) {
                entries.add(null);
                cursor += 3;
            } else if (c == '}') {
                return entries;
            }
        }
        throw new AssertionError("DATA array is not closed");
    }

    /** Reads {@code NAME = value} out of the icon constant declaration. */
    private static int constant(String text, String name) {
        int cursor = 0;
        while (true) {
            int hit = text.indexOf(name, cursor);
            require(hit >= 0, "icon constant " + name + " not found");
            int equals = text.indexOf('=', hit + name.length());
            require(equals >= 0, "icon constant " + name + " has no value");
            // Guard against matching "PAGE_TOOLS" while looking for a name that prefixes it.
            if (equals == hit + name.length() + 1 && Character.isWhitespace(text.charAt(hit + name.length()))) {
                int end = equals + 1;
                while (end < text.length() && Character.isWhitespace(text.charAt(end))) end++;
                int digits = end;
                while (digits < text.length() && Character.isDigit(text.charAt(digits))) digits++;
                require(digits > end, "icon constant " + name + " has no numeric value");
                return Integer.parseInt(text.substring(end, digits));
            }
            cursor = hit + name.length();
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private BrowserIconPathSelfTest() {}
}
