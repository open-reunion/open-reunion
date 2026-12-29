package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.SplittableRandom;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.SpaceCombatCinemaPlayer.CinemaFrameLayout;
import org.openreunion.desktop.SpaceCombatCinemaPlayer.CurtainWipe;
import org.openreunion.desktop.SpaceCombatCinemaPlayer.ScriptDeck;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.WarAnimScriptTable;

class SpaceCombatCinemaPlayerTest {

    @Test
    @DisplayName(
            "CurtainWipe clears the right pane inwards in 10-pixel rings with 11-pixel trailing edges and completes on tick 8")
    void curtainWipeClearsInwardsInEightTicks() {
        var filled = new boolean[SpaceCombatCinemaPlayer.RIGHT_W * SpaceCombatCinemaPlayer.RIGHT_H];
        CurtainWipe.RectFiller filler = (x, y, w, h) -> {
            for (int py = y; py < y + h; py++) {
                for (int px = x; px < x + w; px++) {
                    filled[(py * SpaceCombatCinemaPlayer.RIGHT_W) + px] = true;
                }
            }
        };

        var wipe = new CurtainWipe();
        assertThat(wipe.isActive()).isFalse();
        assertThat(wipe.advance(filler)).isFalse();

        wipe.start();
        for (int tick = 1; tick <= 7; tick++) {
            var tickRects = new ArrayList<String>();
            assertThat(wipe.advance((x, y, w, h) -> {
                        tickRects.add(x + "," + y + "," + w + "," + h);
                        filler.fill(x, y, w, h);
                    }))
                    .isTrue();
            int expectedInset = tick * 10;
            assertThat(wipe.inset()).isEqualTo(expectedInset);
            assertThat(wipe.isActive()).isTrue();
            assertThat(tickRects).hasSize(4);
            // Spot-check interior corner just past this ring remains untouched until later ticks.
            assertThat(filled[(expectedInset * SpaceCombatCinemaPlayer.RIGHT_W) + expectedInset])
                    .isFalse();
        }

        // Tick 8 finishes the remaining 20x11 centre rect (70, 70, 20, 11).
        var finalRects = new ArrayList<String>();
        assertThat(wipe.advance((x, y, w, h) -> {
                    finalRects.add(x + "," + y + "," + w + "," + h);
                    filler.fill(x, y, w, h);
                }))
                .isTrue();
        assertThat(finalRects).containsExactly("70,70,20,11");
        assertThat(wipe.isActive()).isFalse();
        assertThat(wipe.advance(filler)).isFalse();
        for (boolean pixel : filled) {
            assertThat(pixel).isTrue();
        }
    }

    @Test
    @DisplayName("CurtainWipe cancel stops further clearing immediately")
    void curtainWipeCancelDeactivates() {
        var wipe = new CurtainWipe();
        wipe.start();
        wipe.cancel();
        assertThat(wipe.isActive()).isFalse();
        assertThat(wipe.inset()).isZero();
        assertThat(wipe.advance((_, _, _, _) -> {
                    throw new AssertionError("Should not fill after cancel");
                }))
                .isFalse();
    }

    @Test
    @DisplayName(
            "ScriptDeck excludes initial script, never deals script 1, and covers scripts 2..25 once per cycle before reshuffling")
    void scriptDeckCoversTwoThroughTwentyFiveWithoutDuplicatesPerCycle() {
        var rng = new SplittableRandom(12345L);
        var deck = new ScriptDeck();
        deck.resetExcluding(7, rng);

        var firstCycle = new ArrayList<Integer>();
        for (int i = 0; i < 23; i++) {
            firstCycle.add(deck.drawNext(rng));
        }
        var expectedFirst = new HashSet<>(IntStream.rangeClosed(2, 25).boxed().toList());
        expectedFirst.remove(7);
        assertThat(firstCycle).hasSize(23).doesNotContain(1, 7).doesNotHaveDuplicates();
        assertThat(new HashSet<>(firstCycle)).isEqualTo(expectedFirst);

        var secondCycle = new ArrayList<Integer>();
        for (int i = 0; i < 24; i++) {
            secondCycle.add(deck.drawNext(rng));
        }
        var expectedAll = IntStream.rangeClosed(2, 25).boxed().toList();
        assertThat(secondCycle).hasSize(24).doesNotContain(1).doesNotHaveDuplicates();
        assertThat(secondCycle).containsExactlyInAnyOrderElementsOf(expectedAll);

        // Excluding script 1 retains all 24 scripts 2..25.
        deck.resetExcluding(1, rng);
        var afterOne = new ArrayList<Integer>();
        for (int i = 0; i < 24; i++) {
            afterOne.add(deck.drawNext(rng));
        }
        assertThat(afterOne).containsExactlyInAnyOrderElementsOf(expectedAll);

        // Fresh deck drawn without prior resetExcluding fills all 24 scripts 2..25.
        var freshDeck = new ScriptDeck();
        var freshCycle = new ArrayList<Integer>();
        for (int i = 0; i < 24; i++) {
            freshCycle.add(freshDeck.drawNext(rng));
        }
        assertThat(freshCycle).containsExactlyInAnyOrderElementsOf(expectedAll);

        assertThatIllegalArgumentException().isThrownBy(() -> deck.resetExcluding(0, rng));
        assertThatIllegalArgumentException().isThrownBy(() -> deck.resetExcluding(26, rng));
    }

    @Test
    @DisplayName(
            "CinemaFrameLayout matches all 25 expected pane-local rectangles and rejects invalid IDs or out-of-bounds rects")
    void cinemaFrameLayoutValidatesBoundsAndEntries() {
        List<CinemaFrameLayout> expected = List.of(
                new CinemaFrameLayout(40, 41, 66, 61),
                new CinemaFrameLayout(0, 0, 160, 151),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(0, 0, 160, 151),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(0, 30, 160, 91),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(32, 31, 96, 91),
                new CinemaFrameLayout(66, 32, 42, 43),
                new CinemaFrameLayout(0, 0, 160, 151),
                new CinemaFrameLayout(0, 0, 160, 149),
                new CinemaFrameLayout(0, 5, 160, 141),
                new CinemaFrameLayout(0, 0, 160, 151),
                new CinemaFrameLayout(0, 0, 158, 149),
                new CinemaFrameLayout(0, 41, 160, 68),
                new CinemaFrameLayout(0, 6, 160, 135),
                new CinemaFrameLayout(0, 0, 160, 151),
                new CinemaFrameLayout(0, 6, 160, 141),
                new CinemaFrameLayout(0, 0, 160, 149),
                new CinemaFrameLayout(0, 0, 158, 151));
        for (int id = 1; id <= WarAnimScriptTable.SCRIPT_COUNT; id++) {
            CinemaFrameLayout layout = CinemaFrameLayout.forAnimation(id);
            assertThat(layout).isEqualTo(expected.get(id - 1));
            assertThat(layout.paneX() + layout.width()).isLessThanOrEqualTo(SpaceCombatCinemaPlayer.RIGHT_W);
            assertThat(layout.paneY() + layout.height()).isLessThanOrEqualTo(SpaceCombatCinemaPlayer.RIGHT_H);
        }
        assertThatIllegalArgumentException().isThrownBy(() -> CinemaFrameLayout.forAnimation(0));
        assertThatIllegalArgumentException().isThrownBy(() -> CinemaFrameLayout.forAnimation(26));
        assertThatIllegalArgumentException().isThrownBy(() -> new CinemaFrameLayout(-1, 0, 10, 10));
        assertThatIllegalArgumentException().isThrownBy(() -> new CinemaFrameLayout(0, -1, 10, 10));
        assertThatIllegalArgumentException().isThrownBy(() -> new CinemaFrameLayout(0, 0, 0, 10));
        assertThatIllegalArgumentException().isThrownBy(() -> new CinemaFrameLayout(0, 0, 10, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new CinemaFrameLayout(155, 0, 10, 10));
        assertThatIllegalArgumentException().isThrownBy(() -> new CinemaFrameLayout(0, 145, 10, 10));
    }

    @Test
    @DisplayName("extraRepeatsForScript returns 2 for script 3, 3 for script 15, 0 otherwise, and rejects out-of-range")
    void extraRepeatsLookupMatchesContract() {
        for (int id = 1; id <= WarAnimScriptTable.SCRIPT_COUNT; id++) {
            int expected = id == 3 ? 2 : (id == 15 ? 3 : 0);
            assertThat(SpaceCombatCinemaPlayer.extraRepeatsForScript(id)).isEqualTo(expected);
        }
        assertThatIllegalArgumentException().isThrownBy(() -> SpaceCombatCinemaPlayer.extraRepeatsForScript(0));
        assertThatIllegalArgumentException().isThrownBy(() -> SpaceCombatCinemaPlayer.extraRepeatsForScript(26));
    }

    @Test
    @DisplayName("SpaceCombatCinemaPlayer rejects null RNG, stays inactive on missing media, and clears state on reset")
    void lifecycleHandlesMissingMediaAndReset() {
        assertThatNullPointerException().isThrownBy(() -> new SpaceCombatCinemaPlayer(null));
        var player = new SpaceCombatCinemaPlayer(new SplittableRandom(9L));
        long initialRev = player.imageRevision();
        player.startBattle(42L, null, null);
        assertThat(player.isActiveForBattle(42L)).isTrue();
        assertThat(player.currentScript()).isZero();
        assertThat(player.hasNonCurtainPixels()).isFalse();
        assertThat(player.imageRevision()).isEqualTo(initialRev + 1);

        var canvas = new IndexedCanvas();
        canvas.fillRect(160, 49, 160, 151, 0x22);
        player.blitToCanvas(canvas);
        assertThat(canvas.pixelAt(160, 49)).isEqualTo(0x22);

        player.reset();
        assertThat(player.isActiveForBattle(42L)).isFalse();
        assertThat(player.currentScript()).isZero();
        assertThat(player.imageRevision()).isEqualTo(initialRev + 2);
    }
}
