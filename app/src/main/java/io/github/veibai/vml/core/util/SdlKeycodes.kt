package io.github.veibai.vml.core.util

/**
 * Maps Android KeyEvent keyCode integers to SDL2 scancodes (USB HID usage IDs),
 * matching Arc's `SdlScanmap` (scancode 4..29 = A..Z, 30..39 = 1..0, 40 = Enter...).
 *
 * Pure integer table so it is unit-testable on JVM without Android runtime methods.
 */
object SdlKeycodes {

    // Android KeyEvent constants (inlined at compile time)
    private const val A = 29
    private const val Z = 54

    private val TABLE: Map<Int, Int> = buildMap {
        for (i in 0 until 26) put(A + i, 4 + i)
        // Android KEYCODE_0 = 7 ... KEYCODE_9 = 16
        put(7, 39) // 0
        for (i in 1..9) put(7 + i, 29 + i) // 1..9 -> 30..38
        // Numpad 0..9 (KEYCODE_NUMPAD_0 = 144)
        put(144, 98)
        for (i in 1..9) put(144 + i, 89 + i)

        put(66, 40)  // ENTER
        put(111, 41) // ESCAPE
        put(67, 42)  // DEL (backspace)
        put(61, 43)  // TAB
        put(62, 44)  // SPACE
        put(69, 45)  // MINUS
        put(70, 46)  // EQUALS
        put(71, 47)  // LEFT_BRACKET
        put(72, 48)  // RIGHT_BRACKET
        put(73, 49)  // BACKSLASH
        put(74, 51)  // SEMICOLON
        put(75, 52)  // APOSTROPHE
        put(68, 53)  // GRAVE
        put(55, 54)  // COMMA
        put(56, 55)  // PERIOD
        put(76, 56)  // SLASH
        put(115, 57) // CAPS_LOCK
        for (i in 0 until 12) put(131 + i, 58 + i) // F1..F12 (KEYCODE_F1 = 131)

        put(124, 73) // INSERT
        put(3, 74)   // HOME
        put(92, 75)  // PAGE_UP
        put(112, 76) // FORWARD_DEL
        put(123, 77) // END
        put(93, 78)  // PAGE_DOWN
        put(22, 79)  // DPAD_RIGHT
        put(21, 80)  // DPAD_LEFT
        put(20, 81)  // DPAD_DOWN
        put(19, 82)  // DPAD_UP
        put(113, 224) // CTRL_LEFT
        put(59, 225)  // SHIFT_LEFT
        put(57, 226)  // ALT_LEFT
        put(117, 227) // META_LEFT
        put(114, 228) // CTRL_RIGHT
        put(60, 229)  // SHIFT_RIGHT
        put(58, 230)  // ALT_RIGHT
        put(82, 41)   // MENU -> Escape
        put(4, 41)    // BACK -> Escape (opens Mindustry pause menu)
    }

    fun toScancode(androidKeyCode: Int): Int? = TABLE[androidKeyCode]

    fun isPrintableCharacter(ch: Char): Boolean =
        ch.code != 0 && ch.code >= 32 && ch.code != 127 && !Character.isISOControl(ch)
}
