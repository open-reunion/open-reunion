package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.ground.GroundAssignmentDraft;
import org.openreunion.forces.ground.GroundCombatSimulator;
import org.openreunion.forces.ground.GroundEncounterRoster;
import org.openreunion.forces.ground.GroundEncounterRoster.AssignedSlot;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.session.projection.GroundCombatView.GroundBaseView;
import org.openreunion.session.projection.GroundCombatView.GroundSlotView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.testing.CoreTestCatalogues;

class ColonyEconomyProjectorGroundTest {
    private static final BodyRef.Planet MIRACH_3 = (BodyRef.Planet) BodyRef.parseTaggedKey("mirach.p3");
    private static final BodyRef.Planet HOME = (BodyRef.Planet) BodyRef.parseTaggedKey("amnesty.p5");
    private static final FactionId MORGRUL = new FactionId("morgrul");

    @Test
    @DisplayName(
            "projectGroundEncounter exposes only mobile combat units in units() with typed enums and static slot-21 bases in bases()")
    void projectGroundEncounterSeparatesMobileUnitsAndStaticBases() {
        assertBaseSeparationProjection(MIRACH_3, true, 0, false, 14, true);
        assertBaseSeparationProjection(HOME, false, 0, true, 15, false);
    }

    @Test
    @DisplayName("GroundBaseView occupiesTile matches exact 1x1 and 2x2 footprints and validates invariants")
    void groundBaseViewFootprintAndValidation() {
        var oneByOne = new GroundBaseView(BattleSide.ATTACKER, GroundCombatSimulator.BASE_SLOT, 0, 4, false);
        assertThat(oneByOne.occupiesTile(0, 4)).isTrue();
        assertThat(oneByOne.occupiesTile(1, 4)).isFalse();
        assertThat(oneByOne.occupiesTile(0, 5)).isFalse();

        var twoByTwo = new GroundBaseView(BattleSide.DEFENDER, GroundCombatSimulator.BASE_SLOT, 14, 4, true);
        assertThat(twoByTwo.occupiesTile(14, 4)).isTrue();
        assertThat(twoByTwo.occupiesTile(15, 4)).isTrue();
        assertThat(twoByTwo.occupiesTile(14, 5)).isTrue();
        assertThat(twoByTwo.occupiesTile(15, 5)).isTrue();
        assertThat(twoByTwo.occupiesTile(13, 4)).isFalse();
        assertThat(twoByTwo.occupiesTile(14, 6)).isFalse();

        assertThatThrownBy(() -> new GroundBaseView(BattleSide.ATTACKER, 0, 0, 4, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GroundBaseView(BattleSide.ATTACKER, 21, -1, 4, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GroundBaseView(BattleSide.ATTACKER, 21, 0, -1, false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("GroundUnitView and GroundSlotView validate slotIndex, non-null enums, counts, and displayStrength")
    void groundUnitViewValidatesInvariants() {
        assertThat(GroundBaseView.BASE_SLOT).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThatThrownBy(() -> new GroundSlotView(0, GroundUnitType.TROOPER, 1, 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GroundSlotView(1, null, 1, 2)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GroundSlotView(1, GroundUnitType.TROOPER, -1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GroundSlotView(1, GroundUnitType.TROOPER, 1, -1))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new GroundUnitView(
                        BattleSide.ATTACKER,
                        0,
                        GroundUnitType.TROOPER,
                        1,
                        100,
                        0,
                        0,
                        CardinalDirection.WEST,
                        0,
                        GroundUnitMode.HOLD,
                        0,
                        0,
                        0,
                        0,
                        0,
                        GroundCombatEffect.NONE,
                        0,
                        0,
                        false,
                        2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GroundUnitView(
                        BattleSide.ATTACKER,
                        1,
                        null,
                        1,
                        100,
                        0,
                        0,
                        CardinalDirection.WEST,
                        0,
                        GroundUnitMode.HOLD,
                        0,
                        0,
                        0,
                        0,
                        0,
                        GroundCombatEffect.NONE,
                        0,
                        0,
                        false,
                        2))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GroundUnitView(
                        BattleSide.ATTACKER,
                        1,
                        GroundUnitType.TROOPER,
                        1,
                        100,
                        0,
                        0,
                        CardinalDirection.WEST,
                        0,
                        null,
                        0,
                        0,
                        0,
                        0,
                        0,
                        GroundCombatEffect.NONE,
                        0,
                        0,
                        false,
                        2))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GroundUnitView(
                        BattleSide.ATTACKER,
                        1,
                        GroundUnitType.TROOPER,
                        1,
                        100,
                        0,
                        0,
                        CardinalDirection.WEST,
                        0,
                        GroundUnitMode.HOLD,
                        0,
                        0,
                        0,
                        0,
                        0,
                        GroundCombatEffect.NONE,
                        0,
                        0,
                        false,
                        -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertBaseSeparationProjection(
            BodyRef.Planet body,
            boolean playerAttack,
            int expectedAttBaseX,
            boolean expectedAttTwoByTwo,
            int expectedDefBaseX,
            boolean expectedDefTwoByTwo) {
        var roster = new GroundEncounterRoster(
                body,
                playerAttack,
                List.of(5, 0, 0, 0),
                List.of(10, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(4, 0, 0, 0),
                List.of(8, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 5)),
                List.of(0, 0, 0, 0),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 4)));
        var sim = GroundCombatSimulator.enter(new GroundAssignmentDraft(roster), new ReunionLcg32(17L));
        var encounter =
                new PendingGroundEncounter(body, body, MORGRUL, new LocalisedText.Plain("Morgrul"), playerAttack);

        PendingGroundEncounterView view =
                CombatProjector.projectGroundEncounter(CoreTestCatalogues.standard(), encounter, 9L, sim);
        assertThat(view.units()).hasSize(2);
        assertThat(view.units())
                .noneMatch(u -> u.slotIndex() == GroundCombatSimulator.BASE_SLOT)
                .allSatisfy(u -> {
                    assertThat(u.unitKind()).isEqualTo(GroundUnitType.TROOPER);
                    assertThat(u.displayStrength()).isEqualTo(u.count() * 2);
                });
        assertThat(view.units().get(0).side()).isEqualTo(BattleSide.ATTACKER);
        assertThat(view.units().get(0).slotIndex()).isEqualTo(1);
        assertThat(view.units().get(0).mode()).isEqualTo(GroundUnitMode.HOLD);
        assertThat(view.units().get(1).side()).isEqualTo(BattleSide.DEFENDER);
        assertThat(view.units().get(1).slotIndex()).isEqualTo(1);
        assertThat(view.units().get(1).mode()).isEqualTo(GroundUnitMode.ATTACK);
        assertThat(view.units().get(1).targetSlot()).isEqualTo(1);
        assertThat(view.bases())
                .containsExactly(
                        new GroundBaseView(
                                BattleSide.ATTACKER,
                                GroundCombatSimulator.BASE_SLOT,
                                expectedAttBaseX,
                                4,
                                expectedAttTwoByTwo),
                        new GroundBaseView(
                                BattleSide.DEFENDER,
                                GroundCombatSimulator.BASE_SLOT,
                                expectedDefBaseX,
                                4,
                                expectedDefTwoByTwo));
        assertThatThrownBy(() -> new PendingGroundEncounterView(
                        true,
                        1L,
                        body.taggedKey(),
                        body.taggedKey(),
                        "humans",
                        new LocalisedText.Plain("Humans"),
                        playerAttack,
                        false,
                        1,
                        0,
                        true,
                        List.of(),
                        null,
                        List.of(),
                        List.of(0, 0, 0, 0)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> view.bases()
                        .add(new GroundBaseView(BattleSide.ATTACKER, GroundCombatSimulator.BASE_SLOT, 0, 4, false)))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
