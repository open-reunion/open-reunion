package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.HeadlessCombatSerialiser.GroundProjectileDto;
import org.openreunion.headless.HeadlessCombatSerialiser.GroundSlotDto;
import org.openreunion.headless.HeadlessCombatSerialiser.GroundUnitDto;
import org.openreunion.headless.HeadlessCombatSerialiser.PendingGroundAssignmentDto;
import org.openreunion.headless.HeadlessCombatSerialiser.PendingGroundEncounterDto;
import org.openreunion.headless.HeadlessCombatSerialiser.PendingSpaceEncounterDto;
import org.openreunion.headless.HeadlessCombatSerialiser.SpaceCombatShipDto;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesWriter;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ProjectileHeading;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.GroundCombatView.GroundProjectileView;
import org.openreunion.session.projection.GroundCombatView.GroundSlotView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatShipView;
import org.openreunion.testing.bundled.BundledCampaignFixtures;

class HeadlessWireCodeMappingTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final NewGameSeed SEED = BundledCampaignFixtures.standardSeed();

    @Test
    @DisplayName("HeadlessCombatSerialiser preserves canonical 1..4 wire ordinals for all SpaceUnitType values")
    void spaceUnitTypeWireOrdinalsMatchLegacyContract() {
        var ships = List.of(
                new SpaceCombatShipView(1, BattleSide.ATTACKER, SpaceUnitType.HUNTER, 10, 20, true, 0),
                new SpaceCombatShipView(2, BattleSide.ATTACKER, SpaceUnitType.STARFIGHTER, 11, 21, true, 0),
                new SpaceCombatShipView(3, BattleSide.DEFENDER, SpaceUnitType.DESTROYER, 12, 22, true, 0),
                new SpaceCombatShipView(4, BattleSide.DEFENDER, SpaceUnitType.CRUISER, 13, 23, true, 0));
        var encounter = new PendingSpaceEncounterView(
                true,
                1L,
                0,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                LocalisedText.plain("Morgrul"),
                1,
                false,
                false,
                0,
                2,
                2,
                2,
                2,
                List.of(),
                ships);

        PendingSpaceEncounterDto dto = HeadlessCombatSerialiser.toPendingSpaceEncounterDto(encounter);
        assertThat(dto.ships())
                .extracting(SpaceCombatShipDto::spaceClassOrdinal)
                .containsExactly(1, 2, 3, 4);
    }

    @Test
    @DisplayName("HeadlessCombatSerialiser preserves canonical 0..3 wire indices for all GroundUnitType values")
    void groundUnitTypeWireIndicesMatchLegacyContract() {
        var slots = List.of(
                new GroundSlotView(1, GroundUnitType.TROOPER, 5, 10),
                new GroundSlotView(2, GroundUnitType.BATTLE_TANK, 4, 52),
                new GroundSlotView(3, GroundUnitType.AIRCRAFT, 3, 84),
                new GroundSlotView(4, GroundUnitType.MISSILE_LAUNCHER, 2, 0));
        var assignment = new PendingGroundAssignmentView(
                true,
                1L,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                LocalisedText.plain("Morgrul"),
                false,
                slots,
                List.of(0, 0, 0, 0),
                slots);

        PendingGroundAssignmentDto dto = HeadlessCombatSerialiser.toPendingGroundAssignmentDto(assignment);
        assertThat(dto.attackerSlots()).extracting(GroundSlotDto::unitType).containsExactly(0, 1, 2, 3);
        assertThat(dto.defenderSlots()).extracting(GroundSlotDto::unitType).containsExactly(0, 1, 2, 3);
    }

    @Test
    @DisplayName(
            "HeadlessCombatSerialiser preserves canonical wire codes for CardinalDirection (1..4), GroundCombatEffect (0..8), and ProjectileHeading (0..15)")
    void groundCombatWireCodesMatchLegacyContract() {
        CardinalDirection[] directions = CardinalDirection.values();
        GroundCombatEffect[] effects = GroundCombatEffect.values();
        ProjectileHeading[] headings = ProjectileHeading.values();

        var units = IntStream.range(0, effects.length)
                .mapToObj(i -> new GroundUnitView(
                        BattleSide.ATTACKER,
                        i + 1,
                        GroundUnitType.TROOPER,
                        10,
                        100,
                        1,
                        1,
                        directions[i % directions.length],
                        0,
                        GroundUnitMode.HOLD,
                        0,
                        0,
                        0,
                        0,
                        0,
                        effects[i],
                        0,
                        0,
                        false,
                        20))
                .toList();
        var projectiles = IntStream.range(0, headings.length)
                .mapToObj(i -> new GroundProjectileView(BattleSide.ATTACKER, 0, 0, 10, 10, 1, 4, headings[i], 5))
                .toList();
        var encounter = new PendingGroundEncounterView(
                true,
                1L,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                LocalisedText.plain("Morgrul"),
                false,
                false,
                0,
                0,
                true,
                units,
                List.of(),
                projectiles,
                List.of(0, 0, 0, 0));

        PendingGroundEncounterDto dto = HeadlessCombatSerialiser.toPendingGroundEncounterDto(encounter);
        assertThat(dto.units()).extracting(GroundUnitDto::direction).containsExactly(1, 2, 3, 4, 1, 2, 3, 4, 1);
        assertThat(dto.units()).extracting(GroundUnitDto::effect).containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8);
        assertThat(dto.projectiles())
                .extracting(GroundProjectileDto::sprite)
                .containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15);
    }

    @ParameterizedTest(name = "category={0} rejected")
    @ValueSource(ints = {-1, 0, 5})
    @DisplayName("HeadlessCommandDispatcher rejects out-of-range FleetEquipmentCategory numbers with INVALID_TARGET")
    void dispatcherRejectsOutOfRangeFleetEquipmentCategory(int category) {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var line = """
                {"command":"adjustGroupUnit","fleetId":"1","category":%d,"shipSlot":0,"delta":1}
                """.formatted(category).strip();
        var result = HeadlessCommandDispatcher.processLine(
                line,
                session,
                PreferencesWriter.direct(PreferencesPersistence.ephemeral()),
                ApplicationPreferences.defaults());
        assertThat(result.outcome().status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(result.outcome().reason()).isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(result.outcome().detail()).isEqualTo("Unknown fleet equipment category: " + category);
    }

    @ParameterizedTest(name = "category={0} accepted by parser")
    @ValueSource(ints = {1, 2, 3, 4})
    @DisplayName(
            "HeadlessCommandDispatcher accepts canonical 1..4 FleetEquipmentCategory numbers for unit and attachment commands")
    void dispatcherAcceptsValidFleetEquipmentCategories(int category) {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var unitLine = """
                {"command":"adjustGroupUnit","fleetId":"1","category":%d,"shipSlot":0,"delta":1}
                """.formatted(category).strip();
        var unitResult = HeadlessCommandDispatcher.processLine(
                unitLine,
                session,
                PreferencesWriter.direct(PreferencesPersistence.ephemeral()),
                ApplicationPreferences.defaults());
        assertThat(unitResult.outcome().reason()).isEqualTo(RejectionReason.WRONG_PHASE);

        var attachLine = """
                {"command":"adjustGroupAttachment","fleetId":"1","category":%d,"shipSlot":0,"weaponSlot":0,"delta":1}
                """.formatted(category).strip();
        var attachResult = HeadlessCommandDispatcher.processLine(
                attachLine,
                session,
                PreferencesWriter.direct(PreferencesPersistence.ephemeral()),
                ApplicationPreferences.defaults());
        assertThat(attachResult.outcome().reason()).isEqualTo(RejectionReason.WRONG_PHASE);
    }

    @ParameterizedTest(name = "unitType={0} rejected")
    @ValueSource(ints = {-1, 4})
    @DisplayName("HeadlessCommandDispatcher rejects out-of-range GroundUnitType indices with INVALID_TARGET")
    void dispatcherRejectsOutOfRangeGroundUnitType(int unitType) {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var line = """
                {"command":"assignGroundUnitSlot","unitType":%d}
                """.formatted(unitType).strip();
        var result = HeadlessCommandDispatcher.processLine(
                line,
                session,
                PreferencesWriter.direct(PreferencesPersistence.ephemeral()),
                ApplicationPreferences.defaults());
        assertThat(result.outcome().status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(result.outcome().reason()).isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(result.outcome().detail()).isEqualTo("Unknown ground unit type index: " + unitType);
    }

    @ParameterizedTest(name = "unitType={0} accepted by parser")
    @ValueSource(ints = {0, 1, 2, 3})
    @DisplayName("HeadlessCommandDispatcher accepts canonical 0..3 GroundUnitType indices")
    void dispatcherAcceptsValidGroundUnitTypes(int unitType) {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var line = """
                {"command":"assignGroundUnitSlot","unitType":%d}
                """.formatted(unitType).strip();
        var result = HeadlessCommandDispatcher.processLine(
                line,
                session,
                PreferencesWriter.direct(PreferencesPersistence.ephemeral()),
                ApplicationPreferences.defaults());
        assertThat(result.outcome().reason()).isEqualTo(RejectionReason.WRONG_PHASE);
    }
}
