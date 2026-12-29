package org.openreunion.desktop;

import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;

/** Shared {@code 320x200} canvas text-label and inline-editor drawing primitives. */
final class DesktopCanvasText {
    private DesktopCanvasText() {}

    static void drawLabel(
            IndexedCanvas canvas, CharsetGlyphSheet charset, int x, int y, int width, String text, int colour) {
        // The original font lacks an underscore. Keep its baseline separate from the cursor at y + 8.
        CharsetBlitter.drawText6x8(canvas, charset, x, y, width, text.replace('_', ' '), colour);
        for (int i = 0; i < Math.min(text.length(), width); i++) {
            if (text.charAt(i) == '_') {
                int left = x + i * 6;
                canvas.drawHorizontalLine(left, left + 4, y + 7, colour + 1);
            }
        }
    }

    /** Renders the {@code 0xFC} inline text box plus blinking {@code 6}-pixel underline at {@code y + 8}. */
    static void renderInlineEditor(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int x,
            int y,
            int widthChars,
            String text,
            boolean underlineLit) {
        String clipped = text.length() > widthChars ? text.substring(0, widthChars) : text;
        drawLabel(canvas, charset, x, y, widthChars, clipped, 0xFC);
        int slot = clipped.length() < widthChars ? clipped.length() : widthChars - 1;
        int cursorX = x + (slot * 6);
        int underlineColour = underlineLit ? 0xFD : 0xFC;
        canvas.drawHorizontalLine(cursorX, cursorX + 5, y + 8, underlineColour);
    }
}
