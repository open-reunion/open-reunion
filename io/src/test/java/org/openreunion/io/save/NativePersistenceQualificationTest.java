package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.colonies.CivilNoticeEpisode;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.colonies.ReconnaissanceState.ForeignAdmission;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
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
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.Colony;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.ReconDetail;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.CourseQuote;
import org.openreunion.personnel.CourseSlot;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.PendingLocalOffer;
import org.openreunion.spacelocal.PirateDealCatalogue;
import org.openreunion.spacelocal.PirateDealWindow;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class NativePersistenceQualificationTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final int STANDARD_FACILITY_LIMIT = 1_000;
    private static final int MAX_FACILITY_INSTANCES = 50_000;
    private static final String UNSIGNED_MAX_SEQ = "18446744073709551615";
    private static final BodyRef HOME = BodyRef.parseTaggedKey("amnesty.p5");
    private static final BodyRef JADE = BodyRef.parseTaggedKey("amnesty.p7");
    private static final BodyRef PHOENIX_2 = BodyRef.parseTaggedKey("phoenix.p2");

    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId KALL = new FactionId("kall");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId PHELONIAN = new FactionId("phelonian");
    private static final FactionId ERAN = new FactionId("eran");
    private static final FactionId UNDORLING = new FactionId("undorling");
    private static final FactionId SYONIAN = new FactionId("syonian");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips maximal late-campaign snapshot across 50,000 facilities, all 8 systems, 40 planets, 102 moons, 32 fleets/routes, 15 messages, 10 starter tasks, 45 story fields, and all settled continuations")
    void roundTripsMaximalLateCampaignAllSemanticFamiliesAt50000Facilities() {
        CampaignSnapshot maximal =
                buildMaximalLateCampaignSnapshot(ImprovementSelections.allOn(), MAX_FACILITY_INSTANCES);
        byte[] canonical = NativeSaveCodec.encode(SaveKind.MANUAL, maximal);
        JsonBudget depth9Budget = new JsonBudget(
                JsonBudget.NATIVE_SAVE.maxBytes(),
                9,
                JsonBudget.NATIVE_SAVE.maxTokens(),
                JsonBudget.NATIVE_SAVE.maxStringChars(),
                JsonBudget.NATIVE_SAVE.maxContainerEntries());
        NativeSaveEnvelope.read(canonical, JsonBudget.NATIVE_SAVE);
        NativeSaveEnvelope.read(canonical, depth9Budget);
        assertThat(NativeSaveCodec.decode(canonical, CATALOGUE).snapshot()).isEqualTo(maximal);

        String payloadFirstCrLf = reorderRootPayloadFirstWithCrLf(new String(canonical, StandardCharsets.UTF_8));
        NativeSaveCodec.DecodedSave decodedCrLf =
                NativeSaveCodec.decode(payloadFirstCrLf.getBytes(StandardCharsets.UTF_8), CATALOGUE);
        assertThat(decodedCrLf.snapshot()).isEqualTo(maximal);
        assertThat(decodedCrLf.snapshot().facilities()).hasSize(MAX_FACILITY_INSTANCES);
        assertThat(decodedCrLf.snapshot().universe().systems()).hasSize(8);
        assertThat(decodedCrLf.snapshot().universe().planets()).hasSize(40);
        assertThat(decodedCrLf.snapshot().universe().bodies()).hasSize(142);
        assertThat(decodedCrLf.snapshot().strategic().forces().playerFleets()).hasSize(32);
        assertThat(decodedCrLf.snapshot().strategic().forces().tradeRoutes()).hasSize(32);
        assertThat(decodedCrLf.snapshot().noticeAllocatorLastSequence()).isEqualTo(15L);
        assertThat(decodedCrLf.snapshot().strategic().economy().messages()).hasSize(15);
        assertThat(decodedCrLf.snapshot().strategic().economy().starterTasks()).hasSize(10);
        assertThat(decodedCrLf.snapshot().strategic().politics().factions()).hasSize(11);
        assertThat(decodedCrLf.snapshot().inventions()).hasSize(35);

        // Exceeding 50,000 is rejected cleanly.
        CampaignSnapshot overExtended =
                buildMaximalLateCampaignSnapshot(ImprovementSelections.allOn(), MAX_FACILITY_INSTANCES + 1);
        assertThatThrownBy(() -> NativeSaveCodec.encode(SaveKind.MANUAL, overExtended))
                .isInstanceOf(StrictJsonException.class);

        // Verify standard 1,000 facility ceiling vs 1,001 rejection alongside populated families.
        CampaignSnapshot standardMax = buildMaximalLateCampaignSnapshot(
                ImprovementSelections.allOn().with(Improvement.EXTENDED_BUILDINGS, false), STANDARD_FACILITY_LIMIT);
        byte[] standardBytes = NativeSaveCodec.encode(SaveKind.MANUAL, standardMax);
        NativeSaveEnvelope.read(standardBytes, JsonBudget.NATIVE_SAVE_STANDARD);
        assertThat(NativeSaveCodec.decode(standardBytes, CATALOGUE).snapshot()).isEqualTo(standardMax);

        CampaignSnapshot overStandard = buildMaximalLateCampaignSnapshot(
                ImprovementSelections.allOn().with(Improvement.EXTENDED_BUILDINGS, false), STANDARD_FACILITY_LIMIT + 1);
        byte[] overStandardBytes = NativeSaveCodec.encode(SaveKind.MANUAL, overStandard);
        assertThatThrownBy(() -> NativeSaveCodec.decode(overStandardBytes, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Verify all supported Alien Talk continuations (2..7, 9, 10), Advisor, and Space Local continuations.
        verifyAllSupportedContinuationVariants(maximal);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec preserves exceptional signed credits, carries, 32-bit ore stocks, IEEE-754 morale bits (-0.0 and subnormal), timers 0..32767, and unsigned 64-bit allocator max while rejecting bounds violations")
    void roundTripsAndRejectsExceptionalSignedValuesBinary64MoraleTimersAndAllocatorBounds() {
        CampaignSnapshot base = buildMaximalLateCampaignSnapshot(ImprovementSelections.allOn(), 16);

        // 1. Exceptional signed credits, carries, 32-bit FleetCargo ores, morale bits, timers, and unsigned 64-bit max.
        long unsignedMax = Long.parseUnsignedLong(UNSIGNED_MAX_SEQ);
        List<FacilityEntry> maxFacilities = List.of(new FacilityEntry(
                unsignedMax,
                new FacilityInstallation(
                        new FacilityTypeId("command-centre"),
                        new FacilityInstallation.Site(HOME, 1, 1),
                        new FacilityInstallation.Work(0, 0),
                        new FacilityInstallation.Operation(true, 900, 0, 100))));
        // Notice allocator sequence is preserved independently of the removed journal.

        Forces baseForces = base.strategic().forces();
        var signedFleetId = EntityId.of(EntityKind.PLAYER_FLEET, unsignedMax);
        var signedFleet = new PlayerFleet(
                "Deficit Cargo 1",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty(),
                new FleetCargo(
                        new OreAmounts(Integer.MAX_VALUE, 0, 123, 456, 789, 10),
                        Collections.nCopies(FleetCargo.ITEM_SLOT_COUNT, 65_535)));
        // FleetCargo stores OreAmounts (non-negative), whereas remoteOres / OreStock accepts signed 32-bit values!
        var maxLocalId = EntityId.of(EntityKind.LOCAL_FORCE, unsignedMax);
        var maxLocal = new LocalForce(
                HOME,
                "New Earth Max",
                UnitCounts.zero(),
                UnitWeapons.zero(),
                32_767,
                Collections.nCopies(FleetCargo.ITEM_SLOT_COUNT, 65_535));
        var maxForeignAllocators = new LinkedHashMap<>(baseForces.foreignAllocators());
        maxForeignAllocators.put(JAANOSIAN, unsignedMax);
        var maxForeign = new ArrayList<Entry<ForeignForce>>();
        for (Entry<ForeignForce> entry : baseForces.foreignForces()) {
            if (JAANOSIAN.value().equals(entry.id().ownerScope())) {
                maxForeign.add(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, JAANOSIAN.value(), unsignedMax),
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                32_767,
                                UnitCounts.zero())));
                break;
            }
        }
        Forces maxForces = new Forces(
                List.of(new Entry<>(maxLocalId, maxLocal)),
                baseForces.garrisons(),
                maxForeign,
                List.of(new Entry<>(signedFleetId, signedFleet)),
                unsignedMax,
                maxForeignAllocators,
                unsignedMax,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.Scheduled(KALL, 1, 32_767, ForeignForceMission.HIGH_ASSAULT),
                List.of());

        List<Colony> coloniesWithMoraleVariants = new ArrayList<>();
        List<String> specialMorales = List.of(
                "0000000000000000", // 0.0
                "8000000000000000", // -0.0
                "0000000000000001", // subnormal Double.MIN_VALUE
                "4051400000000000" // 69.0
                );
        int idx = 0;
        for (Colony c : base.strategic().records().colonies()) {
            if (c.founded() && idx < specialMorales.size()) {
                coloniesWithMoraleVariants.add(new Colony(
                        c.body(),
                        true,
                        c.population(),
                        c.development(),
                        c.tax(),
                        specialMorales.get(idx++),
                        c.hazard(),
                        0));
            } else {
                coloniesWithMoraleVariants.add(c);
            }
        }
        var signedRemoteOres = new LinkedHashMap<BodyRef, OreStock>();
        signedRemoteOres.put(JADE, new OreStock(Integer.MIN_VALUE, -99_999, -1, 0, 12_345, Integer.MAX_VALUE));
        var boundaryDetails = List.of(
                new ColonyDetail(HOME, -23, -16, 23, true, 120, 23, List.of(), false),
                new ColonyDetail(JADE, 23, -8, 0, false, 0, 0, List.of(), false));
        var boundaryRecords = new OpeningRecords(
                coloniesWithMoraleVariants,
                base.strategic().records().deployments(),
                Map.of(HOME.taggedKey(), -32_768, JADE.taggedKey(), 32_767),
                base.strategic().records().candidateMemory(),
                base.strategic().records().researchWork(),
                base.strategic().records().queue(),
                base.strategic().records().pieceWork(),
                base.strategic().records().items(),
                base.strategic().records().localAvailability());
        RetainedEconomyState baseEco = base.strategic().economy();
        RetainedEconomyState boundaryEco = new RetainedEconomyState(
                -23,
                signedRemoteOres,
                List.of(),
                boundaryDetails,
                new PersonnelSnapshot(
                        Map.of(),
                        baseEco.personnel().currentExperience(),
                        baseEco.personnel().currentSkills(),
                        List.of(),
                        Optional.empty(),
                        32_767),
                SpaceLocalSnapshot.empty(),
                baseEco.lastDiscoveryDate(),
                HOME,
                "",
                true,
                32_767,
                List.of(),
                List.of(),
                FleetListMode.MOBILE,
                UNSIGNED_MAX_SEQ,
                UNSIGNED_MAX_SEQ,
                StoryClockState.builder()
                        .jaanosianSosTimer(32_767)
                        .antaresDestroyTimer(32_767)
                        .build(),
                new SettledInteraction.None(),
                "amnesty",
                List.of());

        CampaignSnapshot exceptionalSnap = new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                "hero-2",
                ImprovementSelections.allOn(),
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                CATALOGUE.catalogueSetId(),
                CATALOGUE.semanticFingerprint(),
                base.date(),
                65_535,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING,
                "COMMAND_ROOM",
                Integer.MIN_VALUE,
                new OreAmounts(0, 0, 0, 0, 0, 0),
                1,
                6,
                6399,
                Integer.MAX_VALUE,
                base.universe(),
                maxFacilities,
                unsignedMax,
                base.inventions(),
                unsignedMax,
                new StrategicState(base.strategic().politics(), maxForces, boundaryRecords, boundaryEco));

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, exceptionalSnap);
        String encodedText = new String(encoded, StandardCharsets.UTF_8);
        assertThat(encodedText).contains("\"credits\":-2147483648");
        assertThat(encodedText).contains("\"8000000000000000\"");
        assertThat(encodedText).contains("\"0000000000000001\"");
        assertThat(encodedText).contains("\"4051400000000000\"");
        assertThat(encodedText).contains(UNSIGNED_MAX_SEQ);
        assertThat(encodedText).contains("-2147483648");

        CampaignSnapshot decoded = NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
        assertThat(decoded).isEqualTo(exceptionalSnap);
        assertThat(decoded.credits()).isEqualTo(Integer.MIN_VALUE);
        assertThat(decoded.facilityAllocatorLastSequence()).isEqualTo(unsignedMax);

        // Also test positive treasuryCarry +23 and signed FleetCargo ores mutated into JSON (OreStock supports
        // negatives).
        byte[] plus23 = rechecksum(encoded, new Mutation("\"carry\":-23", "\"carry\":23"));
        assertThat(NativeSaveCodec.decode(plus23, CATALOGUE)
                        .snapshot()
                        .strategic()
                        .economy()
                        .treasuryCarry())
                .isEqualTo(23);
        byte[] negativeCargo = rechecksum(
                encoded,
                new Mutation(
                        "\"cargoOres\":{\"detoxin\":2147483647,\"energon\":0",
                        "\"cargoOres\":{\"detoxin\":-500000,\"energon\":-2147483648"));
        assertThat(NativeSaveCodec.decode(negativeCargo, CATALOGUE)
                        .snapshot()
                        .strategic()
                        .forces()
                        .playerFleets()
                        .getFirst()
                        .value()
                        .cargo()
                        .ores())
                .isEqualTo(new OreStock(-500_000, Integer.MIN_VALUE, 123, 456, 789, 10));

        // Negative deficit credits -500_000 round-trip cleanly.
        byte[] minus500k = rechecksum(encoded, new Mutation("\"credits\":-2147483648", "\"credits\":-500000"));
        assertThat(NativeSaveCodec.decode(minus500k, CATALOGUE).snapshot().credits())
                .isEqualTo(-500_000L);

        // Reject out-of-range signed values, NaN/Infinity/out-of-range morale, bad timers, and 2^64 allocator overflow.
        for (Mutation invalidMutation : List.of(
                new Mutation("\"credits\":-2147483648", "\"credits\":-2147483649"),
                new Mutation("\"credits\":-2147483648", "\"credits\":2147483648"),
                new Mutation("\"cargoOres\":{\"detoxin\":2147483647", "\"cargoOres\":{\"detoxin\":-2147483649"),
                new Mutation("\"cargoOres\":{\"detoxin\":2147483647", "\"cargoOres\":{\"detoxin\":2147483648"),
                new Mutation("\"carry\":-23", "\"carry\":-24"),
                new Mutation("\"carry\":-23", "\"carry\":24"),
                new Mutation("\"growthRemainder\":-23", "\"growthRemainder\":-24"),
                new Mutation("\"growthRemainder\":23", "\"growthRemainder\":24"),
                new Mutation("\"hospitalRemainder\":-16", "\"hospitalRemainder\":-24"),
                new Mutation("\"hospitalRemainder\":-8", "\"hospitalRemainder\":24"),
                new Mutation("\"8000000000000000\"", "\"7ff8000000000000\""), // NaN
                new Mutation("\"8000000000000000\"", "\"7ff0000000000000\""), // +Infinity
                new Mutation("\"8000000000000000\"", "\"fff0000000000000\""), // -Infinity
                new Mutation("\"8000000000000000\"", "\"8000000000000001\""), // -Double.MIN_VALUE (< 0)
                new Mutation("\"8000000000000000\"", "\"bf1a36e2eb1c432d\""), // -0.0001
                new Mutation("\"4051400000000000\"", "\"405140068db8bac7\""), // 69.0001
                new Mutation("\"satelliteTheftTimer\":32767", "\"satelliteTheftTimer\":-1"),
                new Mutation("\"satelliteTheftTimer\":32767", "\"satelliteTheftTimer\":32768"),
                new Mutation("\"scientistLoanTimer\":32767", "\"scientistLoanTimer\":32768"),
                new Mutation("\"jaanosianSosTimer\":32767", "\"jaanosianSosTimer\":32768"),
                new Mutation("\"timer\":32767", "\"timer\":0"),
                new Mutation("\"timer\":32767", "\"timer\":32768"),
                new Mutation("\"facility\":\"" + UNSIGNED_MAX_SEQ + "\"", "\"facility\":\"18446744073709551616\""))) {
            byte[] invalid = rechecksum(encoded, invalidMutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid boundary mutation %s", invalidMutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec rejects nonpositive founded population, forged Space Local deals, non-home ground missions, and transient/terminal screens while preserving cleared bodies, legal exits, and non-home space/dormant missions")
    void enforcesPopulationForgedDealNonHomeGroundMissionAndTransientScreenRejectionsWithLegalPreservations() {
        CampaignSnapshot base = buildMaximalLateCampaignSnapshot(ImprovementSelections.allOn(), 10);
        byte[] cleanBytes = NativeSaveCodec.encode(SaveKind.MANUAL, base);

        // 1. Nonpositive continuing founded population rejected (0 and -1); unfounded -1 rejected; cleared body
        // preserved.
        String cleanJson = new String(cleanBytes, StandardCharsets.UTF_8);
        int homeBodyIdx = cleanJson.indexOf("\"body\":\"amnesty.p5\",\"development\":");
        assertThat(homeBodyIdx).isPositive();
        int homePopIdx = cleanJson.indexOf("\"population\":", homeBodyIdx);
        assertThat(homePopIdx).isGreaterThan(homeBodyIdx);
        int popValStart = homePopIdx + "\"population\":".length();
        int popValEnd = cleanJson.indexOf(',', popValStart);
        String originalHomeFragment = cleanJson.substring(homePopIdx, popValEnd);
        for (String badPop : List.of("0", "-1")) {
            byte[] invalidPop = rechecksum(cleanBytes, new Mutation(originalHomeFragment, "\"population\":" + badPop));
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalidPop, CATALOGUE))
                    .as("Reject founded population %s", badPop)
                    .isInstanceOf(StrictJsonException.class);
        }
        String clearedColonyAnchor = "\"body\":\"" + PHOENIX_2.toBodyId().value() + "\",\"development\":";
        int clearedBodyIdx = cleanJson.indexOf(clearedColonyAnchor);
        assertThat(clearedBodyIdx).isPositive();
        assertThat(cleanJson.indexOf(clearedColonyAnchor, clearedBodyIdx + 1)).isEqualTo(-1);
        int clearedPopIdx = cleanJson.indexOf("\"population\":", clearedBodyIdx);
        assertThat(clearedPopIdx).isGreaterThan(clearedBodyIdx);
        int clearedPopEnd = cleanJson.indexOf(',', clearedPopIdx);
        String originalClearedPopFragment = cleanJson.substring(clearedPopIdx, clearedPopEnd);
        assertThat(originalClearedPopFragment).isEqualTo("\"population\":0");
        byte[] negUnfoundedPop = rechecksum(
                cleanBytes,
                new Mutation(
                        cleanJson.substring(clearedBodyIdx, clearedPopEnd),
                        cleanJson.substring(clearedBodyIdx, clearedPopIdx) + "\"population\":-1"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(negUnfoundedPop, CATALOGUE))
                .as("Reject unfounded negative population on cleared colony PHOENIX_2")
                .isInstanceOf(StrictJsonException.class);

        // Legal cleared body: founded=false, population=0, absent owner in politics, no local force or garrison.
        BodyRef clearedBody = PHOENIX_2;
        Politics clearedPolitics = base.strategic().politics().withoutHolding(clearedBody);
        Forces clearedForces =
                base.strategic().forces().withoutGarrison(clearedBody).removeLocalForce(clearedBody);
        List<Colony> clearedColonies = new ArrayList<>();
        for (Colony col : base.strategic().records().colonies()) {
            if (clearedBody.taggedKey().equals(col.body())) {
                clearedColonies.add(
                        new Colony(col.body(), false, 0, 0, 0, "0000000000000000", ColonyHazardState.NONE, 0));
            } else {
                clearedColonies.add(col);
            }
        }
        var clearedRecords = new OpeningRecords(
                clearedColonies,
                base.strategic().records().deployments(),
                base.strategic().records().retainedConstructionPower(),
                base.strategic().records().candidateMemory(),
                base.strategic().records().researchWork(),
                base.strategic().records().queue(),
                base.strategic().records().pieceWork(),
                base.strategic().records().items(),
                base.strategic().records().localAvailability());
        CampaignSnapshot clearedSnap = withStrategic(
                base,
                base.activeScreen(),
                new StrategicState(
                        clearedPolitics,
                        clearedForces,
                        clearedRecords,
                        base.strategic().economy()));
        byte[] clearedBytes = NativeSaveCodec.encode(SaveKind.MANUAL, clearedSnap);
        assertThat(NativeSaveCodec.decode(clearedBytes, CATALOGUE).snapshot()).isEqualTo(clearedSnap);

        // 2. Forged Space Local deals rejected vs legal no-deal exit preserved.
        List<PirateDealWindow> windows = PirateDealCatalogue.all().stream()
                .map(def -> def.activateAt(base.date()))
                .toList();
        CampaignSnapshot legalPirateExit = withSpaceLocalContext(
                base,
                Map.of(LocalActor.PIRATE, 2),
                new SpaceLocalSnapshot(
                        List.of(),
                        flagsWith(Map.of(
                                SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID,
                                true,
                                SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED,
                                true)),
                        Optional.of(
                                new PendingLocalOffer(LocalActor.PIRATE, 6, List.of(9), true, 9, 8, 0, 0, 0L, 0, 0)),
                        windows),
                new SettledInteraction.SpaceLocal(true));
        byte[] legalExitBytes = NativeSaveCodec.encode(SaveKind.MANUAL, legalPirateExit);
        assertThat(NativeSaveCodec.decode(legalExitBytes, CATALOGUE).snapshot()).isEqualTo(legalPirateExit);

        // Forged PIRATE menu 6 carrying nonzero activeDealIndex rejected.
        byte[] forgedExitWithDeal =
                rechecksum(legalExitBytes, new Mutation("\"activeDealIndex\":0", "\"activeDealIndex\":2"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(forgedExitWithDeal, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Forged PIRATE menu 3/4/5 with activeDealIndex == 0 rejected.
        for (int pirateMenu : List.of(3, 4, 5)) {
            List<Integer> qs = switch (pirateMenu) {
                case 3 -> List.of(3);
                case 4 -> List.of(4);
                default -> List.of(5, 6, 7, 8);
            };
            String menuJson =
                    "\"pendingOffer\":{\"activeDealIndex\":0,\"actor\":\"pirate\",\"kind\":\"offer\",\"menuIndex\":"
                            + pirateMenu
                            + ",\"nextMenuIndex\":0,\"offerPrice\":0,\"questions\":"
                            + qs
                            + ",\"quotedTargetFactionOrdinal\":0,\"replied\":false,\"replyLine\":0,\"replyVariant\":0,\"selectedQuestion\":0}";
            String baseOfferJson =
                    "\"pendingOffer\":{\"activeDealIndex\":0,\"actor\":\"pirate\",\"kind\":\"offer\",\"menuIndex\":6,\"nextMenuIndex\":0,\"offerPrice\":0,\"questions\":[9],\"quotedTargetFactionOrdinal\":0,\"replied\":true,\"replyLine\":8,\"replyVariant\":0,\"selectedQuestion\":9}";
            byte[] forgedMenuBytes = rechecksum(
                    legalExitBytes,
                    new Mutation(baseOfferJson, menuJson),
                    new Mutation("\"phase\":\"locked-reply\"", "\"phase\":\"choice-ready\""));
            assertThatThrownBy(() -> NativeSaveCodec.decode(forgedMenuBytes, CATALOGUE))
                    .as("Reject forged PIRATE menu %d with activeDealIndex=0", pirateMenu)
                    .isInstanceOf(StrictJsonException.class);
        }

        // Forged SPY menu 9 lacking admitted price/target (offerPrice=0 or quotedTargetFactionOrdinal=0) rejected.
        CampaignSnapshot validSpyQuote = withSpaceLocalContext(
                base,
                Map.of(LocalActor.SPY, 2),
                new SpaceLocalSnapshot(
                        List.of(new ActiveLocalJob.SpyAssignment(0, 3, SpyReportKind.POLITICAL)),
                        flagsWith(Map.of(
                                SpaceLocalFlag.SPY_CONTACTED, true, SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, true)),
                        Optional.of(new PendingLocalOffer(
                                LocalActor.SPY, 9, List.of(23, 24), false, 0, 0, 0, 3, 24_000L, 0, 0)),
                        List.of()),
                new SettledInteraction.SpaceLocal(false));
        byte[] validSpyQuoteBytes = NativeSaveCodec.encode(SaveKind.MANUAL, validSpyQuote);
        assertThat(NativeSaveCodec.decode(validSpyQuoteBytes, CATALOGUE).snapshot())
                .isEqualTo(validSpyQuote);
        for (Mutation forgedSpy : List.of(
                new Mutation("\"offerPrice\":24000", "\"offerPrice\":0"),
                new Mutation("\"quotedTargetFactionOrdinal\":3", "\"quotedTargetFactionOrdinal\":0"))) {
            byte[] forgedBytes = rechecksum(validSpyQuoteBytes, forgedSpy);
            assertThatThrownBy(() -> NativeSaveCodec.decode(forgedBytes, CATALOGUE))
                    .as("Reject forged Spy offer lacking admitted deal: %s", forgedSpy.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // 3. Reject active/travelling foreign force with mission/nextMission 2 or 4 targeting a non-home player body,
        // and reject scheduled defensive PendingForeignLaunch when New Earth is not player-owned.
        Politics jadePlayer = base.strategic().politics().claimBodyForPlayer(JADE, false);
        record ForceTuple(
                ForeignForceMission mission,
                ForeignForceActivity activity,
                ForeignForceMission nextMission,
                int travel) {}
        for (ForceTuple badNonHome : List.of(
                new ForceTuple(
                        ForeignForceMission.ASSAULT, ForeignForceActivity.STATIONED, ForeignForceMission.NONE, 0),
                new ForceTuple(
                        ForeignForceMission.HIGH_ASSAULT, ForeignForceActivity.STATIONED, ForeignForceMission.NONE, 0),
                new ForceTuple(
                        ForeignForceMission.NONE, ForeignForceActivity.STATIONED, ForeignForceMission.ASSAULT, 0),
                new ForceTuple(
                        ForeignForceMission.NONE, ForeignForceActivity.STATIONED, ForeignForceMission.HIGH_ASSAULT, 0),
                new ForceTuple(
                        ForeignForceMission.ASSAULT, ForeignForceActivity.IN_TRANSIT, ForeignForceMission.NONE, 5),
                new ForceTuple(
                        ForeignForceMission.NONE, ForeignForceActivity.IN_TRANSIT, ForeignForceMission.HIGH_ASSAULT, 5),
                // travel > 0 even if activity tampered to DORMANT
                new ForceTuple(ForeignForceMission.ASSAULT, ForeignForceActivity.DORMANT, ForeignForceMission.NONE, 5),
                new ForceTuple(
                        ForeignForceMission.NONE, ForeignForceActivity.DORMANT, ForeignForceMission.HIGH_ASSAULT, 3))) {
            Forces invalidNonHome = withSingleMorgrulForce(
                    base.strategic().forces(),
                    JADE,
                    badNonHome.mission(),
                    badNonHome.activity(),
                    badNonHome.nextMission(),
                    badNonHome.travel());
            CampaignSnapshot badSnap = withStrategic(
                    base,
                    "COMMAND_ROOM",
                    new StrategicState(
                            jadePlayer,
                            invalidNonHome,
                            base.strategic().records(),
                            base.strategic().economy()));
            byte[] badBytes = NativeSaveCodec.encode(SaveKind.MANUAL, badSnap);
            assertThatThrownBy(() -> NativeSaveCodec.decode(badBytes, CATALOGUE))
                    .as(
                            "Reject non-home defensive mission m=%s a=%s nm=%s t=%d",
                            badNonHome.mission(), badNonHome.activity(), badNonHome.nextMission(), badNonHome.travel())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Preserve ordinary non-home space missions (STATIONED, HIGH_SPACE_ATTACK) and dormant presence.
        for (ForceTuple okNonHome : List.of(
                new ForceTuple(
                        ForeignForceMission.STATIONED, ForeignForceActivity.STATIONED, ForeignForceMission.NONE, 0),
                new ForceTuple(
                        ForeignForceMission.NONE, ForeignForceActivity.STATIONED, ForeignForceMission.STATIONED, 0),
                new ForceTuple(
                        ForeignForceMission.HIGH_SPACE_ATTACK,
                        ForeignForceActivity.IN_TRANSIT,
                        ForeignForceMission.HIGH_SPACE_ATTACK,
                        4),
                new ForceTuple(
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.DORMANT,
                        ForeignForceMission.HIGH_ASSAULT,
                        0))) {
            Forces okForces = withSingleMorgrulForce(
                    base.strategic().forces(),
                    JADE,
                    okNonHome.mission(),
                    okNonHome.activity(),
                    okNonHome.nextMission(),
                    okNonHome.travel());
            CampaignSnapshot okSnap = withStrategic(
                    base,
                    "COMMAND_ROOM",
                    new StrategicState(
                            jadePlayer,
                            okForces,
                            base.strategic().records(),
                            base.strategic().economy()));
            byte[] okBytes = NativeSaveCodec.encode(SaveKind.MANUAL, okSnap);
            assertThat(NativeSaveCodec.decode(okBytes, CATALOGUE).snapshot()).isEqualTo(okSnap);
        }

        // PendingForeignLaunch with mission=2 or 4 when New Earth is not player-owned is rejected.
        Forces noLocalsOnHome = new Forces(
                base.strategic().forces().localForces().stream()
                        .filter(e -> !e.value().body().equals(HOME))
                        .toList(),
                base.strategic().forces().garrisons(),
                base.strategic().forces().foreignForces(),
                base.strategic().forces().playerFleets(),
                base.strategic().forces().localAllocator(),
                base.strategic().forces().foreignAllocators(),
                base.strategic().forces().playerFleetAllocator(),
                base.strategic().forces().fleetAccess(),
                base.strategic().forces().groupKindPermissions(),
                new PendingForeignLaunch.Scheduled(MORGRUL, 1, 120, ForeignForceMission.ASSAULT),
                base.strategic().forces().tradeRoutes());
        Politics lostHomePolitics = jadePlayer.withoutHolding(HOME);
        CampaignSnapshot lostHomeLaunchSnap = withStrategic(
                base,
                "COMMAND_ROOM",
                new StrategicState(
                        lostHomePolitics,
                        noLocalsOnHome,
                        base.strategic().records(),
                        base.strategic().economy()));
        byte[] lostHomeLaunchBytes = NativeSaveCodec.encode(SaveKind.MANUAL, lostHomeLaunchSnap);
        assertThatThrownBy(() -> NativeSaveCodec.decode(lostHomeLaunchBytes, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // 4. Reject all transient tactical screens and terminal ending screens.
        for (String rejectedScreen : List.of(
                "space-combat",
                "space-combat-result",
                "ground-assignment",
                "ground-combat",
                "ground-combat-result",
                "defeat-ending",
                "victory-ending")) {
            byte[] invalidScreen = rechecksum(
                    cleanBytes, new Mutation("\"screen\":\"command-room\"", "\"screen\":\"" + rejectedScreen + "\""));
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalidScreen, CATALOGUE))
                    .as("Reject transient or terminal screen %s", rejectedScreen)
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName(
            "AtomicSaveFile and FileSaveStorage preserve prior slots on atomic-move failure and indeterminate mismatch, surface Written(warning) on matched uncertainty or directory sync failure, and reject corrupt reads cleanly")
    void enforcesAtomicReplacementFaultPathsDirectorySyncWarningAndCorruptReadPreservation() throws IOException {
        CampaignSnapshot firstSnap = buildMaximalLateCampaignSnapshot(ImprovementSelections.allOn(), 4);
        CampaignSnapshot secondSnap = new CampaignSnapshot(
                firstSnap.campaignId(),
                firstSnap.capturedRevision() + 5L,
                firstSnap.heroId(),
                firstSnap.improvements(),
                firstSnap.ruleSetId(),
                firstSnap.ruleSetRevision(),
                firstSnap.catalogueSetId(),
                firstSnap.catalogueFingerprint(),
                firstSnap.date(),
                firstSnap.opportunityCounter(),
                firstSnap.continuation(),
                firstSnap.admittedPhase(),
                firstSnap.admittedContext(),
                firstSnap.activeScreen(),
                firstSnap.credits() + 1_000L,
                firstSnap.homeOres(),
                firstSnap.productionRate(),
                firstSnap.storyGrade(),
                firstSnap.sampledDeadline(),
                firstSnap.elapsedHours(),
                firstSnap.universe(),
                firstSnap.facilities(),
                firstSnap.facilityAllocatorLastSequence(),
                firstSnap.inventions(),
                firstSnap.noticeAllocatorLastSequence(),
                firstSnap.strategic());

        var slot1 = new SaveSlot.ManualSlot(1);
        Path savesDir = tempDir.resolve("saves");
        var storage = new FileSaveStorage(savesDir);
        SaveStorage.WriteResult initialWrite = storage.write(slot1, SaveKind.MANUAL, firstSnap);
        assertThat(initialWrite).isInstanceOf(SaveStorage.WriteResult.Written.class);
        Path slot1Path = savesDir.resolve("slot-01.json");
        byte[] firstBytes = Files.readAllBytes(slot1Path);

        // 1. AtomicMoveNotSupportedException via FileSaveStorage.write leaves slot 1 byte-identical and returns Failed.
        var unsupportedStorage = new FileSaveStorage(
                savesDir,
                (destPath, encoded) -> AtomicSaveFile.replace(
                        destPath,
                        encoded,
                        (tmp, dest) -> {
                            throw new AtomicMoveNotSupportedException(
                                    tmp.toString(), dest.toString(), "No atomic move");
                        },
                        _ -> {
                            throw new AssertionError("Directory sync must not run when move fails");
                        }));
        SaveStorage.WriteResult unsupportedWrite = unsupportedStorage.write(slot1, SaveKind.MANUAL, secondSnap);
        assertThat(unsupportedWrite).isInstanceOf(SaveStorage.WriteResult.Failed.class);
        assertThat(Files.readAllBytes(slot1Path)).isEqualTo(firstBytes);
        assertThat(storage.read(slot1, CATALOGUE))
                .isInstanceOfSatisfying(
                        SaveStorage.LoadResult.Loaded.class,
                        loaded -> assertThat(loaded.snapshot()).isEqualTo(firstSnap));

        // 2. Indeterminate move failure with mismatched destination -> WriteResult.Unverified, prior file preserved.
        var unverifiedStorage = new FileSaveStorage(
                savesDir,
                (destPath, encoded) -> AtomicSaveFile.replace(
                        destPath,
                        encoded,
                        (_, _) -> {
                            throw new IOException("Uncertain rename failure");
                        },
                        _ -> {
                            throw new AssertionError("Directory sync must not run on unverified move");
                        }));
        SaveStorage.WriteResult unverifiedWrite = unverifiedStorage.write(slot1, SaveKind.MANUAL, secondSnap);
        assertThat(unverifiedWrite).isInstanceOf(SaveStorage.WriteResult.Unverified.class);
        assertThat(Files.readAllBytes(slot1Path)).isEqualTo(firstBytes);

        // 3. Indeterminate move failure where destination matches intended snapshot -> Written with durability warning.
        var uncertainMatchStorage = new FileSaveStorage(
                savesDir,
                (destPath, encoded) -> AtomicSaveFile.replace(
                        destPath,
                        encoded,
                        (tmp, dest) -> {
                            Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                            throw new IOException("Post-move transport timeout");
                        },
                        _ -> {}));
        SaveStorage.WriteResult uncertainWritten = uncertainMatchStorage.write(slot1, SaveKind.MANUAL, secondSnap);
        assertThat(uncertainWritten)
                .isInstanceOfSatisfying(
                        SaveStorage.WriteResult.Written.class,
                        w -> assertThat(w.durabilityWarning()).contains("Durability warning"));
        assertThat(storage.read(slot1, CATALOGUE))
                .isInstanceOfSatisfying(
                        SaveStorage.LoadResult.Loaded.class,
                        loaded -> assertThat(loaded.snapshot()).isEqualTo(secondSnap));

        // 4. Post-replacement directory sync failure -> Written with durability warning and new revision readable.
        var syncWarnStorage = new FileSaveStorage(
                savesDir,
                (destPath, encoded) -> AtomicSaveFile.replace(
                        destPath,
                        encoded,
                        (tmp, dest) -> Files.move(
                                tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING),
                        _ -> {
                            throw new IOException("Injected dir fsync failure");
                        }));
        SaveStorage.WriteResult syncWarnWrite = syncWarnStorage.write(slot1, SaveKind.MANUAL, firstSnap);
        assertThat(syncWarnWrite)
                .isInstanceOfSatisfying(
                        SaveStorage.WriteResult.Written.class,
                        w -> assertThat(w.durabilityWarning()).contains("Durability warning"));
        assertThat(storage.read(slot1, CATALOGUE))
                .isInstanceOfSatisfying(
                        SaveStorage.LoadResult.Loaded.class,
                        loaded -> assertThat(loaded.snapshot()).isEqualTo(firstSnap));

        // 5. Corrupt, truncated, and tampered reads on slot 2 fail cleanly without disturbing valid slot 1.
        var slot2 = new SaveSlot.ManualSlot(2);
        Path slot2Path = savesDir.resolve("slot-02.json");
        Files.writeString(slot2Path, "{\"format\":\"open-reunion-native\",");
        assertThat(storage.read(slot2, CATALOGUE)).isInstanceOf(SaveStorage.LoadResult.Failed.class);

        byte[] tamperedChecksum = firstBytes.clone();
        String tamperedText = new String(tamperedChecksum, StandardCharsets.UTF_8)
                .replace("\"credits\":" + firstSnap.credits(), "\"credits\":999999");
        Files.writeString(slot2Path, tamperedText);
        assertThat(storage.read(slot2, CATALOGUE)).isInstanceOf(SaveStorage.LoadResult.Failed.class);

        byte[] wrongRuleRev = rechecksum(firstBytes, new Mutation("\"revision\":1", "\"revision\":2"));
        Files.write(slot2Path, wrongRuleRev);
        assertThat(storage.read(slot2, CATALOGUE)).isInstanceOf(SaveStorage.LoadResult.Failed.class);

        assertThat(Files.readAllBytes(slot1Path)).isEqualTo(firstBytes);
        assertThat(storage.read(slot1, CATALOGUE))
                .isInstanceOfSatisfying(
                        SaveStorage.LoadResult.Loaded.class,
                        loaded -> assertThat(loaded.snapshot()).isEqualTo(firstSnap));
    }

    private static void verifyAllSupportedContinuationVariants(CampaignSnapshot base) {
        // Advisor choice-ready and locked-reply on PERSONNEL.
        PersonnelSnapshot availableDev = new PersonnelSnapshot(
                Map.of(StaffRole.DEVELOPER, "thomas-dempsey"),
                base.strategic().economy().personnel().currentExperience(),
                base.strategic().economy().personnel().currentSkills(),
                List.of(),
                Optional.of(new CourseQuote(StaffRole.DEVELOPER, 1, 10_000L)),
                0);
        for (SettledInteraction advisor : List.of(
                new SettledInteraction.Advisor(StaffRole.DEVELOPER, 1, false, 0),
                new SettledInteraction.Advisor(StaffRole.DEVELOPER, 2, true, 3))) {
            var snap = withPersonnelAndInteraction(base, "PERSONNEL", availableDev, advisor);
            assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, snap), CATALOGUE)
                            .snapshot())
                    .isEqualTo(snap);
        }

        // Alien Talks 2, 3, 4, 5, 6, 7, 9, 10 (both choice-ready and locked-reply).
        record TalkCase(int talkId, int menu, int question, int replyLine, int nextMenu) {}
        for (TalkCase tc : List.of(
                new TalkCase(2, 1, 1, 2, 2),
                new TalkCase(3, 1, 1, 2, 2),
                new TalkCase(4, 1, 1, 2, 2),
                new TalkCase(5, 1, 1, 2, 2),
                new TalkCase(6, 1, 1, 2, 0),
                new TalkCase(7, 1, 1, 2, 2),
                new TalkCase(9, 1, 1, 2, 2),
                new TalkCase(10, 1, 1, 2, 2))) {
            CampaignSnapshot choiceSnap = buildTalkReadySnapshot(base, tc.talkId(), false, tc.menu(), 0, 0, 0);
            assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, choiceSnap), CATALOGUE)
                            .snapshot())
                    .isEqualTo(choiceSnap);

            CampaignSnapshot lockedSnap = buildTalkReadySnapshot(
                    base, tc.talkId(), true, tc.menu(), tc.question(), tc.replyLine(), tc.nextMenu());
            assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, lockedSnap), CATALOGUE)
                            .snapshot())
                    .isEqualTo(lockedSnap);
        }
    }

    private static CampaignSnapshot buildTalkReadySnapshot(
            CampaignSnapshot base,
            int talkId,
            boolean locked,
            int menu,
            int selectedQuestion,
            int replyLine,
            int nextMenu) {
        Politics pol = base.strategic()
                .politics()
                .withRelation(JAANOSIAN, FactionRelation.NEUTRAL)
                .withRelation(KALL, FactionRelation.HOSTILE)
                .withRelation(MORGRUL, FactionRelation.HOSTILE)
                .withRelation(PHELONIAN, FactionRelation.NEUTRAL)
                .withRelation(ERAN, FactionRelation.NEUTRAL)
                .withRelation(SYONIAN, FactionRelation.ALLIED);
        var inventions = new ArrayList<InventionEntry>(base.inventions().size());
        for (InventionEntry entry : base.inventions()) {
            ResearchKnowledge k = switch (entry.id().value()) {
                case "communicator" -> ResearchKnowledge.DONE;
                case "hyperspace-drive", "hunter", "laser-cannon", "starfighter", "battle-tank", "energy-shield" ->
                    ResearchKnowledge.UNKNOWN;
                case "pirate-ship" -> ResearchKnowledge.DONE;
                default -> entry.knowledge();
            };
            inventions.add(new InventionEntry(entry.id(), k, k == ResearchKnowledge.UNKNOWN ? -1 : 0));
        }
        var sysKnowledge = new LinkedHashMap<>(base.universe().systems());
        sysKnowledge.put(new SystemId("sun"), SystemKnowledge.HIDDEN);
        var universe = new UniverseKnowledge(
                base.universe().names(),
                sysKnowledge,
                base.universe().planets(),
                base.universe().bodies());
        var ecoBase = base.strategic().economy();
        StoryClockState clocks = StoryClockState.builder()
                .jaanosianMeeting1Done(talkId == 3 || talkId == 4)
                .jaanosianMeeting2Done(talkId == 3)
                .jaanosianSosDone(talkId == 4)
                .driftingShipDone(talkId == 6)
                .phelonianTalkDone(talkId == 7)
                .antaresWarned(talkId == 9)
                .antaresDestroyTimer(talkId == 9 ? 500 : 0)
                .build();
        var personnel = new PersonnelSnapshot(
                Map.of(StaffRole.DEVELOPER, "thomas-dempsey"),
                ecoBase.personnel().currentExperience(),
                ecoBase.personnel().currentSkills(),
                List.of(),
                Optional.empty(),
                0);
        var avail = new LinkedHashMap<>(base.strategic().records().localAvailability());
        avail.put(LocalActor.ERAN, 1);
        avail.put(LocalActor.BOUNTY_HUNTER, 1);
        var records = new OpeningRecords(
                base.strategic().records().colonies(),
                base.strategic().records().deployments(),
                base.strategic().records().retainedConstructionPower(),
                base.strategic().records().candidateMemory(),
                base.strategic().records().researchWork(),
                base.strategic().records().queue(),
                base.strategic().records().pieceWork(),
                base.strategic().records().items(),
                avail);
        var eco = new RetainedEconomyState(
                0,
                Map.of(),
                List.of(),
                List.of(),
                personnel,
                SpaceLocalSnapshot.empty(),
                Optional.empty(),
                HOME,
                "",
                false,
                0,
                List.of(),
                List.of(),
                FleetListMode.MOBILE,
                "",
                "",
                clocks,
                new SettledInteraction.AlienTalk(talkId, menu, locked, selectedQuestion, replyLine, nextMenu),
                "amnesty",
                List.of());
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
                Context.DISK,
                "ALIEN_TALK",
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                universe,
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                inventions,
                base.noticeAllocatorLastSequence(),
                new StrategicState(pol, base.strategic().forces(), records, eco));
    }

    private static CampaignSnapshot buildMaximalLateCampaignSnapshot(
            ImprovementSelections improvements, int facilityCount) {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var sysKnowledge = new LinkedHashMap<SystemId, SystemKnowledge>();
        for (var sys : CATALOGUE.systems()) {
            sysKnowledge.put(sys.id(), SystemKnowledge.EXPLORED);
        }
        var planetKnowledge = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        var bodyNames = new LinkedHashMap<BodyRef, String>();
        var bodyKnowledge = new ArrayList<BodyKnowledge>();
        var reconDetails = new ArrayList<ReconDetail>();
        var nonGasColonisableBodies = new ArrayList<BodyRef>();
        for (BodyDefinition bodyDef : CATALOGUE.bodies()) {
            BodyRef body = bodyDef.location();
            bodyNames.put(body, body.taggedKey());
            if (body instanceof BodyRef.Planet planet) {
                planetKnowledge.put(planet, PlanetKnowledge.EXPLORED);
            }
            boolean nonGas = CATALOGUE.surfaceProfile(bodyDef.surfaceProfile()).colonisable();
            bodyKnowledge.add(new BodyKnowledge(body, nonGas, nonGas ? 100 : 10, nonGas));
            reconDetails.add(new ReconDetail(
                    body,
                    12,
                    new DateSamples.ForDate(2931, 6, 15, 2, 3, 4, new ForeignAdmission.Evaluated(MORGRUL, true))));
            if (nonGas
                    && !body.equals(HOME)
                    && !body.equals(PHOENIX_2)
                    && !body.system().equals(new SystemId("sun"))) {
                nonGasColonisableBodies.add(body);
            }
        }
        var universe = new UniverseKnowledge(bodyNames, sysKnowledge, planetKnowledge, bodyKnowledge);

        // Claim 10 remote bodies for starter tasks + 10 more for trade route stops, and leave one cleared body.
        Politics politics = seed.politics();
        politics = politics.eliminateFaction(UNDORLING)
                .withRelation(KALL, FactionRelation.ALLIED)
                .withRelation(SYONIAN, FactionRelation.ALLIED);
        List<BodyRef> starterBodies = nonGasColonisableBodies.subList(0, ColonyStarterCatalogue.MAX_PENDING_SETUPS);
        for (int i = 0; i < starterBodies.size(); i++) {
            politics = politics.claimBodyForPlayer(starterBodies.get(i), false);
        }
        BodyRef clearedBody = PHOENIX_2;
        politics = politics.withoutHolding(clearedBody);

        // Populate colonies covering founded, foundingPending (foundingDays=0 due-deferred), and cleared bodies.
        var colonyByBody = new LinkedHashMap<String, Colony>();
        for (Colony c : seed.records().colonies()) {
            colonyByBody.put(c.body(), c);
        }
        var starterTasks = new ArrayList<ColonySetupTask>(ColonyStarterCatalogue.MAX_PENDING_SETUPS);
        var detailByBody = new LinkedHashMap<String, ColonyDetail>();
        for (int i = 0; i < starterBodies.size(); i++) {
            BodyRef b = starterBodies.get(i);
            boolean active = i < 5;
            if (active) {
                colonyByBody.put(
                        b.taggedKey(),
                        new Colony(b.taggedKey(), true, 2500 + i, 5, 2, "403e000000000000", ColonyHazardState.NONE, 0));
                starterTasks.add(new ColonySetupTask(b, true, List.of(10, 8, 6, 4, 2, 0)));
                detailByBody.put(
                        b.taggedKey(),
                        new ColonyDetail(
                                b,
                                5,
                                -8,
                                12,
                                true,
                                30,
                                7,
                                List.of(new CivilNoticeEpisode(CivilCondition.LOW_MORALE, 1, 1)),
                                false));
            } else {
                colonyByBody.put(
                        b.taggedKey(),
                        new Colony(b.taggedKey(), false, 0, 0, 0, "0000000000000000", ColonyHazardState.NONE, 0));
                starterTasks.add(new ColonySetupTask(b, false, List.of(1, 0, 1, 0, 1, 0)));
                detailByBody.put(b.taggedKey(), new ColonyDetail(b, 0, 0, 0, false, 0, 3, List.of(), true));
            }
        }
        colonyByBody.put(
                clearedBody.taggedKey(),
                new Colony(
                        clearedBody.taggedKey(),
                        false,
                        0,
                        0,
                        0,
                        "0000000000000000",
                        new ColonyHazardState.ActiveDisease(12),
                        0));
        detailByBody.put(HOME.taggedKey(), new ColonyDetail(HOME, -11, -16, 19, true, 0, 0, List.of(), false));
        var colonyDetails = new ArrayList<ColonyDetail>(detailByBody.size());
        for (String key : colonyByBody.keySet()) {
            ColonyDetail d = detailByBody.get(key);
            if (d != null) {
                colonyDetails.add(d);
            }
        }

        // 50,000 facilities including unplaced (255, 255) for all 8 allowed unplaced facility types.
        List<String> unplacedTypes = List.of(
                "miner-station",
                "command-centre",
                "nuclear-generator",
                "windtrap",
                "builder-plant",
                "mine",
                "radar",
                "housing");
        var facilities = new ArrayList<FacilityEntry>(facilityCount);
        for (int i = 1; i <= facilityCount; i++) {
            if (i <= unplacedTypes.size()) {
                facilities.add(new FacilityEntry(
                        i,
                        new FacilityInstallation(
                                new FacilityTypeId(unplacedTypes.get(i - 1)),
                                new FacilityInstallation.Site(
                                        HOME, SurfaceTerrain.UNPLACED_COORD, SurfaceTerrain.UNPLACED_COORD),
                                new FacilityInstallation.Work(0, 40),
                                new FacilityInstallation.Operation(true, 900, 120, 100))));
            } else {
                BodyRef siteBody = (i % 5 == 0) ? starterBodies.getFirst() : HOME;
                int col = ((i - 1) % 24) + 1;
                int row = (((i - 1) / 24) % 24) + 1;
                facilities.add(new FacilityEntry(
                        i,
                        new FacilityInstallation(
                                new FacilityTypeId("nuclear-generator"),
                                new FacilityInstallation.Site(siteBody, col, row),
                                new FacilityInstallation.Work(120, 40),
                                new FacilityInstallation.Operation(true, 900, 120, 88))));
            }
        }

        // All 35 inventions populated across states.
        var inventions = new ArrayList<InventionEntry>(CATALOGUE.inventions().size());
        for (int i = 0; i < CATALOGUE.inventions().size(); i++) {
            InventionId id = CATALOGUE.inventions().get(i).id();
            ResearchKnowledge k = switch (i % 5) {
                case 0 -> ResearchKnowledge.DONE;
                case 1 -> ResearchKnowledge.DEVELOPING;
                case 2 -> ResearchKnowledge.ANALYSING;
                case 3 -> ResearchKnowledge.FOR_ANALYSIS;
                default -> ResearchKnowledge.AVAILABLE;
            };
            inventions.add(new InventionEntry(id, k, k == ResearchKnowledge.UNKNOWN ? -1 : 10 + i));
        }

        // 15 messages.
        var messages = new ArrayList<MessageLogEntry>(15);
        for (int i = 1; i <= 15; i++) {
            messages.add(new MessageLogEntry(
                    2931,
                    6,
                    15,
                    i % 24,
                    i == 1 ? "TRADE_ROUTE_ENDED" : "MESSAGE_LINE",
                    HOME.taggedKey(),
                    "route-" + i,
                    new LocalisedText.Plain("Line " + i),
                    i == 1 ? 0 : i));
        }

        // 32 full player fleets + 32 active trade routes.
        final Politics finalPolitics = politics;
        Forces seededForces = seed.forces()
                .instantiate(seed.politics().factions().stream()
                        .map(Politics.Faction::id)
                        .toList());
        List<Forces.Garrison> validGarrisons = seededForces.garrisons().stream()
                .filter(g -> finalPolitics.ownerOf(g.body()).orElse(null) instanceof Politics.Foreign)
                .toList();
        var slots = new ArrayList<FleetUnitSlot>(FleetComposition.TOTAL_SLOTS);
        for (int i = 0; i < FleetComposition.TOTAL_SLOTS; i++) {
            slots.add(new FleetUnitSlot(500, 1000, 2000, 3000, 4000));
        }
        var comp = new FleetComposition(slots);
        var cargo = new FleetCargo(
                new OreAmounts(90_000, 80_000, 70_000, 60_000, 50_000, 40_000),
                List.of(10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120, 130));
        var fleets = new ArrayList<Entry<PlayerFleet>>(PlayerFleet.MAX_PLAYER_FLEETS);
        var routes = new ArrayList<TradeRoute>(PlayerFleet.MAX_PLAYER_FLEETS);
        List<BodyRef> routeStops =
                List.of(HOME, starterBodies.get(0), starterBodies.get(1), starterBodies.get(2), starterBodies.get(3));
        for (int i = 1; i <= PlayerFleet.MAX_PLAYER_FLEETS; i++) {
            EntityId id = EntityId.of(EntityKind.PLAYER_FLEET, i);
            boolean docked = (i % 2 == 0);
            fleets.add(new Entry<>(
                    id,
                    new PlayerFleet(
                            "Convoy Group   " + (i < 10 ? "0" + i : i),
                            FleetKind.TRADE,
                            docked ? FleetStatus.DOCKED : FleetStatus.IN_TRANSIT,
                            routeStops.get(i % routeStops.size()),
                            0,
                            0,
                            docked ? 0 : 120,
                            comp,
                            cargo)));
            routes.add(new TradeRoute(
                    id,
                    routeStops,
                    i % routeStops.size(),
                    1 + (i % (routeStops.size() - 1)),
                    docked ? TradeRoutePhase.DOCKED : TradeRoutePhase.FLYING,
                    docked ? ((i % 5) + 1) : 0,
                    i % 3 == 0));
        }
        var maxForces = new Forces(
                seededForces.localForces(),
                validGarrisons,
                seededForces.foreignForces(),
                fleets,
                seededForces.localAllocator(),
                seededForces.foreignAllocators(),
                PlayerFleet.MAX_PLAYER_FLEETS,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.Scheduled(MORGRUL, 6, 400, ForeignForceMission.ASSAULT),
                routes);

        // Full 45-field StoryClockState.
        StoryClockState fullClocks = new StoryClockState(
                true, 1, true, 2, true, 3, true, 4, true, 5, true, 6, true, 7, true, true, true, 8, true, true, 9, true,
                10, true, true, 11, true, true, 12, true, true, 13, true, true, true, 14, 15, true, true, 16, false,
                false, 17, true, 18);

        var openDate = new GameDate(2931, 6, 15, 18);
        List<PirateDealWindow> dealWindows = PirateDealCatalogue.all().stream()
                .map(d -> d.activateAt(openDate))
                .toList();
        var avail = new LinkedHashMap<>(seed.records().localAvailability());
        avail.put(LocalActor.PIRATE, 2);
        var localFlags = flagsWith(Map.of(
                SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID, true, SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED, true));

        var economy = new RetainedEconomyState(
                -19,
                Map.of(starterBodies.getFirst(), new OreStock(10_000, 5_000, 0, -50, 250, 9_999)),
                List.of(
                        new StorageAlertState.Entry(HOME, EnumSet.allOf(OreKind.class), false),
                        new StorageAlertState.Entry(
                                starterBodies.getFirst(), EnumSet.of(OreKind.DETOXIN, OreKind.KREMIR), true)),
                colonyDetails,
                new PersonnelSnapshot(
                        Map.of(
                                StaffRole.PILOT, "bruce-jordan",
                                StaffRole.BUILDER, "arwen-nielson",
                                StaffRole.FIGHTER, "michael-james",
                                StaffRole.DEVELOPER, "thomas-dempsey"),
                        Map.of(
                                StaffRole.PILOT, 90,
                                StaffRole.BUILDER, 85,
                                StaffRole.FIGHTER, 80,
                                StaffRole.DEVELOPER, 95),
                        new DisciplineLevels(5, 4, 5, 4),
                        List.of(
                                new CourseSlot(StaffRole.PILOT, 24, 0),
                                new CourseSlot(StaffRole.BUILDER, 36, 0),
                                new CourseSlot(StaffRole.FIGHTER, 48, 0),
                                new CourseSlot(StaffRole.DEVELOPER, 72, 4)),
                        Optional.empty(),
                        0),
                new SpaceLocalSnapshot(
                        List.of(new ActiveLocalJob.PirateDeal(80, 1, false)),
                        localFlags,
                        Optional.empty(),
                        dealWindows),
                Optional.of(openDate),
                HOME,
                inventions.get(1).id().value(),
                true,
                450,
                reconDetails,
                messages,
                FleetListMode.MOBILE,
                "1",
                "1",
                fullClocks,
                new SettledInteraction.None(),
                "amnesty",
                starterTasks);

        var updatedRecords = new OpeningRecords(
                List.copyOf(colonyByBody.values()),
                seed.records().deployments(),
                Map.of(HOME.taggedKey(), 4000, starterBodies.getFirst().taggedKey(), 1500),
                seed.records().candidateMemory(),
                seed.records().researchWork(),
                seed.records().queue(),
                seed.records().pieceWork(),
                seed.records().items(),
                avail);

        return new CampaignSnapshot(
                UUID.randomUUID().toString(),
                987L,
                "hero-1",
                improvements,
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                CATALOGUE.catalogueSetId(),
                CATALOGUE.semanticFingerprint(),
                openDate,
                42,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING,
                "COMMAND_ROOM",
                850_000L,
                new OreAmounts(9000, 8000, 7000, 6000, 5000, 4000),
                10,
                6,
                6200,
                14_500,
                universe,
                facilities,
                facilityCount,
                inventions,
                15L,
                new StrategicState(politics, maxForces, updatedRecords, economy));
    }

    private static Forces withSingleMorgrulForce(
            Forces baseForces,
            BodyRef target,
            ForeignForceMission mission,
            ForeignForceActivity activity,
            ForeignForceMission nextMission,
            int travel) {
        var entry = new Entry<>(
                EntityId.scoped(EntityKind.FOREIGN_FORCE, MORGRUL.value(), 1L),
                new ForeignForce(Optional.of(target), mission, activity, nextMission, travel, 10, UnitCounts.zero()));
        var allocators = new LinkedHashMap<>(baseForces.foreignAllocators());
        allocators.merge(MORGRUL, 1L, Math::max);
        return new Forces(
                baseForces.localForces(),
                baseForces.garrisons().stream()
                        .filter(g -> !g.body().equals(target))
                        .toList(),
                List.of(entry),
                baseForces.playerFleets(),
                baseForces.localAllocator(),
                allocators,
                baseForces.playerFleetAllocator(),
                baseForces.fleetAccess(),
                baseForces.groupKindPermissions(),
                new PendingForeignLaunch.None(),
                List.of());
    }

    private static CampaignSnapshot withPersonnelAndInteraction(
            CampaignSnapshot base, String screen, PersonnelSnapshot personnel, SettledInteraction interaction) {
        RetainedEconomyState eco = base.strategic().economy();
        RetainedEconomyState nextEco = new RetainedEconomyState(
                eco.treasuryCarry(),
                eco.remoteOres(),
                eco.storageAlertState(),
                eco.colonyDetails(),
                personnel,
                SpaceLocalSnapshot.empty(),
                eco.lastDiscoveryDate(),
                eco.selectedBody(),
                eco.activeResearchId(),
                eco.satelliteTheftDone(),
                eco.satelliteTheftTimer(),
                eco.reconDetails(),
                eco.messages(),
                eco.activeFleetListMode(),
                eco.selectedMobileFleetId(),
                eco.selectedPlanetForceId(),
                eco.storyClocks(),
                interaction,
                eco.selectedStarMapSystemId(),
                eco.starterTasks());
        return withStrategic(
                base,
                screen,
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces(),
                        base.strategic().records(),
                        nextEco));
    }

    private static CampaignSnapshot withSpaceLocalContext(
            CampaignSnapshot base,
            Map<LocalActor, Integer> availOverrides,
            SpaceLocalSnapshot spaceLocal,
            SettledInteraction interaction) {
        var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
        avail.putAll(base.strategic().records().localAvailability());
        avail.putAll(availOverrides);
        var records = new OpeningRecords(
                base.strategic().records().colonies(),
                base.strategic().records().deployments(),
                base.strategic().records().retainedConstructionPower(),
                base.strategic().records().candidateMemory(),
                base.strategic().records().researchWork(),
                base.strategic().records().queue(),
                base.strategic().records().pieceWork(),
                base.strategic().records().items(),
                avail);
        RetainedEconomyState eco = base.strategic().economy();
        RetainedEconomyState nextEco = new RetainedEconomyState(
                eco.treasuryCarry(),
                eco.remoteOres(),
                eco.storageAlertState(),
                eco.colonyDetails(),
                eco.personnel(),
                spaceLocal,
                eco.lastDiscoveryDate(),
                eco.selectedBody(),
                eco.activeResearchId(),
                eco.satelliteTheftDone(),
                eco.satelliteTheftTimer(),
                eco.reconDetails(),
                eco.messages(),
                eco.activeFleetListMode(),
                eco.selectedMobileFleetId(),
                eco.selectedPlanetForceId(),
                eco.storyClocks(),
                interaction,
                eco.selectedStarMapSystemId(),
                eco.starterTasks());
        return withStrategic(
                base,
                spaceLocal.pendingOffer().isPresent() ? "SPACE_LOCAL" : "COMMAND_ROOM",
                new StrategicState(base.strategic().politics(), base.strategic().forces(), records, nextEco));
    }

    private static CampaignSnapshot withStrategic(CampaignSnapshot base, String screen, StrategicState strategic) {
        SettledInteraction interaction = strategic.economy().interaction();
        Context context = (interaction instanceof SettledInteraction.Advisor
                        || interaction instanceof SettledInteraction.SpaceLocal
                        || interaction instanceof SettledInteraction.AlienTalk
                        || "CAMPAIGN_DISK".equals(screen)
                        || "ALIEN_TALK".equals(screen))
                ? Context.DISK
                : Context.RUNNING;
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
                context,
                screen,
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
                strategic);
    }

    private static Set<SpaceLocalFlag> flagsWith(Map<SpaceLocalFlag, Boolean> setFlags) {
        var set = EnumSet.noneOf(SpaceLocalFlag.class);
        setFlags.forEach((flag, enabled) -> {
            if (Boolean.TRUE.equals(enabled)) {
                set.add(flag);
            }
        });
        return Set.copyOf(set);
    }

    private static String reorderRootPayloadFirstWithCrLf(String canonicalJson) {
        int payloadKeyIndex = canonicalJson.indexOf("\"payload\":");
        int saveKindKeyIndex = canonicalJson.indexOf(",\"saveKind\":");
        assertThat(payloadKeyIndex).isPositive();
        assertThat(saveKindKeyIndex).isGreaterThan(payloadKeyIndex);

        String beforePayload = canonicalJson.substring(1, payloadKeyIndex);
        String payloadField = canonicalJson.substring(payloadKeyIndex, saveKindKeyIndex);
        String saveKindAndSha = canonicalJson.substring(saveKindKeyIndex + 1, canonicalJson.length() - 1);
        String withoutTrailingComma =
                beforePayload.endsWith(",") ? beforePayload.substring(0, beforePayload.length() - 1) : beforePayload;
        return "{\r\n    "
                + payloadField.replace("{\"body\":", "\r\n        {\"body\":")
                + ",\r\n    "
                + withoutTrailingComma
                + ",\r\n    "
                + saveKindAndSha
                + "\r\n}";
    }

    private record Mutation(String from, String to) {}

    private static byte[] rechecksum(byte[] original, Mutation... mutations) {
        String changed = new String(original, StandardCharsets.UTF_8);
        for (Mutation mutation : mutations) {
            assertThat(changed).contains(mutation.from());
            changed = changed.replace(mutation.from(), mutation.to());
        }
        var envelope = StrictJson.parseObject(changed, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS);
        return changed.replace(envelope.requireString("sha256"), envelope.canonicalSha256Excluding("sha256"))
                .getBytes(StandardCharsets.UTF_8);
    }
}
