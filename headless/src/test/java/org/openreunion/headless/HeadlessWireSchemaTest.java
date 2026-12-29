package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;

class HeadlessWireSchemaTest {

    record FleetModeCmd(FleetListMode listMode) {}

    record MainComputerModeCmd(MainComputerMode mode) {}

    @Test
    @DisplayName("HeadlessWireSchema maps all headless lowercase enum wire keys bijectively and uniquely")
    void allHeadlessWireKeysAreUniqueAndRoundTrip() {
        assertUniqueAndBound(DestinationPickerMode.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(DiscoveryRoute.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(EranMissionTarget.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(FactionRelation.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(FleetKind.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(FleetListMode.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(FleetStatus.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(MainComputerMode.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(OreKind.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(ResearchDiscipline.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(SpyReportKind.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(StaffRole.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(SystemKnowledge.class, HeadlessWireSchema::wireKey);
        assertUniqueAndBound(UnitClass.class, HeadlessWireSchema::wireKey);

        var localActorKeys = new HashSet<String>();
        for (LocalActor actor : LocalActor.values()) {
            assertThat(localActorKeys.add(HeadlessWireSchema.wireKey(actor))).isTrue();
        }
    }

    @ParameterizedTest(name = "rejects invalid FleetListMode token {0}")
    @ValueSource(strings = {"\"\"", "\"MOBILE\"", "\" mobile\"", "\"mobile \"", "\"orbit\"", "1", "true", "null"})
    @DisplayName("HeadlessWireSchema.COMMAND_BINDER strictly rejects non-canonical and non-string FleetListMode tokens")
    void commandBinderRejectsInvalidFleetListMode(String raw) {
        assertThatThrownBy(() ->
                        HeadlessWireSchema.COMMAND_BINDER.readStrict("{\"listMode\":" + raw + "}", FleetModeCmd.class))
                .isInstanceOf(StrictJsonException.class);
    }

    @ParameterizedTest(name = "rejects invalid MainComputerMode token {0}")
    @ValueSource(strings = {"\"\"", "\"OWNED\"", "\" owned\"", "\"owned \"", "\"all\"", "1", "false", "null"})
    @DisplayName(
            "HeadlessWireSchema.COMMAND_BINDER strictly rejects non-canonical and non-string MainComputerMode tokens")
    void commandBinderRejectsInvalidMainComputerMode(String raw) {
        assertThatThrownBy(() -> HeadlessWireSchema.COMMAND_BINDER.readStrict(
                        "{\"mode\":" + raw + "}", MainComputerModeCmd.class))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "HeadlessWireSchema tolerant CLI parsers accept lowercase wire keys, UPPERCASE enum names, and trimmed inputs while rejecting unknowns")
    void tolerantCliParsersPreserveAcceptedSyntaxAndRejectUnknowns() {
        for (StaffRole role : StaffRole.values()) {
            String key = HeadlessWireSchema.wireKey(role);
            assertThat(HeadlessWireSchema.parseTolerantStaffRole(key)).contains(role);
            assertThat(HeadlessWireSchema.parseTolerantStaffRole("  " + role.name() + "  "))
                    .contains(role);
        }
        assertThat(HeadlessWireSchema.parseTolerantStaffRole("engineer")).isEmpty();

        for (LocalActor actor : LocalActor.values()) {
            String key = HeadlessWireSchema.wireKey(actor);
            assertThat(HeadlessWireSchema.parseTolerantLocalActor(key)).contains(actor);
            assertThat(HeadlessWireSchema.parseTolerantLocalActor("  " + actor.name() + "  "))
                    .contains(actor);
        }
        assertThat(HeadlessWireSchema.parseTolerantLocalActor("unknown")).isEmpty();

        for (OreKind ore : OreKind.values()) {
            String key = HeadlessWireSchema.wireKey(ore);
            assertThat(HeadlessWireSchema.parseTolerantOreKind(key)).contains(ore);
            assertThat(HeadlessWireSchema.parseTolerantOreKind("  " + ore.name() + "  "))
                    .contains(ore);
        }
        assertThat(HeadlessWireSchema.parseTolerantOreKind("unobtainium")).isEmpty();
    }

    @Test
    @DisplayName(
            "HeadlessWireSchema.PROJECTION_BINDER preserves exact lowercase tokens without altering UPPERCASE enum fields")
    void projectionBinderSerialisesExpectedCaseAndLeavesUppercaseEnumsUntouched() {
        var mixed = new LinkedHashMap<String, Object>();
        mixed.put("role", StaffRole.FIGHTER);
        mixed.put("actor", LocalActor.BOUNTY_HUNTER);
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(mixed))
                .isEqualTo("{\"role\":\"fighter\",\"actor\":\"BOUNTY_HUNTER\"}");
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(List.of(
                        DestinationPickerMode.TRADE_ROUTE, DiscoveryRoute.MENTAL_RADAR, FactionRelation.ALLIED)))
                .isEqualTo("[\"trade-route\",\"mental-radar\",\"allied\"]");
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(new FleetModeCmd(FleetListMode.LOCAL)))
                .isEqualTo("{\"listMode\":\"local\"}");
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(
                        new MainComputerModeCmd(MainComputerMode.ALIEN)))
                .isEqualTo("{\"mode\":\"alien\"}");
        assertThat(HeadlessWireSchema.wireKey(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE))
                .isEqualTo("artificialIntelligence");
        assertThat(HeadlessWireSchema.wireKey(UnitClass.MISSILE_LAUNCHER)).isEqualTo("missile-launcher");
        assertThat(HeadlessWireSchema.wireKey(FleetStatus.HYPERSPACE_JUMP)).isEqualTo("hyperspace-jump");
        assertThat(HeadlessWireSchema.wireKey(StaffRole.PILOT).toUpperCase(Locale.ROOT))
                .isEqualTo("PILOT");
    }

    private static <E extends Enum<E>> void assertUniqueAndBound(Class<E> enumType, Function<E, String> wireKey) {
        var seen = new HashSet<String>();
        for (E constant : enumType.getEnumConstants()) {
            String key = wireKey.apply(constant);
            assertThat(seen.add(key)).isTrue();
            assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(Map.of("k", constant)))
                    .isEqualTo("{\"k\":\"" + key + "\"}");
        }
    }
}
