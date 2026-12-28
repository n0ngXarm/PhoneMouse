package com.local.bttouchpad;

/**
 * US QWERTY + Thai Kedmanee -> USB HID Keyboard Usage ID mapper.
 * Supports layout-aware punctuation so (, ), ?, ., ,, ", /, - match Thai Kedmanee when in TH mode.
 */
public final class HidKeyMap {
    public static final byte KEY_ENTER = 0x28;
    public static final byte KEY_ESC = 0x29;
    public static final byte KEY_BACKSPACE = 0x2A;
    public static final byte KEY_TAB = 0x2B;
    public static final byte KEY_SPACE = 0x2C;
    public static final byte KEY_PRTSC = 0x46;
    public static final byte KEY_RIGHT = 0x4F;
    public static final byte KEY_LEFT = 0x50;
    public static final byte KEY_DOWN = 0x51;
    public static final byte KEY_UP = 0x52;

    public static final byte KEY_A = 0x04;
    public static final byte KEY_C = 0x06;
    public static final byte KEY_L = 0x0F;
    public static final byte KEY_R = 0x15;
    public static final byte KEY_T = 0x17;
    public static final byte KEY_V = 0x19;
    public static final byte KEY_W = 0x1A;
    public static final byte KEY_X = 0x1B;
    public static final byte KEY_Z = 0x1D;

    public static boolean isThaiChar(char c) {
        return c >= '\u0E00' && c <= '\u0E7F';
    }

    public static boolean isLatinLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    public static byte[] fromChar(char c) {
        return fromChar(c, false);
    }

    /**
     * Returns {modifier, keycode} or null if unsupported.
     * When thaiMode is true, punctuation like (, ), ., ,, ?, ", -, +, /, _, % uses Thai Kedmanee positions.
     */
    public static byte[] fromChar(char c, boolean thaiMode) {
        byte shift = HidMouseDescriptor.MOD_LEFT_SHIFT;

        if (thaiMode) {
            switch (c) {
                case '(': return new byte[] { shift, 0x1D }; // Shift+Z
                case ')': return new byte[] { shift, 0x1B }; // Shift+X
                case '.': return new byte[] { shift, 0x34 }; // Shift+'
                case ',': return new byte[] { shift, 0x30 }; // Shift+]
                case '?': return new byte[] { shift, 0x10 }; // Shift+M
                case '"': return new byte[] { shift, 0x1A }; // Shift+W
                case '+': return new byte[] { shift, 0x1E }; // Shift+1
                case '/': return new byte[] { 0, 0x1F };     // 2
                case '-': return new byte[] { 0, 0x20 };     // 3
                case '_': return new byte[] { 0, 0x35 };     // `
                case '%': return new byte[] { shift, 0x35 }; // Shift+`
                default: break;
            }
        }

        if (c >= 'a' && c <= 'z') {
            return new byte[] { 0, (byte) (0x04 + (c - 'a')) };
        }
        if (c >= 'A' && c <= 'Z') {
            return new byte[] { shift, (byte) (0x04 + (c - 'A')) };
        }
        if (c >= '1' && c <= '9') {
            return new byte[] { 0, (byte) (0x1E + (c - '1')) };
        }
        switch (c) {
            // ---- ASCII (US QWERTY) ----
            case '0': return new byte[] { 0, 0x27 };
            case '\n': case '\r': return new byte[] { 0, KEY_ENTER };
            case '\t': return new byte[] { 0, KEY_TAB };
            case ' ': return new byte[] { 0, KEY_SPACE };
            case '-': return new byte[] { 0, 0x2D };
            case '_': return new byte[] { shift, 0x2D };
            case '=': return new byte[] { 0, 0x2E };
            case '+': return new byte[] { shift, 0x2E };
            case '[': return new byte[] { 0, 0x2F };
            case '{': return new byte[] { shift, 0x2F };
            case ']': return new byte[] { 0, 0x30 };
            case '}': return new byte[] { shift, 0x30 };
            case '\\': return new byte[] { 0, 0x31 };
            case '|': return new byte[] { shift, 0x31 };
            case ';': return new byte[] { 0, 0x33 };
            case ':': return new byte[] { shift, 0x33 };
            case '\'': return new byte[] { 0, 0x34 };
            case '"': return new byte[] { shift, 0x34 };
            case '`': return new byte[] { 0, 0x35 };
            case '~': return new byte[] { shift, 0x35 };
            case ',': return new byte[] { 0, 0x36 };
            case '<': return new byte[] { shift, 0x36 };
            case '.': return new byte[] { 0, 0x37 };
            case '>': return new byte[] { shift, 0x37 };
            case '/': return new byte[] { 0, 0x38 };
            case '?': return new byte[] { shift, 0x38 };
            case '!': return new byte[] { shift, 0x1E };
            case '@': return new byte[] { shift, 0x1F };
            case '#': return new byte[] { shift, 0x20 };
            case '$': return new byte[] { shift, 0x21 };
            case '%': return new byte[] { shift, 0x22 };
            case '^': return new byte[] { shift, 0x23 };
            case '&': return new byte[] { shift, 0x24 };
            case '*': return new byte[] { shift, 0x25 };
            case '(': return new byte[] { shift, 0x26 };
            case ')': return new byte[] { shift, 0x27 };

            // ---- Thai Kedmanee (Row 1: 1-0, -, =) ----
            case 'ๅ': return new byte[] { 0, 0x1E };      // 1
            case '๑': return new byte[] { shift, 0x1F };  // Shift+2
            case '๒': return new byte[] { shift, 0x20 };  // Shift+3
            case 'ภ': return new byte[] { 0, 0x21 };      // 4
            case '๓': return new byte[] { shift, 0x21 };  // Shift+4
            case 'ถ': return new byte[] { 0, 0x22 };      // 5
            case '๔': return new byte[] { shift, 0x22 };  // Shift+5
            case 'ุ': return new byte[] { 0, 0x23 };      // 6
            case 'ู': return new byte[] { shift, 0x23 };  // Shift+6
            case 'ึ': return new byte[] { 0, 0x24 };      // 7
            case '฿': return new byte[] { shift, 0x24 };  // Shift+7
            case 'ค': return new byte[] { 0, 0x25 };      // 8
            case '๕': return new byte[] { shift, 0x25 };  // Shift+8
            case 'ต': return new byte[] { 0, 0x26 };      // 9
            case '๖': return new byte[] { shift, 0x26 };  // Shift+9
            case 'จ': return new byte[] { 0, 0x27 };      // 0
            case '๗': return new byte[] { shift, 0x27 };  // Shift+0
            case 'ข': return new byte[] { 0, 0x2D };      // -
            case '๘': return new byte[] { shift, 0x2D };  // Shift+-
            case 'ช': return new byte[] { 0, 0x2E };      // =
            case '๙': return new byte[] { shift, 0x2E };  // Shift+=

            // ---- Thai Kedmanee (Row 2: Q-P, [, ], \) ----
            case 'ๆ': return new byte[] { 0, 0x14 };      // q
            case '๐': return new byte[] { shift, 0x14 };  // Shift+q
            case 'ไ': return new byte[] { 0, 0x1A };      // w
            case 'ำ': return new byte[] { 0, 0x08 };      // e
            case 'ฎ': return new byte[] { shift, 0x08 };  // Shift+e
            case 'พ': return new byte[] { 0, 0x15 };      // r
            case 'ฑ': return new byte[] { shift, 0x15 };  // Shift+r
            case 'ะ': return new byte[] { 0, 0x17 };      // t
            case 'ธ': return new byte[] { shift, 0x17 };  // Shift+t
            case 'ั': return new byte[] { 0, 0x1C };      // y
            case 'ํ': return new byte[] { shift, 0x1C };  // Shift+y
            case 'ี': return new byte[] { 0, 0x18 };      // u
            case '๊': return new byte[] { shift, 0x18 };  // Shift+u
            case 'ร': return new byte[] { 0, 0x0C };      // i
            case 'ณ': return new byte[] { shift, 0x0C };  // Shift+i
            case 'น': return new byte[] { 0, 0x12 };      // o
            case 'ฯ': return new byte[] { shift, 0x12 };  // Shift+o
            case 'ย': return new byte[] { 0, 0x13 };      // p
            case 'ญ': return new byte[] { shift, 0x13 };  // Shift+p
            case 'บ': return new byte[] { 0, 0x2F };      // [
            case 'ฐ': return new byte[] { shift, 0x2F };  // Shift+[
            case 'ล': return new byte[] { 0, 0x30 };      // ]
            case 'ฃ': return new byte[] { 0, 0x31 };      // \
            case 'ฅ': return new byte[] { shift, 0x31 };  // Shift+\

            // ---- Thai Kedmanee (Row 3: A-L, ;, ') ----
            case 'ฟ': return new byte[] { 0, 0x04 };      // a
            case 'ฤ': return new byte[] { shift, 0x04 };  // Shift+a
            case 'ห': return new byte[] { 0, 0x16 };      // s
            case 'ฆ': return new byte[] { shift, 0x16 };  // Shift+s
            case 'ก': return new byte[] { 0, 0x07 };      // d
            case 'ฏ': return new byte[] { shift, 0x07 };  // Shift+d
            case 'ด': return new byte[] { 0, 0x09 };      // f
            case 'โ': return new byte[] { shift, 0x09 };  // Shift+f
            case 'เ': return new byte[] { 0, 0x0A };      // g
            case 'ฌ': return new byte[] { shift, 0x0A };  // Shift+g
            case '้': return new byte[] { 0, 0x0B };      // h
            case '็': return new byte[] { shift, 0x0B };  // Shift+h
            case '่': return new byte[] { 0, 0x0D };      // j
            case '๋': return new byte[] { shift, 0x0D };  // Shift+j
            case 'า': return new byte[] { 0, 0x0E };      // k
            case 'ษ': return new byte[] { shift, 0x0E };  // Shift+k
            case 'ส': return new byte[] { 0, 0x0F };      // l
            case 'ศ': return new byte[] { shift, 0x0F };  // Shift+l
            case 'ว': return new byte[] { 0, 0x33 };      // ;
            case 'ซ': return new byte[] { shift, 0x33 };  // Shift+;
            case 'ง': return new byte[] { 0, 0x34 };      // '

            // ---- Thai Kedmanee (Row 4: Z-M, ,, ., /) ----
            case 'ผ': return new byte[] { 0, 0x1D };      // z
            case 'ป': return new byte[] { 0, 0x1B };      // x
            case 'แ': return new byte[] { 0, 0x06 };      // c
            case 'ฉ': return new byte[] { shift, 0x06 };  // Shift+c
            case 'อ': return new byte[] { 0, 0x19 };      // v
            case 'ฮ': return new byte[] { shift, 0x19 };  // Shift+v
            case 'ิ': return new byte[] { 0, 0x05 };      // b
            case 'ฺ': return new byte[] { shift, 0x05 };  // Shift+b
            case 'ื': return new byte[] { 0, 0x11 };      // n
            case '์': return new byte[] { shift, 0x11 };  // Shift+n
            case 'ท': return new byte[] { 0, 0x10 };      // m
            case 'ม': return new byte[] { 0, 0x36 };      // ,
            case 'ฒ': return new byte[] { shift, 0x36 };  // Shift+,
            case 'ใ': return new byte[] { 0, 0x37 };      // .
            case 'ฬ': return new byte[] { shift, 0x37 };  // Shift+.
            case 'ฝ': return new byte[] { 0, 0x38 };      // /
            case 'ฦ': return new byte[] { shift, 0x38 };  // Shift+/

            default: return null;
        }
    }

    private HidKeyMap() {}
}
