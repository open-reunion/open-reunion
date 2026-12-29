package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.SessionId;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.DiplomacyView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.time.GameDate;

class CockpitStarfieldTest {
    private static final int BACKGROUND_COLOUR = 127;
    private static final int BRIGHTEST_STAR_COLOUR = 112;

    @Test
    @DisplayName("CockpitStarfield rejects null random source and initialises bounded stars at tick zero")
    void rejectsNullRandomAndInitialisesBoundedStars() {
        assertThatThrownBy(() -> new CockpitStarfield(null)).isInstanceOf(NullPointerException.class);

        var starfield = new CockpitStarfield(new SplittableRandom(42L));
        assertThat(starfield.stepTick()).isZero();
        assertThat(starfield.pixelAt(-1, 0)).isEqualTo(BACKGROUND_COLOUR);
        assertThat(starfield.pixelAt(CockpitStarfield.WIDTH, 0)).isEqualTo(BACKGROUND_COLOUR);
        assertThat(starfield.pixelAt(0, -1)).isEqualTo(BACKGROUND_COLOUR);
        assertThat(starfield.pixelAt(0, CockpitStarfield.HEIGHT)).isEqualTo(BACKGROUND_COLOUR);

        int starPixels = countNonBackgroundPixels(starfield);
        assertThat(starPixels).isPositive().isLessThanOrEqualTo(CockpitStarfield.STAR_COUNT);
        assertAllPixelsInPaletteRange(starfield);
    }

    @Test
    @DisplayName("Normal transit stepping clears prior positions deterministically while keeping tick count accurate")
    void normalTransitClearsAndAdvancesDeterministically() {
        var first = new CockpitStarfield(new SplittableRandom(1234L));
        var second = new CockpitStarfield(new SplittableRandom(1234L));
        byte[] initial = snapshot(first);

        byte[] prev = initial;
        boolean sawPreviousStarErased = false;
        for (int i = 0; i < 40; i++) {
            first.step(false);
            second.step(false);
            assertThat(first.stepTick()).isEqualTo(i + 1);
            assertThat(countNonBackgroundPixels(first)).isPositive().isLessThanOrEqualTo(CockpitStarfield.STAR_COUNT);
            assertAllPixelsInPaletteRange(first);
            byte[] current = snapshot(first);
            if (!sawPreviousStarErased) {
                for (int px = 0; px < current.length; px++) {
                    if (Byte.toUnsignedInt(prev[px]) != BACKGROUND_COLOUR
                            && Byte.toUnsignedInt(current[px]) == BACKGROUND_COLOUR) {
                        sawPreviousStarErased = true;
                        break;
                    }
                }
            }
            prev = current;
        }
        assertThat(sawPreviousStarErased).isTrue();
        assertThat(snapshot(first)).isEqualTo(snapshot(second));
        assertThat(snapshot(first)).isNotEqualTo(initial);
    }

    @Test
    @DisplayName("Hyperspace trail stepping accumulates streaks until clearAndPlot or reset clears the buffer")
    void hyperspaceTrailsAccumulateAndClearCleanly() {
        var starfield = new CockpitStarfield(new SplittableRandom(99L));
        int initialCount = countNonBackgroundPixels(starfield);

        for (int i = 0; i < 30; i++) {
            starfield.step(true);
        }
        int trailedCount = countNonBackgroundPixels(starfield);
        assertThat(starfield.stepTick()).isEqualTo(30);
        assertThat(trailedCount).isGreaterThan(CockpitStarfield.STAR_COUNT + 500);

        starfield.clearAndPlot();
        assertThat(starfield.stepTick()).isEqualTo(30);
        assertThat(countNonBackgroundPixels(starfield))
                .isPositive()
                .isLessThanOrEqualTo(CockpitStarfield.STAR_COUNT)
                .isLessThan(trailedCount);

        starfield.reset();
        assertThat(starfield.stepTick()).isZero();
        assertThat(countNonBackgroundPixels(starfield)).isPositive().isLessThanOrEqualTo(CockpitStarfield.STAR_COUNT);
        assertThat(initialCount).isPositive();
    }

    @Test
    @DisplayName("FleetUiState advances starfield only when fleet is travelling and keeps trails during hyperspace")
    void fleetUiStateUsesFleetStatusForTransitAndHyperspaceTrails() {
        var ui = new FleetUiState();
        SessionProjection docked = fleetControlProjection(FleetStatus.DOCKED);
        SessionProjection orbiting = fleetControlProjection(FleetStatus.ORBITING);
        SessionProjection inTransit = fleetControlProjection(FleetStatus.IN_TRANSIT);
        SessionProjection approaching = fleetControlProjection(FleetStatus.APPROACHING_JUMP);
        SessionProjection hyperspace = fleetControlProjection(FleetStatus.HYPERSPACE_JUMP);

        ui.syncWithProjection(NavigationScreen.SHIP_INFO, NavigationScreen.FLEET_CONTROL, docked);
        ui.tick60Hz(NavigationScreen.FLEET_CONTROL, docked);
        ui.tick60Hz(NavigationScreen.FLEET_CONTROL, orbiting);
        assertThat(ui.snapshot().starStepTick()).isZero();

        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, inTransit);
        ui.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit);
        ui.tick60Hz(NavigationScreen.FLEET_CONTROL, approaching);
        assertThat(ui.snapshot().starStepTick()).isEqualTo(2);
        assertThat(countNonBackgroundPixels(ui)).isLessThanOrEqualTo(FleetUiState.STAR_COUNT);

        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, hyperspace);
        for (int i = 0; i < 30; i++) {
            ui.tick60Hz(NavigationScreen.FLEET_CONTROL, hyperspace);
        }
        assertThat(ui.snapshot().starStepTick()).isEqualTo(32);
        assertThat(countNonBackgroundPixels(ui)).isGreaterThan(FleetUiState.STAR_COUNT + 500);
    }

    @Test
    @DisplayName("Hyperspace exit flash runs steps 1..31 with midpoint trail clear and is suppressed behind modals")
    void hyperspaceExitFlashStepsAndModalSuppression() {
        var ui = new FleetUiState();
        SessionProjection hyperspace = fleetControlProjection(FleetStatus.HYPERSPACE_JUMP);
        SessionProjection inTransit = fleetControlProjection(FleetStatus.IN_TRANSIT);

        ui.syncWithProjection(NavigationScreen.SHIP_INFO, NavigationScreen.FLEET_CONTROL, hyperspace);
        for (int i = 0; i < 30; i++) {
            ui.tick60Hz(NavigationScreen.FLEET_CONTROL, hyperspace);
        }
        int trailedBeforeExit = countNonBackgroundPixels(ui);
        assertThat(trailedBeforeExit).isGreaterThan(FleetUiState.STAR_COUNT + 500);

        // Blocking modal suppresses flash start and pauses stepping.
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, inTransit, true);
        assertThat(ui.isHyperspaceExitFlashing()).isFalse();
        int stepBeforeModalTick = ui.snapshot().starStepTick();
        ui.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit, true);
        assertThat(ui.snapshot().starStepTick()).isEqualTo(stepBeforeModalTick);
        assertThat(countNonBackgroundPixels(ui)).isEqualTo(trailedBeforeExit);

        // Re-sync from hyperspace to in-transit without a blocking modal to trigger exit flash 1..31.
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, hyperspace, false);
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, inTransit, false);
        assertThat(ui.isHyperspaceExitFlashing()).isTrue();
        assertThat(ui.snapshot().hyperspaceExitFlashStep()).isEqualTo(1);
        assertThat(ui.hyperspaceExitWhitenLevel()).isEqualTo(14);

        for (int step = 2; step <= 15; step++) {
            ui.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit, false);
            assertThat(ui.snapshot().hyperspaceExitFlashStep()).isEqualTo(step);
            assertThat(ui.hyperspaceExitWhitenLevel()).isEqualTo(15 - step);
            assertThat(countNonBackgroundPixels(ui)).isGreaterThan(FleetUiState.STAR_COUNT + 500);
        }

        // Step 16 clears accumulated trails at peak white.
        ui.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit, false);
        assertThat(ui.snapshot().hyperspaceExitFlashStep()).isEqualTo(16);
        assertThat(ui.hyperspaceExitWhitenLevel()).isZero();
        assertThat(countNonBackgroundPixels(ui)).isPositive().isLessThanOrEqualTo(FleetUiState.STAR_COUNT);

        for (int step = 17; step <= 31; step++) {
            ui.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit, false);
            assertThat(ui.snapshot().hyperspaceExitFlashStep()).isEqualTo(step);
            assertThat(ui.hyperspaceExitWhitenLevel()).isEqualTo(step - 16);
            assertThat(ui.isHyperspaceExitFlashing()).isTrue();
            assertThat(countNonBackgroundPixels(ui)).isPositive().isLessThanOrEqualTo(FleetUiState.STAR_COUNT);
        }

        // Step 32 completes the flash sequence.
        ui.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit, false);
        assertThat(ui.isHyperspaceExitFlashing()).isFalse();
        assertThat(ui.snapshot().hyperspaceExitFlashStep()).isZero();
        assertThat(ui.hyperspaceExitWhitenLevel()).isEqualTo(15);
        assertThat(countNonBackgroundPixels(ui)).isPositive().isLessThanOrEqualTo(FleetUiState.STAR_COUNT);

        // Modal pauses an already-active flash without advancing flash step or starfield tick.
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, hyperspace, false);
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, inTransit, false);
        assertThat(ui.snapshot().hyperspaceExitFlashStep()).isEqualTo(1);
        int pausedStarTick = ui.snapshot().starStepTick();
        ui.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit, true);
        assertThat(ui.snapshot().hyperspaceExitFlashStep()).isEqualTo(1);
        assertThat(ui.snapshot().starStepTick()).isEqualTo(pausedStarTick);

        // Switching selected fleet mid-flash cancels flash cleanly.
        SessionProjection otherFleet = fleetControlProjection("fleet-2", FleetStatus.IN_TRANSIT);
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, otherFleet, false);
        assertThat(ui.isHyperspaceExitFlashing()).isFalse();

        // Leaving FLEET_CONTROL mid-flash cancels flash cleanly.
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, hyperspace, false);
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, inTransit, false);
        assertThat(ui.isHyperspaceExitFlashing()).isTrue();
        ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.SHIP_INFO, inTransit, false);
        assertThat(ui.isHyperspaceExitFlashing()).isFalse();

        // Non-IN_TRANSIT exits from HYPERSPACE_JUMP must not trigger the exit flash.
        for (FleetStatus nonFlashTarget :
                new FleetStatus[] {FleetStatus.APPROACHING_JUMP, FleetStatus.DOCKED, FleetStatus.ORBITING}) {
            SessionProjection targetProj = fleetControlProjection("fleet-1", nonFlashTarget);
            ui.syncWithProjection(NavigationScreen.SHIP_INFO, NavigationScreen.FLEET_CONTROL, hyperspace, false);
            ui.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, targetProj, false);
            assertThat(ui.isHyperspaceExitFlashing())
                    .as("transition to %s must not start exit flash", nonFlashTarget)
                    .isFalse();
        }

        ui.resetAll();
        assertThat(ui.snapshot().starStepTick()).isZero();
        assertThat(ui.isHyperspaceExitFlashing()).isFalse();
    }

    @Test
    @DisplayName("Exit flash midpoint clears trails when fleet stops travelling or re-enters hyperspace on step 16")
    void exitFlashMidpointClearsTrailsAcrossEdgeCases() {
        SessionProjection hyperspace = fleetControlProjection(FleetStatus.HYPERSPACE_JUMP);
        SessionProjection inTransit = fleetControlProjection(FleetStatus.IN_TRANSIT);
        SessionProjection docked = fleetControlProjection(FleetStatus.DOCKED);

        // Edge case 1: fleet docks before step 16 (no starfield.step call on midpoint tick).
        var dockedAtMidpoint = new FleetUiState();
        dockedAtMidpoint.syncWithProjection(NavigationScreen.SHIP_INFO, NavigationScreen.FLEET_CONTROL, hyperspace);
        for (int i = 0; i < 30; i++) {
            dockedAtMidpoint.tick60Hz(NavigationScreen.FLEET_CONTROL, hyperspace);
        }
        dockedAtMidpoint.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, inTransit);
        for (int step = 2; step <= 15; step++) {
            dockedAtMidpoint.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit);
        }
        assertThat(countNonBackgroundPixels(dockedAtMidpoint)).isGreaterThan(FleetUiState.STAR_COUNT + 500);
        int tickBeforeDockedMidpoint = dockedAtMidpoint.snapshot().starStepTick();
        dockedAtMidpoint.tick60Hz(NavigationScreen.FLEET_CONTROL, docked);
        assertThat(dockedAtMidpoint.snapshot().hyperspaceExitFlashStep()).isEqualTo(16);
        assertThat(dockedAtMidpoint.snapshot().starStepTick()).isEqualTo(tickBeforeDockedMidpoint);
        assertThat(countNonBackgroundPixels(dockedAtMidpoint))
                .isPositive()
                .isLessThanOrEqualTo(FleetUiState.STAR_COUNT);

        // Edge case 2: fleet re-enters HYPERSPACE_JUMP right on step 16 (keepTrails == true).
        var hyperAtMidpoint = new FleetUiState();
        hyperAtMidpoint.syncWithProjection(NavigationScreen.SHIP_INFO, NavigationScreen.FLEET_CONTROL, hyperspace);
        for (int i = 0; i < 30; i++) {
            hyperAtMidpoint.tick60Hz(NavigationScreen.FLEET_CONTROL, hyperspace);
        }
        hyperAtMidpoint.syncWithProjection(NavigationScreen.FLEET_CONTROL, NavigationScreen.FLEET_CONTROL, inTransit);
        for (int step = 2; step <= 15; step++) {
            hyperAtMidpoint.tick60Hz(NavigationScreen.FLEET_CONTROL, inTransit);
        }
        int trailedBeforeHyperMidpoint = countNonBackgroundPixels(hyperAtMidpoint);
        assertThat(trailedBeforeHyperMidpoint).isGreaterThan(FleetUiState.STAR_COUNT * 2);
        int tickBeforeHyperMidpoint = hyperAtMidpoint.snapshot().starStepTick();
        hyperAtMidpoint.tick60Hz(NavigationScreen.FLEET_CONTROL, hyperspace);
        assertThat(hyperAtMidpoint.snapshot().hyperspaceExitFlashStep()).isEqualTo(16);
        assertThat(hyperAtMidpoint.snapshot().starStepTick()).isEqualTo(tickBeforeHyperMidpoint + 1);
        // clearAndPlot() runs before step(true), leaving at most pre-step + post-step positions (<= 2 * STAR_COUNT).
        assertThat(countNonBackgroundPixels(hyperAtMidpoint))
                .isPositive()
                .isLessThan(trailedBeforeHyperMidpoint)
                .isLessThanOrEqualTo(FleetUiState.STAR_COUNT * 2);
    }

    private static SessionProjection fleetControlProjection(FleetStatus status) {
        return fleetControlProjection("fleet-1", status);
    }

    private static SessionProjection fleetControlProjection(String fleetId, FleetStatus status) {
        var resources = new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0);
        var fleet = PlayerFleetView.builder(fleetId, "Alpha", FleetKind.ARMY, status, resources)
                .targetBodyId("amnesty.p5")
                .leg1Work(0)
                .jumpWork(0)
                .leg2Work(0)
                .estimatedRemainingHours(1)
                .slots(List.of())
                .cargoItems(List.of())
                .cargoCapacityTonnes(100)
                .usedCargoSpaceTonnes(0)
                .hasFlightCapableShip(true)
                .manuallyDisbandable(false)
                .build();
        var roster = new FleetRosterView(
                true,
                List.of(true, false, false, false),
                FleetListMode.MOBILE,
                fleetId,
                "",
                List.of(fleet),
                new NewFleetEditorView.None(),
                new DestinationPickerView.None(),
                false);
        ColonyEconomyView empty = ColonyEconomyView.empty();
        var economy = ColonyEconomyView.builder()
                .selectedBodyId("amnesty.p5")
                .terminalHomeLoss(false)
                .treasuryCarry(0)
                .bodies(empty.bodies())
                .facilities(empty.facilities())
                .personnel(empty.personnel())
                .spaceLocal(empty.spaceLocal())
                .homeItemStock(Map.of())
                .research(empty.research())
                .manufacturing(empty.manufacturing())
                .recon(empty.recon())
                .messages(List.of())
                .fleets(roster)
                .diplomacy(DiplomacyView.empty())
                .build();
        var campaign = new CampaignView.Active(
                "camp-1",
                HeroId.HERO_ONE,
                new GameDate(2927, 1, 1, 0),
                0,
                resources,
                0,
                0,
                0,
                0,
                false,
                List.of(),
                List.of(),
                new PendingNoticeView.None(),
                economy);
        return new SessionProjection(
                SessionId.generate(),
                1L,
                SessionHealth.HEALTHY,
                NavigationScreen.FLEET_CONTROL,
                true,
                new MediaStateProjection.NotSelected("recipe", 1),
                ImprovementSelections.allOff(),
                campaign,
                new SaveRequestStatus.None(),
                List.of());
    }

    private static byte[] snapshot(CockpitStarfield starfield) {
        byte[] out = new byte[CockpitStarfield.WIDTH * CockpitStarfield.HEIGHT];
        for (int y = 0; y < CockpitStarfield.HEIGHT; y++) {
            for (int x = 0; x < CockpitStarfield.WIDTH; x++) {
                out[(y * CockpitStarfield.WIDTH) + x] = (byte) starfield.pixelAt(x, y);
            }
        }
        return out;
    }

    private static int countNonBackgroundPixels(CockpitStarfield starfield) {
        int count = 0;
        for (int y = 0; y < CockpitStarfield.HEIGHT; y++) {
            for (int x = 0; x < CockpitStarfield.WIDTH; x++) {
                if (starfield.pixelAt(x, y) != BACKGROUND_COLOUR) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int countNonBackgroundPixels(FleetUiState ui) {
        int count = 0;
        for (int y = 0; y < FleetUiState.STARFIELD_HEIGHT; y++) {
            for (int x = 0; x < FleetUiState.STARFIELD_WIDTH; x++) {
                if (ui.starfieldPixel(x, y) != BACKGROUND_COLOUR) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void assertAllPixelsInPaletteRange(CockpitStarfield starfield) {
        for (int y = 0; y < CockpitStarfield.HEIGHT; y++) {
            for (int x = 0; x < CockpitStarfield.WIDTH; x++) {
                assertThat(starfield.pixelAt(x, y)).isBetween(BRIGHTEST_STAR_COLOUR, BACKGROUND_COLOUR);
            }
        }
    }
}
