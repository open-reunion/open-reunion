package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.CivilNoticeEpisode;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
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
import org.openreunion.personnel.CourseSlot;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.PendingLocalOffer;
import org.openreunion.spacelocal.PirateDealCatalogue;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class NativeSaveCapacityQualificationTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final int STANDARD_FACILITY_LIMIT = 1000;
    private static final int MAX_FACILITY_INSTANCES = 50_000;

    @Test
    @DisplayName(
            "Native save budget covers independent 50,000-entry DoS ceiling within StrictJson's 256 MiB document cap")
    void budgetCoversExtendedSchemaAndRejectsUnsafeInflation() {
        assertThat(JsonBudget.NATIVE_SAVE.maxContainerEntries()).isEqualTo(MAX_FACILITY_INSTANCES);
        assertThat(JsonBudget.NATIVE_SAVE.maxTokens()).isGreaterThanOrEqualTo(2_700_000);
        assertThat(JsonBudget.NATIVE_SAVE.maxBytes()).isEqualTo(258_650_102);
        assertThat(JsonBudget.NATIVE_SAVE.maxBytes()).isLessThanOrEqualTo(256 * 1024 * 1024);
    }

    @Test
    @DisplayName("Native save codec round-trips 1,000 facilities cleanly and rejects 1,001 without extended limit")
    void roundTripsStandardLimitAndRejectsOneOverStandard() {
        CampaignSnapshot atStandardLimit =
                buildExtendedSnapshot(ImprovementSelections.allOff(), STANDARD_FACILITY_LIMIT);
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, atStandardLimit);
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(encoded, CATALOGUE);
        assertThat(decoded.snapshot()).isEqualTo(atStandardLimit);
        assertThat(decoded.snapshot().facilities()).hasSize(STANDARD_FACILITY_LIMIT);

        CampaignSnapshot overStandardLimit =
                buildExtendedSnapshot(ImprovementSelections.allOff(), STANDARD_FACILITY_LIMIT + 1);
        byte[] overBytes = NativeSaveCodec.encode(SaveKind.MANUAL, overStandardLimit);
        assertThatThrownBy(() -> NativeSaveCodec.decode(overBytes, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("1000");

        int paddingNeeded = (JsonBudget.NATIVE_SAVE_STANDARD.maxBytes() - encoded.length) + 1;
        assertThat(encoded.length + paddingNeeded).isLessThan(JsonBudget.NATIVE_SAVE.maxBytes());
        byte[] paddedBeyondStandard = new byte[encoded.length + paddingNeeded];
        System.arraycopy(encoded, 0, paddedBeyondStandard, 0, encoded.length);
        Arrays.fill(paddedBeyondStandard, encoded.length, paddedBeyondStandard.length, (byte) ' ');
        assertThatThrownBy(() -> NativeSaveCodec.decode(paddedBeyondStandard, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName("Native save codec round-trips 50,000 extended facilities including payload-first layout formatting")
    void roundTripsExtendedFacilityCapacityIncludingPayloadFirstWhitespace() {
        ImprovementSelections extended = ImprovementSelections.allOff().with(Improvement.EXTENDED_BUILDINGS, true);
        CampaignSnapshot atExtendedLimit = buildExtendedSnapshot(extended, MAX_FACILITY_INSTANCES);

        byte[] canonicalBytes = NativeSaveCodec.encode(SaveKind.MANUAL, atExtendedLimit);
        NativeSaveCodec.DecodedSave canonicalDecoded = NativeSaveCodec.decode(canonicalBytes, CATALOGUE);
        assertThat(canonicalDecoded.snapshot()).isEqualTo(atExtendedLimit);
        assertThat(canonicalDecoded.snapshot().facilities()).hasSize(MAX_FACILITY_INSTANCES);

        // Reorder root keys with "payload" first and indent cleanly to verify schema-union pre-allocation limits.
        String canonicalJson = new String(canonicalBytes, StandardCharsets.UTF_8);
        String payloadFirstPretty = reorderRootPayloadFirstWithCrLfIndentation(canonicalJson);
        NativeSaveCodec.DecodedSave reorderedDecoded =
                NativeSaveCodec.decode(payloadFirstPretty.getBytes(StandardCharsets.UTF_8), CATALOGUE);
        assertThat(reorderedDecoded.snapshot()).isEqualTo(atExtendedLimit);
    }

    @Test
    @DisplayName("Native save codec rejects 50,001 facilities and hostile over-budget inputs cleanly")
    void rejectsOverExtendedCapacityAndHostilePayloads() {
        ImprovementSelections extended = ImprovementSelections.allOff().with(Improvement.EXTENDED_BUILDINGS, true);
        CampaignSnapshot overExtended = buildExtendedSnapshot(extended, MAX_FACILITY_INSTANCES + 1);

        assertThatThrownBy(() -> NativeSaveCodec.encode(SaveKind.MANUAL, overExtended))
                .isInstanceOf(StrictJsonException.class);

        byte[] validAtLimit =
                NativeSaveCodec.encode(SaveKind.MANUAL, buildExtendedSnapshot(extended, MAX_FACILITY_INSTANCES));
        String json = new String(validAtLimit, StandardCharsets.UTF_8);
        int extraFacilitySplit = json.indexOf(",\"sequence\":\"50000\"");
        assertThat(extraFacilitySplit).isPositive();
        int objectStart = json.lastIndexOf('{', extraFacilitySplit);
        int objectEnd = json.indexOf('}', extraFacilitySplit);
        String facilityJson =
                json.substring(objectStart, objectEnd + 1).replace("\"sequence\":\"50000\"", "\"sequence\":\"50001\"");
        String injectedOverExtended =
                json.substring(0, objectEnd + 1) + "," + facilityJson + json.substring(objectEnd + 1);
        assertThatThrownBy(
                        () -> NativeSaveCodec.decode(injectedOverExtended.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        byte[] oversized = new byte[JsonBudget.NATIVE_SAVE.maxBytes() + 1];
        assertThatThrownBy(() -> NativeSaveCodec.decode(oversized, CATALOGUE)).isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips 1,000 standard and 50,000 extended facilities alongside populated retained economy state")
    void roundTripsPopulatedColonyStateAtFacilityLimits() {
        var openDate = new GameDate(2927, 8, 13, 23);
        var windows = PirateDealCatalogue.all().stream()
                .map(d -> d.activateAt(openDate))
                .toList();
        var body = BodyRef.parseTaggedKey("amnesty.p5");
        var jade = BodyRef.parseTaggedKey("amnesty.p7");
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(-23)
                .remoteOres(Map.of(jade, new OreStock(10_000, 9_999, 500, 400, 300, 200)))
                .storageAlertState(List.of(
                        new StorageAlertState.Entry(body, EnumSet.allOf(OreKind.class), false),
                        new StorageAlertState.Entry(jade, EnumSet.of(OreKind.DETOXIN), false)))
                .colonyDetails(List.of(new ColonyDetail(
                        body,
                        23,
                        -16,
                        23,
                        true,
                        144,
                        23,
                        List.of(
                                new CivilNoticeEpisode(CivilCondition.HOSPITAL, 1, 1),
                                new CivilNoticeEpisode(CivilCondition.LOW_MORALE, 2, 1)),
                        false)))
                .personnel(new PersonnelSnapshot(
                        Map.of(
                                StaffRole.PILOT, "bruce-jordan",
                                StaffRole.BUILDER, "arwen-nielson",
                                StaffRole.FIGHTER, "michael-james",
                                StaffRole.DEVELOPER, "thomas-dempsey"),
                        Map.of(
                                StaffRole.PILOT,
                                99,
                                StaffRole.BUILDER,
                                99,
                                StaffRole.FIGHTER,
                                99,
                                StaffRole.DEVELOPER,
                                99),
                        new DisciplineLevels(3, 4, 4, 3),
                        List.of(
                                new CourseSlot(StaffRole.PILOT, 50, 0),
                                new CourseSlot(StaffRole.BUILDER, 60, 0),
                                new CourseSlot(StaffRole.FIGHTER, 70, 0),
                                new CourseSlot(StaffRole.DEVELOPER, 80, 4)),
                        Optional.empty(),
                        0))
                .spaceLocal(new SpaceLocalSnapshot(
                        List.of(new ActiveLocalJob.PirateDeal(12, 4, true)),
                        EnumSet.allOf(SpaceLocalFlag.class),
                        Optional.of(new PendingLocalOffer(
                                LocalActor.PIRATE, 5, List.of(5, 6, 7, 8), true, 6, 7, 0, 0, 50_000L, 1, 10)),
                        windows))
                .lastDiscoveryDate(new GameDate(2928, 4, 1, 0))
                .selectedBody(jade)
                .activeResearchId("")
                .satelliteTheftDone(false)
                .satelliteTheftTimer(0)
                .reconDetails(List.of())
                .messages(List.of())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(StoryClockState.empty())
                .interaction(new SettledInteraction.SpaceLocal(true))
                .selectedStarMapSystemId("amnesty")
                .build();

        var stdSelections = ImprovementSelections.allOff().with(Improvement.UNIVERSITY_COURSES, true);
        CampaignSnapshot stdSnapshot =
                withEconomy(buildExtendedSnapshot(stdSelections, STANDARD_FACILITY_LIMIT), economy);
        byte[] stdEncoded = NativeSaveCodec.encode(SaveKind.MANUAL, stdSnapshot);
        assertThat(NativeSaveCodec.decode(stdEncoded, CATALOGUE).snapshot()).isEqualTo(stdSnapshot);

        CampaignSnapshot extSnapshot = withEconomy(
                buildExtendedSnapshot(stdSelections.with(Improvement.EXTENDED_BUILDINGS, true), MAX_FACILITY_INSTANCES),
                economy);
        byte[] extEncoded = NativeSaveCodec.encode(SaveKind.MANUAL, extSnapshot);
        String payloadFirst =
                reorderRootPayloadFirstWithCrLfIndentation(new String(extEncoded, StandardCharsets.UTF_8));
        assertThat(NativeSaveCodec.decode(payloadFirst.getBytes(StandardCharsets.UTF_8), CATALOGUE)
                        .snapshot())
                .isEqualTo(extSnapshot);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec fits 32 full player fleets with local weapons inside both standard and extended save budgets and depth <= 9")
    void roundTripsMaxFleetsWithinBothNativeBudgetsAndDepthNine() {
        var baseStd = buildExtendedSnapshot(ImprovementSelections.allOff(), STANDARD_FACILITY_LIMIT);
        CampaignSnapshot maxStd = withMaxFleets(baseStd);
        byte[] stdBytes = NativeSaveCodec.encode(SaveKind.MANUAL, maxStd);
        JsonBudget stdDepth9 = new JsonBudget(
                JsonBudget.NATIVE_SAVE_STANDARD.maxBytes(),
                9,
                JsonBudget.NATIVE_SAVE_STANDARD.maxTokens(),
                JsonBudget.NATIVE_SAVE_STANDARD.maxStringChars(),
                JsonBudget.NATIVE_SAVE_STANDARD.maxContainerEntries());
        NativeSaveEnvelope.read(stdBytes, JsonBudget.NATIVE_SAVE_STANDARD);
        NativeSaveEnvelope.read(stdBytes, stdDepth9);
        assertThat(NativeSaveCodec.decode(stdBytes, CATALOGUE).snapshot()).isEqualTo(maxStd);

        var extSelections = ImprovementSelections.allOff()
                .with(Improvement.UNIVERSITY_COURSES, true)
                .with(Improvement.EXTENDED_BUILDINGS, true);
        var baseExt = buildExtendedSnapshot(extSelections, MAX_FACILITY_INSTANCES);
        CampaignSnapshot maxExt = withMaxFleets(baseExt);
        byte[] extBytes = NativeSaveCodec.encode(SaveKind.MANUAL, maxExt);
        JsonBudget extDepth9 = new JsonBudget(
                JsonBudget.NATIVE_SAVE.maxBytes(),
                9,
                JsonBudget.NATIVE_SAVE.maxTokens(),
                JsonBudget.NATIVE_SAVE.maxStringChars(),
                JsonBudget.NATIVE_SAVE.maxContainerEntries());
        NativeSaveEnvelope.read(extBytes, JsonBudget.NATIVE_SAVE);
        NativeSaveEnvelope.read(extBytes, extDepth9);
        String payloadFirst = reorderRootPayloadFirstWithCrLfIndentation(new String(extBytes, StandardCharsets.UTF_8));
        assertThat(NativeSaveCodec.decode(payloadFirst.getBytes(StandardCharsets.UTF_8), CATALOGUE)
                        .snapshot())
                .isEqualTo(maxExt);
    }

    @Test
    @DisplayName(
            "Standard campaign physical map capacity and unplaced facility bounds remain strictly below Native Save 50,000-entry DoS ceiling")
    void standardCampaignPhysicalMapCapacityRemainsBelowNativeSaveCeiling() throws IOException {
        // Parse the bundled media manifest as JSON without importing org.openreunion.media (forbidden in io.save).
        Map<String, Integer> mapTileCounts = new HashMap<>();
        try (InputStream stream =
                NativeSaveCapacityQualificationTest.class.getResourceAsStream("/org/openreunion/media/base.json")) {
            assertThat(stream)
                    .as("Bundled base media manifest must be present on classpath")
                    .isNotNull();
            ParsedJsonObject manifest =
                    StrictJson.parseObject(stream.readAllBytes(), JsonBudget.MEDIA_MANIFEST, NullPolicy.FORBID_ALL);
            for (ParsedJsonObject member : manifest.requireObjectList("members")) {
                String path = member.requireString("path");
                if (path.endsWith(".MAP")) {
                    int sizeBytes = member.requireInt("bytes");
                    int tiles = sizeBytes - 2;
                    assertThat(tiles)
                            .as("Surface map %s must have at least one tile beyond its 2-byte header", path)
                            .isPositive();
                    mapTileCounts.put(path, tiles);
                }
            }
        }
        assertThat(mapTileCounts).isNotEmpty();

        List<BodyDefinition> allBodies = CATALOGUE.bodies();
        int totalBodies = allBodies.size();
        int colonisableCount = 0;
        long totalTiles = 0L;
        for (BodyDefinition body : allBodies) {
            SurfaceProfileDefinition profile = CATALOGUE.surfaceProfile(body.surfaceProfile());
            if (!profile.colonisable()) {
                continue;
            }
            colonisableCount++;
            String mapPath = "MAP/MAP"
                    + body.mapBinding().surfaceCode()
                    + "_"
                    + body.mapBinding().variant()
                    + ".MAP";
            Integer tiles = mapTileCounts.get(mapPath);
            assertThat(tiles)
                    .as(
                            "Colonisable body %s must resolve to %s in base.json",
                            body.location().taggedKey(), mapPath)
                    .isNotNull();
            totalTiles += tiles;
        }
        assertThat(colonisableCount).isPositive();

        int minFootprintArea = CATALOGUE.facilityTypes().stream()
                .mapToInt(NativeSaveCapacityQualificationTest::footprintArea)
                .min()
                .orElseThrow();
        assertThat(minFootprintArea).isPositive();

        long maxPlacedFacilities = totalTiles / minFootprintArea;
        // Analytical unplaced ceiling: up to 4 miner stations per body, 6 starter facilities + 1 command centre per
        // colonisable body (ColonyStarterCatalogue.SLOT_COUNT + 1), and 1 conquest command centre per body.
        int starterAndCommandPerColonisable = ColonyStarterCatalogue.SLOT_COUNT + 1;
        long unplacedMinerStations = totalBodies * 4L;
        long unplacedStarterAndCommand = (long) colonisableCount * starterAndCommandPerColonisable;
        long unplacedConquestCommandCentres = totalBodies;
        long totalUnplacedBound = unplacedMinerStations + unplacedStarterAndCommand + unplacedConquestCommandCentres;
        long totalUpperBound = maxPlacedFacilities + totalUnplacedBound;

        int ceiling = JsonBudget.NATIVE_SAVE.maxContainerEntries();
        assertThat(ceiling).isEqualTo(MAX_FACILITY_INSTANCES);
        assertThat(totalUpperBound)
                .as(
                        "Standard campaign facility upper bound (%d = %d placed [%d tiles / %d min footprint] + %d unplaced [%d bodies*4 miner + %d colonisable*%d starter/cmd + %d conquest cmd]) must remain strictly below Native Save ceiling %d",
                        totalUpperBound,
                        maxPlacedFacilities,
                        totalTiles,
                        minFootprintArea,
                        totalUnplacedBound,
                        totalBodies,
                        colonisableCount,
                        starterAndCommandPerColonisable,
                        unplacedConquestCommandCentres,
                        ceiling)
                .isLessThan(ceiling);
    }

    private static int footprintArea(FacilityTypeDefinition type) {
        return type.footprint().columns() * type.footprint().rows();
    }

    private static CampaignSnapshot withMaxFleets(CampaignSnapshot base) {
        Forces oldForces = base.strategic().forces();
        var unitCounts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        var weaponsMap = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        for (UnitClass unitClass : UnitClass.values()) {
            unitCounts.put(unitClass, 999);
            weaponsMap.put(unitClass, List.of(100, 200, 300, 400));
        }
        var updatedLocal = Forces.LocalForce.builder(
                        BodyRef.parseTaggedKey("amnesty.p5"), new Forces.UnitCounts(unitCounts), 32_000)
                .name("Home Defence Max1")
                .weapons(new Forces.UnitWeapons(weaponsMap))
                .build();
        var slots = new ArrayList<FleetUnitSlot>(FleetComposition.TOTAL_SLOTS);
        for (int i = 0; i < FleetComposition.TOTAL_SLOTS; i++) {
            slots.add(new FleetUnitSlot(1000, 2000, 3000, 4000, 5000));
        }
        var comp = new FleetComposition(slots);
        var cargo = new FleetCargo(
                new OreAmounts(90_000, 80_000, 70_000, 60_000, 50_000, 40_000),
                List.of(100, 101, 102, 103, 104, 105, 106, 107, 108, 109, 110, 111, 112));
        var fleets = new ArrayList<Entry<PlayerFleet>>(PlayerFleet.MAX_PLAYER_FLEETS);
        for (int i = 1; i <= PlayerFleet.MAX_PLAYER_FLEETS; i++) {
            String suffix = i < 10 ? "0" + i : Integer.toString(i);
            fleets.add(new Entry<>(
                    EntityId.of(EntityKind.PLAYER_FLEET, i),
                    new PlayerFleet(
                            "Strike Group   " + suffix,
                            FleetKind.ARMY,
                            FleetStatus.IN_TRANSIT,
                            BodyRef.parseTaggedKey("amnesty.p5.m1"),
                            0,
                            0,
                            32_767,
                            comp,
                            cargo)));
        }
        var newForces = Forces.builder()
                .localForces(
                        List.of(new Entry<>(oldForces.localForces().getFirst().id(), updatedLocal)))
                .garrisons(oldForces.garrisons())
                .foreignForces(oldForces.foreignForces())
                .playerFleets(fleets)
                .localAllocator(oldForces.localAllocator())
                .foreignAllocators(oldForces.foreignAllocators())
                .playerFleetAllocator(PlayerFleet.MAX_PLAYER_FLEETS)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .build();
        var oldEco = base.strategic().economy();
        var newEco = oldEco.toBuilder()
                .storyClocks(StoryClockState.empty())
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .starterTasks(List.of())
                .treasuryCarry(oldEco.treasuryCarry())
                .remoteOres(oldEco.remoteOres())
                .storageAlertState(oldEco.storageAlertState())
                .colonyDetails(oldEco.colonyDetails())
                .personnel(oldEco.personnel())
                .spaceLocal(oldEco.spaceLocal())
                .selectedBody(oldEco.selectedBody())
                .activeResearchId(oldEco.activeResearchId())
                .satelliteTheftDone(oldEco.satelliteTheftDone())
                .satelliteTheftTimer(oldEco.satelliteTheftTimer())
                .reconDetails(oldEco.reconDetails())
                .messages(oldEco.messages())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId(Integer.toString(PlayerFleet.MAX_PLAYER_FLEETS))
                .selectedPlanetForceId(oldForces.localForces().getFirst().id().sequenceDecimal())
                .build();
        return new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                base.improvements(),
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                base.opportunityCounter(),
                base.continuation(),
                base.admittedPhase(),
                base.admittedContext(),
                "FLEET_CONTROL",
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                new StrategicState(
                        base.strategic().politics(), newForces, base.strategic().records(), newEco));
    }

    private static CampaignSnapshot withEconomy(CampaignSnapshot base, RetainedEconomyState economy) {
        var avail = new LinkedHashMap<>(base.strategic().records().localAvailability());
        avail.put(LocalActor.PIRATE, 2);
        var updatedRecords = new OpeningRecords(
                base.strategic().records().colonies(),
                base.strategic().records().deployments(),
                base.strategic().records().retainedConstructionPower(),
                base.strategic().records().candidateMemory(),
                base.strategic().records().researchWork(),
                base.strategic().records().queue(),
                base.strategic().records().pieceWork(),
                base.strategic().records().items(),
                avail);
        return new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                base.improvements(),
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                base.opportunityCounter(),
                base.continuation(),
                base.admittedPhase(),
                base.admittedContext(),
                "SPACE_LOCAL",
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                new StrategicState(base.strategic().politics(), base.strategic().forces(), updatedRecords, economy));
    }

    private static String reorderRootPayloadFirstWithCrLfIndentation(String canonicalJson) {
        int payloadKeyIndex = canonicalJson.indexOf("\"payload\":");
        int saveKindKeyIndex = canonicalJson.indexOf(",\"saveKind\":");
        assertThat(payloadKeyIndex).isPositive();
        assertThat(saveKindKeyIndex).isGreaterThan(payloadKeyIndex);

        String beforePayload = canonicalJson.substring(1, payloadKeyIndex);
        String payloadField = canonicalJson.substring(payloadKeyIndex, saveKindKeyIndex);
        String saveKindAndSha = canonicalJson.substring(saveKindKeyIndex + 1, canonicalJson.length() - 1);
        String withoutTrailingComma =
                beforePayload.endsWith(",") ? beforePayload.substring(0, beforePayload.length() - 1) : beforePayload;
        String reordered = "{\r\n    "
                + payloadField.replace("{\"body\":", "\r\n        {\"body\":")
                + ",\r\n    "
                + withoutTrailingComma
                + ",\r\n    "
                + saveKindAndSha
                + "\r\n}";
        assertThat(StrictJson.isCanonicalIntegerLexeme("1")).isTrue();
        return reordered;
    }

    private static CampaignSnapshot buildExtendedSnapshot(ImprovementSelections improvements, int facilityCount) {
        var system = new SystemId("amnesty");
        var body = BodyRef.planet(system, 5);
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var universe = new UniverseKnowledge(
                seed.universe().names(),
                seed.universe().systems(),
                seed.universe().planets(),
                seed.universe().bodies());
        var typeId = new FacilityTypeId("nuclear-generator");
        var facilities = new ArrayList<FacilityEntry>(facilityCount);
        for (int i = 1; i <= facilityCount; i++) {
            int col = ((i - 1) % 24) + 1;
            int row = (((i - 1) / 24) % 24) + 1;
            facilities.add(new FacilityEntry(
                    i,
                    new FacilityInstallation(
                            typeId,
                            new FacilityInstallation.Site(body, col, row),
                            new FacilityInstallation.Work(136, 43),
                            new FacilityInstallation.Operation(true, 900, 120, 88))));
        }
        var inventions = new ArrayList<InventionEntry>(CATALOGUE.inventions().size());
        for (var inv : CATALOGUE.inventions()) {
            inventions.add(new InventionEntry(inv.id(), ResearchKnowledge.AVAILABLE, 0));
        }
        return new CampaignSnapshot(
                UUID.randomUUID().toString(),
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
                Context.RUNNING,
                "COMMAND_ROOM",
                120_000L,
                new OreAmounts(2, 3, 5, 7, 11, 13),
                10,
                1,
                6123,
                144,
                universe,
                facilities,
                facilityCount,
                inventions,
                15L,
                new StrategicState(
                        seed.politics(),
                        seed.forces()
                                .instantiate(seed.politics().factions().stream()
                                        .map(Politics.Faction::id)
                                        .toList()),
                        seed.records(),
                        RetainedEconomyState.empty()));
    }
}
