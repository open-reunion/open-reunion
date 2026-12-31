package org.openreunion.desktop;

import java.util.Objects;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Tracks top {@code 320x32} toolbar reveal and page-scroll transitions at {@code 60 Hz}.
 *
 * <p>Reproduces both the two-pass interlaced scanline reveal ({@code 8} ticks top-down replacing odd rows with scene
 * slot {@code 0x40}, followed by {@code 8} ticks bottom-up restoring odd rows) when the visible toolbar changes and the
 * {@code 21}-step vertical page-arrow scroll across two {@code 320x32} pages separated by a single {@code 0x02} black
 * seam row.
 */
final class ToolbarTransitionState {
    static final int BAR_WIDTH = 320;
    static final int BAR_HEIGHT = 32;
    static final int INTERLACE_TICKS = 16;
    static final int INTERLACE_FILL_COLOUR = 0x40;
    static final int SCROLL_TICKS = 21;
    static final int SCROLL_SEAM_COLOUR = 0x02;
    private static final int PAGE_STRIDE_ROWS = BAR_HEIGHT + 1;

    private static final int[] SCROLL_ROW_OFFSETS = {1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 3, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1};
    private static final int[] SCROLL_PREFIX_SUMS = buildPrefixSums(SCROLL_ROW_OFFSETS);

    /** Active top-toolbar transition mode. */
    enum Mode {
        NONE,
        INTERLACE,
        SCROLL_NEXT,
        SCROLL_PREV
    }

    /** Pixel source selected for a single row during an active interlace sweep. */
    enum RowSource {
        FROM,
        TO,
        FILL_0X40
    }

    /** Immutable description of a settled {@code 320x32} toolbar strip. */
    record ToolbarSpec(ToolbarSlots slots, int effectivePage, boolean tradeRoutesEnabled) {
        ToolbarSpec {
            Objects.requireNonNull(slots, "slots");
            if (effectivePage < 0 || effectivePage > 1) {
                throw new IllegalArgumentException("effectivePage must be 0 or 1: " + effectivePage);
            }
        }
    }

    /** Compact immutable visual key folded into frame-cache keys. */
    record VisualState(Mode mode, int tick) {}

    private ToolbarSpec settledSpec;
    private Mode mode = Mode.NONE;
    private int tick;
    private ToolbarSpec fromSpec;
    private ToolbarSpec toSpec;
    private boolean renderedSinceStart;

    /**
     * Observes the current shared-chrome toolbar, starting a {@code 16}-tick interlace reveal when the screen or
     * visible toolbar content changes.
     */
    void observeToolbar(ToolbarSpec current, boolean screenChanged, boolean transitionsEnabled) {
        Objects.requireNonNull(current, "current");
        if (settledSpec == null) {
            settledSpec = current;
            finish();
            return;
        }
        if (!screenChanged && current.equals(settledSpec)) {
            return;
        }
        if (!screenChanged
                && current.slots().equals(settledSpec.slots())
                && current.tradeRoutesEnabled() == settledSpec.tradeRoutesEnabled()) {
            settledSpec = current;
            finish();
            return;
        }
        if (mode == Mode.INTERLACE && tick == 0 && !renderedSinceStart) {
            settledSpec = current;
            if (!transitionsEnabled || current.equals(fromSpec)) {
                finish();
                return;
            }
            toSpec = current;
            return;
        }
        ToolbarSpec outgoing = mode == Mode.INTERLACE ? toSpec : settledSpec;
        settledSpec = current;
        if (!transitionsEnabled) {
            finish();
            return;
        }
        mode = Mode.INTERLACE;
        tick = 0;
        fromSpec = outgoing;
        toSpec = current;
        renderedSinceStart = false;
    }

    /**
     * Starts a {@code 21}-step vertical page-arrow scroll between page 1 ({@code effectivePage == 0}) and page 2
     * ({@code effectivePage == 1}) separated by a single {@code 0x02} black seam row.
     */
    void startPageScroll(
            ToolbarSlots slots, int fromPage, int toPage, boolean tradeRoutesEnabled, boolean transitionsEnabled) {
        Objects.requireNonNull(slots, "slots");
        validatePage(fromPage);
        validatePage(toPage);
        settledSpec = new ToolbarSpec(slots, toPage, tradeRoutesEnabled);
        if (!transitionsEnabled || !slots.hasPageTwo() || fromPage == toPage) {
            finish();
            return;
        }
        mode = (fromPage == 0 && toPage == 1) ? Mode.SCROLL_NEXT : Mode.SCROLL_PREV;
        tick = 0;
        fromSpec = new ToolbarSpec(slots, 0, tradeRoutesEnabled);
        toSpec = new ToolbarSpec(slots, 1, tradeRoutesEnabled);
        renderedSinceStart = false;
    }

    /** Records that the currently active transition has been composited at least once. */
    void markRendered() {
        renderedSinceStart = true;
    }

    /** Advances the active toolbar transition by one {@code 60 Hz} presentation tick. */
    void advanceOneTick() {
        switch (mode) {
            case NONE -> {}
            case INTERLACE -> {
                tick++;
                if (tick >= INTERLACE_TICKS) {
                    finish();
                }
            }
            case SCROLL_NEXT, SCROLL_PREV -> {
                tick++;
                if (tick >= SCROLL_TICKS) {
                    finish();
                }
            }
        }
    }

    /** Immediately settles any in-flight interlace reveal without interrupting a page scroll. */
    void finishInterlace() {
        if (mode == Mode.INTERLACE) {
            finish();
        }
    }

    /** Immediately settles any in-flight page scroll without interrupting an interlace reveal. */
    void finishScroll() {
        if (mode == Mode.SCROLL_NEXT || mode == Mode.SCROLL_PREV) {
            finish();
        }
    }

    /** Immediately settles any in-flight transition while retaining the current settled toolbar. */
    void finish() {
        mode = Mode.NONE;
        tick = 0;
        fromSpec = null;
        toSpec = null;
        renderedSinceStart = false;
    }

    /** Clears both active transition state and the remembered outgoing toolbar. */
    void reset() {
        settledSpec = null;
        finish();
    }

    boolean isInterlaceActive() {
        return mode == Mode.INTERLACE && fromSpec != null && toSpec != null;
    }

    boolean isScrollActive() {
        return (mode == Mode.SCROLL_NEXT || mode == Mode.SCROLL_PREV) && fromSpec != null && toSpec != null;
    }

    /**
     * Returns the top visible row ({@code 0..33}) inside the {@code 65}-row scrolling strip ({@code Page 1: 0..31},
     * black seam: {@code 32}, {@code Page 2: 33..64}) for the active scroll tick.
     */
    int scrollTopRow() {
        return switch (mode) {
            case SCROLL_NEXT -> 1 + SCROLL_PREFIX_SUMS[tick];
            case SCROLL_PREV -> PAGE_STRIDE_ROWS - SCROLL_PREFIX_SUMS[tick + 1];
            case NONE, INTERLACE -> 0;
        };
    }

    Mode mode() {
        return mode;
    }

    int tick() {
        return tick;
    }

    ToolbarSpec fromSpec() {
        return fromSpec;
    }

    ToolbarSpec toSpec() {
        return toSpec;
    }

    /**
     * Returns the pixel source for {@code row} ({@code 0..31}) on the active interlace tick.
     *
     * <p>Pass 1 ({@code tick 0..7}) writes even rows from {@code toSpec} and fills odd rows with {@code 0x40} top-down;
     * Pass 2 ({@code tick 8..15}) restores odd rows from {@code toSpec} bottom-up.
     */
    RowSource rowSourceFor(int row) {
        if (row < 0 || row >= BAR_HEIGHT) {
            throw new IndexOutOfBoundsException("Toolbar row out of bounds 0..31: " + row);
        }
        if (mode != Mode.INTERLACE) {
            return RowSource.TO;
        }
        if (tick < 8) {
            int revealedRows = ((2 * tick) + 1) * 2;
            if (row < revealedRows) {
                return (row & 1) == 0 ? RowSource.TO : RowSource.FILL_0X40;
            }
            return RowSource.FROM;
        }
        if ((row & 1) == 0) {
            return RowSource.TO;
        }
        int passTwoStep = tick - 8;
        int lowestRestoredOdd = 31 - (4 * passTwoStep);
        return row >= lowestRestoredOdd ? RowSource.TO : RowSource.FILL_0X40;
    }

    VisualState visualState() {
        return new VisualState(mode, tick);
    }

    private static void validatePage(int page) {
        if (page < 0 || page > 1) {
            throw new IllegalArgumentException("page must be 0 or 1: " + page);
        }
    }

    private static int[] buildPrefixSums(int[] offsets) {
        int[] sums = new int[offsets.length + 1];
        for (int i = 0; i < offsets.length; i++) {
            sums[i + 1] = sums[i] + offsets[i];
        }
        return sums;
    }
}
