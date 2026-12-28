package com.local.bttouchpad;

/**
 * Complete Composite Bluetooth HID Descriptor (final — covers all future features):
 *   Report ID 1 (Mouse, 5 bytes): buttons, X, Y, Wheel, AC Pan
 *   Report ID 2 (Keyboard, 8 bytes): modifiers, reserved, 6 keycodes
 *   Report ID 3 (Consumer Control, 1 byte): Volume, Mute, Play/Pause, Next/Prev, Brightness
 */
public final class HidMouseDescriptor {
    public static final byte REPORT_ID_MOUSE = 1;
    public static final byte REPORT_ID_KEYBOARD = 2;
    public static final byte REPORT_ID_CONSUMER = 3;

    public static final byte BTN_LEFT = 0x01;
    public static final byte BTN_RIGHT = 0x02;
    public static final byte BTN_MIDDLE = 0x04;

    public static final byte MOD_LEFT_CTRL = 0x01;
    public static final byte MOD_LEFT_SHIFT = 0x02;
    public static final byte MOD_LEFT_ALT = 0x04;
    public static final byte MOD_LEFT_GUI = 0x08;

    // Consumer Control bitmasks (Report ID 3)
    public static final byte MEDIA_VOL_UP = 0x01;
    public static final byte MEDIA_VOL_DOWN = 0x02;
    public static final byte MEDIA_MUTE = 0x04;
    public static final byte MEDIA_PLAY_PAUSE = 0x08;
    public static final byte MEDIA_NEXT = 0x10;
    public static final byte MEDIA_PREV = 0x20;
    public static final byte MEDIA_BRIGHT_UP = 0x40;
    public static final byte MEDIA_BRIGHT_DOWN = (byte) 0x80;

    public static final byte[] DESCRIPTOR = new byte[] {
        // ---- Mouse (Report ID 1) ----
        (byte) 0x05, (byte) 0x01,       // Usage Page (Generic Desktop)
        (byte) 0x09, (byte) 0x02,       // Usage (Mouse)
        (byte) 0xA1, (byte) 0x01,       // Collection (Application)
        (byte) 0x85, REPORT_ID_MOUSE,   //   Report ID (1)
        (byte) 0x09, (byte) 0x01,       //   Usage (Pointer)
        (byte) 0xA1, (byte) 0x00,       //   Collection (Physical)
        // 3 buttons
        (byte) 0x05, (byte) 0x09,       //     Usage Page (Button)
        (byte) 0x19, (byte) 0x01,       //     Usage Minimum (Button 1)
        (byte) 0x29, (byte) 0x03,       //     Usage Maximum (Button 3)
        (byte) 0x15, (byte) 0x00,       //     Logical Minimum (0)
        (byte) 0x25, (byte) 0x01,       //     Logical Maximum (1)
        (byte) 0x95, (byte) 0x03,       //     Report Count (3)
        (byte) 0x75, (byte) 0x01,       //     Report Size (1)
        (byte) 0x81, (byte) 0x02,       //     Input (Data, Variable, Absolute)
        // 5-bit padding
        (byte) 0x95, (byte) 0x01,       //     Report Count (1)
        (byte) 0x75, (byte) 0x05,       //     Report Size (5)
        (byte) 0x81, (byte) 0x01,       //     Input (Constant)
        // X, Y, Wheel
        (byte) 0x05, (byte) 0x01,       //     Usage Page (Generic Desktop)
        (byte) 0x09, (byte) 0x30,       //     Usage (X)
        (byte) 0x09, (byte) 0x31,       //     Usage (Y)
        (byte) 0x09, (byte) 0x38,       //     Usage (Wheel)
        (byte) 0x15, (byte) 0x81,       //     Logical Minimum (-127)
        (byte) 0x25, (byte) 0x7F,       //     Logical Maximum (127)
        (byte) 0x75, (byte) 0x08,       //     Report Size (8)
        (byte) 0x95, (byte) 0x03,       //     Report Count (3)
        (byte) 0x81, (byte) 0x06,       //     Input (Data, Variable, Relative)
        // AC Pan (horizontal scroll)
        (byte) 0x05, (byte) 0x0C,       //     Usage Page (Consumer)
        (byte) 0x0A, (byte) 0x38, (byte) 0x02, // Usage (AC Pan)
        (byte) 0x15, (byte) 0x81,       //     Logical Minimum (-127)
        (byte) 0x25, (byte) 0x7F,       //     Logical Maximum (127)
        (byte) 0x75, (byte) 0x08,       //     Report Size (8)
        (byte) 0x95, (byte) 0x01,       //     Report Count (1)
        (byte) 0x81, (byte) 0x06,       //     Input (Data, Variable, Relative)
        (byte) 0xC0,                    //   End Collection (Physical)
        (byte) 0xC0,                    // End Collection (Application)

        // ---- Keyboard (Report ID 2) ----
        (byte) 0x05, (byte) 0x01,       // Usage Page (Generic Desktop)
        (byte) 0x09, (byte) 0x06,       // Usage (Keyboard)
        (byte) 0xA1, (byte) 0x01,       // Collection (Application)
        (byte) 0x85, REPORT_ID_KEYBOARD,//   Report ID (2)
        // Modifier byte (8 bits)
        (byte) 0x05, (byte) 0x07,       //   Usage Page (Keyboard/Keypad)
        (byte) 0x19, (byte) 0xE0,       //   Usage Minimum (Left Control)
        (byte) 0x29, (byte) 0xE7,       //   Usage Maximum (Right GUI)
        (byte) 0x15, (byte) 0x00,       //   Logical Minimum (0)
        (byte) 0x25, (byte) 0x01,       //   Logical Maximum (1)
        (byte) 0x75, (byte) 0x01,       //   Report Size (1)
        (byte) 0x95, (byte) 0x08,       //   Report Count (8)
        (byte) 0x81, (byte) 0x02,       //   Input (Data, Variable, Absolute)
        // Reserved byte
        (byte) 0x95, (byte) 0x01,       //   Report Count (1)
        (byte) 0x75, (byte) 0x08,       //   Report Size (8)
        (byte) 0x81, (byte) 0x01,       //   Input (Constant)
        // 6-key rollover array
        (byte) 0x95, (byte) 0x06,       //   Report Count (6)
        (byte) 0x75, (byte) 0x08,       //   Report Size (8)
        (byte) 0x15, (byte) 0x00,       //   Logical Minimum (0)
        (byte) 0x25, (byte) 0x65,       //   Logical Maximum (101)
        (byte) 0x05, (byte) 0x07,       //   Usage Page (Keyboard/Keypad)
        (byte) 0x19, (byte) 0x00,       //   Usage Minimum (0)
        (byte) 0x29, (byte) 0x65,       //   Usage Maximum (101)
        (byte) 0x81, (byte) 0x00,       //   Input (Data, Array)
        (byte) 0xC0,                    // End Collection (Application)

        // ---- Consumer Control / Media Keys (Report ID 3) ----
        (byte) 0x05, (byte) 0x0C,       // Usage Page (Consumer)
        (byte) 0x09, (byte) 0x01,       // Usage (Consumer Control)
        (byte) 0xA1, (byte) 0x01,       // Collection (Application)
        (byte) 0x85, REPORT_ID_CONSUMER,//   Report ID (3)
        (byte) 0x15, (byte) 0x00,       //   Logical Minimum (0)
        (byte) 0x25, (byte) 0x01,       //   Logical Maximum (1)
        (byte) 0x75, (byte) 0x01,       //   Report Size (1)
        (byte) 0x95, (byte) 0x08,       //   Report Count (8)
        (byte) 0x09, (byte) 0xE9,       //   bit 0: Volume Increment
        (byte) 0x09, (byte) 0xEA,       //   bit 1: Volume Decrement
        (byte) 0x09, (byte) 0xE2,       //   bit 2: Mute
        (byte) 0x09, (byte) 0xCD,       //   bit 3: Play/Pause
        (byte) 0x09, (byte) 0xB5,       //   bit 4: Scan Next Track
        (byte) 0x09, (byte) 0xB6,       //   bit 5: Scan Previous Track
        (byte) 0x09, (byte) 0x6F,       //   bit 6: Brightness Increment
        (byte) 0x09, (byte) 0x70,       //   bit 7: Brightness Decrement
        (byte) 0x81, (byte) 0x02,       //   Input (Data, Variable, Absolute)
        (byte) 0xC0                     // End Collection (Application)
    };

    private HidMouseDescriptor() {}
}
