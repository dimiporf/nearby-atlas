package org.nearbyatlas;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Converts supported text characters to and from the app's Morse symbol table. */
final class MorseCode {
    // Keep SYMBOLS in the same character order as LETTERS for direct index-based lookup.
    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.,?/'!-()@";
    private static final String[] SYMBOLS = (
            ".- -... -.-. -.. . ..-. --. .... .. .--- -.- .-.. -- -. --- .--. --.- .-. ... - ..- ...- .-- -..- -.-- --.. "
            + "----- .---- ..--- ...-- ....- ..... -.... --... ---.. ----. "
            + ".-.-.- --..-- ..--.. -..-. .----. -.-.-- -....- -.--. -.--.- .--.-."
    ).split(" ");

    static List<String> encode(String text) {
        List<String> result = new ArrayList<>();
        boolean gap = false;
        for (char letter : text.toUpperCase(Locale.ROOT).toCharArray()) {
            if (Character.isWhitespace(letter)) {
                gap = !result.isEmpty();
                continue;
            }
            int index = LETTERS.indexOf(letter);
            if (index < 0) throw new IllegalArgumentException("Unsupported character: " + letter);
            // A slash is kept as a separate token so playback can insert the longer word gap.
            if (gap) result.add("/");
            result.add(SYMBOLS[index]);
            gap = false;
        }
        return result;
    }

    static char decode(String symbol) {
        for (int i = 0; i < SYMBOLS.length; i++) {
            if (SYMBOLS[i].equals(symbol)) return LETTERS.charAt(i);
        }
        return '?';
    }
}
