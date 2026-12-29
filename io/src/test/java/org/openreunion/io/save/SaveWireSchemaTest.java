package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.colonies.CivilNoticeEpisode;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.CanonicalJson;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.CourseQuote;
import org.openreunion.personnel.CourseSlot;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.PirateDealWindow;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class SaveWireSchemaTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final String FIXED_CAMPAIGN_ID = "11111111-2222-3333-4444-555555555555";
    // Updated after tightening PERSONNEL+Advisor saves to clock="disk" (-3 bytes vs prior 64064-byte golden).
    private static final String GOLDEN_RICH_FILE_SHA256 =
            "6cdcae890c842d8b5f0e61185bfa8f44d2440a1c527d24d123581927dec4ac13";
    private static final String GOLDEN_RICH_ENVELOPE_SHA256 =
            "f52e3b83ea7c67b741275d9318074fd594866e112e8222d75aa9ddced39cd92b";
    private static final int GOLDEN_RICH_LENGTH = 64061;

    record IdsDto(
            SystemId system,
            BodyRef body,
            BodyRef.Planet planet,
            FactionId faction,
            InventionId invention,
            FacilityTypeId facility,
            Map<SystemId, SystemKnowledge> systemMap,
            Map<BodyRef.Planet, PlanetKnowledge> planetMap) {}

    @Test
    @DisplayName("Rich Save v1 snapshot matches pre-refactor golden canonical JSON bytes and SHA-256 digests exactly")
    void richSnapshotMatchesGoldenCanonicalBytesAndSha256() {
        CampaignSnapshot rich = buildRichSnapshot();
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, rich);
        String json = new String(encoded, StandardCharsets.UTF_8);
        assertThat(encoded).hasSize(GOLDEN_RICH_LENGTH);
        assertThat(CanonicalJson.sha256Hex(encoded)).isEqualTo(GOLDEN_RICH_FILE_SHA256);
        assertThat(json)
                .contains("\"localFlags\":[\"bartender-league-tip-paid\",\"bartender-spy-hint-given\","
                        + "\"bounty-hunter-met\",\"eran-league-mission-accepted\",\"informer-pirate-intro-paid\","
                        + "\"mka-contact-disclosed\",\"pirate-deal-windows-opened\",\"spy-contacted\","
                        + "\"undorling-patron-spoken\"]")
                .contains("\"fullOres\":[\"detoxin\",\"texon\"]");
        var decoded = NativeSaveCodec.decode(encoded, CATALOGUE);
        assertThat(decoded.sha256()).isEqualTo(GOLDEN_RICH_ENVELOPE_SHA256);
        assertThat(decoded.snapshot()).isEqualTo(rich);
    }

    @Test
    @DisplayName(
            "SaveWireSchema.BINDER round-trips all 22 persisted enums bijectively and rejects non-canonical, unknown, and non-string tokens")
    void allPersistedEnumsRoundTripAndRejectMalformedTokens() {
        assertEnumRoundTrip(CivilCondition.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(ContinuationKind.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(EranMissionTarget.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(FactionRelation.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(FleetKind.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(FleetListMode.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(FleetStatus.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(ForeignForceActivity.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(ForeignForceMission.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(IntelligenceReportLevel.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(LocalActor.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(Context.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(Phase.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(OreKind.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(PlanetKnowledge.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(ResearchKnowledge.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(SpaceLocalFlag.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(SpyReportKind.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(StaffRole.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(SystemKnowledge.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(TradeRoutePhase.class, SaveWireSchema::wireKey);
        assertEnumRoundTrip(UnitClass.class, SaveWireSchema::wireKey);

        assertThat(SaveWireSchema.parseForeignForceMission("high-space-attack"))
                .isEqualTo(ForeignForceMission.HIGH_SPACE_ATTACK);
        assertThat(SaveWireSchema.parseEranMissionTarget("lisonian")).isEqualTo(EranMissionTarget.LISONIAN);
        assertThat(SaveWireSchema.parseSpyReportKind("weapons")).isEqualTo(SpyReportKind.WEAPONS);
        assertThatThrownBy(() -> SaveWireSchema.parseForeignForceMission("ASSAULT"))
                .isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> SaveWireSchema.parseEranMissionTarget("LISONIAN"))
                .isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> SaveWireSchema.parseSpyReportKind("WEAPONS")).isInstanceOf(StrictJsonException.class);

        assertThat(SaveWireSchema.decodeSavedScreen("command-room")).isEqualTo("COMMAND_ROOM");
        assertThat(SaveWireSchema.encodeSavedScreen("COMMAND_ROOM")).isEqualTo("command-room");
        assertThat(SaveWireSchema.decodeSavedScreen("trade-route-inspector")).isEqualTo("TRADE_ROUTE_INSPECTOR");
        assertThat(SaveWireSchema.encodeSavedScreen("TRADE_ROUTE_INSPECTOR")).isEqualTo("trade-route-inspector");
        assertThatThrownBy(() -> SaveWireSchema.decodeSavedScreen("space-combat"))
                .isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> SaveWireSchema.decodeSavedScreen("unknown-screen"))
                .isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> SaveWireSchema.encodeSavedScreen("SPACE_COMBAT"))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName("SaveWireSchema.BINDER validates all 6 syntactic ID types and rejects moons in Planet-keyed maps")
    void syntacticIdsRoundTripAndRejectInvalidSyntax() {
        var dto = new IdsDto(
                new SystemId("amnesty"),
                BodyRef.parseTaggedKey("amnesty.p5.m1"),
                BodyRef.planet(new SystemId("amnesty"), 5),
                new FactionId("jaanosian"),
                new InventionId("satellite"),
                new FacilityTypeId("command-centre"),
                Map.of(new SystemId("amnesty"), SystemKnowledge.EXPLORED),
                Map.of(BodyRef.planet(new SystemId("amnesty"), 5), PlanetKnowledge.EXPLORED));

        String json = SaveWireSchema.BINDER.writeCompactJson(dto);
        assertThat(SaveWireSchema.BINDER.readStrict(json, IdsDto.class)).isEqualTo(dto);

        String validBase = "{\"system\":\"amnesty\",\"body\":\"amnesty.p5.m1\",\"planet\":\"amnesty.p5\","
                + "\"faction\":\"jaanosian\",\"invention\":\"satellite\",\"facility\":\"command-centre\","
                + "\"systemMap\":{\"amnesty\":\"explored\"},\"planetMap\":{\"amnesty.p5\":\"explored\"}}";
        assertThat(SaveWireSchema.BINDER.readStrict(validBase, IdsDto.class)).isEqualTo(dto);

        List<String> invalidMutations = List.of(
                validBase.replace("\"system\":\"amnesty\"", "\"system\":\"Amnesty\""),
                validBase.replace("\"system\":\"amnesty\"", "\"system\":\"system:amnesty\""),
                validBase.replace("\"body\":\"amnesty.p5.m1\"", "\"body\":\"amnesty.p0\""),
                validBase.replace("\"planet\":\"amnesty.p5\"", "\"planet\":\"amnesty.p5.m1\""),
                validBase.replace(
                        "\"planetMap\":{\"amnesty.p5\":\"explored\"}",
                        "\"planetMap\":{\"amnesty.p5.m1\":\"explored\"}"),
                validBase.replace("\"faction\":\"jaanosian\"", "\"faction\":\" jaanosian\""),
                validBase.replace("\"invention\":\"satellite\"", "\"invention\":\"\""),
                validBase.replace("\"facility\":\"command-centre\"", "\"facility\":123"));
        for (String bad : invalidMutations) {
            assertThatThrownBy(() -> SaveWireSchema.BINDER.readStrict(bad, IdsDto.class))
                    .withFailMessage("Expected StrictJsonException for: %s", bad)
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    private static <E extends Enum<E>> void assertEnumRoundTrip(Class<E> enumType, Function<E, String> wireKey) {
        var seen = new HashSet<String>();
        for (E constant : enumType.getEnumConstants()) {
            String key = wireKey.apply(constant);
            assertThat(seen.add(key)).isTrue();
            String json = SaveWireSchema.BINDER.writeCompactJson(Map.of("v", constant));
            assertThat(json).isEqualTo("{\"v\":\"" + key + "\"}");
            String mapJson = SaveWireSchema.BINDER.writeCompactJson(Map.of(key, constant));
            assertThat(mapJson).isEqualTo("{\"" + key + "\":\"" + key + "\"}");

            String typedJson = "{\"value\":\"" + key + "\",\"map\":{\"" + key + "\":1}}";
            var bound = readEnumValue(enumType, typedJson);
            assertThat(bound).isEqualTo(constant);
            assertThat(readEnumValueViaParsedObject(enumType, typedJson)).isEqualTo(constant);

            for (String bad : List.of(
                    "\"\"",
                    "\"unknown-token\"",
                    "\"" + key.toUpperCase(Locale.ROOT) + "\"",
                    "\" " + key + "\"",
                    "\"" + key + " \"",
                    "1",
                    "true",
                    "null",
                    "[]",
                    "{}")) {
                String badJson = "{\"value\":" + bad + ",\"map\":{}}";
                assertThatThrownBy(() -> readEnumValue(enumType, badJson))
                        .withFailMessage("Expected StrictJsonException for %s value %s", enumType.getSimpleName(), bad)
                        .isInstanceOf(StrictJsonException.class);
            }
            for (String badKey : List.of(
                    "\"\"",
                    "\"unknown-token\"",
                    "\"" + key.toUpperCase(Locale.ROOT) + "\"",
                    "\" " + key + "\"",
                    "\"" + key + " \"")) {
                String badMapJson = "{\"value\":\"" + key + "\",\"map\":{" + badKey + ":1}}";
                assertThatThrownBy(() -> readEnumValue(enumType, badMapJson))
                        .withFailMessage(
                                "Expected StrictJsonException for %s map key %s", enumType.getSimpleName(), badKey)
                        .isInstanceOf(StrictJsonException.class);
            }
        }
    }

    private static <E extends Enum<E>> E readEnumValueViaParsedObject(Class<E> enumType, String json) {
        var parsed = StrictJson.parseObject(json);
        var wrapped = switch (enumType.getSimpleName()) {
            case "CivilCondition" ->
                parsed.bind(SaveWireSchema.BINDER, CivilConditionHolder.class).value();
            case "ContinuationKind" ->
                parsed.bind(SaveWireSchema.BINDER, ContinuationKindHolder.class).value();
            case "EranMissionTarget" ->
                parsed.bind(SaveWireSchema.BINDER, EranMissionTargetHolder.class)
                        .value();
            case "FactionRelation" ->
                parsed.bind(SaveWireSchema.BINDER, FactionRelationHolder.class).value();
            case "FleetKind" ->
                parsed.bind(SaveWireSchema.BINDER, FleetKindHolder.class).value();
            case "FleetListMode" ->
                parsed.bind(SaveWireSchema.BINDER, FleetListModeHolder.class).value();
            case "FleetStatus" ->
                parsed.bind(SaveWireSchema.BINDER, FleetStatusHolder.class).value();
            case "ForeignForceActivity" ->
                parsed.bind(SaveWireSchema.BINDER, ForeignForceActivityHolder.class)
                        .value();
            case "ForeignForceMission" ->
                parsed.bind(SaveWireSchema.BINDER, ForeignForceMissionHolder.class)
                        .value();
            case "IntelligenceReportLevel" ->
                parsed.bind(SaveWireSchema.BINDER, IntelligenceReportLevelHolder.class)
                        .value();
            case "LocalActor" ->
                parsed.bind(SaveWireSchema.BINDER, LocalActorHolder.class).value();
            case "Context" ->
                parsed.bind(SaveWireSchema.BINDER, ContextHolder.class).value();
            case "Phase" ->
                parsed.bind(SaveWireSchema.BINDER, PhaseHolder.class).value();
            case "OreKind" ->
                parsed.bind(SaveWireSchema.BINDER, OreKindHolder.class).value();
            case "PlanetKnowledge" ->
                parsed.bind(SaveWireSchema.BINDER, PlanetKnowledgeHolder.class).value();
            case "ResearchKnowledge" ->
                parsed.bind(SaveWireSchema.BINDER, ResearchKnowledgeHolder.class)
                        .value();
            case "SpaceLocalFlag" ->
                parsed.bind(SaveWireSchema.BINDER, SpaceLocalFlagHolder.class).value();
            case "SpyReportKind" ->
                parsed.bind(SaveWireSchema.BINDER, SpyReportKindHolder.class).value();
            case "StaffRole" ->
                parsed.bind(SaveWireSchema.BINDER, StaffRoleHolder.class).value();
            case "SystemKnowledge" ->
                parsed.bind(SaveWireSchema.BINDER, SystemKnowledgeHolder.class).value();
            case "TradeRoutePhase" ->
                parsed.bind(SaveWireSchema.BINDER, TradeRoutePhaseHolder.class).value();
            case "UnitClass" ->
                parsed.bind(SaveWireSchema.BINDER, UnitClassHolder.class).value();
            default -> throw new AssertionError("Unhandled enum: " + enumType.getName());
        };
        return enumType.cast(wrapped);
    }

    private static <E extends Enum<E>> E readEnumValue(Class<E> enumType, String json) {
        // Test via exact single-value wrapper using each enum's dedicated binder registration.
        var wrapped = switch (enumType.getSimpleName()) {
            case "CivilCondition" ->
                SaveWireSchema.BINDER
                        .readStrict(json, CivilConditionHolder.class)
                        .value();
            case "ContinuationKind" ->
                SaveWireSchema.BINDER
                        .readStrict(json, ContinuationKindHolder.class)
                        .value();
            case "EranMissionTarget" ->
                SaveWireSchema.BINDER
                        .readStrict(json, EranMissionTargetHolder.class)
                        .value();
            case "FactionRelation" ->
                SaveWireSchema.BINDER
                        .readStrict(json, FactionRelationHolder.class)
                        .value();
            case "FleetKind" ->
                SaveWireSchema.BINDER.readStrict(json, FleetKindHolder.class).value();
            case "FleetListMode" ->
                SaveWireSchema.BINDER
                        .readStrict(json, FleetListModeHolder.class)
                        .value();
            case "FleetStatus" ->
                SaveWireSchema.BINDER.readStrict(json, FleetStatusHolder.class).value();
            case "ForeignForceActivity" ->
                SaveWireSchema.BINDER
                        .readStrict(json, ForeignForceActivityHolder.class)
                        .value();
            case "ForeignForceMission" ->
                SaveWireSchema.BINDER
                        .readStrict(json, ForeignForceMissionHolder.class)
                        .value();
            case "IntelligenceReportLevel" ->
                SaveWireSchema.BINDER
                        .readStrict(json, IntelligenceReportLevelHolder.class)
                        .value();
            case "LocalActor" ->
                SaveWireSchema.BINDER.readStrict(json, LocalActorHolder.class).value();
            case "Context" ->
                SaveWireSchema.BINDER.readStrict(json, ContextHolder.class).value();
            case "Phase" ->
                SaveWireSchema.BINDER.readStrict(json, PhaseHolder.class).value();
            case "OreKind" ->
                SaveWireSchema.BINDER.readStrict(json, OreKindHolder.class).value();
            case "PlanetKnowledge" ->
                SaveWireSchema.BINDER
                        .readStrict(json, PlanetKnowledgeHolder.class)
                        .value();
            case "ResearchKnowledge" ->
                SaveWireSchema.BINDER
                        .readStrict(json, ResearchKnowledgeHolder.class)
                        .value();
            case "SpaceLocalFlag" ->
                SaveWireSchema.BINDER
                        .readStrict(json, SpaceLocalFlagHolder.class)
                        .value();
            case "SpyReportKind" ->
                SaveWireSchema.BINDER
                        .readStrict(json, SpyReportKindHolder.class)
                        .value();
            case "StaffRole" ->
                SaveWireSchema.BINDER.readStrict(json, StaffRoleHolder.class).value();
            case "SystemKnowledge" ->
                SaveWireSchema.BINDER
                        .readStrict(json, SystemKnowledgeHolder.class)
                        .value();
            case "TradeRoutePhase" ->
                SaveWireSchema.BINDER
                        .readStrict(json, TradeRoutePhaseHolder.class)
                        .value();
            case "UnitClass" ->
                SaveWireSchema.BINDER.readStrict(json, UnitClassHolder.class).value();
            default -> throw new AssertionError("Unhandled enum: " + enumType.getName());
        };
        return enumType.cast(wrapped);
    }

    record CivilConditionHolder(CivilCondition value, Map<CivilCondition, Integer> map) {}

    record ContinuationKindHolder(ContinuationKind value, Map<ContinuationKind, Integer> map) {}

    record EranMissionTargetHolder(EranMissionTarget value, Map<EranMissionTarget, Integer> map) {}

    record FactionRelationHolder(FactionRelation value, Map<FactionRelation, Integer> map) {}

    record FleetKindHolder(FleetKind value, Map<FleetKind, Integer> map) {}

    record FleetListModeHolder(FleetListMode value, Map<FleetListMode, Integer> map) {}

    record FleetStatusHolder(FleetStatus value, Map<FleetStatus, Integer> map) {}

    record ForeignForceActivityHolder(ForeignForceActivity value, Map<ForeignForceActivity, Integer> map) {}

    record ForeignForceMissionHolder(ForeignForceMission value, Map<ForeignForceMission, Integer> map) {}

    record IntelligenceReportLevelHolder(IntelligenceReportLevel value, Map<IntelligenceReportLevel, Integer> map) {}

    record LocalActorHolder(LocalActor value, Map<LocalActor, Integer> map) {}

    record ContextHolder(Context value, Map<Context, Integer> map) {}

    record PhaseHolder(Phase value, Map<Phase, Integer> map) {}

    record OreKindHolder(OreKind value, Map<OreKind, Integer> map) {}

    record PlanetKnowledgeHolder(PlanetKnowledge value, Map<PlanetKnowledge, Integer> map) {}

    record ResearchKnowledgeHolder(ResearchKnowledge value, Map<ResearchKnowledge, Integer> map) {}

    record SpaceLocalFlagHolder(SpaceLocalFlag value, Map<SpaceLocalFlag, Integer> map) {}

    record SpyReportKindHolder(SpyReportKind value, Map<SpyReportKind, Integer> map) {}

    record StaffRoleHolder(StaffRole value, Map<StaffRole, Integer> map) {}

    record SystemKnowledgeHolder(SystemKnowledge value, Map<SystemKnowledge, Integer> map) {}

    record TradeRoutePhaseHolder(TradeRoutePhase value, Map<TradeRoutePhase, Integer> map) {}

    record UnitClassHolder(UnitClass value, Map<UnitClass, Integer> map) {}

    static CampaignSnapshot buildRichSnapshot() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var home = BodyRef.parseTaggedKey("amnesty.p5");
        var moon = BodyRef.parseTaggedKey("amnesty.p5.m1");

        var universe = new UniverseKnowledge(
                seed.universe().names(),
                seed.universe().systems(),
                seed.universe().planets(),
                seed.universe().bodies());

        var inventions = new ArrayList<InventionEntry>(CATALOGUE.inventions().size());
        int idx = 0;
        ResearchKnowledge[] rks = ResearchKnowledge.values();
        for (var inv : CATALOGUE.inventions()) {
            ResearchKnowledge rk = rks[idx % rks.length];
            int ideaHours = rk == ResearchKnowledge.UNKNOWN ? 14 : 0;
            inventions.add(new InventionEntry(inv.id(), rk, ideaHours));
            idx++;
        }

        var facilities = List.of(new FacilityEntry(
                1L,
                new FacilityInstallation(
                        new FacilityTypeId("command-centre"),
                        new FacilityInstallation.Site(home, 1, 1),
                        new FacilityInstallation.Work(136, 43),
                        new FacilityInstallation.Operation(false, 900, 25, 56))));

        var factions = new ArrayList<Politics.Faction>();
        int fIdx = 0;
        FactionRelation[] relations = FactionRelation.values();
        IntelligenceReportLevel[] intelLevels = IntelligenceReportLevel.values();
        for (Politics.Faction f : seed.politics().factions()) {
            FactionRelation rel = relations[fIdx % relations.length];
            if (f.id().value().equals("lisonian") || f.id().value().equals("undorling")) {
                rel = FactionRelation.HOSTILE;
            }
            var caps = fIdx == 0
                    ? UnmodifiableEnumSet.builder(UnitClass.class)
                            .add(UnitClass.CRUISER)
                            .add(UnitClass.HUNTER)
                            .add(UnitClass.MISSILE_LAUNCHER)
                            .build()
                    : f.capabilities();
            factions.add(new Politics.Faction(
                    f.id(),
                    f.currentHome(),
                    f.alive(),
                    rel,
                    f.speed(),
                    caps,
                    f.credits(),
                    intelLevels[fIdx % intelLevels.length]));
            fIdx++;
        }
        var politics = new Politics(seed.politics().ownership(), factions);

        var baseForces = seed.forces()
                .instantiate(factions.stream().map(Politics.Faction::id).toList());
        var localUnitsBuilder = UnmodifiableEnumMap.<UnitClass, Integer>builder(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            localUnitsBuilder.put(
                    uc,
                    switch (uc) {
                        case TROOPER -> 12;
                        case HUNTER -> 5;
                        case CRUISER -> 2;
                        case STARFIGHTER, DESTROYER, BATTLE_TANK, AIRCRAFT, MISSILE_LAUNCHER -> 0;
                    });
        }
        var localUnits = new UnitCounts(localUnitsBuilder.build());
        var localWeaponsBuilder = UnmodifiableEnumMap.<UnitClass, List<Integer>>builder(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            localWeaponsBuilder.put(
                    uc,
                    switch (uc) {
                        case TROOPER -> List.of(1, 2, 3, 4);
                        case HUNTER -> List.of(4, 3, 2, 1);
                        case STARFIGHTER, DESTROYER, CRUISER, BATTLE_TANK, AIRCRAFT, MISSILE_LAUNCHER ->
                            List.of(0, 0, 0, 0);
                    });
        }
        var localWeapons = new UnitWeapons(localWeaponsBuilder.build());
        var localForce = new Entry<>(
                EntityId.of(EntityKind.LOCAL_FORCE, 1L),
                new LocalForce(
                        home,
                        "Home Defence",
                        localUnits,
                        localWeapons,
                        100,
                        List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13)));
        var tradeFleet = new Entry<>(
                EntityId.of(EntityKind.PLAYER_FLEET, 1L),
                new PlayerFleet(
                        "Trader Alpha",
                        FleetKind.TRADE,
                        FleetStatus.IN_TRANSIT,
                        new FleetDestination.Body(moon),
                        0,
                        0,
                        10,
                        FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 1, 0, 0, 0)),
                        new FleetCargo(
                                new OreStock(1, 2, 3, 4, 5, 6), List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))));
        var route = new TradeRoute(tradeFleet.id(), List.of(home, moon), 1, 1, TradeRoutePhase.FLYING, 0, true);
        var forces = new Forces(
                List.of(localForce),
                baseForces.garrisons(),
                baseForces.foreignForces(),
                List.of(tradeFleet),
                baseForces.localAllocator(),
                baseForces.foreignAllocators(),
                1L,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.Scheduled(new FactionId("morgrul"), 1, 90, ForeignForceMission.HIGH_ASSAULT),
                List.of(route));

        var appointments = UnmodifiableEnumMap.<StaffRole, String>builder(StaffRole.class)
                .put(StaffRole.FIGHTER, "mach")
                .put(StaffRole.PILOT, "bruce-jordan")
                .put(StaffRole.BUILDER, "arwen-nielson")
                .build();
        var exp = UnmodifiableEnumMap.<StaffRole, Integer>builder(StaffRole.class)
                .put(StaffRole.PILOT, 10)
                .put(StaffRole.BUILDER, 20)
                .put(StaffRole.FIGHTER, 30)
                .put(StaffRole.DEVELOPER, 0)
                .build();
        var personnel = new PersonnelSnapshot(
                appointments,
                exp,
                new DisciplineLevels(1, 2, 3, 4),
                List.of(new CourseSlot(StaffRole.PILOT, 3, 0), new CourseSlot(StaffRole.BUILDER, 5, 0)),
                Optional.of(new CourseQuote(StaffRole.FIGHTER, 0, 5_000L)),
                0);

        var windows = new ArrayList<PirateDealWindow>();
        for (int i = 0; i < 10; i++) {
            windows.add(new PirateDealWindow(2927, 8, 13 + i, 12, 2927, 8, 14 + i, 12));
        }
        var avail = UnmodifiableEnumMap.<LocalActor, Integer>builder(LocalActor.class)
                .put(LocalActor.SPY_HUNTER, 0)
                .put(LocalActor.SPY, 2)
                .put(LocalActor.UNDORLING, 1)
                .put(LocalActor.INFORMER, 0)
                .put(LocalActor.ERAN, 2)
                .put(LocalActor.BARTENDER, 0)
                .put(LocalActor.BOUNTY_HUNTER, 2)
                .put(LocalActor.UNCLASSIFIED_CONTACT, 1)
                .put(LocalActor.PIRATE, 2)
                .put(LocalActor.MKA_CONTACT, 1)
                .build();
        var records = new OpeningRecords(
                seed.records().colonies(),
                seed.records().deployments(),
                seed.records().retainedConstructionPower(),
                seed.records().candidateMemory(),
                seed.records().researchWork(),
                seed.records().queue(),
                seed.records().pieceWork(),
                seed.records().items(),
                avail);

        var spaceLocal = new SpaceLocalSnapshot(
                List.of(
                        new ActiveLocalJob.EranMission(10, EranMissionTarget.UNDORLING),
                        new ActiveLocalJob.BountyHunt(12),
                        new ActiveLocalJob.PirateDeal(20, 3, true),
                        new ActiveLocalJob.SpyAssignment(30, 12, SpyReportKind.WEAPONS)),
                Set.of(
                        SpaceLocalFlag.UNDORLING_PATRON_SPOKEN,
                        SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID,
                        SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN,
                        SpaceLocalFlag.SPY_CONTACTED,
                        SpaceLocalFlag.MKA_CONTACT_DISCLOSED,
                        SpaceLocalFlag.BOUNTY_HUNTER_MET,
                        SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID,
                        SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED,
                        SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED),
                Optional.empty(),
                windows);

        var colonyDetails = List.of(new ColonyDetail(
                home,
                5,
                6,
                2,
                true,
                10,
                3,
                List.of(
                        new CivilNoticeEpisode(CivilCondition.LOW_MORALE, 2, 1),
                        new CivilNoticeEpisode(CivilCondition.MEDICINE, 1, 0),
                        new CivilNoticeEpisode(CivilCondition.FOOD, 1, 0)),
                false));

        var alerts = List.of(new StorageAlertState.Entry(
                home,
                UnmodifiableEnumSet.builder(OreKind.class)
                        .add(OreKind.TEXON)
                        .add(OreKind.DETOXIN)
                        .build(),
                true));

        var economy = new RetainedEconomyState(
                12,
                Map.of(moon, new OreStock(10, 20, 30, 40, 50, 60)),
                alerts,
                colonyDetails,
                personnel,
                spaceLocal,
                Optional.of(new GameDate(2927, 8, 10, 5)),
                home,
                "",
                true,
                7,
                List.of(),
                List.of(),
                FleetListMode.MOBILE,
                tradeFleet.id().sequenceDecimal(),
                localForce.id().sequenceDecimal(),
                StoryClockState.empty(),
                new SettledInteraction.Advisor(StaffRole.FIGHTER, 1, true, 5),
                "amnesty",
                List.of());

        var improvements = ImprovementSelections.allOff()
                .with(Improvement.TRADE_ROUTES, true)
                .with(Improvement.UNIVERSITY_COURSES, true)
                .with(Improvement.STORAGE_ALERTS, true);

        return new CampaignSnapshot(
                FIXED_CAMPAIGN_ID,
                42L,
                "hero-1",
                improvements,
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                CATALOGUE.catalogueSetId(),
                CATALOGUE.semanticFingerprint(),
                new GameDate(2927, 8, 13, 23),
                0,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.DISK,
                "PERSONNEL",
                120_000L,
                new OreAmounts(2, 3, 5, 7, 11, 13),
                10,
                1,
                6123,
                5,
                universe,
                facilities,
                1L,
                inventions,
                1L,
                new StrategicState(politics, forces, records, economy));
    }
}
