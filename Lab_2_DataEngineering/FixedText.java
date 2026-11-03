import java.nio.ByteBuffer;

final class FixedText {
    private FixedText() {}
    static void put(ByteBuffer buf, String text, int length) {
        for (int i = 0; i < length; i++) {
            buf.putChar(i < text.length() ? text.charAt(i) : ' ');
        }
    }

    static String get(ByteBuffer buf, int length) {
        char[] chars = new char[length];
        for (int i = 0; i < length; i++) {
            chars[i] = buf.getChar();
        }
        return new String(chars).trim();
    }
}
