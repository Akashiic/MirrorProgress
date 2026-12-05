package com.akashic.mirrorprogress.command.chat;

/**
 * Pixel widths of Minecraft 1.7.10's default chat font, as its {@code FontRenderer} computes them: the 256 glyphs of
 * {@code ascii.png} (measured from the 1.7.10 client's own texture) and the few symbols this plugin uses from the
 * unicode pages ({@code glyph_sizes.bin}). Every width already includes the 1px gap after the glyph.
 */
final class ChatFont {

    /** Width of the chat at its default setting (Opções → Chat → Largura: 320px). */
    static final int CHAT_WIDTH = 320;

    private static final String CHARSET =
        "\u00c0\u00c1\u00c2\u00c8\u00ca\u00cb\u00cd\u00d3\u00d4\u00d5\u00da\u00df\u00e3\u00f5\u011f\u0130\u0131\u0152\u0153\u015e\u015f\u0174\u0175\u017e\u0207\u0000\u0000\u0000\u0000\u0000\u0000\u0000"
        + " !\"#$%&'()*+,-./0123456789:;<=>?"
        + "@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_"
        + "`abcdefghijklmnopqrstuvwxyz{|}~\u0000"
        + "\u00c7\u00fc\u00e9\u00e2\u00e4\u00e0\u00e5\u00e7\u00ea\u00eb\u00e8\u00ef\u00ee\u00ec\u00c4\u00c5\u00c9\u00e6\u00c6\u00f4\u00f6\u00f2\u00fb\u00f9\u00ff\u00d6\u00dc\u00f8\u00a3\u00d8\u00d7\u0192"
        + "\u00e1\u00ed\u00f3\u00fa\u00f1\u00d1\u00aa\u00ba\u00bf\u00ae\u00ac\u00bd\u00bc\u00a1\u00ab\u00bb\u2591\u2592\u2593\u2502\u2524\u2561\u2562\u2556\u2555\u2563\u2551\u2557\u255d\u255c\u255b\u2510"
        + "\u2514\u2534\u252c\u251c\u2500\u253c\u255e\u255f\u255a\u2554\u2569\u2566\u2560\u2550\u256c\u2567\u2568\u2564\u2565\u2559\u2558\u2552\u2553\u256b\u256a\u2518\u250c\u2588\u2584\u258c\u2590\u2580"
        + "\u03b1\u03b2\u0393\u03c0\u03a3\u03c3\u03bc\u03c4\u03a6\u0398\u03a9\u03b4\u221e\u2205\u2208\u2229\u2261\u00b1\u2265\u2264\u2320\u2321\u00f7\u2248\u00b0\u2219\u00b7\u221a\u207f\u00b2\u25a0\u0000";

    private static final byte[] WIDTHS = {
        6, 6, 6, 6, 6, 6, 4, 6, 6, 6, 6, 6, 6, 6, 6, 4, 4, 6, 7, 6, 6, 6, 6, 6, 6, 1, 1, 1, 1, 1, 1, 1,
        4, 2, 5, 6, 6, 6, 6, 3, 5, 5, 5, 6, 2, 6, 2, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 2, 2, 5, 6, 5, 6,
        7, 6, 6, 6, 6, 6, 6, 6, 6, 4, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 4, 6, 4, 6, 6,
        3, 6, 6, 6, 6, 6, 5, 6, 6, 2, 6, 5, 3, 6, 6, 6, 6, 6, 6, 6, 4, 6, 6, 6, 6, 6, 6, 5, 2, 5, 7, 6,
        6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 4, 6, 3, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 4, 6,
        6, 3, 6, 6, 6, 6, 6, 6, 6, 7, 6, 6, 6, 2, 6, 6, 8, 9, 9, 6, 6, 6, 8, 8, 6, 8, 8, 8, 8, 8, 6, 6,
        9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 6, 9, 9, 9, 5, 9, 9,
        8, 7, 7, 8, 7, 8, 8, 8, 7, 8, 8, 7, 9, 9, 6, 7, 7, 7, 7, 7, 9, 6, 7, 8, 7, 6, 6, 9, 7, 6, 7, 1,
    };

    private static final String SYMBOLS = "\u2726\u2714\u2716\u2727\u2756\u25cf\u25c6\u25b8\u2022\u2605\u26a0\u270e\u276f\u203a\u2039\u2192\u2190\u21b3";
    private static final byte[] SYMBOL_WIDTHS = {9, 9, 9, 9, 9, 4, 4, 3, 3, 4, 9, 9, 4, 2, 2, 4, 4, 3};

    /** Characters outside both tables (other alphabets) are counted wide, so a line never overflows. */
    private static final int UNKNOWN = 8;

    private ChatFont() {
    }

    static int width(char c, boolean bold) {
        int width;
        if (c == ' ') {
            width = 4;
        } else {
            int index = c == 0 ? -1 : CHARSET.indexOf(c);
            if (index >= 0) {
                width = WIDTHS[index];
            } else {
                int symbol = SYMBOLS.indexOf(c);
                width = symbol >= 0 ? SYMBOL_WIDTHS[symbol] : UNKNOWN;
            }
        }
        return bold ? width + 1 : width;
    }

    /**
     * Rendered width of a legacy text: {@code §l} adds 1px per character until a colour or {@code §r}, exactly as
     * the server's chat conversion starts a new style at each colour.
     */
    static int width(String legacy) {
        int total = 0;
        boolean bold = false;
        for (int i = 0; i < legacy.length(); i++) {
            char c = legacy.charAt(i);
            if (c == '\u00a7' && i + 1 < legacy.length()) {
                char code = Character.toLowerCase(legacy.charAt(++i));
                if (code == 'l') {
                    bold = true;
                } else if (code == 'r' || (code >= '0' && code <= '9') || (code >= 'a' && code <= 'f')) {
                    bold = false;
                }
                continue;
            }
            total += width(c, bold);
        }
        return total;
    }
}
