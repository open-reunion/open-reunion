package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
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
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.EranMissionTarget;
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
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.Colony;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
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
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class NativeSaveCodecTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("NativeSaveCodec round-trips settled awaiting-input and hour-ready snapshots with canonical SHA-256")
    void roundTripsSnapshotsWithCanonicalIntegrity() {
        CampaignSnapshot awaiting = sampleSnapshot(
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true), ContinuationKind.AWAITING_INPUT, 1);
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, awaiting);
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(encoded, CATALOGUE);

        assertThat(decoded.kind()).isEqualTo(SaveKind.MANUAL);
        assertThat(decoded.snapshot()).isEqualTo(awaiting);
        assertThat(decoded.sha256()).matches("[0-9a-f]{64}");

        CampaignSnapshot hourReady = sampleSnapshot(
                ImprovementSelections.allOff()
                        .with(Improvement.EXTENDED_BUILDINGS, true)
                        .with(Improvement.AUTOSAVE, true),
                ContinuationKind.HOUR_READY,
                1);
        byte[] hourReadyBytes = NativeSaveCodec.encode(SaveKind.AUTOSAVE, hourReady);
        NativeSaveCodec.DecodedSave decodedHourReady = NativeSaveCodec.decode(hourReadyBytes, CATALOGUE);
        assertThat(decodedHourReady.kind()).isEqualTo(SaveKind.AUTOSAVE);
        assertThat(decodedHourReady.snapshot()).isEqualTo(hourReady);
    }

    @Test
    @DisplayName("Native payload requires the shared domain shape and refuses unsupported inactive facts")
    void requiresClosedDomainShape() {
        var snapshot = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        byte[] bytes = NativeSaveCodec.encode(SaveKind.MANUAL, snapshot);
        var payload = NativeSaveEnvelope.read(bytes, JsonBudget.NATIVE_SAVE).payload();
        for (String domain : List.of(
                "universe",
                "politics",
                "facilities",
                "personnel",
                "technology",
                "manufacturing",
                "stores",
                "treasury",
                "forces",
                "story",
                "spaceLocal",
                "session")) {
            assertThat(payload.isObject(domain)).as(domain).isTrue();
        }
        var session = payload.requireObject("session");
        assertThat(session.isObject("context")).isTrue();
        assertThat(session.isObject("boundary")).isTrue();
        for (var mutation : List.of(
                new Mutation("\"routes\":[]", "\"routes\":[0]"),
                new Mutation("\"pendingLaunch\":{\"kind\":\"none\"}", "\"pendingLaunch\":{\"kind\":\"other\"}"),
                new Mutation("\"remoteOres\":[]", "\"remoteOres\":[],\"extra\":0"),
                new Mutation("\"work\":{", "\"work\":{\"fictional\":0,"),
                new Mutation("\"carry\":0,", ""))) {
            byte[] invalid = rechecksum(bytes, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }
        assertThat(NativeSaveCodec.encode(
                        SaveKind.MANUAL,
                        NativeSaveCodec.decode(bytes, CATALOGUE).snapshot()))
                .isEqualTo(bytes);
    }

    @Test
    @DisplayName("NativeSaveCodec rejects tampered checksum, wrong catalogue fingerprint, and invalid BodyRef")
    void rejectsTamperedOrIncompatibleSaves() {
        CampaignSnapshot snapshot = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        String json = new String(NativeSaveCodec.encode(SaveKind.MANUAL, snapshot), StandardCharsets.UTF_8);

        String tamperedCredits = json.replace("\"credits\":120000", "\"credits\":999999");
        assertThatThrownBy(() -> NativeSaveCodec.decode(tamperedCredits.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        CampaignSnapshot badFingerprint = new CampaignSnapshot(
                snapshot.campaignId(),
                snapshot.capturedRevision(),
                snapshot.heroId(),
                snapshot.improvements(),
                snapshot.ruleSetId(),
                snapshot.ruleSetRevision(),
                snapshot.catalogueSetId(),
                "f".repeat(64),
                snapshot.date(),
                snapshot.opportunityCounter(),
                snapshot.continuation(),
                snapshot.admittedPhase(),
                snapshot.admittedContext(),
                snapshot.activeScreen(),
                snapshot.credits(),
                snapshot.homeOres(),
                snapshot.productionRate(),
                snapshot.storyGrade(),
                snapshot.sampledDeadline(),
                snapshot.elapsedHours(),
                snapshot.universe(),
                snapshot.facilities(),
                snapshot.facilityAllocatorLastSequence(),
                snapshot.inventions(),
                snapshot.noticeAllocatorLastSequence(),
                snapshot.strategic());
        byte[] badFpBytes = NativeSaveCodec.encode(SaveKind.MANUAL, badFingerprint);
        assertThatThrownBy(() -> NativeSaveCodec.decode(badFpBytes, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("fingerprint");

        var badBodySnapshot = new CampaignSnapshot(
                snapshot.campaignId(),
                snapshot.capturedRevision(),
                snapshot.heroId(),
                snapshot.improvements(),
                snapshot.ruleSetId(),
                snapshot.ruleSetRevision(),
                snapshot.catalogueSetId(),
                snapshot.catalogueFingerprint(),
                snapshot.date(),
                snapshot.opportunityCounter(),
                snapshot.continuation(),
                snapshot.admittedPhase(),
                snapshot.admittedContext(),
                snapshot.activeScreen(),
                snapshot.credits(),
                snapshot.homeOres(),
                snapshot.productionRate(),
                snapshot.storyGrade(),
                snapshot.sampledDeadline(),
                snapshot.elapsedHours(),
                snapshot.universe(),
                List.of(new FacilityEntry(
                        1L,
                        new FacilityInstallation(
                                new FacilityTypeId("command-centre"),
                                new FacilityInstallation.Site(
                                        BodyRef.planet(
                                                new org.openreunion.definitions.DefinitionKey.SystemId("amnesty"), 99),
                                        1,
                                        1),
                                new FacilityInstallation.Work(0, 0),
                                new FacilityInstallation.Operation(true, 900, 0, 100)))),
                1L,
                snapshot.inventions(),
                snapshot.noticeAllocatorLastSequence(),
                snapshot.strategic());
        byte[] badBodyBytes = NativeSaveCodec.encode(SaveKind.MANUAL, badBodySnapshot);
        assertThatThrownBy(() -> NativeSaveCodec.decode(badBodyBytes, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName("NativeSaveCodec enforces 1000 vs 50000 facility limits based on EXTENDED_BUILDINGS")
    void enforcesFacilityLimitByExtendedBuildingsSelection() {
        CampaignSnapshot overStandard =
                sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1001);
        byte[] overStandardBytes = NativeSaveCodec.encode(SaveKind.MANUAL, overStandard);
        assertThatThrownBy(() -> NativeSaveCodec.decode(overStandardBytes, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("1000");

        CampaignSnapshot validExtended = sampleSnapshot(
                ImprovementSelections.allOff().with(Improvement.EXTENDED_BUILDINGS, true),
                ContinuationKind.AWAITING_INPUT,
                1001);
        byte[] validExtendedBytes = NativeSaveCodec.encode(SaveKind.MANUAL, validExtended);
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(validExtendedBytes, CATALOGUE);
        assertThat(decoded.snapshot().facilities()).hasSize(1001);
    }

    @Test
    @DisplayName("FileSaveStorage writes atomically and reads back manual and rolling slots")
    void fileSaveStorageWritesAndReadsSlots() {
        var storage = new FileSaveStorage(tempDir);
        CampaignSnapshot snapshot = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);

        SaveStorage.WriteResult writeResult = storage.write(new SaveSlot.ManualSlot(3), SaveKind.MANUAL, snapshot);
        assertThat(writeResult).isInstanceOf(SaveStorage.WriteResult.Written.class);
        var written = (SaveStorage.WriteResult.Written) writeResult;

        SaveStorage.LoadResult loadResult = storage.read(new SaveSlot.ManualSlot(3), CATALOGUE);
        assertThat(loadResult).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        var loaded = (SaveStorage.LoadResult.Loaded) loadResult;
        assertThat(loaded.sha256()).isEqualTo(written.sha256());
        assertThat(loaded.snapshot()).isEqualTo(snapshot);

        assertThat(storage.read(new SaveSlot.ManualSlot(12), CATALOGUE))
                .isInstanceOf(SaveStorage.LoadResult.Failed.class);
    }

    @Test
    @DisplayName("FileSaveStorage lists occupied, empty, and corrupt summaries across slots 1..12 and rolling slot")
    void fileSaveStorageListsSlotSummaries() throws Exception {
        var storage = new FileSaveStorage(tempDir);
        CampaignSnapshot manualSnap =
                sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        CampaignSnapshot rollingSnap = sampleSnapshot(
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true), ContinuationKind.HOUR_READY, 2);

        assertThat(storage.write(new SaveSlot.ManualSlot(4), SaveKind.MANUAL, manualSnap))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        assertThat(storage.write(new SaveSlot.RollingSlot(), SaveKind.AUTOSAVE, rollingSnap))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        java.nio.file.Files.writeString(tempDir.resolve("slot-07.json"), "{corrupt");

        List<SaveSlotSummary> summaries = storage.listSummaries(CATALOGUE);
        assertThat(summaries).hasSize(13);
        assertThat(summaries.get(3)).isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occ -> {
            assertThat(occ.slot()).isEqualTo(new SaveSlot.ManualSlot(4));
            assertThat(occ.kind()).isEqualTo(SaveKind.MANUAL);
            assertThat(occ.heroId()).isEqualTo("hero-1");
            assertThat(occ.date()).isEqualTo(new GameDate(2927, 8, 13, 23));
            assertThat(occ.credits()).isEqualTo(120_000L);
            assertThat(occ.capturedRevision()).isEqualTo(5L);
            assertThat(occ.activeScreen()).isEqualTo("COMMAND_ROOM");
        });
        assertThat(summaries.get(0)).isEqualTo(new SaveSlotSummary.Empty(new SaveSlot.ManualSlot(1)));
        assertThat(summaries.get(6)).isInstanceOfSatisfying(SaveSlotSummary.Corrupt.class, corrupt -> {
            assertThat(corrupt.slot()).isEqualTo(new SaveSlot.ManualSlot(7));
            assertThat(corrupt.detail()).isNotBlank();
        });
        assertThat(summaries.get(12)).isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occ -> {
            assertThat(occ.slot()).isEqualTo(new SaveSlot.RollingSlot());
            assertThat(occ.kind()).isEqualTo(SaveKind.AUTOSAVE);
            assertThat(occ.credits()).isEqualTo(120_000L);
        });
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips treasury carry, remote ores, alerts, civil remainders/episodes, personnel quotes, local offers, and screens")
    void roundTripsRetainedColonyEconomyAndLocalState() {
        var home = BodyRef.parseTaggedKey("amnesty.p5");
        var moon = BodyRef.parseTaggedKey("amnesty.p3.m3");
        var jade = BodyRef.parseTaggedKey("amnesty.p7");
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var openDate = new GameDate(2927, 8, 13, 23);
        var windows = PirateDealCatalogue.all().stream()
                .map(d -> d.activateAt(openDate))
                .toList();
        var fullOffer =
                Optional.of(new PendingLocalOffer(LocalActor.PIRATE, 4, List.of(4), true, 4, 5, 5, 0, 100_000L, 2, 6));
        List<ActiveLocalJob> jobs = List.of(
                new ActiveLocalJob.PirateDeal(12, 4, true),
                new ActiveLocalJob.SpyAssignment(18, 3, SpyReportKind.POLITICAL));
        var localFlags = Set.of(
                SpaceLocalFlag.SPY_HUNTER_INTRODUCED,
                SpaceLocalFlag.SPY_CONTACTED,
                SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN,
                SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID,
                SpaceLocalFlag.MKA_CONTACT_DISCLOSED,
                SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED);
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(-17)
                .remoteOres(Map.of(jade, new OreStock(120, 45, 0, 9, 1, 2)))
                .storageAlertState(List.of(
                        new StorageAlertState.Entry(home, EnumSet.of(OreKind.DETOXIN, OreKind.KREMIR), false),
                        new StorageAlertState.Entry(jade, EnumSet.of(OreKind.DETOXIN), false)))
                .colonyDetails(List.of(
                        new ColonyDetail(moon, 0, 0, 0, false, 0, 12, List.of(), false),
                        new ColonyDetail(
                                home,
                                17,
                                -16,
                                19,
                                true,
                                120,
                                0,
                                List.of(
                                        new CivilNoticeEpisode(CivilCondition.HOSPITAL, 1, 1),
                                        new CivilNoticeEpisode(CivilCondition.LOW_MORALE, 2, 0)),
                                false)))
                .personnel(new PersonnelSnapshot(
                        Map.of(
                                StaffRole.PILOT, "bruce-jordan",
                                StaffRole.BUILDER, "arwen-nielson",
                                StaffRole.DEVELOPER, "thomas-dempsey"),
                        Map.of(
                                StaffRole.PILOT,
                                15,
                                StaffRole.BUILDER,
                                10,
                                StaffRole.FIGHTER,
                                0,
                                StaffRole.DEVELOPER,
                                45),
                        new DisciplineLevels(1, 2, 4, 0),
                        List.of(new CourseSlot(StaffRole.PILOT, 42, 0), new CourseSlot(StaffRole.DEVELOPER, 55, 2)),
                        Optional.of(new CourseQuote(StaffRole.BUILDER, 0, 12_000L)),
                        0))
                .spaceLocal(new SpaceLocalSnapshot(jobs, localFlags, Optional.empty(), windows))
                .lastDiscoveryDate(new GameDate(2928, 4, 1, 0))
                .selectedBody(jade)
                .build();
        CampaignSnapshot base = sampleSnapshot(
                ImprovementSelections.allOff().with(Improvement.UNIVERSITY_COURSES, true),
                ContinuationKind.AWAITING_INPUT,
                1);
        for (String screen : List.of("COLONY_SURFACE", "COLONY_INFO", "PERSONNEL", "SPACE_LOCAL")) {
            var screenEconomy = "SPACE_LOCAL".equals(screen)
                    ? economy.toBuilder()
                            .starterTasks(List.of())
                            .treasuryCarry(economy.treasuryCarry())
                            .remoteOres(economy.remoteOres())
                            .storageAlertState(economy.storageAlertState())
                            .colonyDetails(economy.colonyDetails())
                            .personnel(economy.personnel())
                            .spaceLocal(new SpaceLocalSnapshot(jobs, localFlags, fullOffer, windows))
                            .selectedBody(economy.selectedBody())
                            .activeResearchId(economy.activeResearchId())
                            .satelliteTheftDone(economy.satelliteTheftDone())
                            .satelliteTheftTimer(economy.satelliteTheftTimer())
                            .reconDetails(economy.reconDetails())
                            .messages(economy.messages())
                            .activeFleetListMode(economy.activeFleetListMode())
                            .selectedMobileFleetId(economy.selectedMobileFleetId())
                            .selectedPlanetForceId(economy.selectedPlanetForceId())
                            .storyClocks(economy.storyClocks())
                            .interaction(new SettledInteraction.SpaceLocal(true))
                            .selectedStarMapSystemId(economy.selectedStarMapSystemId())
                            .build()
                    : economy;
            var expanded = new CampaignSnapshot(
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
                    "SPACE_LOCAL".equals(screen) ? Context.DISK : base.admittedContext(),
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
                    new StrategicState(
                            seed.politics(),
                            seed.forces()
                                    .instantiate(seed.politics().factions().stream()
                                            .map(Politics.Faction::id)
                                            .toList()),
                            withLocalAvailability(seed.records(), Map.of(LocalActor.PIRATE, 2, LocalActor.SPY, 2)),
                            screenEconomy));
            byte[] bytes = NativeSaveCodec.encode(SaveKind.MANUAL, expanded);
            NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(bytes, CATALOGUE);
            assertThat(decoded.snapshot()).isEqualTo(expanded);
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec rejects founded zero-population colonies, out-of-range carries/remainders, forged Space Local jobs, conflicting courses/quotes, and unknown screens")
    void rejectsInvalidDetachedStates() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        byte[] cleanBytes = NativeSaveCodec.encode(SaveKind.MANUAL, base);
        for (var mutation : List.of(
                new Mutation(
                        "\"lowMoraleHours\":0,\"morale\":\"4049000000000000\",\"population\":30000",
                        "\"lowMoraleHours\":0,\"morale\":\"4049000000000000\",\"population\":0"),
                new Mutation(
                        "\"body\":\"amnesty.p3.m3\",\"development\":0,\"developmentGainedInWindow\":false,\"developmentHourInWindow\":0,\"diseaseEligibleHours\":0,\"episodes\":[],\"founded\":false,\"foundingDays\":0,\"foundingPending\":false,\"growthRemainder\":0",
                        "\"body\":\"amnesty.p3.m3\",\"development\":0,\"developmentGainedInWindow\":false,\"developmentHourInWindow\":0,\"diseaseEligibleHours\":0,\"episodes\":[],\"founded\":false,\"foundingDays\":0,\"foundingPending\":false,\"growthRemainder\":3"),
                new Mutation("\"carry\":0,", "\"carry\":24,"),
                new Mutation("\"carry\":0,", "\"carry\":-24,"),
                new Mutation("\"screen\":\"command-room\"", "\"screen\":\"invalid-screen\""),
                new Mutation("\"screen\":\"command-room\"", "\"screen\":\"colonization\""),
                new Mutation("\"selectedBody\":\"amnesty.p5\"", "\"selectedBody\":\"amnesty.p99\""),
                new Mutation("\"growthRemainder\":0,", "\"growthRemainder\":24,"),
                new Mutation("\"developmentHourInWindow\":0,", "\"developmentHourInWindow\":24,"),
                new Mutation(
                        "\"storageAlertState\":[]",
                        "\"storageAlertState\":[{\"body\":\"amnesty.p5\",\"fullMask\":64,\"armed\":false}]"),
                new Mutation(
                        "\"storageAlertState\":[]",
                        "\"storageAlertState\":[{\"body\":\"amnesty.p5\",\"fullOres\":[\"detoxin\",\"detoxin\"],\"armed\":false}]"),
                new Mutation(
                        "\"storageAlertState\":[]",
                        "\"storageAlertState\":[{\"body\":\"amnesty.p5\",\"fullOres\":[\"unobtainium\"],\"armed\":false}]"),
                new Mutation(
                        "\"remoteOres\":[]",
                        "\"remoteOres\":[{\"body\":\"amnesty.p5\",\"ores\":{\"detoxin\":1,\"energon\":0,\"kremir\":0,\"lepitium\":0,\"raenium\":0,\"texon\":0}}]"),
                new Mutation(
                        "\"jobs\":[]",
                        "\"jobs\":[{\"kind\":\"pirate-deal\",\"remainingHours\":12,\"dealIndex\":0,\"halfShare\":false}]"),
                new Mutation(
                        "\"jobs\":[]",
                        "\"jobs\":[{\"kind\":\"pirate-deal\",\"remainingHours\":0,\"dealIndex\":1,\"halfShare\":false}]"),
                new Mutation("\"jobs\":[]", "\"jobs\":[{\"kind\":\"bartender\",\"remainingHours\":5}]"),
                new Mutation(
                        "\"pendingOffer\":{\"kind\":\"none\"}",
                        "\"pendingOffer\":{\"kind\":\"offer\",\"actor\":\"pirate\",\"menuIndex\":4,\"questions\":[4],\"replied\":false,\"selectedQuestion\":0,\"replyLine\":0,\"nextMenuIndex\":0,\"quotedTargetFactionOrdinal\":36,\"offerPrice\":100000,\"replyVariant\":0,\"activeDealIndex\":0}"))) {
            byte[] invalid = rechecksum(cleanBytes, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Mutation %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Reject explicit null element inside fullOres array (rejected by strict JSON parser before checksum check).
        String nullOreElement = new String(cleanBytes, StandardCharsets.UTF_8)
                .replace(
                        "\"storageAlertState\":[]",
                        "\"storageAlertState\":[{\"body\":\"amnesty.p5\",\"fullOres\":[null],\"armed\":false}]");
        assertThatThrownBy(() -> NativeSaveCodec.decode(nullOreElement.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .as("Reject explicit null element in fullOres array")
                .isInstanceOf(StrictJsonException.class);

        // Reject simultaneous course & quote on same role, and >1 course when UNIVERSITY_COURSES is OFF
        String cleanStr = new String(cleanBytes, StandardCharsets.UTF_8);
        String withHired = cleanStr.replace(
                "\"appointments\":{}", "\"appointments\":{\"builder\":\"arwen-nielson\",\"pilot\":\"bruce-jordan\"}");
        byte[] twoCoursesWithFlagOff = rechecksum(
                withHired.getBytes(StandardCharsets.UTF_8),
                new Mutation(
                        "\"courses\":[]",
                        "\"courses\":[{\"role\":\"builder\",\"remainingHours\":10,\"developerCourse\":0},{\"role\":\"pilot\",\"remainingHours\":12,\"developerCourse\":0}]"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(twoCoursesWithFlagOff, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        byte[] awayRoleAlsoQuoted = rechecksum(
                withHired.getBytes(StandardCharsets.UTF_8),
                new Mutation(
                        "\"courses\":[]",
                        "\"courses\":[{\"role\":\"builder\",\"remainingHours\":10,\"developerCourse\":0}]"),
                new Mutation(
                        "\"activeQuote\":{\"kind\":\"none\"}",
                        "\"activeQuote\":{\"kind\":\"course-quote\",\"role\":\"builder\",\"developerCourse\":0,\"price\":12000}"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(awayRoleAlsoQuoted, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips player fleets, local force names and weapons, fleet selection state, and settled fleet screens")
    void roundTripsPlayerFleetsLocalWeaponsAndFleetSelectionState() {
        CampaignSnapshot fleetSnap = sampleSnapshotWithFleets();
        byte[] encoded = NativeSaveCodec.encode(SaveKind.QUICK_SAVE, fleetSnap);
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(encoded, CATALOGUE);

        assertThat(decoded.kind()).isEqualTo(SaveKind.QUICK_SAVE);
        assertThat(decoded.snapshot()).isEqualTo(fleetSnap);
        assertThat(NativeSaveCodec.encode(SaveKind.QUICK_SAVE, decoded.snapshot()))
                .isEqualTo(encoded);

        for (String fleetScreen : List.of("FLEET_CONTROL", "CARGO_MANIFEST", "GROUP_COMPOSITION")) {
            byte[] mobileScreenBytes = rechecksum(
                    encoded,
                    new Mutation("\"fleetListMode\":\"local\"", "\"fleetListMode\":\"mobile\""),
                    new Mutation(
                            "\"screen\":\"group-composition\"",
                            "\"screen\":\""
                                    + fleetScreen
                                            .toLowerCase(java.util.Locale.ROOT)
                                            .replace('_', '-') + "\""));
            NativeSaveCodec.DecodedSave decodedScreen = NativeSaveCodec.decode(mobileScreenBytes, CATALOGUE);
            assertThat(decodedScreen.snapshot().activeScreen()).isEqualTo(fleetScreen);
            assertThat(decodedScreen.snapshot().strategic().economy().activeFleetListMode())
                    .isEqualTo(FleetListMode.MOBILE);
        }
        assertThat(decoded.snapshot().strategic().economy().activeFleetListMode())
                .isEqualTo(FleetListMode.LOCAL);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec rejects star targets (p0), >32 fleets, mismatched legs/status, bad vectors, dangling selection, and transient fleet screens")
    void rejectsInvalidFleetStatesAndTransientScreens() {
        CampaignSnapshot fleetSnap = sampleSnapshotWithFleets();
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, fleetSnap);

        for (var mutation : List.of(
                new Mutation(
                        "\"target\":{\"body\":\"amnesty.p5.m1\",\"kind\":\"body\"}",
                        "\"target\":{\"body\":\"amnesty.p0\",\"kind\":\"body\"}"),
                new Mutation(
                        "\"target\":{\"body\":\"amnesty.p5.m1\",\"kind\":\"body\"}",
                        "\"target\":{\"body\":\"amnesty.p99\",\"kind\":\"body\"}"),
                new Mutation(
                        "\"target\":{\"body\":\"amnesty.p5.m1\",\"kind\":\"body\"}", "\"target\":\"amnesty.p5.m1\""),
                new Mutation(
                        "\"target\":{\"body\":\"amnesty.p5.m1\",\"kind\":\"body\"}",
                        "\"target\":{\"kind\":\"sector\"}"),
                new Mutation("\"status\":\"in-transit\"", "\"status\":\"docked\""),
                new Mutation("\"leg2Work\":42", "\"leg2Work\":0"),
                new Mutation("\"selectedMobileFleetId\":\"3\"", "\"selectedMobileFleetId\":\"2\""),
                new Mutation("\"selectedPlanetForceId\":\"1\"", "\"selectedPlanetForceId\":\"99\""),
                new Mutation("\"fleetListMode\":\"local\"", "\"fleetListMode\":\"orbit\""),
                new Mutation("\"fleetListMode\":\"local\"", "\"fleetListMode\":\"MOBILE\""),
                new Mutation("\"fleetListMode\":\"local\"", "\"fleetListMode\":\"\""),
                new Mutation("\"fleetListMode\":\"local\"", "\"fleetListMode\":\" mobile\""),
                new Mutation("\"screen\":\"group-composition\"", "\"screen\":\"fleet-control\""),
                new Mutation("\"screen\":\"group-composition\"", "\"screen\":\"cargo-manifest\""),
                new Mutation("\"selectedPlanetForceId\":\"1\"", "\"selectedPlanetForceId\":\"\""),
                new Mutation("\"fleetAccess\":true", "\"fleetAccess\":false"),
                new Mutation("\"screen\":\"group-composition\"", "\"screen\":\"destination-picker\""),
                new Mutation("\"screen\":\"group-composition\"", "\"screen\":\"new-fleet-group\""),
                new Mutation("\"name\":\"Home Defence 1\"", "\"name\":\"Bad!Force\""),
                new Mutation("\"cargoItems\":[1,2,3,4,5,6,7,8,9,10,11,12,13]", "\"cargoItems\":[1,2,3]"),
                new Mutation(",\"playerFleet\":\"3\"", ",\"playerFleet\":\"2\""))) {
            byte[] mutated = rechecksum(encoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(mutated, CATALOGUE))
                    .as("Mutation %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Inject 33 playerGroups into encoded JSON and verify >32 fleet limit is rejected.
        String json = new String(encoded, StandardCharsets.UTF_8);
        int pgKey = json.indexOf("\"playerGroups\":[");
        assertThat(pgKey).isNotNegative();
        int marker = pgKey + "\"playerGroups\":[".length();
        int depth = 0;
        int firstObjEnd = -1;
        for (int i = marker; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    firstObjEnd = i + 1;
                    break;
                }
            }
        }
        assertThat(firstObjEnd).isGreaterThan(marker);
        int endMarker = json.indexOf("],\"routes\":[", firstObjEnd);
        assertThat(endMarker).isGreaterThan(firstObjEnd);
        String existingGroup1 = json.substring(marker, firstObjEnd);
        var thirtyThree = new StringBuilder();
        for (int i = 1; i <= 33; i++) {
            if (i > 1) {
                thirtyThree.append(',');
            }
            thirtyThree.append(existingGroup1.replace("\"id\":\"1\"", "\"id\":\"" + i + "\""));
        }
        String injected33 = (json.substring(0, marker) + thirtyThree + json.substring(endMarker))
                .replace("\"playerFleet\":\"3\"", "\"playerFleet\":\"33\"")
                .replace("\"selectedMobileFleetId\":\"3\"", "\"selectedMobileFleetId\":\"1\"");
        byte[] thirtyThreeBytes = rechecksum(injected33.getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> NativeSaveCodec.decode(thirtyThreeBytes, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips opening, post-contact, post-SOS-expiry, and post-fall story clocks and political state")
    void roundTripsStoryClocksAcrossContactExpiryAndFallLifecycle() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var baseForces = seed.forces()
                .instantiate(seed.politics().factions().stream()
                        .map(Politics.Faction::id)
                        .toList());
        var jaanosian = new FactionId("jaanosian");
        var morgrul = new FactionId("morgrul");
        var jade = BodyRef.parseTaggedKey("amnesty.p7");
        var baseEco = base.strategic().economy();

        // 1. Opening New Game state: jaanosianSosTimer equals sampledDeadline.
        var openingClocks = StoryClockState.initialForNewGame(base.sampledDeadline());
        CampaignSnapshot openingSnap = withStoryState(
                base,
                base.storyGrade(),
                base.inventions(),
                seed.politics(),
                baseForces,
                base.strategic().records(),
                baseEco,
                openingClocks);
        assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, openingSnap), CATALOGUE)
                        .snapshot())
                .isEqualTo(openingSnap);

        // 2. Post-Jade-contact state: relation=4, communicator pending ideaHours, contact clocks armed, spy ship.
        var contactInventions = base.inventions().stream()
                .map(entry -> entry.id().equals(new InventionId("communicator"))
                        ? new InventionEntry(entry.id(), ResearchKnowledge.UNKNOWN, 36)
                        : entry)
                .toList();
        var contactedPolitics = seed.politics().withRelation(jaanosian, FactionRelation.NEUTRAL);
        var contactDeployments = RetainedEconomyState.exportDeployments(
                base.strategic().records().deployments(),
                RetainedEconomyState.toBodyDroids(base.strategic().records().deployments()),
                RetainedEconomyState.toBodySatellites(base.strategic().records().deployments()),
                Map.of(jade, 1));
        var contactRecords = new OpeningRecords(
                base.strategic().records().colonies(),
                contactDeployments,
                base.strategic().records().retainedConstructionPower(),
                base.strategic().records().candidateMemory(),
                base.strategic().records().researchWork(),
                base.strategic().records().queue(),
                base.strategic().records().pieceWork(),
                base.strategic().records().items(),
                base.strategic().records().localAvailability());
        var contactEco = baseEco.toBuilder()
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(baseEco.personnel())
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(jade)
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(List.of(
                        new MessageLogEntry(
                                2927,
                                9,
                                10,
                                14,
                                "FIRST_CONTACT",
                                "amnesty.p7",
                                "jaanosian",
                                LocalisedText.of(
                                        TextKey.NOTICE_FIRST_CONTACT_EXPLORE,
                                        Map.of(
                                                "system",
                                                "Amnesty",
                                                "faction",
                                                LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN))),
                                0),
                        MessageLogEntry.storyMessageLine(new GameDate(2927, 9, 10, 14), "amnesty.p7", "jaanosian", 5)))
                .activeFleetListMode(baseEco.activeFleetListMode())
                .selectedMobileFleetId(baseEco.selectedMobileFleetId())
                .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                .storyClocks(StoryClockState.empty())
                .build();
        var contactClocks = StoryClockState.builder()
                .jaanosianMeeting1Timer(25)
                .jaanosianMeeting2Timer(60)
                .jaanosianSosTimer(2123)
                .build();
        CampaignSnapshot contactSnap = withStoryState(
                base, 1, contactInventions, contactedPolitics, baseForces, contactRecords, contactEco, contactClocks);
        CampaignSnapshot decodedContact = NativeSaveCodec.decode(
                        NativeSaveCodec.encode(SaveKind.MANUAL, contactSnap), CATALOGUE)
                .snapshot();
        assertThat(decodedContact).isEqualTo(contactSnap);
        assertThat(decodedContact.strategic().politics().relationOf(jaanosian)).isEqualTo(FactionRelation.NEUTRAL);
        assertThat(decodedContact.strategic().economy().storyClocks()).isEqualTo(contactClocks);

        // 3. Post-SOS-expiry state: sosDone=true, fallTimer>0, Morgrul Force 1 retargeted to Jade.
        Forces retargetedForces = baseForces.retargetForeignForce(morgrul, 1, jade, 58);
        var sosClocks = StoryClockState.builder()
                .jaanosianSosDone(true)
                .jaanosianFallTimer(218)
                .build();
        CampaignSnapshot sosSnap = withStoryState(
                base,
                1,
                base.inventions(),
                seed.politics(),
                retargetedForces,
                base.strategic().records(),
                baseEco,
                sosClocks);
        assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, sosSnap), CATALOGUE)
                        .snapshot())
                .isEqualTo(sosSnap);

        // 4. Post-Fall state: Jaanosians eliminated, Morgrul claims Jade with colony + garrison, storyGrade=2.
        List<BodyRef> heldByJaanosians = seed.politics().bodiesOwnedBy(jaanosian);
        Forces postFallForces = baseForces;
        for (BodyRef held : heldByJaanosians) {
            postFallForces = postFallForces.withoutGarrison(held);
        }
        postFallForces = postFallForces
                .clearForeignForces(jaanosian)
                .replaceGarrison(
                        jade,
                        new Forces.UnitCounts(Map.of(
                                UnitClass.HUNTER, 25,
                                UnitClass.STARFIGHTER, 12,
                                UnitClass.DESTROYER, 4,
                                UnitClass.CRUISER, 0,
                                UnitClass.TROOPER, 30,
                                UnitClass.BATTLE_TANK, 15,
                                UnitClass.AIRCRAFT, 10,
                                UnitClass.MISSILE_LAUNCHER, 8)));
        Politics postFallPolitics =
                seed.politics().eliminateFaction(jaanosian).claimBodyForFaction(jade, morgrul, false);
        var postFallColonies = base.strategic().records().colonies().stream()
                .map(col -> col.body().equals("amnesty.p7")
                        ? new Colony("amnesty.p7", true, 3450, 20, 3, "403e000000000000", col.hazard(), 0)
                        : (heldByJaanosians.contains(BodyRef.parseTaggedKey(col.body()))
                                ? new Colony(col.body(), false, 0, 0, 0, "0000000000000000", col.hazard(), 0)
                                : col))
                .toList();
        var postFallDeployments = base.strategic().records().deployments().stream()
                .map(d -> heldByJaanosians.contains(BodyRef.parseTaggedKey(d.body()))
                        ? new Deployment(d.body(), 0, d.solar(), SatelliteState.NONE, 0)
                        : d)
                .toList();
        var postFallRecords = new OpeningRecords(
                postFallColonies,
                postFallDeployments,
                base.strategic().records().retainedConstructionPower(),
                base.strategic().records().candidateMemory(),
                base.strategic().records().researchWork(),
                base.strategic().records().queue(),
                base.strategic().records().pieceWork(),
                base.strategic().records().items(),
                base.strategic().records().localAvailability());
        var fallClocks = StoryClockState.builder()
                .jaanosianSosDone(true)
                .jaanosianFallDone(true)
                .morgrulAttack1Timer(620)
                .morgrulAttack2Timer(1888)
                .deviceRevealTimer(315)
                .build();
        CampaignSnapshot fallSnap = withStoryState(
                base, 2, base.inventions(), postFallPolitics, postFallForces, postFallRecords, baseEco, fallClocks);
        CampaignSnapshot decodedFall = NativeSaveCodec.decode(
                        NativeSaveCodec.encode(SaveKind.MANUAL, fallSnap), CATALOGUE)
                .snapshot();
        assertThat(decodedFall).isEqualTo(fallSnap);
        assertThat(decodedFall.storyGrade()).isEqualTo(2);
        assertThat(decodedFall.strategic().politics().faction(jaanosian)).hasValueSatisfying(f -> {
            assertThat(f.alive()).isFalse();
            assertThat(f.relation()).isEqualTo(FactionRelation.ELIMINATED);
            assertThat(f.currentHome()).isEmpty();
        });
        assertThat(decodedFall.strategic().politics().ownerOf(jade)).contains(new Politics.Foreign(morgrul));
    }

    @Test
    @DisplayName(
            "NativeSaveCodec strictly rejects saves missing any closed story clock field, with null/out-of-range/extra story values, or with invalid faction relations")
    void rejectsMissingInvalidOrLegacyStoryClockFieldsAndInvalidRelations() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        var populatedClocks = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting1Timer(11)
                .jaanosianMeeting2Timer(22)
                .jaanosianSosDone(true)
                .jaanosianSosTimer(33)
                .jaanosianFallTimer(44)
                .morgrulAttack1Done(true)
                .morgrulAttack1Timer(55)
                .morgrulAttack2Timer(66)
                .deviceRevealed(true)
                .deviceRevealTimer(77)
                .build();
        CampaignSnapshot snap = withStoryState(
                base,
                1,
                base.inventions(),
                base.strategic().politics(),
                base.strategic().forces(),
                base.strategic().records(),
                base.strategic().economy(),
                populatedClocks);
        byte[] cleanBytes = NativeSaveCodec.encode(SaveKind.MANUAL, snap);

        List<Mutation> mutations = new ArrayList<>();
        for (String boolPair : List.of(
                "\"jaanosianMeeting1Done\":true,",
                "\"jaanosianMeeting2Done\":false,",
                "\"jaanosianSosDone\":true,",
                "\"jaanosianFallDone\":false,",
                "\"morgrulAttack1Done\":true,",
                "\"morgrulAttack2Done\":false,",
                "\"deviceRevealed\":true,")) {
            mutations.add(new Mutation(boolPair, ""));
            int colon = boolPair.indexOf(':');
            String nullPair = boolPair.substring(0, colon + 1) + "null,";
            mutations.add(new Mutation(boolPair, nullPair));
        }
        for (String timerPair : List.of(
                "\"jaanosianMeeting1Timer\":11,",
                "\"jaanosianMeeting2Timer\":22,",
                "\"jaanosianSosTimer\":33,",
                "\"jaanosianFallTimer\":44,",
                "\"morgrulAttack1Timer\":55,",
                "\"morgrulAttack2Timer\":66,",
                "\"deviceRevealTimer\":77,")) {
            String keyWithColon = timerPair.substring(0, timerPair.indexOf(':') + 1);
            mutations.add(new Mutation(timerPair, ""));
            mutations.add(new Mutation(timerPair, keyWithColon + "null,"));
            mutations.add(new Mutation(timerPair, keyWithColon + "-1,"));
            mutations.add(new Mutation(timerPair, keyWithColon + "32768,"));
        }
        mutations.add(new Mutation("\"grade\":1,", "\"extraStory\":false,\"grade\":1,"));
        mutations.add(new Mutation(
                "\"id\":\"jaanosian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\",",
                "\"id\":\"jaanosian\",\"intelligenceReportLevel\":\"none\",\"relation\":7,"));
        mutations.add(new Mutation(
                "\"id\":\"jaanosian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\",",
                "\"id\":\"jaanosian\",\"intelligenceReportLevel\":\"none\",\"relation\":-2,"));

        for (Mutation m : mutations) {
            byte[] mutated = rechecksum(cleanBytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(mutated, CATALOGUE))
                    .as("Expected strict rejection for mutation %s -> %s", m.from(), m.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    private static CampaignSnapshot withStoryState(
            CampaignSnapshot base,
            int storyGrade,
            List<InventionEntry> inventions,
            Politics politics,
            Forces forces,
            OpeningRecords records,
            RetainedEconomyState baseEco,
            StoryClockState storyClocks) {
        var eco = baseEco.toBuilder()
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(baseEco.personnel())
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(baseEco.selectedBody())
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(baseEco.messages())
                .activeFleetListMode(baseEco.activeFleetListMode())
                .selectedMobileFleetId(baseEco.selectedMobileFleetId())
                .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                .storyClocks(storyClocks)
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
                base.activeScreen(),
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                storyGrade,
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                inventions,
                base.noticeAllocatorLastSequence(),
                new StrategicState(politics, forces, records, eco));
    }

    private static CampaignSnapshot sampleSnapshotWithFleets() {
        CampaignSnapshot base = sampleSnapshot(
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true), ContinuationKind.AWAITING_INPUT, 1);
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        Forces baseForces = seed.forces()
                .instantiate(seed.politics().factions().stream()
                        .map(Politics.Faction::id)
                        .toList());
        var unitCounts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        var weaponsMap = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        for (UnitClass unitClass : UnitClass.values()) {
            unitCounts.put(unitClass, unitClass == UnitClass.HUNTER ? 5 : 0);
            weaponsMap.put(unitClass, unitClass == UnitClass.HUNTER ? List.of(2, 1, 0, 3) : List.of(0, 0, 0, 0));
        }
        var updatedLocal = Forces.LocalForce.builder(
                        BodyRef.parseTaggedKey("amnesty.p5"), new Forces.UnitCounts(unitCounts), 60)
                .name("Home Defence 1")
                .weapons(new Forces.UnitWeapons(weaponsMap))
                .build();
        var dockedCarrier =
                PlayerFleet.newEmptyDocked("Carrier Wing", FleetKind.CARRIER, BodyRef.parseTaggedKey("amnesty.p5"));
        FleetComposition transitComp = FleetComposition.empty()
                .withSlot(0, 0, new FleetUnitSlot(4, 2, 1, 0, 0))
                .withSlot(1, 2, new FleetUnitSlot(3, 1, 0, 2, 0));
        var transitCargo = new FleetCargo(
                new OreAmounts(10, 20, 30, 40, 50, 60), List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13));
        var inTransitArmy = new PlayerFleet(
                "First Strike",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                BodyRef.parseTaggedKey("amnesty.p5.m1"),
                0,
                0,
                42,
                transitComp,
                transitCargo);
        var updatedForces = Forces.builder()
                .localForces(
                        List.of(new Entry<>(baseForces.localForces().getFirst().id(), updatedLocal)))
                .garrisons(baseForces.garrisons())
                .foreignForces(baseForces.foreignForces())
                .playerFleets(List.of(
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), dockedCarrier),
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 3L), inTransitArmy)))
                .localAllocator(baseForces.localAllocator())
                .foreignAllocators(baseForces.foreignAllocators())
                .playerFleetAllocator(3L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, false, true))
                .build();
        var baseEco = base.strategic().economy();
        var economy = baseEco.toBuilder()
                .storyClocks(StoryClockState.empty())
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(baseEco.personnel())
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(baseEco.selectedBody())
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(baseEco.messages())
                .activeFleetListMode(FleetListMode.LOCAL)
                .selectedMobileFleetId("3")
                .selectedPlanetForceId(baseForces.localForces().getFirst().id().sequenceDecimal())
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
                "GROUP_COMPOSITION",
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
                        base.strategic().politics(),
                        updatedForces,
                        base.strategic().records(),
                        economy));
    }

    @Test
    @DisplayName(
            "NativeSaveCodec encodes unplaced facilities as placement:null and strictly rejects omitted, flat, or invalid placements")
    void roundTripsAndValidatesFacilityPlacements() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        BodyRef apollo = BodyRef.parseTaggedKey("amnesty.p1");
        var unplaced = new FacilityEntry(
                2L,
                new FacilityInstallation(
                        new FacilityTypeId("miner-station"),
                        new FacilityInstallation.Site(
                                apollo, SurfaceTerrain.UNPLACED_COORD, SurfaceTerrain.UNPLACED_COORD),
                        new FacilityInstallation.Work(0, 10),
                        new FacilityInstallation.Operation(false, 0, 0, 0)));
        var withUnplaced = new CampaignSnapshot(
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
                base.activeScreen(),
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                List.of(base.facilities().getFirst(), unplaced),
                2L,
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                base.strategic());

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, withUnplaced);
        String json = new String(encoded, StandardCharsets.UTF_8);
        assertThat(json).contains("\"placement\":null");
        assertThat(json).contains("\"placement\":{\"column\":1,\"row\":1}");
        assertThat(NativeSaveCodec.decode(encoded, CATALOGUE).snapshot()).isEqualTo(withUnplaced);

        for (var mutation : List.of(
                new Mutation("\"placement\":null,", ""),
                new Mutation("\"placement\":{\"column\":1,\"row\":1},", "\"column\":1,\"row\":1,"),
                new Mutation("\"placement\":{\"column\":1,\"row\":1}", "\"placement\":{\"column\":null,\"row\":1}"),
                new Mutation("\"placement\":{\"column\":1,\"row\":1}", "\"placement\":{\"column\":0,\"row\":1}"),
                new Mutation("\"placement\":{\"column\":1,\"row\":1}", "\"placement\":{\"column\":1,\"row\":0}"),
                new Mutation("\"placement\":{\"column\":1,\"row\":1}", "\"placement\":{\"column\":255,\"row\":255}"),
                new Mutation("\"placement\":{\"column\":1,\"row\":1}", "\"placement\":{\"column\":-1,\"row\":1}"),
                new Mutation("\"type\":\"miner-station\"", "\"type\":\"university\""))) {
            byte[] invalid = rechecksum(encoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Placement mutation %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips signed mobile cargo ores, local force item counts, and scientistLoanTimer while rejecting schema errors")
    void roundTripsSignedCargoOresLocalItemsAndScientistLoanTimer() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        BodyRef home = RetainedEconomyState.HOME_BODY;
        var baseForces = base.strategic().forces();
        var carrier = new PlayerFleet(
                "Hauler 1",
                FleetKind.CARRIER,
                FleetStatus.DOCKED,
                home,
                0,
                0,
                0,
                FleetComposition.empty(),
                new FleetCargo(
                        new OreStock(-500, 0, 12_345, -1, 0, Integer.MIN_VALUE),
                        List.of(3, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 5)));
        BodyRef apollo = BodyRef.parseTaggedKey("amnesty.p1");
        var baseLocal = baseForces.localForces().getFirst();
        var updatedLocal = new Forces.LocalForce(
                baseLocal.value().body(),
                baseLocal.value().name(),
                baseLocal.value().units(),
                baseLocal.value().weapons(),
                12,
                List.of(1, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 4));
        var remoteLocal = new Forces.LocalForce(
                apollo,
                "Planet forces",
                Forces.UnitCounts.zero(),
                Forces.UnitWeapons.zero(),
                5,
                List.of(0, 0, 0, 9, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        var updatedPolitics = base.strategic().politics().claimBodyForPlayer(apollo, false);
        var updatedForces = Forces.builder()
                .localForces(List.of(
                        new Entry<>(baseLocal.id(), updatedLocal),
                        new Entry<>(EntityId.of(EntityKind.LOCAL_FORCE, 2L), remoteLocal)))
                .garrisons(baseForces.garrisons())
                .foreignForces(baseForces.foreignForces())
                .playerFleets(List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), carrier)))
                .localAllocator(2L)
                .foreignAllocators(baseForces.foreignAllocators())
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .build();
        var baseEco = base.strategic().economy();
        var loanedPersonnel = new PersonnelSnapshot(
                baseEco.personnel().appointments(),
                baseEco.personnel().currentExperience(),
                baseEco.personnel().currentSkills(),
                baseEco.personnel().courses(),
                baseEco.personnel().activeQuote(),
                89);
        var updatedEco = baseEco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(loanedPersonnel)
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(baseEco.selectedBody())
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(baseEco.messages())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("1")
                .selectedPlanetForceId("")
                .storyClocks(baseEco.storyClocks())
                .interaction(baseEco.interaction())
                .selectedStarMapSystemId("phoenix")
                .build();
        var snap = new CampaignSnapshot(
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
                base.activeScreen(),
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
                        updatedPolitics, updatedForces, base.strategic().records(), updatedEco));

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
        assertThat(NativeSaveCodec.decode(encoded, CATALOGUE).snapshot()).isEqualTo(snap);

        for (var mutation : List.of(
                new Mutation("\"items\":[1,2,0,0,0,0,0,0,0,0,0,0,4]", "\"items\":[1,2,0]"),
                new Mutation("\"items\":[1,2,0,0,0,0,0,0,0,0,0,0,4]", "\"items\":[-1,2,0,0,0,0,0,0,0,0,0,0,4]"),
                new Mutation("\"scientistLoanTimer\":89", "\"scientistLoanTimer\":32768"),
                new Mutation(",\"scientistLoanTimer\":89", ""),
                new Mutation("\"selectedStarMapSystemId\":\"phoenix\"", "\"selectedStarMapSystemId\":\"unknown-sys\""),
                new Mutation("\"selectedStarMapSystemId\":\"phoenix\"", "\"selectedStarMapSystemId\":\"\""))) {
            byte[] invalid = rechecksum(encoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Schema mutation %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName("NativeSaveCodec round-trips closed settled interactions and rejects mismatched or invalid variants")
    void roundTripsAndRejectsSettledInteractions() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        var baseEco = base.strategic().economy();
        var pendingOffer = new PendingLocalOffer(LocalActor.PIRATE, 4, List.of(4), true, 4, 5, 5, 0, 100_000L, 2, 6);

        record Case(
                String screen, Context context, SettledInteraction interaction, Optional<PendingLocalOffer> offer) {}
        var cases = List.of(
                new Case(
                        "ALIEN_TALK",
                        Context.DISK,
                        new SettledInteraction.AlienTalk(2, 4, false, 0, 0, 0),
                        Optional.empty()),
                new Case(
                        "ALIEN_TALK",
                        Context.DISK,
                        new SettledInteraction.AlienTalk(3, 4, true, 6, 6, 0),
                        Optional.empty()),
                new Case(
                        "ALIEN_TALK",
                        Context.DISK,
                        new SettledInteraction.AlienTalk(4, 2, false, 0, 0, 0),
                        Optional.empty()),
                new Case(
                        "ALIEN_TALK",
                        Context.DISK,
                        new SettledInteraction.AlienTalk(4, 4, true, 5, 6, 0),
                        Optional.empty()),
                new Case(
                        "PERSONNEL",
                        Context.DISK,
                        new SettledInteraction.Advisor(StaffRole.DEVELOPER, 2, false, 0),
                        Optional.empty()),
                new Case(
                        "PERSONNEL",
                        Context.DISK,
                        new SettledInteraction.Advisor(StaffRole.BUILDER, 1, true, 3),
                        Optional.empty()),
                new Case(
                        "SPACE_LOCAL",
                        Context.DISK,
                        new SettledInteraction.SpaceLocal(false),
                        Optional.of(new PendingLocalOffer(
                                LocalActor.PIRATE, 4, List.of(4), false, 0, 0, 0, 0, 100_000L, 0, 6))),
                new Case(
                        "SPACE_LOCAL",
                        Context.DISK,
                        new SettledInteraction.SpaceLocal(true),
                        Optional.of(pendingOffer)));

        var advisorPersonnel = new PersonnelSnapshot(
                Map.of(
                        StaffRole.BUILDER, "arwen-nielson",
                        StaffRole.DEVELOPER, "thomas-dempsey"),
                baseEco.personnel().currentExperience(),
                baseEco.personnel().currentSkills(),
                List.of(),
                Optional.of(new CourseQuote(StaffRole.DEVELOPER, 1, 14_000L)),
                0);
        var spaceLocalPirateFlags =
                Set.of(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID, SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED);
        var spaceLocalEmptyFlags = Set.<SpaceLocalFlag>of();
        var spaceLocalWindows = PirateDealCatalogue.all().stream()
                .map(d -> d.activateAt(base.date()))
                .toList();
        for (Case testCase : cases) {
            SettledInteraction.AlienTalk alienTalk =
                    testCase.interaction() instanceof SettledInteraction.AlienTalk t ? t : null;
            StoryClockState caseClocks = alienTalk == null
                    ? baseEco.storyClocks()
                    : switch (alienTalk.talkId()) {
                        case 3 ->
                            baseEco.storyClocks().toBuilder()
                                    .jaanosianMeeting1Done(true)
                                    .jaanosianMeeting2Done(true)
                                    .build();
                        case 4 ->
                            baseEco.storyClocks().toBuilder()
                                    .jaanosianSosDone(true)
                                    .jaanosianFallDone(false)
                                    .build();
                        default -> baseEco.storyClocks();
                    };
            Politics casePolitics = alienTalk != null
                    ? base.strategic().politics().withRelation(new FactionId("jaanosian"), FactionRelation.NEUTRAL)
                    : base.strategic().politics();
            Forces caseForces = alienTalk != null && alienTalk.talkId() == 4 && alienTalk.locked()
                    ? base.strategic().forces().unlockGroupAccess(true, List.of(0))
                    : base.strategic().forces();
            List<InventionEntry> caseInventions = alienTalk == null
                    ? base.inventions()
                    : base.inventions().stream()
                            .map(inv -> {
                                String id = inv.id().value();
                                if ("communicator".equals(id)) {
                                    return new InventionEntry(inv.id(), ResearchKnowledge.DONE, inv.ideaHours());
                                }
                                if (alienTalk.talkId() == 3
                                        && alienTalk.locked()
                                        && alienTalk.selectedQuestion() == 6
                                        && "hyperspace-drive".equals(id)) {
                                    return new InventionEntry(inv.id(), ResearchKnowledge.DONE, inv.ideaHours());
                                }
                                if (alienTalk.talkId() == 4
                                        && alienTalk.locked()
                                        && ("hunter".equals(id) || "laser-cannon".equals(id))) {
                                    return new InventionEntry(inv.id(), ResearchKnowledge.DONE, inv.ideaHours());
                                }
                                return inv;
                            })
                            .toList();
            var eco = baseEco.toBuilder()
                    .starterTasks(List.of())
                    .treasuryCarry(baseEco.treasuryCarry())
                    .remoteOres(baseEco.remoteOres())
                    .storageAlertState(baseEco.storageAlertState())
                    .colonyDetails(baseEco.colonyDetails())
                    .personnel(
                            testCase.interaction() instanceof SettledInteraction.Advisor || alienTalk != null
                                    ? advisorPersonnel
                                    : baseEco.personnel())
                    .spaceLocal(new SpaceLocalSnapshot(
                            List.of(),
                            testCase.offer().isPresent() ? spaceLocalPirateFlags : spaceLocalEmptyFlags,
                            testCase.offer(),
                            testCase.offer().isPresent() ? spaceLocalWindows : List.of()))
                    .selectedBody(baseEco.selectedBody())
                    .activeResearchId(baseEco.activeResearchId())
                    .satelliteTheftDone(baseEco.satelliteTheftDone())
                    .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                    .reconDetails(baseEco.reconDetails())
                    .messages(baseEco.messages())
                    .activeFleetListMode(baseEco.activeFleetListMode())
                    .selectedMobileFleetId(baseEco.selectedMobileFleetId())
                    .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                    .storyClocks(caseClocks)
                    .interaction(testCase.interaction())
                    .selectedStarMapSystemId(baseEco.selectedStarMapSystemId())
                    .build();
            var snap = new CampaignSnapshot(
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
                    testCase.context(),
                    testCase.screen(),
                    base.credits(),
                    base.homeOres(),
                    base.productionRate(),
                    base.storyGrade(),
                    base.sampledDeadline(),
                    base.elapsedHours(),
                    base.universe(),
                    base.facilities(),
                    base.facilityAllocatorLastSequence(),
                    caseInventions,
                    base.noticeAllocatorLastSequence(),
                    new StrategicState(
                            casePolitics,
                            caseForces,
                            testCase.offer().isPresent()
                                    ? withLocalAvailability(base.strategic().records(), Map.of(LocalActor.PIRATE, 2))
                                    : base.strategic().records(),
                            eco));
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
            assertThat(NativeSaveCodec.decode(encoded, CATALOGUE).snapshot()).isEqualTo(snap);
            if ("SPACE_LOCAL".equals(testCase.screen())) {
                byte[] wrongPhase = rechecksum(
                        encoded,
                        new Mutation(
                                "\"interaction\":{\"kind\":\"space-local\",\"phase\":\""
                                        + (testCase.offer().get().replied() ? "locked-reply" : "choice-ready")
                                        + "\"}",
                                "\"interaction\":{\"kind\":\"space-local\",\"phase\":\""
                                        + (testCase.offer().get().replied() ? "choice-ready" : "locked-reply")
                                        + "\"}"));
                assertThatThrownBy(() -> NativeSaveCodec.decode(wrongPhase, CATALOGUE))
                        .isInstanceOf(StrictJsonException.class);
                byte[] clearedInteraction = rechecksum(
                        encoded,
                        new Mutation(
                                "\"interaction\":{\"kind\":\"space-local\",\"phase\":\""
                                        + (testCase.offer().get().replied() ? "locked-reply" : "choice-ready")
                                        + "\"}",
                                "\"interaction\":{\"kind\":\"none\"}"));
                assertThatThrownBy(() -> NativeSaveCodec.decode(clearedInteraction, CATALOGUE))
                        .isInstanceOf(StrictJsonException.class);
                byte[] wrongRunningClock =
                        rechecksum(encoded, new Mutation("\"clock\":\"disk\"", "\"clock\":\"running\""));
                assertThatThrownBy(() -> NativeSaveCodec.decode(wrongRunningClock, CATALOGUE))
                        .isInstanceOf(StrictJsonException.class);
            }
            if ("PERSONNEL".equals(testCase.screen())) {
                byte[] wrongRunningClock =
                        rechecksum(encoded, new Mutation("\"clock\":\"disk\"", "\"clock\":\"running\""));
                assertThatThrownBy(() -> NativeSaveCodec.decode(wrongRunningClock, CATALOGUE))
                        .isInstanceOf(StrictJsonException.class);
            }
        }

        // Reject DISK context on bare PERSONNEL (Commanders) and bare SPACE_LOCAL (Bar) at both builder and wire level.
        assertThatThrownBy(() -> base.toBuilder()
                        .activeScreen("PERSONNEL")
                        .admittedContext(Context.DISK)
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Saved clock context does not match the screen");
        assertThatThrownBy(() -> base.toBuilder()
                        .activeScreen("SPACE_LOCAL")
                        .admittedContext(Context.DISK)
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Saved clock context does not match the screen");
        for (String bareScreen : List.of("PERSONNEL", "SPACE_LOCAL")) {
            CampaignSnapshot bareSnap = base.toBuilder()
                    .activeScreen(bareScreen)
                    .admittedContext(Context.RUNNING)
                    .build();
            byte[] bareBytes = NativeSaveCodec.encode(SaveKind.MANUAL, bareSnap);
            byte[] wrongDiskClock = rechecksum(bareBytes, new Mutation("\"clock\":\"running\"", "\"clock\":\"disk\""));
            assertThatThrownBy(() -> NativeSaveCodec.decode(wrongDiskClock, CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        // Reject forged interactions, mismatched phases/screens, variant null pollution, orphaned offers,
        // satelliteTheftTimer bounds, undiscovered star map system selection, and invalid Advisor/quote states.
        byte[] cleanBytes = NativeSaveCodec.encode(SaveKind.MANUAL, base);
        for (var mutation : List.of(
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}",
                        "\"interaction\":{\"kind\":\"space-local\",\"phase\":\"choice-ready\"}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}",
                        "\"interaction\":{\"kind\":\"advisor\",\"menuNumber\":2,\"phase\":\"choice-ready\",\"role\":\"developer\"}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":1,\"phase\":\"choice-ready\",\"talkId\":2}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":5,\"phase\":\"choice-ready\",\"talkId\":4}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":1,\"phase\":\"locked-reply\",\"replyLine\":3,\"nextMenuNumber\":2,\"selectedQuestion\":1,\"talkId\":4}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":1,\"phase\":\"choice-ready\",\"talkId\":99}"),
                new Mutation("\"interaction\":{\"kind\":\"none\"}", "\"interaction\":{\"kind\":\"unknown\"}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}", "\"interaction\":{\"kind\":\"none\",\"talkId\":null}"),
                new Mutation(
                        "\"lastDiscoveryDate\":{\"kind\":\"none\"}",
                        "\"lastDiscoveryDate\":{\"kind\":\"none\",\"year\":null}"),
                new Mutation(
                        "\"activeQuote\":{\"kind\":\"none\"}", "\"activeQuote\":{\"kind\":\"none\",\"price\":null}"),
                new Mutation(
                        "\"pendingOffer\":{\"kind\":\"none\"}", "\"pendingOffer\":{\"kind\":\"none\",\"actor\":null}"),
                new Mutation("\"owner\":{\"kind\":\"player\"}", "\"owner\":{\"kind\":\"player\",\"faction\":null}"),
                new Mutation("\"satelliteTheftTimer\":0", "\"satelliteTheftTimer\":32768"),
                new Mutation("\"systemKnowledge\":{\"amnesty\":\"explored\"", "\"systemKnowledge\":{\"amnesty\":-1"),
                new Mutation("\"selectedStarMapSystemId\":\"amnesty\"", "\"selectedStarMapSystemId\":\"antares\""),
                new Mutation(
                        "\"pendingOffer\":{\"kind\":\"none\"}",
                        "\"pendingOffer\":{\"kind\":\"offer\",\"actor\":\"pirate\",\"menuIndex\":4,\"questions\":[4],\"replied\":false,\"selectedQuestion\":0,\"replyLine\":0,\"nextMenuIndex\":0,\"quotedTargetFactionOrdinal\":0,\"offerPrice\":100000,\"replyVariant\":0,\"activeDealIndex\":6}"))) {
            byte[] invalid = rechecksum(cleanBytes, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Interaction or validation mutation %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Reject Advisor interaction/quote referencing unhired or away staff (course or loan).
        var awayCourseEco = baseEco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(new PersonnelSnapshot(
                        Map.of(StaffRole.DEVELOPER, "thomas-dempsey"),
                        baseEco.personnel().currentExperience(),
                        baseEco.personnel().currentSkills(),
                        List.of(new CourseSlot(StaffRole.DEVELOPER, 1, 3)),
                        Optional.empty(),
                        0))
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(baseEco.selectedBody())
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(baseEco.messages())
                .activeFleetListMode(baseEco.activeFleetListMode())
                .selectedMobileFleetId(baseEco.selectedMobileFleetId())
                .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                .storyClocks(baseEco.storyClocks())
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId(baseEco.selectedStarMapSystemId())
                .build();
        CampaignSnapshot personnelCourseSnap = new CampaignSnapshot(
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
                Context.RUNNING,
                "COMMAND_ROOM",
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
                        base.strategic().politics(),
                        base.strategic().forces(),
                        base.strategic().records(),
                        awayCourseEco));
        byte[] courseBytes = NativeSaveCodec.encode(SaveKind.MANUAL, personnelCourseSnap);
        for (var advisorMutation : List.of(
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}",
                        "\"interaction\":{\"kind\":\"advisor\",\"menuNumber\":1,\"phase\":\"choice-ready\",\"role\":\"developer\"}"),
                new Mutation(
                        "\"activeQuote\":{\"kind\":\"none\"}",
                        "\"activeQuote\":{\"kind\":\"course-quote\",\"role\":\"fighter\",\"developerCourse\":0,\"price\":10000}"),
                new Mutation(
                        "\"activeQuote\":{\"kind\":\"none\"}",
                        "\"activeQuote\":{\"kind\":\"course-quote\",\"role\":\"developer\",\"developerCourse\":1,\"price\":10000}"))) {
            byte[] invalid = rechecksum(
                    courseBytes,
                    new Mutation("\"screen\":\"command-room\"", "\"screen\":\"personnel\""),
                    advisorMutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Advisor mutation %s", advisorMutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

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

    private record Mutation(String from, String to) {}

    private static CampaignSnapshot sampleSnapshot(
            ImprovementSelections improvements, ContinuationKind continuation, int facilityCount) {
        var system = new SystemId("amnesty");
        var body = BodyRef.planet(system, 5);
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var opening = seed.universe();
        var universe = new UniverseKnowledge(
                opening.names(),
                opening.systems(),
                opening.planets(),
                opening.bodies().stream()
                        .map(entry -> entry.body().equals(body) ? new BodyKnowledge(body, false, 20, true) : entry)
                        .toList());
        var typeId = new FacilityTypeId("command-centre");
        var facilities = new ArrayList<FacilityEntry>(facilityCount);
        for (int i = 1; i <= facilityCount; i++) {
            facilities.add(new FacilityEntry(
                    i,
                    new FacilityInstallation(
                            typeId,
                            new FacilityInstallation.Site(body, 1, 1),
                            new FacilityInstallation.Work(136, 43),
                            new FacilityInstallation.Operation(false, 900, 25, 56))));
        }
        var inventions = new ArrayList<InventionEntry>(CATALOGUE.inventions().size());
        for (var inv : CATALOGUE.inventions()) {
            InventionEntry state = switch (inv.id().value()) {
                case "satellite" -> new InventionEntry(inv.id(), ResearchKnowledge.AVAILABLE, 0);
                case "satellite-carrier" -> new InventionEntry(inv.id(), ResearchKnowledge.UNKNOWN, 14);
                default -> new InventionEntry(inv.id(), ResearchKnowledge.UNKNOWN, -1);
            };
            inventions.add(state);
        }
        return new CampaignSnapshot(
                UUID.randomUUID().toString(),
                5L,
                "hero-1",
                improvements,
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                CATALOGUE.catalogueSetId(),
                CATALOGUE.semanticFingerprint(),
                new GameDate(2927, 8, 13, 23),
                continuation == ContinuationKind.HOUR_READY ? 101 : 0,
                continuation,
                Phase.WAITING,
                Context.RUNNING,
                "COMMAND_ROOM",
                120_000L,
                new OreAmounts(2, 3, 5, 7, 11, 13),
                10,
                1,
                6123,
                0,
                universe,
                facilities,
                facilityCount,
                inventions,
                1L,
                new StrategicState(
                        seed.politics(),
                        seed.forces()
                                .instantiate(seed.politics().factions().stream()
                                        .map(Politics.Faction::id)
                                        .toList()),
                        seed.records(),
                        RetainedEconomyState.empty()));
    }

    @Test
    @DisplayName("Native save admission rejects facility remainingWork outside 0..255")
    void rejectsOutOfRangeFacilityRemainingWork() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        byte[] valid = NativeSaveCodec.encode(SaveKind.MANUAL, base);
        String json = new String(valid, StandardCharsets.UTF_8);

        String over = json.replace("\"remainingWork\":136", "\"remainingWork\":256");
        assertThat(over).isNotEqualTo(json);
        assertThatThrownBy(() -> NativeSaveCodec.decode(over.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        String under = json.replace("\"remainingWork\":136", "\"remainingWork\":-1");
        assertThat(under).isNotEqualTo(json);
        assertThatThrownBy(() -> NativeSaveCodec.decode(under.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips pending, due-deferred, and active starter setups and rejects conflicting founding/task invariants")
    void roundTripsAndValidatesPendingColoniesAndStarterTasks() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        BodyRef pendingBody = BodyRef.parseTaggedKey("amnesty.p2");
        BodyRef deferredBody = BodyRef.parseTaggedKey("amnesty.p3");
        BodyRef activeBody = BodyRef.parseTaggedKey("amnesty.p5");

        var colonies = new ArrayList<>(base.strategic().records().colonies());
        colonies.add(new Colony(
                pendingBody.toBodyId().value(), false, 0, 0, 0, "0000000000000000", ColonyHazardState.NONE, 24));
        colonies.add(new Colony(
                deferredBody.toBodyId().value(), false, 0, 0, 0, "0000000000000000", ColonyHazardState.NONE, 0));
        var updatedRecords = new OpeningRecords(
                colonies,
                base.strategic().records().deployments(),
                base.strategic().records().retainedConstructionPower(),
                base.strategic().records().candidateMemory(),
                base.strategic().records().researchWork(),
                base.strategic().records().queue(),
                base.strategic().records().pieceWork(),
                base.strategic().records().items(),
                base.strategic().records().localAvailability());

        RetainedEconomyState baseEco = base.strategic().economy();
        var colonyDetails = new ArrayList<>(baseEco.colonyDetails());
        colonyDetails.add(new ColonyDetail(pendingBody, 0, 0, 0, false, 0, 0, List.of(), true));
        colonyDetails.add(new ColonyDetail(deferredBody, 0, 0, 0, false, 0, 0, List.of(), true));

        var starterTasks = List.of(
                ColonySetupTask.inactive(pendingBody, List.of(false, true, false, true, false, false)),
                ColonySetupTask.inactive(deferredBody, List.of(false, false, true, false, false, false)),
                new ColonySetupTask(activeBody, true, List.of(52, 0, 61, 0, 0, 68)));

        var expandedEco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                baseEco.remoteOres(),
                baseEco.storageAlertState(),
                colonyDetails,
                baseEco.personnel(),
                baseEco.spaceLocal(),
                baseEco.lastDiscoveryDate(),
                baseEco.selectedBody(),
                baseEco.activeResearchId(),
                baseEco.satelliteTheftDone(),
                baseEco.satelliteTheftTimer(),
                baseEco.reconDetails(),
                baseEco.messages(),
                baseEco.activeFleetListMode(),
                baseEco.selectedMobileFleetId(),
                baseEco.selectedPlanetForceId(),
                baseEco.storyClocks(),
                baseEco.interaction(),
                baseEco.selectedStarMapSystemId(),
                starterTasks);

        var snap = new CampaignSnapshot(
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
                base.activeScreen(),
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
                        base.strategic().politics(), base.strategic().forces(), updatedRecords, expandedEco));

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(encoded, CATALOGUE);
        assertThat(decoded.snapshot()).isEqualTo(snap);
        assertThat(NativeSaveCodec.encode(SaveKind.MANUAL, decoded.snapshot())).isEqualTo(encoded);

        for (var mutation : List.of(
                new Mutation(
                        "\"body\":\"amnesty.p2\",\"development\":0,\"developmentGainedInWindow\":false,\"developmentHourInWindow\":0,\"diseaseEligibleHours\":0,\"episodes\":[],\"founded\":false,\"foundingDays\":24,\"foundingPending\":true",
                        "\"body\":\"amnesty.p2\",\"development\":0,\"developmentGainedInWindow\":false,\"developmentHourInWindow\":0,\"diseaseEligibleHours\":0,\"episodes\":[],\"founded\":false,\"foundingDays\":24,\"foundingPending\":false"),
                new Mutation(
                        "\"body\":\"amnesty.p5\",\"development\":40,\"developmentGainedInWindow\":false,\"developmentHourInWindow\":0,\"diseaseEligibleHours\":0,\"episodes\":[],\"founded\":true,\"foundingDays\":0,\"foundingPending\":false",
                        "\"body\":\"amnesty.p5\",\"development\":40,\"developmentGainedInWindow\":false,\"developmentHourInWindow\":0,\"diseaseEligibleHours\":0,\"episodes\":[],\"founded\":true,\"foundingDays\":0,\"foundingPending\":true"),
                new Mutation(
                        "\"body\":\"amnesty.p3\",\"development\":0,\"developmentGainedInWindow\":false,\"developmentHourInWindow\":0,\"diseaseEligibleHours\":0,\"episodes\":[],\"founded\":false,\"foundingDays\":0,\"foundingPending\":true",
                        "\"body\":\"amnesty.p3\",\"development\":0,\"developmentGainedInWindow\":false,\"developmentHourInWindow\":0,\"diseaseEligibleHours\":0,\"episodes\":[],\"founded\":false,\"foundingDays\":0"),
                new Mutation(
                        "{\"active\":false,\"body\":\"amnesty.p2\",\"timers\":[0,1,0,1,0,0]}",
                        "{\"active\":false,\"body\":\"amnesty.p2\",\"timers\":[0,2,0,1,0,0]}"),
                new Mutation(
                        "{\"active\":false,\"body\":\"amnesty.p2\",\"timers\":[0,1,0,1,0,0]}",
                        "{\"active\":true,\"body\":\"amnesty.p2\",\"timers\":[0,1,0,1,0,0]}"),
                new Mutation(
                        "{\"active\":true,\"body\":\"amnesty.p5\",\"timers\":[52,0,61,0,0,68]}",
                        "{\"active\":true,\"body\":\"amnesty.p5\",\"timers\":[32768,0,61,0,0,68]}"),
                new Mutation(
                        "{\"active\":true,\"body\":\"amnesty.p5\",\"timers\":[52,0,61,0,0,68]}",
                        "{\"active\":false,\"body\":\"amnesty.p5\",\"timers\":[52,0,61,0,0,68]}"),
                new Mutation(
                        "{\"active\":false,\"body\":\"amnesty.p2\",\"timers\":[0,1,0,1,0,0]}",
                        "{\"active\":false,\"body\":\"amnesty.p2\",\"timers\":[0,1,0,1,0,0]},{\"active\":false,\"body\":\"amnesty.p2\",\"timers\":[0,0,0,0,0,0]}"),
                new Mutation("{\"active\":false,\"body\":\"amnesty.p2\",\"timers\":[0,1,0,1,0,0]},", ""))) {
            byte[] invalid = rechecksum(encoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Mutation %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Reject > 10 starterTasks even if each body exists.
        var elevenTasks = new StringBuilder();
        for (int i = 0; i < 11; i++) {
            if (i > 0) {
                elevenTasks.append(',');
            }
            String bodyKey = CATALOGUE.bodies().get(i).location().toBodyId().value();
            elevenTasks.append("{\"active\":true,\"body\":\"").append(bodyKey).append("\",\"timers\":[10,0,0,0,0,0]}");
        }
        byte[] tooManyTasks = rechecksum(
                encoded,
                new Mutation(
                        "\"starterTasks\":[{\"active\":false,\"body\":\"amnesty.p2\",\"timers\":[0,1,0,1,0,0]},{\"active\":false,\"body\":\"amnesty.p3\",\"timers\":[0,0,1,0,0,0]},{\"active\":true,\"body\":\"amnesty.p5\",\"timers\":[52,0,61,0,0,68]}]",
                        "\"starterTasks\":[" + elevenTasks + "]"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(tooManyTasks, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips SystemStar targets, pending launches, expanded story clocks, MAIN_COMPUTER, and Kall Talk 5 while rejecting legacy or invalid schemas")
    void roundTripsAndRejectsInterstellarWarPrepSchemaChanges() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        Forces baseForces = base.strategic().forces();
        var starFleet = new PlayerFleet(
                "Warp Wing",
                FleetKind.ARMY,
                FleetStatus.HYPERSPACE_JUMP,
                new FleetDestination.SystemStar(new SystemId("phoenix")),
                0,
                18,
                14,
                FleetComposition.empty(),
                FleetCargo.empty());
        Forces extendedForces = Forces.builder()
                .localForces(baseForces.localForces())
                .garrisons(baseForces.garrisons())
                .foreignForces(baseForces.foreignForces())
                .playerFleets(List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), starFleet)))
                .localAllocator(baseForces.localAllocator())
                .foreignAllocators(baseForces.foreignAllocators())
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.Scheduled(
                        new FactionId("kall"), 1, 720, ForeignForceMission.HIGH_ASSAULT))
                .build();

        StoryClockState fullClocks = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting1Timer(0)
                .jaanosianMeeting2Done(true)
                .jaanosianMeeting2Timer(0)
                .jaanosianSosDone(true)
                .jaanosianSosTimer(0)
                .jaanosianFallDone(true)
                .jaanosianFallTimer(0)
                .morgrulAttack1Done(true)
                .morgrulAttack1Timer(12)
                .morgrulAttack2Done(true)
                .morgrulAttack2Timer(0)
                .deviceRevealed(true)
                .deviceRevealTimer(0)
                .firstJumpSeen(true)
                .morgrulAttack2Open(true)
                .morgrulAttack3Done(false)
                .morgrulAttack3Timer(345)
                .morgrulAttack3Open(true)
                .morgrulWave3FollowUpDone(true)
                .morgrulWave3FollowUpTimer(0)
                .driftingShipDone(false)
                .driftingShipTimer(220)
                .driftingShipArmed(true)
                .kallFirstClockDone(true)
                .kallFirstClockTimer(0)
                .kallReinforcementSent(true)
                .kallTurnDone(false)
                .kallTurnTimer(640)
                .kallTurnCancelled(false)
                .kallJointAttackDone(false)
                .kallJointAttackTimer(91)
                .firstBattleWon(true)
                .morgrulAttack3Won(true)
                .phelonianTalkDone(false)
                .phelonianTalkTimer(29)
                .mirachRevealTimer(140)
                .morgrulBeaten(true)
                .build();

        RetainedEconomyState baseEco = base.strategic().economy();
        RetainedEconomyState mainComputerEco = baseEco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(baseEco.personnel())
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(baseEco.selectedBody())
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(baseEco.messages())
                .activeFleetListMode(baseEco.activeFleetListMode())
                .selectedMobileFleetId(baseEco.selectedMobileFleetId())
                .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                .storyClocks(fullClocks)
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("phoenix")
                .build();

        CampaignSnapshot mainComputerSnap = new CampaignSnapshot(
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
                Context.RUNNING,
                "MAIN_COMPUTER",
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
                        base.strategic().politics(),
                        extendedForces,
                        base.strategic().records(),
                        mainComputerEco));

        byte[] mainEncoded = NativeSaveCodec.encode(SaveKind.MANUAL, mainComputerSnap);
        CampaignSnapshot decodedMain =
                NativeSaveCodec.decode(mainEncoded, CATALOGUE).snapshot();
        assertThat(decodedMain).isEqualTo(mainComputerSnap);
        assertThat(decodedMain.ruleSetRevision()).isEqualTo(1);
        assertThat(decodedMain
                        .strategic()
                        .forces()
                        .playerFleets()
                        .getFirst()
                        .value()
                        .target())
                .isEqualTo(new FleetDestination.SystemStar(new SystemId("phoenix")));
        assertThat(decodedMain.strategic().forces().pendingLaunch())
                .isEqualTo(new PendingForeignLaunch.Scheduled(
                        new FactionId("kall"), 1, 720, ForeignForceMission.HIGH_ASSAULT));
        assertThat(decodedMain.strategic().economy().storyClocks()).isEqualTo(fullClocks);

        for (var mutation : List.of(
                new Mutation(
                        "\"pendingLaunch\":{\"faction\":\"kall\",\"force\":1,\"kind\":\"scheduled\",\"mission\":\"high-assault\",\"timer\":720},",
                        ""),
                new Mutation(
                        "\"pendingLaunch\":{\"faction\":\"kall\",\"force\":1,\"kind\":\"scheduled\",\"mission\":\"high-assault\",\"timer\":720}",
                        "\"pendingLaunch\":{\"faction\":\"kall\",\"force\":1,\"kind\":\"delayed\",\"mission\":\"high-assault\",\"timer\":720}"),
                new Mutation("\"timer\":720", "\"timer\":0"),
                new Mutation("\"mission\":\"high-assault\"", "\"mission\":\"raid\""),
                new Mutation("\"mission\":\"high-assault\"", "\"mission\":4"),
                new Mutation("\"force\":1", "\"force\":0"),
                new Mutation("\"firstJumpSeen\":true,", ""),
                new Mutation("\"firstBattleWon\":true,", ""),
                new Mutation("\"morgrulAttack3Won\":true,", ""),
                new Mutation("\"phelonianTalkDone\":false,", ""),
                new Mutation("\"phelonianTalkTimer\":29,", ""),
                new Mutation("\"phelonianTalkTimer\":29", "\"phelonianTalkTimer\":40000"),
                new Mutation(",\"mirachRevealTimer\":140", ""),
                new Mutation("\"mirachRevealTimer\":140", "\"mirachRevealTimer\":-1"),
                new Mutation("\"morgrulBeaten\":true,", ""),
                new Mutation("\"kallJointAttackTimer\":91,", ""),
                new Mutation("\"screen\":\"main-computer\"", "\"screen\":\"space-combat\""),
                new Mutation("\"screen\":\"main-computer\"", "\"screen\":\"space-combat-result\""),
                new Mutation("\"screen\":\"main-computer\"", "\"screen\":\"ground-assignment\""),
                new Mutation("\"screen\":\"main-computer\"", "\"screen\":\"ground-combat\""),
                new Mutation("\"screen\":\"main-computer\"", "\"screen\":\"ground-combat-result\""),
                new Mutation("\"screen\":\"main-computer\"", "\"screen\":\"defeat-ending\""))) {
            byte[] invalid = rechecksum(mainEncoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Closed-schema mutation %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Exercise Talk 5, 6, 7 wire tuples with coherent prerequisites and committed effects.
        for (SettledInteraction.AlienTalk talk : List.of(
                new SettledInteraction.AlienTalk(5, 1, false, 0, 0, 0),
                new SettledInteraction.AlienTalk(5, 1, true, 1, 2, 2),
                new SettledInteraction.AlienTalk(5, 4, true, 4, 5, 0),
                new SettledInteraction.AlienTalk(6, 1, false, 0, 0, 0),
                new SettledInteraction.AlienTalk(6, 1, true, 2, 3, 2),
                new SettledInteraction.AlienTalk(6, 2, true, 4, 4, 3),
                new SettledInteraction.AlienTalk(6, 3, true, 5, 2, 0),
                new SettledInteraction.AlienTalk(7, 1, false, 0, 0, 0),
                new SettledInteraction.AlienTalk(7, 3, true, 6, 4, 4),
                new SettledInteraction.AlienTalk(7, 5, true, 9, 6, 0))) {
            StoryClockState talkClocks = switch (talk.talkId()) {
                case 6 ->
                    fullClocks.toBuilder()
                            .driftingShipDone(true)
                            .driftingShipArmed(false)
                            .morgrulBeaten(false)
                            .kallTurnCancelled(talk.locked() || talk.menuNumber() > 1)
                            .kallTurnTimer(0)
                            .build();
                case 7 ->
                    fullClocks.toBuilder()
                            .phelonianTalkDone(true)
                            .phelonianTalkTimer(0)
                            .build();
                default -> fullClocks;
            };
            RetainedEconomyState talkEco = mainComputerEco.toBuilder()
                    .starterTasks(List.of())
                    .treasuryCarry(mainComputerEco.treasuryCarry())
                    .remoteOres(mainComputerEco.remoteOres())
                    .storageAlertState(mainComputerEco.storageAlertState())
                    .colonyDetails(mainComputerEco.colonyDetails())
                    .personnel(mainComputerEco.personnel())
                    .spaceLocal(mainComputerEco.spaceLocal())
                    .selectedBody(mainComputerEco.selectedBody())
                    .activeResearchId(mainComputerEco.activeResearchId())
                    .satelliteTheftDone(mainComputerEco.satelliteTheftDone())
                    .satelliteTheftTimer(mainComputerEco.satelliteTheftTimer())
                    .reconDetails(mainComputerEco.reconDetails())
                    .messages(mainComputerEco.messages())
                    .activeFleetListMode(mainComputerEco.activeFleetListMode())
                    .selectedMobileFleetId(mainComputerEco.selectedMobileFleetId())
                    .selectedPlanetForceId(mainComputerEco.selectedPlanetForceId())
                    .storyClocks(talkClocks)
                    .interaction(talk)
                    .selectedStarMapSystemId(mainComputerEco.selectedStarMapSystemId())
                    .build();
            var talkInventions = mainComputerSnap.inventions().stream()
                    .map(inv -> {
                        String id = inv.id().value();
                        if (talk.talkId() == 5
                                && talk.locked()
                                && talk.selectedQuestion() == 4
                                && "starfighter".equals(id)) {
                            return new InventionEntry(inv.id(), ResearchKnowledge.DONE, inv.ideaHours());
                        }
                        if (talk.talkId() == 6 && "pirate-ship".equals(id)) {
                            return new InventionEntry(inv.id(), ResearchKnowledge.DONE, inv.ideaHours());
                        }
                        if (talk.talkId() == 7
                                && talk.locked()
                                && talk.selectedQuestion() == 9
                                && "battle-tank".equals(id)) {
                            return new InventionEntry(inv.id(), ResearchKnowledge.DONE, inv.ideaHours());
                        }
                        return inv;
                    })
                    .toList();
            Politics talkPolitics = switch (talk.talkId()) {
                case 5 ->
                    mainComputerSnap
                            .strategic()
                            .politics()
                            .withRelation(new FactionId("kall"), FactionRelation.HOSTILE);
                case 6 ->
                    mainComputerSnap
                            .strategic()
                            .politics()
                            .withRelation(new FactionId("morgrul"), FactionRelation.HOSTILE);
                case 7 ->
                    mainComputerSnap
                            .strategic()
                            .politics()
                            .withRelation(new FactionId("phelonian"), FactionRelation.NEUTRAL);
                default -> mainComputerSnap.strategic().politics();
            };
            OpeningRecords baseRecords = mainComputerSnap.strategic().records();
            OpeningRecords talkRecords;
            if (talk.talkId() == 5 && talk.locked() && talk.selectedQuestion() == 4) {
                var items = new LinkedHashMap<>(baseRecords.items());
                items.put("starfighter", 10);
                talkRecords = new OpeningRecords(
                        baseRecords.colonies(),
                        baseRecords.deployments(),
                        baseRecords.retainedConstructionPower(),
                        baseRecords.candidateMemory(),
                        baseRecords.researchWork(),
                        baseRecords.queue(),
                        baseRecords.pieceWork(),
                        items,
                        baseRecords.localAvailability());
            } else {
                talkRecords = baseRecords;
            }
            CampaignSnapshot talkSnap = new CampaignSnapshot(
                    mainComputerSnap.campaignId(),
                    mainComputerSnap.capturedRevision(),
                    mainComputerSnap.heroId(),
                    mainComputerSnap.improvements(),
                    mainComputerSnap.ruleSetId(),
                    mainComputerSnap.ruleSetRevision(),
                    mainComputerSnap.catalogueSetId(),
                    mainComputerSnap.catalogueFingerprint(),
                    mainComputerSnap.date(),
                    mainComputerSnap.opportunityCounter(),
                    mainComputerSnap.continuation(),
                    mainComputerSnap.admittedPhase(),
                    Context.DISK,
                    "ALIEN_TALK",
                    mainComputerSnap.credits(),
                    mainComputerSnap.homeOres(),
                    mainComputerSnap.productionRate(),
                    mainComputerSnap.storyGrade(),
                    mainComputerSnap.sampledDeadline(),
                    mainComputerSnap.elapsedHours(),
                    mainComputerSnap.universe(),
                    mainComputerSnap.facilities(),
                    mainComputerSnap.facilityAllocatorLastSequence(),
                    talkInventions,
                    mainComputerSnap.noticeAllocatorLastSequence(),
                    new StrategicState(talkPolitics, extendedForces, talkRecords, talkEco));
            byte[] encodedTalk = NativeSaveCodec.encode(SaveKind.MANUAL, talkSnap);
            NativeSaveCodec.DecodedSave decodedTalk = NativeSaveCodec.decode(encodedTalk, CATALOGUE);
            assertThat(decodedTalk.snapshot()).isEqualTo(talkSnap);
            assertThat(NativeSaveCodec.encode(decodedTalk.kind(), decodedTalk.snapshot()))
                    .isEqualTo(encodedTalk);
            if (!talk.locked() && talk.talkId() == 5) {
                byte[] badTalkTuple = rechecksum(
                        encodedTalk,
                        new Mutation(
                                "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":1,\"phase\":\"choice-ready\",\"talkId\":5}",
                                "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":1,\"nextMenuNumber\":5,\"phase\":\"locked-reply\",\"replyLine\":6,\"selectedQuestion\":1,\"talkId\":5}"));
                assertThatThrownBy(() -> NativeSaveCodec.decode(badTalkTuple, CATALOGUE))
                        .isInstanceOf(StrictJsonException.class);
            }
            if (talk.talkId() == 5 && talk.menuNumber() == 4) {
                byte[] wrongGiftContinuation = rechecksum(
                        encodedTalk,
                        new Mutation(
                                "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":4,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":5,\"selectedQuestion\":4,\"talkId\":5}",
                                "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":4,\"nextMenuNumber\":2,\"phase\":\"locked-reply\",\"replyLine\":5,\"selectedQuestion\":4,\"talkId\":5}"));
                assertThatThrownBy(() -> NativeSaveCodec.decode(wrongGiftContinuation, CATALOGUE))
                        .isInstanceOf(StrictJsonException.class)
                        .hasMessageContaining("Invalid locked AlienTalk tuple");
            }
            if (talk.talkId() == 6 && talk.menuNumber() == 2) {
                byte[] wrongPrisonerContinuation = rechecksum(
                        encodedTalk,
                        new Mutation(
                                "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":2,\"nextMenuNumber\":3,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":4,\"talkId\":6}",
                                "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":2,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":4,\"talkId\":6}"));
                assertThatThrownBy(() -> NativeSaveCodec.decode(wrongPrisonerContinuation, CATALOGUE))
                        .isInstanceOf(StrictJsonException.class)
                        .hasMessageContaining("Invalid locked AlienTalk tuple");
            }
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec rejects active or travelling non-home player-body defensive ground missions 2/4 while admitting home 2/4 and paired non-home 0/1/3 missions")
    void enforcesNonHomeDefensiveGroundBoundary() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        BodyRef home = BodyRef.parseTaggedKey("amnesty.p5");
        BodyRef jade = BodyRef.parseTaggedKey("amnesty.p7");
        Politics withJadePlayer = base.strategic().politics().claimBodyForPlayer(jade, false);

        record ForceTuple(
                ForeignForceMission mission,
                ForeignForceActivity activity,
                ForeignForceMission nextMission,
                int travel) {}
        for (ForceTuple badTuple : List.of(
                new ForceTuple(
                        ForeignForceMission.ASSAULT, ForeignForceActivity.STATIONED, ForeignForceMission.NONE, 0),
                new ForceTuple(
                        ForeignForceMission.HIGH_ASSAULT, ForeignForceActivity.STATIONED, ForeignForceMission.NONE, 0),
                new ForceTuple(
                        ForeignForceMission.NONE, ForeignForceActivity.STATIONED, ForeignForceMission.ASSAULT, 0),
                new ForceTuple(
                        ForeignForceMission.NONE, ForeignForceActivity.STATIONED, ForeignForceMission.HIGH_ASSAULT, 0),
                new ForceTuple(
                        ForeignForceMission.ASSAULT, ForeignForceActivity.STATIONED, ForeignForceMission.ASSAULT, 5),
                new ForceTuple(
                        ForeignForceMission.NONE,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.HIGH_ASSAULT,
                        5))) {
            Forces invalidForces = withSingleForeignForce(
                    base.strategic().forces(),
                    jade,
                    badTuple.mission(),
                    badTuple.activity(),
                    badTuple.nextMission(),
                    badTuple.travel());
            CampaignSnapshot badSnapshot = withPoliticsAndForces(base, withJadePlayer, invalidForces);
            byte[] encodedBad = NativeSaveCodec.encode(SaveKind.MANUAL, badSnapshot);
            assertThatThrownBy(() -> NativeSaveCodec.decode(encodedBad, CATALOGUE))
                    .as(
                            "Non-home player body mission=%s activity=%s next=%s travel=%d",
                            badTuple.mission(), badTuple.activity(), badTuple.nextMission(), badTuple.travel())
                    .isInstanceOf(StrictJsonException.class)
                    .hasMessageContaining("Unsupported pending defensive ground mission outside New Earth");
        }

        for (ForceTuple allowedNonHome : List.of(
                new ForceTuple(ForeignForceMission.NONE, ForeignForceActivity.STATIONED, ForeignForceMission.NONE, 0),
                new ForceTuple(
                        ForeignForceMission.STATIONED, ForeignForceActivity.STATIONED, ForeignForceMission.NONE, 0),
                new ForceTuple(
                        ForeignForceMission.NONE, ForeignForceActivity.STATIONED, ForeignForceMission.STATIONED, 4),
                new ForceTuple(
                        ForeignForceMission.HIGH_SPACE_ATTACK,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.HIGH_SPACE_ATTACK,
                        2),
                new ForceTuple(
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.DORMANT,
                        ForeignForceMission.HIGH_ASSAULT,
                        0))) {
            Forces okForces = withSingleForeignForce(
                    base.strategic().forces(),
                    jade,
                    allowedNonHome.mission(),
                    allowedNonHome.activity(),
                    allowedNonHome.nextMission(),
                    allowedNonHome.travel());
            CampaignSnapshot okSnap = withPoliticsAndForces(base, withJadePlayer, okForces);
            byte[] encodedOk = NativeSaveCodec.encode(SaveKind.MANUAL, okSnap);
            assertThat(NativeSaveCodec.decode(encodedOk, CATALOGUE).snapshot()).isEqualTo(okSnap);
        }

        Forces homeDefForces = withSingleForeignForce(
                base.strategic().forces(),
                home,
                ForeignForceMission.ASSAULT,
                ForeignForceActivity.STATIONED,
                ForeignForceMission.HIGH_ASSAULT,
                6);
        CampaignSnapshot homeDefSnap = withPoliticsAndForces(base, withJadePlayer, homeDefForces);
        byte[] encodedHomeDef = NativeSaveCodec.encode(SaveKind.MANUAL, homeDefSnap);
        assertThat(NativeSaveCodec.decode(encodedHomeDef, CATALOGUE).snapshot()).isEqualTo(homeDefSnap);
    }

    private static Forces withSingleForeignForce(
            Forces baseForces,
            BodyRef target,
            ForeignForceMission mission,
            ForeignForceActivity activity,
            ForeignForceMission nextMission,
            int travel) {
        var entry = new Entry<>(
                EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                new ForeignForce(Optional.of(target), mission, activity, nextMission, travel, 10, UnitCounts.zero()));
        var allocators = new java.util.LinkedHashMap<>(baseForces.foreignAllocators());
        allocators.merge(new FactionId("morgrul"), 1L, Math::max);
        return Forces.builder()
                .localForces(baseForces.localForces())
                .garrisons(baseForces.garrisons().stream()
                        .filter(g -> !g.body().equals(JADE_BODY) && !g.body().equals(target))
                        .toList())
                .foreignForces(List.of(entry))
                .playerFleets(baseForces.playerFleets())
                .localAllocator(baseForces.localAllocator())
                .foreignAllocators(allocators)
                .playerFleetAllocator(baseForces.playerFleetAllocator())
                .fleetAccess(baseForces.fleetAccess())
                .groupKindPermissions(baseForces.groupKindPermissions())
                .pendingLaunch(baseForces.pendingLaunch())
                .build();
    }

    private static final BodyRef JADE_BODY = BodyRef.parseTaggedKey("amnesty.p7");

    private static CampaignSnapshot withPoliticsAndForces(CampaignSnapshot base, Politics politics, Forces forces) {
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
                base.activeScreen(),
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
                        politics,
                        forces,
                        base.strategic().records(),
                        base.strategic().economy()));
    }

    @Test
    @DisplayName(
            "Disk summaries reuse unchanged slots when file keys are available and follow atomic replacement, corruption, deletion and rolling writes")
    void liveSummaryMetadata() throws Exception {
        var storage = new FileSaveStorage(tempDir);
        var slot = new SaveSlot.ManualSlot(1);
        var snapshot = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        storage.write(slot, SaveKind.MANUAL, snapshot);
        var first = storage.listSummaries(CATALOGUE).getFirst();
        assertThat(first).isInstanceOf(SaveSlotSummary.Occupied.class);
        var path = tempDir.resolve("slot-01.json");
        var second = storage.listSummaries(CATALOGUE).getFirst();
        if (Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                        .fileKey()
                != null) {
            assertThat(second).isSameAs(first);
        } else {
            assertThat(second).isEqualTo(first).isNotSameAs(first);
        }
        var replacement = tempDir.resolve("replacement");
        var bytes = Files.readAllBytes(path);
        bytes[0] = 0;
        Files.write(replacement, bytes);
        Files.setLastModifiedTime(replacement, Files.getLastModifiedTime(path));
        Files.move(replacement, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        assertThat(storage.listSummaries(CATALOGUE).getFirst()).isInstanceOf(SaveSlotSummary.Corrupt.class);
        assertThat(storage.read(slot, CATALOGUE)).isInstanceOf(SaveStorage.LoadResult.Failed.class);
        Files.delete(path);
        assertThat(storage.listSummaries(CATALOGUE).getFirst()).isInstanceOf(SaveSlotSummary.Empty.class);
        storage.write(slot, SaveKind.MANUAL, snapshot);
        assertThat(storage.listSummaries(CATALOGUE).getFirst()).isEqualTo(first).isNotSameAs(first);
        Files.writeString(path, "bad");
        assertThat(storage.listSummaries(CATALOGUE).getFirst()).isInstanceOf(SaveSlotSummary.Corrupt.class);
        storage.write(
                new SaveSlot.RollingSlot(),
                SaveKind.AUTOSAVE,
                sampleSnapshot(
                        ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                        ContinuationKind.HOUR_READY,
                        2));
        assertThat(storage.listSummaries(CATALOGUE).getLast()).isInstanceOf(SaveSlotSummary.Occupied.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips active and dwelling trade routes and TRADE_ROUTE_INSPECTOR while rejecting invalid route payloads")
    void roundTripsAndValidatesTradeRoutesAndInspectorScreen() {
        CampaignSnapshot base = sampleSnapshot(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                ContinuationKind.AWAITING_INPUT,
                1);
        Forces baseForces = base.strategic().forces();
        var home = BodyRef.parseTaggedKey("amnesty.p5");
        var apollo = BodyRef.parseTaggedKey("amnesty.p5.m1");
        var phoenix2 = BodyRef.parseTaggedKey("phoenix.p2");

        EntityId trade1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        EntityId trade2 = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        EntityId army3 = EntityId.of(EntityKind.PLAYER_FLEET, 3L);

        var fleet1 = new PlayerFleet(
                "Trade Group 1",
                FleetKind.TRADE,
                FleetStatus.IN_TRANSIT,
                apollo,
                0,
                0,
                42,
                FleetComposition.empty(),
                FleetCargo.empty());
        var fleet2 = new PlayerFleet(
                "Trade Group 2",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                home,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        var fleet3 = new PlayerFleet(
                "Escort Wing",
                FleetKind.ARMY,
                FleetStatus.DOCKED,
                home,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());

        var flyingRoute = new TradeRoute(trade1, List.of(home, apollo), 1, 1, TradeRoutePhase.FLYING, 0, true);
        var dwellingRoute =
                new TradeRoute(trade2, List.of(home, apollo, phoenix2), 0, 2, TradeRoutePhase.DOCKED, 4, false);

        var forces = new Forces(
                baseForces.localForces(),
                baseForces.garrisons(),
                baseForces.foreignForces(),
                List.of(new Entry<>(trade1, fleet1), new Entry<>(trade2, fleet2), new Entry<>(army3, fleet3)),
                baseForces.localAllocator(),
                baseForces.foreignAllocators(),
                3L,
                true,
                List.of(true, true, false, false),
                new PendingForeignLaunch.None(),
                List.of(flyingRoute, dwellingRoute));

        RetainedEconomyState baseEco = base.strategic().economy();
        RetainedEconomyState ecoWithTradeSelected = baseEco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(baseEco.personnel())
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(baseEco.selectedBody())
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(baseEco.messages())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId(trade1.sequenceDecimal())
                .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                .storyClocks(baseEco.storyClocks())
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .build();

        CampaignSnapshot inspectorSnap = new CampaignSnapshot(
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
                Context.RUNNING,
                "TRADE_ROUTE_INSPECTOR",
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
                        base.strategic().politics(), forces, base.strategic().records(), ecoWithTradeSelected));

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, inspectorSnap);
        CampaignSnapshot decoded = NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
        assertThat(decoded).isEqualTo(inspectorSnap);
        assertThat(decoded.strategic().forces().tradeRoutes()).containsExactly(flyingRoute, dwellingRoute);

        // Reject tampered inspector screen when trade-routes improvement is disabled
        byte[] inspectorWhenOff = rechecksum(
                encoded, new Mutation("\"improvements\":[\"improvement.trade-routes\"]", "\"improvements\":[]"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(inspectorWhenOff, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Reject invalid route payloads: duplicate stop, non-TRADE fleet, invalid dwell, uppercase phase, dangling
        // fleet
        for (Mutation mutation : List.of(
                new Mutation(
                        "\"stops\":[\"amnesty.p5\",\"amnesty.p5.m1\"]", "\"stops\":[\"amnesty.p5\",\"amnesty.p5\"]"),
                new Mutation("\"stops\":[\"amnesty.p5\",\"amnesty.p5.m1\"]", "\"stops\":[\"amnesty.p5\"]"),
                new Mutation(
                        "\"fleetId\":\"" + trade1.sequenceDecimal() + "\"",
                        "\"fleetId\":\"" + army3.sequenceDecimal() + "\""),
                new Mutation(
                        "\"fleetId\":\"" + trade1.sequenceDecimal() + "\"",
                        "\"fleetId\":\""
                                + EntityId.of(EntityKind.PLAYER_FLEET, 9L).sequenceDecimal() + "\""),
                new Mutation(
                        "\"dwellHours\":0,\"fleetId\":\"1\",\"hubFullAlertArmed\":true,\"phase\":\"flying\"",
                        "\"dwellHours\":3,\"fleetId\":\"1\",\"hubFullAlertArmed\":true,\"phase\":\"flying\""),
                new Mutation(
                        "\"dwellHours\":4,\"fleetId\":\"2\",\"hubFullAlertArmed\":false,\"phase\":\"docked\"",
                        "\"dwellHours\":0,\"fleetId\":\"2\",\"hubFullAlertArmed\":false,\"phase\":\"docked\""),
                new Mutation("\"phase\":\"flying\"", "\"phase\":\"FLYING\""),
                new Mutation("\"phase\":\"docked\"", "\"phase\":\"DOCKED\""),
                new Mutation(
                        "\"selectedMobileFleetId\":\"" + trade1.sequenceDecimal() + "\"",
                        "\"selectedMobileFleetId\":\"" + army3.sequenceDecimal() + "\""))) {
            byte[] invalid = rechecksum(encoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Tampered route save %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec rejects oversized route counts, stop counts outside 2..5, and duplicate route fleet IDs before stop decoding")
    void rejectsOversizedAndDuplicateSaveRoutesBeforeStopDecoding() {
        CampaignSnapshot base = sampleSnapshot(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                ContinuationKind.AWAITING_INPUT,
                1);
        Forces baseForces = base.strategic().forces();
        BodyRef home = BodyRef.parseTaggedKey("amnesty.p5");
        BodyRef apollo = BodyRef.parseTaggedKey("amnesty.p5.m1");
        EntityId trade1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        EntityId trade2 = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        var fleet1 = new PlayerFleet(
                "Trade Group 1",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                home,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        var fleet2 = new PlayerFleet(
                "Trade Group 2",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                home,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        var route1 = new TradeRoute(trade1, List.of(home, apollo), 1, 1, TradeRoutePhase.FLYING, 0, true);
        var forces = new Forces(
                baseForces.localForces(),
                baseForces.garrisons(),
                baseForces.foreignForces(),
                List.of(new Entry<>(trade1, fleet1), new Entry<>(trade2, fleet2)),
                baseForces.localAllocator(),
                baseForces.foreignAllocators(),
                2L,
                true,
                List.of(true, true, false, false),
                new PendingForeignLaunch.None(),
                List.of(route1));
        CampaignSnapshot twoFleetSnap = new CampaignSnapshot(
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
                Context.RUNNING,
                "COMMAND_ROOM",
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
                        base.strategic().politics(), forces, base.strategic().records(), RetainedEconomyState.empty()));

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, twoFleetSnap);
        String routeOneJson =
                "{\"currentStopIndex\":1,\"dwellHours\":0,\"fleetId\":\"1\",\"hubFullAlertArmed\":true,\"phase\":\"flying\",\"resumePickupIndex\":1,\"stops\":[\"amnesty.p5\",\"amnesty.p5.m1\"]}";
        String duplicateFleetRouteWithUnparsedStops =
                "{\"currentStopIndex\":1,\"dwellHours\":0,\"fleetId\":\"1\",\"hubFullAlertArmed\":true,\"phase\":\"flying\",\"resumePickupIndex\":1,\"stops\":[\"not.a.body\",\"also.invalid\"]}";
        String extraRouteTwo =
                "{\"currentStopIndex\":1,\"dwellHours\":0,\"fleetId\":\"2\",\"hubFullAlertArmed\":true,\"phase\":\"flying\",\"resumePickupIndex\":1,\"stops\":[\"amnesty.p5\",\"amnesty.p5.m1\"]}";
        String extraRouteThree =
                "{\"currentStopIndex\":1,\"dwellHours\":0,\"fleetId\":\"99\",\"hubFullAlertArmed\":true,\"phase\":\"flying\",\"resumePickupIndex\":1,\"stops\":[\"not.a.body\",\"also.invalid\"]}";

        // 1. Route count exceeding player fleet count (3 routes for 2 fleets) fails before parsing stop keys
        byte[] tooManyRoutes = rechecksum(
                encoded,
                new Mutation(
                        "\"routes\":[" + routeOneJson + "]",
                        "\"routes\":[" + routeOneJson + "," + extraRouteTwo + "," + extraRouteThree + "]"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(tooManyRoutes, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("exceeds player fleet count");

        // 2. Duplicate fleetId fails before stop decoding
        byte[] duplicateFleetRoute = rechecksum(
                encoded,
                new Mutation(
                        "\"routes\":[" + routeOneJson + "]",
                        "\"routes\":[" + routeOneJson + "," + duplicateFleetRouteWithUnparsedStops + "]"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(duplicateFleetRoute, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("Duplicate trade route for fleet");

        // 3. Stop counts <2 and >5 (including unparsed keys and oversized 200-entry array) fail before body lookup
        String stops200 = String.join(",", Collections.nCopies(200, "\"not.a.body\""));
        for (Mutation stopCountMutation : List.of(
                new Mutation("\"stops\":[\"amnesty.p5\",\"amnesty.p5.m1\"]", "\"stops\":[]"),
                new Mutation("\"stops\":[\"amnesty.p5\",\"amnesty.p5.m1\"]", "\"stops\":[\"not.a.body\"]"),
                new Mutation(
                        "\"stops\":[\"amnesty.p5\",\"amnesty.p5.m1\"]",
                        "\"stops\":[\"not.a.body\",\"b\",\"c\",\"d\",\"e\",\"f\"]"),
                new Mutation("\"stops\":[\"amnesty.p5\",\"amnesty.p5.m1\"]", "\"stops\":[" + stops200 + "]"))) {
            byte[] invalid = rechecksum(encoded, stopCountMutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .isInstanceOf(StrictJsonException.class)
                    .hasMessageContaining("Trade route requires 2..5 stops");
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec closed v1 schema rejects legacy pre-public keys, duplicate role courses, and invalid fullOres")
    void rejectsLegacyWireKeysAndDuplicateCourses() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        byte[] cleanBytes = NativeSaveCodec.encode(SaveKind.MANUAL, base);

        for (Mutation legacy : List.of(
                new Mutation("\"satelliteTheftDone\":false", "\"satTheftDone\":false"),
                new Mutation("\"morgrulWave3FollowUpDone\":false", "\"msg14Done\":false"),
                new Mutation("\"driftingShipDone\":false", "\"phoenix1Done\":false"),
                new Mutation("\"kallReinforcementSent\":false", "\"kallForceSent\":false"),
                new Mutation("\"mirachRevealTimer\":0", "\"system3Timer\":0"),
                new Mutation("\"antaresDestroyed\":false", "\"system4Destroyed\":false"),
                new Mutation(
                        "\"storageAlertState\":[]",
                        "\"storageAlertState\":[{\"body\":\"amnesty.p5\",\"fullMask\":1,\"armed\":false}]"),
                new Mutation(
                        "\"pendingOffer\":{\"kind\":\"none\"}",
                        "\"pendingOffer\":{\"kind\":\"offer\",\"actor\":\"pirate\",\"menuIndex\":4,\"questions\":[4],\"replied\":false,\"selectedQuestion\":0,\"replyLine\":0,\"nextMenuIndex\":0,\"offerItem\":0,\"offerPrice\":0,\"replyVariant\":0,\"activeDealIndex\":0}"),
                new Mutation("\"courses\":[]", "\"mainCourse\":null,\"courses\":[]"),
                new Mutation("\"starterTasks\":[]", "\"retainedCounts\":[],\"starterTasks\":[]"),
                new Mutation("\"activeQuote\":{\"kind\":\"none\"}", "\"loan\":{\"kind\":\"none\"}"))) {
            byte[] invalid = rechecksum(cleanBytes, legacy);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject legacy wire key %s", legacy.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Reject duplicate, unknown, and explicit-null elements in fullOres.
        for (Mutation badFullOres : List.of(
                new Mutation(
                        "\"storageAlertState\":[]",
                        "\"storageAlertState\":[{\"body\":\"amnesty.p5\",\"fullOres\":[\"detoxin\",\"detoxin\"],\"armed\":false}]"),
                new Mutation(
                        "\"storageAlertState\":[]",
                        "\"storageAlertState\":[{\"body\":\"amnesty.p5\",\"fullOres\":[\"unobtainium\"],\"armed\":false}]"))) {
            byte[] invalid = rechecksum(cleanBytes, badFullOres);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid fullOres mutation %s", badFullOres.to())
                    .isInstanceOf(StrictJsonException.class);
        }
        String nullOreElement = new String(cleanBytes, StandardCharsets.UTF_8)
                .replace(
                        "\"storageAlertState\":[]",
                        "\"storageAlertState\":[{\"body\":\"amnesty.p5\",\"fullOres\":[null],\"armed\":false}]");
        assertThatThrownBy(() -> NativeSaveCodec.decode(nullOreElement.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .as("Reject explicit null element in fullOres")
                .isInstanceOf(StrictJsonException.class);

        String cleanStr = new String(cleanBytes, StandardCharsets.UTF_8);
        String withPilot = cleanStr.replace("\"appointments\":{}", "\"appointments\":{\"pilot\":\"bruce-jordan\"}");
        byte[] duplicateRoleCourse = rechecksum(
                withPilot.getBytes(StandardCharsets.UTF_8),
                new Mutation(
                        "\"courses\":[]",
                        "\"courses\":[{\"role\":\"pilot\",\"remainingHours\":10,\"developerCourse\":0},{\"role\":\"pilot\",\"remainingHours\":12,\"developerCourse\":0}]"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(duplicateRoleCourse, CATALOGUE))
                .as("Reject duplicate StaffRole entries in personnel.courses")
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("Duplicate course slot for role: pilot");
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips all five LocalisedText variants including depth-11 SPY_REPORT and rejects legacy string tokens, invalid nesting, and mismatched messageLine")
    void roundTripsStructuredMessagesAndRejectsLegacyEncodings() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 0);
        RetainedEconomyState baseEco = base.strategic().economy();
        LocalisedText spyGarrisonReport = LocalisedText.sequence(List.of(
                LocalisedText.of(TextKey.SPY_HEADER, Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_ERAN))),
                LocalisedText.of(
                        TextKey.SPY_GARRISON_HEADER,
                        Map.of(
                                "longBody",
                                LocalisedText.of(
                                        TextKey.COMMON_LONG_BODY_MOON,
                                        Map.of("system", "Amnesty", "planet", "New Earth", "moon", "Apollo")))),
                LocalisedText.of(
                        TextKey.SPY_UNIT_COUNT_LINE,
                        Map.of("count", 12, "label", LocalisedText.of(TextKey.SPY_SHIP_LABEL_DESTROYER)))));
        var richMessages = List.of(
                MessageLogEntry.storyMessageLine(new GameDate(2927, 8, 13, 10), "amnesty.p5", "jaanosian", 5),
                new MessageLogEntry(2927, 8, 13, 11, "CUSTOM", "", "", new LocalisedText.Plain("Literal text"), 0),
                new MessageLogEntry(
                        2927,
                        8,
                        13,
                        12,
                        "SATELLITE_THEFT",
                        "",
                        "satellite-carrier",
                        LocalisedText.of(TextKey.NOTICE_SATELLITE_THEFT),
                        0),
                new MessageLogEntry(
                        2927,
                        8,
                        13,
                        13,
                        "PLURAL_SAMPLE",
                        "",
                        "",
                        LocalisedText.plural(
                                TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE,
                                TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER,
                                3),
                        0),
                new MessageLogEntry(2927, 8, 13, 14, "SPY_REPORT", "amnesty.p5.m1", "eran", spyGarrisonReport, 0));
        RetainedEconomyState eco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                baseEco.remoteOres(),
                baseEco.storageAlertState(),
                baseEco.colonyDetails(),
                baseEco.personnel(),
                baseEco.spaceLocal(),
                baseEco.lastDiscoveryDate(),
                baseEco.selectedBody(),
                baseEco.activeResearchId(),
                baseEco.satelliteTheftDone(),
                baseEco.satelliteTheftTimer(),
                baseEco.reconDetails(),
                richMessages,
                baseEco.activeFleetListMode(),
                baseEco.selectedMobileFleetId(),
                baseEco.selectedPlanetForceId(),
                baseEco.storyClocks(),
                baseEco.interaction(),
                baseEco.selectedStarMapSystemId(),
                baseEco.starterTasks());
        CampaignSnapshot richSnap = withStoryState(
                base,
                base.storyGrade(),
                base.inventions(),
                base.strategic().politics(),
                base.strategic().forces(),
                base.strategic().records(),
                eco,
                baseEco.storyClocks());

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, richSnap);
        String json = new String(encoded, StandardCharsets.UTF_8);
        assertThat(json).doesNotContain("@i18n:").doesNotContain("Message line ");
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(encoded, CATALOGUE);
        assertThat(decoded.snapshot()).isEqualTo(richSnap);
        assertThat(decoded.snapshot().strategic().economy().messages()).isEqualTo(richMessages);

        // Re-encoding decoded snapshot produces byte-identical canonical JSON and identical SHA-256.
        byte[] reencoded = NativeSaveCodec.encode(SaveKind.MANUAL, decoded.snapshot());
        assertThat(reencoded).isEqualTo(encoded);

        List<Mutation> invalidMutations = List.of(
                new Mutation("\"detail\":{\"kind\":\"none\"}", "\"detail\":\"Message line 5\""),
                new Mutation("\"detail\":{\"kind\":\"none\"}", "\"detail\":\"@i18n:e:notice.satellite_theft\""),
                new Mutation(
                        "\"detail\":{\"kind\":\"plain\",\"text\":\"Literal text\"}", "\"detail\":\"Literal text\""),
                new Mutation("\"messageLine\":5", "\"messageLine\":0"),
                new Mutation("\"messageLine\":5", "\"messageLine\":-1"),
                new Mutation("\"kind\":\"CUSTOM\",\"messageLine\":0", "\"kind\":\"CUSTOM\",\"messageLine\":4"),
                new Mutation("\"messageLine\":5,\"month\"", "\"month\""),
                new Mutation("\"detail\":{\"kind\":\"none\"}", "\"detail\":{\"kind\":\"unknown\"}"),
                new Mutation("\"detail\":{\"kind\":\"none\"}", "\"detail\":{\"kind\":\"none\",\"extra\":true}"),
                new Mutation("\"detail\":{\"kind\":\"none\"}", "\"detail\":null"),
                new Mutation(
                        "\"key\":\"notice.satellite_theft\"", "\"key\":\"notice.satellite_theft\",\"arguments\":{}"),
                new Mutation("\"key\":\"notice.satellite_theft\"", "\"key\":\"unknown.key\""),
                new Mutation(
                        "\"count\":\"12\",\"label\":{\"key\":\"spy.ship_label.destroyer\",\"kind\":\"entry\"}",
                        "\"count\":{\"kind\":\"plain\",\"text\":\"12\"},\"label\":{\"key\":\"spy.ship_label.destroyer\",\"kind\":\"entry\"}"),
                new Mutation(
                        "\"count\":\"12\",\"label\":{\"key\":\"spy.ship_label.destroyer\",\"kind\":\"entry\"}",
                        "\"count\":12,\"label\":{\"key\":\"spy.ship_label.destroyer\",\"kind\":\"entry\"}"),
                new Mutation(
                        "\"count\":\"12\",\"label\":{\"key\":\"spy.ship_label.destroyer\",\"kind\":\"entry\"}",
                        "\"count\":null,\"label\":{\"key\":\"spy.ship_label.destroyer\",\"kind\":\"entry\"}"),
                new Mutation("\"system\":\"Amnesty\"", "\"system\":\"Amnesty\",\"extra\":\"bad\""),
                new Mutation("\"planet\":\"New Earth\",\"system\":\"Amnesty\"", "\"system\":\"Amnesty\""),
                new Mutation(
                        "\"detail\":{\"kind\":\"plain\",\"text\":\"Literal text\"}",
                        "\"detail\":{\"kind\":\"sequence\",\"items\":[{\"kind\":\"entry\",\"key\":\"spy.unit_count_line\",\"arguments\":{\"count\":\"1\",\"label\":{\"kind\":\"sequence\",\"items\":[]}}}]}"),
                new Mutation(
                        "\"detail\":{\"kind\":\"plain\",\"text\":\"Literal text\"}",
                        "\"detail\":{\"kind\":\"plural\",\"singularKey\":\"unknown.singular\",\"pluralKey\":\"common.plural_ships\",\"count\":2}"),
                new Mutation(
                        "\"detail\":{\"kind\":\"plain\",\"text\":\"Literal text\"}",
                        "\"detail\":{\"kind\":\"plural\",\"singularKey\":\"common.singular_ship\",\"pluralKey\":\"common.plural_ships\",\"count\":2,\"extraArguments\":{}}"),
                new Mutation(
                        "\"detail\":{\"kind\":\"plain\",\"text\":\"Literal text\"}",
                        "\"detail\":{\"kind\":\"sequence\",\"items\":[\"bad\"]}"));
        for (Mutation mutation : invalidMutations) {
            byte[] mutated = rechecksum(encoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(mutated, CATALOGUE))
                    .as("Reject invalid V23 message mutation: %s -> %s", mutation.from(), mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Depth-12 JSON nesting is rejected pre-allocation by JsonBudget.NATIVE_SAVE.maxDepth() == 11.
        String overDepthJson = new String(encoded, StandardCharsets.UTF_8)
                .replace(
                        "\"detail\":{\"kind\":\"plain\",\"text\":\"Literal text\"}",
                        "\"detail\":{\"kind\":\"sequence\",\"items\":[{\"kind\":\"sequence\",\"items\":[{\"kind\":\"sequence\",\"items\":[{\"kind\":\"none\"}]}]}]}");
        assertThatThrownBy(() -> NativeSaveCodec.decode(overDepthJson.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("nesting depth");

        // Depth-2 Entry containing a non-Plain argument pushes JSON depth to 12 and is rejected.
        String overDepthArgJson = new String(encoded, StandardCharsets.UTF_8)
                .replace(
                        "\"detail\":{\"kind\":\"plain\",\"text\":\"Literal text\"}",
                        "\"detail\":{\"kind\":\"sequence\",\"items\":[{\"kind\":\"entry\",\"key\":\"spy.unit_count_line\",\"arguments\":{\"count\":\"1\",\"label\":{\"kind\":\"entry\",\"key\":\"common.long_body_moon\",\"arguments\":{\"moon\":{\"kind\":\"none\"},\"planet\":\"New Earth\",\"system\":\"Amnesty\"}}}}]}");
        assertThatThrownBy(() -> NativeSaveCodec.decode(overDepthArgJson.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("nesting depth");

        // Direct encoder guard rejects nested Sequence beyond MAX_WIRE_NESTING_DEPTH.
        LocalisedText tooDeep = LocalisedText.sequence(
                List.of(LocalisedText.sequence(List.of(LocalisedText.sequence(List.of(LocalisedText.NONE))))));
        assertThatThrownBy(() -> NativeSaveCodec.encode(
                        SaveKind.MANUAL,
                        withStoryState(
                                base,
                                base.storyGrade(),
                                base.inventions(),
                                base.strategic().politics(),
                                base.strategic().forces(),
                                base.strategic().records(),
                                new RetainedEconomyState(
                                        baseEco.treasuryCarry(),
                                        baseEco.remoteOres(),
                                        baseEco.storageAlertState(),
                                        baseEco.colonyDetails(),
                                        baseEco.personnel(),
                                        baseEco.spaceLocal(),
                                        baseEco.lastDiscoveryDate(),
                                        baseEco.selectedBody(),
                                        baseEco.activeResearchId(),
                                        baseEco.satelliteTheftDone(),
                                        baseEco.satelliteTheftTimer(),
                                        baseEco.reconDetails(),
                                        List.of(new MessageLogEntry(2927, 8, 13, 15, "TOO_DEEP", "", "", tooDeep, 0)),
                                        baseEco.activeFleetListMode(),
                                        baseEco.selectedMobileFleetId(),
                                        baseEco.selectedPlanetForceId(),
                                        baseEco.storyClocks(),
                                        baseEco.interaction(),
                                        baseEco.selectedStarMapSystemId(),
                                        baseEco.starterTasks()),
                                baseEco.storyClocks())))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName("Native save omits session.journal, rejects legacy journal fields, and retains allocators.notice")
    void rejectsLegacySessionJournalAndPreservesNoticeAllocator() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, base);
        String json = new String(encoded, StandardCharsets.UTF_8);
        assertThat(json).doesNotContain("\"journal\"").contains("\"notice\":\"1\"");
        assertThat(NativeSaveCodec.decode(encoded, CATALOGUE).snapshot().noticeAllocatorLastSequence())
                .isEqualTo(1L);

        byte[] emptyJournal = rechecksum(encoded, new Mutation("\"messages\":[", "\"journal\":[],\"messages\":["));
        byte[] populatedJournal = rechecksum(
                encoded,
                new Mutation(
                        "\"messages\":[",
                        "\"journal\":[{\"sequence\":\"1\",\"invention\":\"satellite\"}],\"messages\":["));
        assertThatThrownBy(() -> NativeSaveCodec.decode(emptyJournal, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("journal");
        assertThatThrownBy(() -> NativeSaveCodec.decode(populatedJournal, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("journal");
    }

    @Test
    @DisplayName(
            "Native save round-trips every V21a enum and sealed variant and strictly rejects legacy integers, retired diseaseProgress, unknown kinds, extra fields, and out-of-range bounds")
    void roundTripsTypedKnowledgeHazardSatelliteRelationAndRejectsLegacyEncodings() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);

        // Cover every SystemKnowledge and PlanetKnowledge constant.
        var systems = new LinkedHashMap<>(base.universe().systems());
        var systemList = CATALOGUE.systems();
        systems.put(systemList.get(0).id(), SystemKnowledge.EXPLORED);
        systems.put(systemList.get(1).id(), SystemKnowledge.DISCOVERED);
        systems.put(systemList.get(2).id(), SystemKnowledge.HIDDEN);

        var planets = new LinkedHashMap<>(base.universe().planets());
        var planetKeys = new ArrayList<>(planets.keySet());
        PlanetKnowledge[] allPlanetStates = PlanetKnowledge.values();
        for (int i = 0; i < Math.min(planetKeys.size(), allPlanetStates.length); i++) {
            planets.put(planetKeys.get(i), allPlanetStates[i]);
        }
        var universe = new UniverseKnowledge(
                base.universe().names(), systems, planets, base.universe().bodies());

        // Cover every FactionRelation constant across factions.
        var baseFactions = base.strategic().politics().factions();
        FactionRelation[] allRelations = FactionRelation.values();
        var updatedFactions = new ArrayList<Politics.Faction>(baseFactions.size());
        for (int i = 0; i < baseFactions.size(); i++) {
            Politics.Faction f = baseFactions.get(i);
            FactionRelation rel = allRelations[i % allRelations.length];
            updatedFactions.add(new Politics.Faction(
                    f.id(),
                    f.currentHome(),
                    rel != FactionRelation.ELIMINATED,
                    rel,
                    f.speed(),
                    f.capabilities(),
                    f.credits(),
                    f.intelligenceReportLevel()));
        }
        var politics = new Politics(base.strategic().politics().ownership(), updatedFactions);

        // Cover every ColonyHazardState variant (None, ActiveDisease(35), MeteorCapable).
        var baseColonies = base.strategic().records().colonies();
        var colonies = new ArrayList<Colony>(baseColonies.size());
        ColonyHazardState[] hazardCycle = {
            ColonyHazardState.NONE, new ColonyHazardState.ActiveDisease(35), ColonyHazardState.METEOR_CAPABLE
        };
        for (int i = 0; i < baseColonies.size(); i++) {
            Colony c = baseColonies.get(i);
            colonies.add(new Colony(
                    c.body(),
                    c.founded(),
                    c.population(),
                    c.development(),
                    c.tax(),
                    c.morale(),
                    hazardCycle[i % hazardCycle.length],
                    c.foundingDays()));
        }

        // Cover every SatelliteState variant (None, Regular, Spy, TheftCooldown(30)).
        var baseDeployments = base.strategic().records().deployments();
        var deployments = new ArrayList<Deployment>(baseDeployments.size());
        SatelliteState[] satCycle = {
            SatelliteState.NONE,
            SatelliteState.REGULAR,
            SatelliteState.SPY,
            new SatelliteState.TheftCooldown(SatelliteState.INITIAL_THEFT_COOLDOWN_POINTS)
        };
        for (int i = 0; i < baseDeployments.size(); i++) {
            Deployment d = baseDeployments.get(i);
            deployments.add(
                    new Deployment(d.body(), d.droids(), d.solar(), satCycle[i % satCycle.length], d.spyShips()));
        }
        var baseRec = base.strategic().records();
        var records = new OpeningRecords(
                colonies,
                deployments,
                baseRec.retainedConstructionPower(),
                baseRec.candidateMemory(),
                baseRec.researchWork(),
                baseRec.queue(),
                baseRec.pieceWork(),
                baseRec.items(),
                baseRec.localAvailability());

        CampaignSnapshot rich = new CampaignSnapshot(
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
                base.activeScreen(),
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                universe,
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                new StrategicState(
                        politics,
                        base.strategic().forces(),
                        records,
                        base.strategic().economy()));

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, rich);
        String json = new String(encoded, StandardCharsets.UTF_8);
        assertThat(json)
                .doesNotContain("\"diseaseProgress\"")
                .contains("\"hazard\":{\"kind\":\"none\"}")
                .contains("\"hazard\":{\"daysRemaining\":35,\"kind\":\"active-disease\"}")
                .contains("\"hazard\":{\"kind\":\"meteor-capable\"}")
                .contains("\"satellite\":{\"kind\":\"none\"}")
                .contains("\"satellite\":{\"kind\":\"regular\"}")
                .contains("\"satellite\":{\"kind\":\"spy\"}")
                .contains("\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":30}")
                .contains("\"relation\":\"eliminated\"")
                .contains("\"relation\":\"uncontacted\"")
                .contains("\"relation\":\"hostile\"")
                .contains("\"relation\":\"neutral\"")
                .contains("\"relation\":\"allied\"");

        CampaignSnapshot decoded = NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
        assertThat(decoded.universe().systems()).isEqualTo(systems);
        assertThat(decoded.universe().planets()).isEqualTo(planets);
        assertThat(decoded.strategic().politics().factions()).isEqualTo(updatedFactions);
        assertThat(decoded.strategic().records().colonies()).isEqualTo(colonies);
        assertThat(decoded.strategic().records().deployments()).isEqualTo(deployments);
        assertThat(NativeSaveCodec.encode(SaveKind.MANUAL, decoded)).isEqualTo(encoded);

        // Verify inclusive boundary round-trips: ActiveDisease(0), ActiveDisease(99), TheftCooldown(1),
        // TheftCooldown(128).
        var boundaryColonies = new ArrayList<>(colonies);
        Colony c0 = boundaryColonies.get(0);
        Colony c1 = boundaryColonies.get(1);
        boundaryColonies.set(
                0,
                new Colony(
                        c0.body(),
                        c0.founded(),
                        c0.population(),
                        c0.development(),
                        c0.tax(),
                        c0.morale(),
                        new ColonyHazardState.ActiveDisease(0),
                        c0.foundingDays()));
        boundaryColonies.set(
                1,
                new Colony(
                        c1.body(),
                        c1.founded(),
                        c1.population(),
                        c1.development(),
                        c1.tax(),
                        c1.morale(),
                        new ColonyHazardState.ActiveDisease(ColonyHazardState.MAX_DISEASE_DAYS_REMAINING),
                        c1.foundingDays()));
        var boundaryDeps = new ArrayList<>(deployments);
        Deployment d0 = boundaryDeps.get(0);
        Deployment d1 = boundaryDeps.get(1);
        boundaryDeps.set(
                0,
                new Deployment(d0.body(), d0.droids(), d0.solar(), new SatelliteState.TheftCooldown(1), d0.spyShips()));
        boundaryDeps.set(
                1,
                new Deployment(
                        d1.body(),
                        d1.droids(),
                        d1.solar(),
                        new SatelliteState.TheftCooldown(SatelliteState.MAX_THEFT_COOLDOWN_POINTS),
                        d1.spyShips()));
        var boundaryRec = new OpeningRecords(
                boundaryColonies,
                boundaryDeps,
                baseRec.retainedConstructionPower(),
                baseRec.candidateMemory(),
                baseRec.researchWork(),
                baseRec.queue(),
                baseRec.pieceWork(),
                baseRec.items(),
                baseRec.localAvailability());
        CampaignSnapshot boundarySnap = new CampaignSnapshot(
                rich.campaignId(),
                rich.capturedRevision(),
                rich.heroId(),
                rich.improvements(),
                rich.ruleSetId(),
                rich.ruleSetRevision(),
                rich.catalogueSetId(),
                rich.catalogueFingerprint(),
                rich.date(),
                rich.opportunityCounter(),
                rich.continuation(),
                rich.admittedPhase(),
                rich.admittedContext(),
                rich.activeScreen(),
                rich.credits(),
                rich.homeOres(),
                rich.productionRate(),
                rich.storyGrade(),
                rich.sampledDeadline(),
                rich.elapsedHours(),
                rich.universe(),
                rich.facilities(),
                rich.facilityAllocatorLastSequence(),
                rich.inventions(),
                rich.noticeAllocatorLastSequence(),
                new StrategicState(
                        politics,
                        rich.strategic().forces(),
                        boundaryRec,
                        rich.strategic().economy()));
        byte[] boundaryBytes = NativeSaveCodec.encode(SaveKind.MANUAL, boundarySnap);
        CampaignSnapshot boundaryDecoded =
                NativeSaveCodec.decode(boundaryBytes, CATALOGUE).snapshot();
        assertThat(boundaryDecoded.strategic().records().colonies()).isEqualTo(boundaryColonies);
        assertThat(boundaryDecoded.strategic().records().deployments()).isEqualTo(boundaryDeps);

        List<Mutation> invalidMutations = List.of(
                // Key-scoped retired integer tokens for systemKnowledge vs planetKnowledge, FactionRelation, hazard,
                // satellite.
                new Mutation("\"systemKnowledge\":{\"amnesty\":\"explored\"", "\"systemKnowledge\":{\"amnesty\":1"),
                new Mutation(
                        "\"" + planetKeys.getFirst().taggedKey() + "\":\"hidden\"",
                        "\"" + planetKeys.getFirst().taggedKey() + "\":-1"),
                new Mutation("\"discoverable-mental-radar\"", "-4"),
                new Mutation("\"relation\":\"hostile\"", "\"relation\":2"),
                new Mutation("\"relation\":\"hostile\"", "\"relation\":\"friendly\""),
                new Mutation("\"hazard\":{\"kind\":\"none\"}", "\"diseaseProgress\":-1"),
                new Mutation("\"hazard\":{\"kind\":\"none\"}", "\"hazard\":-1"),
                new Mutation("\"hazard\":{\"kind\":\"none\"}", "\"hazard\":null"),
                new Mutation("\"hazard\":{\"kind\":\"none\"}", "\"hazard\":{\"kind\":\"unknown\"}"),
                new Mutation("\"hazard\":{\"kind\":\"none\"}", "\"hazard\":{\"kind\":\"none\",\"daysRemaining\":0}"),
                new Mutation(
                        "\"hazard\":{\"kind\":\"meteor-capable\"}",
                        "\"hazard\":{\"kind\":\"meteor-capable\",\"extra\":true}"),
                new Mutation(
                        "\"hazard\":{\"daysRemaining\":35,\"kind\":\"active-disease\"}",
                        "\"hazard\":{\"kind\":\"active-disease\"}"),
                new Mutation(
                        "\"hazard\":{\"daysRemaining\":35,\"kind\":\"active-disease\"}",
                        "\"hazard\":{\"daysRemaining\":null,\"kind\":\"active-disease\"}"),
                new Mutation(
                        "\"hazard\":{\"daysRemaining\":35,\"kind\":\"active-disease\"}",
                        "\"hazard\":{\"daysRemaining\":\"35\",\"kind\":\"active-disease\"}"),
                new Mutation(
                        "\"hazard\":{\"daysRemaining\":35,\"kind\":\"active-disease\"}",
                        "\"hazard\":{\"daysRemaining\":35,\"extra\":1,\"kind\":\"active-disease\"}"),
                new Mutation(
                        "\"hazard\":{\"daysRemaining\":35,\"kind\":\"active-disease\"}",
                        "\"hazard\":{\"daysRemaining\":-1,\"kind\":\"active-disease\"}"),
                new Mutation(
                        "\"hazard\":{\"daysRemaining\":35,\"kind\":\"active-disease\"}",
                        "\"hazard\":{\"daysRemaining\":100,\"kind\":\"active-disease\"}"),
                new Mutation("\"satellite\":{\"kind\":\"regular\"}", "\"satellite\":1"),
                new Mutation("\"satellite\":{\"kind\":\"regular\"}", "\"satellite\":null"),
                new Mutation("\"satellite\":{\"kind\":\"regular\"}", "\"satellite\":{\"kind\":\"laser\"}"),
                new Mutation(
                        "\"satellite\":{\"kind\":\"none\"}", "\"satellite\":{\"kind\":\"none\",\"remainingPoints\":1}"),
                new Mutation(
                        "\"satellite\":{\"kind\":\"regular\"}",
                        "\"satellite\":{\"kind\":\"regular\",\"remainingPoints\":10}"),
                new Mutation("\"satellite\":{\"kind\":\"spy\"}", "\"satellite\":{\"kind\":\"spy\",\"extra\":true}"),
                new Mutation(
                        "\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":30}",
                        "\"satellite\":{\"kind\":\"theft-cooldown\"}"),
                new Mutation(
                        "\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":30}",
                        "\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":0}"),
                new Mutation(
                        "\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":30}",
                        "\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":129}"),
                new Mutation(
                        "\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":30}",
                        "\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":\"30\"}"));
        for (Mutation mutation : invalidMutations) {
            byte[] mutated = rechecksum(encoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(mutated, CATALOGUE))
                    .as("Reject invalid V21a mutation: %s -> %s", mutation.from(), mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec encodes sorted SpaceLocalFlag wire keys and typed Space Local jobs, rejecting legacy booleans, dealCode, duplicates, and invalid bounds")
    void roundTripsTypedSpaceLocalStateAndRejectsLegacyAndMalformedForms() {
        var catalogue = CATALOGUE;
        var base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        var baseEco = base.strategic().economy();
        var baseRec = base.strategic().records();
        var allFlags = EnumSet.allOf(SpaceLocalFlag.class);
        var avail = new LinkedHashMap<>(baseRec.localAvailability());
        avail.put(LocalActor.ERAN, 2);
        avail.put(LocalActor.BOUNTY_HUNTER, 2);
        avail.put(LocalActor.PIRATE, 2);
        avail.put(LocalActor.SPY, 2);
        var records = new OpeningRecords(
                baseRec.colonies(),
                baseRec.deployments(),
                baseRec.retainedConstructionPower(),
                baseRec.candidateMemory(),
                baseRec.researchWork(),
                baseRec.queue(),
                baseRec.pieceWork(),
                baseRec.items(),
                avail);
        var politics = base.strategic()
                .politics()
                .withRelation(new FactionId("lisonian"), FactionRelation.HOSTILE)
                .withRelation(new FactionId("undorling"), FactionRelation.HOSTILE);
        var windows = PirateDealCatalogue.all().stream()
                .map(d -> d.activateAt(base.date()))
                .toList();

        // Round-trip all 12 flags (verifying canonical sorted output) and every job variant across Eran, Bounty,
        // Pirate, and Spy.
        List<ActiveLocalJob> variantMatrix = List.of(
                new ActiveLocalJob.EranMission(12, EranMissionTarget.LISONIAN),
                new ActiveLocalJob.EranMission(13, EranMissionTarget.UNDORLING),
                new ActiveLocalJob.BountyHunt(14),
                new ActiveLocalJob.PirateDeal(15, 1, false),
                new ActiveLocalJob.PirateDeal(16, 10, true),
                new ActiveLocalJob.SpyAssignment(0, 3, SpyReportKind.POLITICAL),
                new ActiveLocalJob.SpyAssignment(17, 4, SpyReportKind.ARMY),
                new ActiveLocalJob.SpyAssignment(18, 10, SpyReportKind.GARRISON),
                new ActiveLocalJob.SpyAssignment(19, 12, SpyReportKind.WEAPONS));

        for (ActiveLocalJob job : variantMatrix) {
            var sl = new SpaceLocalSnapshot(List.of(job), allFlags, Optional.empty(), windows);
            var eco = new RetainedEconomyState(
                    baseEco.treasuryCarry(),
                    baseEco.remoteOres(),
                    baseEco.storageAlertState(),
                    baseEco.colonyDetails(),
                    baseEco.personnel(),
                    sl,
                    baseEco.lastDiscoveryDate(),
                    baseEco.selectedBody(),
                    baseEco.activeResearchId(),
                    baseEco.satelliteTheftDone(),
                    baseEco.satelliteTheftTimer(),
                    baseEco.reconDetails(),
                    baseEco.messages(),
                    baseEco.activeFleetListMode(),
                    baseEco.selectedMobileFleetId(),
                    baseEco.selectedPlanetForceId(),
                    baseEco.storyClocks(),
                    new SettledInteraction.None(),
                    baseEco.selectedStarMapSystemId(),
                    baseEco.starterTasks());
            var snap = new CampaignSnapshot(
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
                    base.activeScreen(),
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
                    new StrategicState(politics, base.strategic().forces(), records, eco));
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
            String json = new String(encoded, StandardCharsets.UTF_8);
            assertThat(json)
                    .contains("\"localFlags\":[\"bartender-league-tip-paid\",\"bartender-pirate-hint-given\","
                            + "\"bartender-spy-hint-given\",\"bounty-hunter-met\",\"bounty-hunter-refused\","
                            + "\"eran-league-mission-accepted\",\"informer-pirate-intro-paid\","
                            + "\"mka-contact-disclosed\",\"pirate-deal-windows-opened\",\"spy-contacted\","
                            + "\"spy-hunter-introduced\",\"undorling-patron-spoken\"]")
                    .doesNotContain("\"dealCode\"");
            CampaignSnapshot decoded =
                    NativeSaveCodec.decode(encoded, catalogue).snapshot();
            assertThat(decoded.strategic().economy().spaceLocal()).isEqualTo(sl);
        }

        // Negative rejections against a save carrying all 4 job variants simultaneously.
        var allJobsSl = new SpaceLocalSnapshot(
                List.of(
                        new ActiveLocalJob.EranMission(20, EranMissionTarget.UNDORLING),
                        new ActiveLocalJob.BountyHunt(21),
                        new ActiveLocalJob.PirateDeal(22, 5, true),
                        new ActiveLocalJob.SpyAssignment(23, 12, SpyReportKind.WEAPONS)),
                allFlags,
                Optional.empty(),
                windows);
        var allJobsEco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                baseEco.remoteOres(),
                baseEco.storageAlertState(),
                baseEco.colonyDetails(),
                baseEco.personnel(),
                allJobsSl,
                baseEco.lastDiscoveryDate(),
                baseEco.selectedBody(),
                baseEco.activeResearchId(),
                baseEco.satelliteTheftDone(),
                baseEco.satelliteTheftTimer(),
                baseEco.reconDetails(),
                baseEco.messages(),
                baseEco.activeFleetListMode(),
                baseEco.selectedMobileFleetId(),
                baseEco.selectedPlanetForceId(),
                baseEco.storyClocks(),
                new SettledInteraction.None(),
                baseEco.selectedStarMapSystemId(),
                baseEco.starterTasks());
        var allJobsSnap = new CampaignSnapshot(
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
                base.activeScreen(),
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
                new StrategicState(politics, base.strategic().forces(), records, allJobsEco));
        byte[] allJobsBytes = NativeSaveCodec.encode(SaveKind.MANUAL, allJobsSnap);
        String sortedFlags = "\"localFlags\":[\"bartender-league-tip-paid\",\"bartender-pirate-hint-given\","
                + "\"bartender-spy-hint-given\",\"bounty-hunter-met\",\"bounty-hunter-refused\","
                + "\"eran-league-mission-accepted\",\"informer-pirate-intro-paid\","
                + "\"mka-contact-disclosed\",\"pirate-deal-windows-opened\",\"spy-contacted\","
                + "\"spy-hunter-introduced\",\"undorling-patron-spoken\"]";

        List<Mutation> invalidMutations = List.of(
                // Retired 12-boolean localFlags, duplicates, unknown keys, non-string/null elements.
                new Mutation(
                        sortedFlags,
                        "\"localFlags\":[false,false,false,false,false,false,false,false,false,false,false,false]"),
                new Mutation("\"spy-contacted\",\"spy-hunter-introduced\"", "\"spy-contacted\",\"spy-contacted\""),
                new Mutation("\"spy-contacted\"", "\"unknown-flag\""),
                new Mutation("\"spy-contacted\"", "1"),
                // Legacy dealCode/actor job shape and unknown kind.
                new Mutation(
                        "{\"kind\":\"eran-mission\",\"remainingHours\":20,\"target\":\"undorling\"}",
                        "{\"actor\":\"eran\",\"remainingHours\":20,\"dealCode\":2}"),
                new Mutation(
                        "{\"kind\":\"bounty-hunt\",\"remainingHours\":21}",
                        "{\"kind\":\"unknown-job\",\"remainingHours\":21}"),
                // Missing, extra, null, wrong-type, and out-of-range fields across every variant.
                new Mutation(
                        "{\"kind\":\"eran-mission\",\"remainingHours\":20,\"target\":\"undorling\"}",
                        "{\"kind\":\"eran-mission\",\"remainingHours\":20}"),
                new Mutation(
                        "{\"kind\":\"eran-mission\",\"remainingHours\":20,\"target\":\"undorling\"}",
                        "{\"extra\":true,\"kind\":\"eran-mission\",\"remainingHours\":20,\"target\":\"undorling\"}"),
                new Mutation(
                        "{\"kind\":\"eran-mission\",\"remainingHours\":20,\"target\":\"undorling\"}",
                        "{\"kind\":\"eran-mission\",\"remainingHours\":0,\"target\":\"undorling\"}"),
                new Mutation(
                        "{\"kind\":\"eran-mission\",\"remainingHours\":20,\"target\":\"undorling\"}",
                        "{\"kind\":\"eran-mission\",\"remainingHours\":32768,\"target\":\"undorling\"}"),
                new Mutation(
                        "{\"kind\":\"eran-mission\",\"remainingHours\":20,\"target\":\"undorling\"}",
                        "{\"kind\":\"eran-mission\",\"remainingHours\":20,\"target\":\"kall\"}"),
                new Mutation(
                        "{\"kind\":\"bounty-hunt\",\"remainingHours\":21}",
                        "{\"dealCode\":2,\"kind\":\"bounty-hunt\",\"remainingHours\":21}"),
                new Mutation(
                        "{\"kind\":\"bounty-hunt\",\"remainingHours\":21}",
                        "{\"kind\":\"bounty-hunt\",\"remainingHours\":0}"),
                new Mutation(
                        "{\"kind\":\"bounty-hunt\",\"remainingHours\":21}",
                        "{\"kind\":\"bounty-hunt\",\"remainingHours\":32768}"),
                new Mutation("{\"kind\":\"bounty-hunt\",\"remainingHours\":21}", "{\"remainingHours\":21}"),
                new Mutation(
                        "{\"kind\":\"bounty-hunt\",\"remainingHours\":21}", "{\"kind\":null,\"remainingHours\":21}"),
                new Mutation(
                        "{\"dealIndex\":5,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}",
                        "{\"dealIndex\":5,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":32768}"),
                new Mutation(
                        "{\"dealIndex\":5,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}",
                        "{\"dealIndex\":\"5\",\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}"),
                new Mutation(
                        "{\"dealIndex\":5,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}",
                        "{\"dealIndex\":0,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}"),
                new Mutation(
                        "{\"dealIndex\":5,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}",
                        "{\"dealIndex\":11,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}"),
                new Mutation(
                        "{\"dealIndex\":5,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}",
                        "{\"dealIndex\":5,\"halfShare\":\"true\",\"kind\":\"pirate-deal\",\"remainingHours\":22}"),
                new Mutation(
                        "{\"dealIndex\":5,\"halfShare\":true,\"kind\":\"pirate-deal\",\"remainingHours\":22}",
                        "{\"dealIndex\":5,\"halfShare\":null,\"kind\":\"pirate-deal\",\"remainingHours\":22}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":-1,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":32768,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":\"12\"}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":1}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":2}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":11}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":13}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"secret\",\"targetFactionOrdinal\":12}"),
                new Mutation(
                        "{\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}",
                        "{\"actor\":\"spy\",\"kind\":\"spy-assignment\",\"remainingHours\":23,\"reportKind\":\"weapons\",\"targetFactionOrdinal\":12}"));
        for (Mutation mutation : invalidMutations) {
            byte[] mutated = rechecksum(allJobsBytes, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(mutated, catalogue))
                    .as("Reject invalid V21b mutation: %s -> %s", mutation.from(), mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Explicit null inside localFlags array is rejected by strict JSON lexical validation before checksum check.
        String nullFlagElement = new String(allJobsBytes, StandardCharsets.UTF_8).replace("\"spy-contacted\"", "null");
        assertThatThrownBy(() -> NativeSaveCodec.decode(nullFlagElement.getBytes(StandardCharsets.UTF_8), catalogue))
                .as("Reject explicit null element inside spaceLocal.localFlags array")
                .isInstanceOf(StrictJsonException.class);

        // Unsorted input localFlags re-encodes canonically sorted.
        String unsortedFlags = "\"localFlags\":[\"undorling-patron-spoken\",\"bartender-league-tip-paid\","
                + "\"spy-hunter-introduced\",\"bartender-pirate-hint-given\",\"spy-contacted\","
                + "\"bartender-spy-hint-given\",\"pirate-deal-windows-opened\",\"bounty-hunter-met\","
                + "\"mka-contact-disclosed\",\"bounty-hunter-refused\",\"informer-pirate-intro-paid\","
                + "\"eran-league-mission-accepted\"]";
        byte[] unsortedBytes = rechecksum(allJobsBytes, new Mutation(sortedFlags, unsortedFlags));
        CampaignSnapshot decodedFromUnsorted =
                NativeSaveCodec.decode(unsortedBytes, catalogue).snapshot();
        assertThat(decodedFromUnsorted.strategic().economy().spaceLocal().localFlags())
                .isEqualTo(allFlags);
        assertThat(new String(NativeSaveCodec.encode(SaveKind.MANUAL, decodedFromUnsorted), StandardCharsets.UTF_8))
                .contains(sortedFlags);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips wire-key foreign force enums and 8-slot FleetComposition objects, rejecting legacy integers, flat 40-word arrays, and invalid slot shapes")
    void roundTripsTypedForeignForcesAndStructuredCompositionAndRejectsLegacyEncodings() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        BodyRef home = BodyRef.parseTaggedKey("amnesty.p5");
        BodyRef mirach3 = BodyRef.parseTaggedKey("mirach.p3");
        Forces baseForces = base.strategic().forces();

        // Build non-trivial 8-slot composition including boundary counts 0 and 65535 and attachments.
        FleetComposition richComp = FleetComposition.empty()
                .withSlot(0, 0, new FleetUnitSlot(65_535, 1, 2, 3, 4))
                .withSlot(0, 1, new FleetUnitSlot(0, 0, 0, 0, 65_535))
                .withSlot(1, 3, new FleetUnitSlot(12, 5, 6, 7, 8));
        var fleet = new PlayerFleet(
                "Vanguard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(home),
                0,
                0,
                0,
                richComp,
                FleetCargo.empty());

        // Round-trip every ForeignForceActivity and ForeignForceMission wire key in foreignForces and pendingLaunch.
        var foreignAlloc = new LinkedHashMap<>(baseForces.foreignAllocators());
        foreignAlloc.merge(new FactionId("morgrul"), 5L, Math::max);
        List<Entry<ForeignForce>> foreigns = List.of(
                new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 2L),
                        new ForeignForce(
                                Optional.of(mirach3),
                                ForeignForceMission.STATIONED,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.HIGH_SPACE_ATTACK,
                                0,
                                12,
                                UnitCounts.zero())),
                new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 3L),
                        new ForeignForce(
                                Optional.of(home),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.IN_TRANSIT,
                                ForeignForceMission.HIGH_ASSAULT,
                                7,
                                15,
                                UnitCounts.zero())));
        for (ForeignForceMission launchMission : ForeignForceMission.values()) {
            var forces = new Forces(
                    baseForces.localForces(),
                    baseForces.garrisons().stream()
                            .filter(g -> !g.body().equals(mirach3) && !g.body().equals(home))
                            .toList(),
                    foreigns,
                    List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), fleet)),
                    baseForces.localAllocator(),
                    foreignAlloc,
                    1L,
                    true,
                    List.of(true, true, true, true),
                    new PendingForeignLaunch.Scheduled(new FactionId("morgrul"), 1, 90, launchMission),
                    List.of());
            CampaignSnapshot snap = withPoliticsAndForces(base, base.strategic().politics(), forces);
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
            String json = new String(encoded, StandardCharsets.UTF_8);
            assertThat(json)
                    .contains("\"activity\":\"dormant\"")
                    .contains("\"activity\":\"stationed\"")
                    .contains("\"activity\":\"in-transit\"")
                    .contains("\"mission\":\"none\"")
                    .contains("\"mission\":\"stationed\"")
                    .contains("\"mission\":\"assault\"")
                    .contains("\"nextMission\":\"high-space-attack\"")
                    .contains("\"nextMission\":\"high-assault\"")
                    .contains("\"mission\":\"" + SaveWireSchema.wireKey(launchMission) + "\"")
                    .contains("{\"attachments\":[1,2,3,4],\"count\":65535}");
            CampaignSnapshot decoded =
                    NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
            assertThat(decoded.strategic().forces()).isEqualTo(forces);
            assertThat(NativeSaveCodec.encode(SaveKind.MANUAL, decoded)).isEqualTo(encoded);
        }

        // Negative rejections on wire JSON.
        var forces = new Forces(
                baseForces.localForces(),
                baseForces.garrisons().stream()
                        .filter(g -> !g.body().equals(mirach3) && !g.body().equals(home))
                        .toList(),
                foreigns,
                List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), fleet)),
                baseForces.localAllocator(),
                foreignAlloc,
                1L,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.Scheduled(new FactionId("morgrul"), 1, 90, ForeignForceMission.ASSAULT),
                List.of());
        byte[] encoded = NativeSaveCodec.encode(
                SaveKind.MANUAL, withPoliticsAndForces(base, base.strategic().politics(), forces));
        String fullComp = "[{\"attachments\":[1,2,3,4],\"count\":65535},"
                + "{\"attachments\":[0,0,0,65535],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[5,6,7,8],\"count\":12}]";
        String flat40 = "[" + String.join(",", Collections.nCopies(40, "0")) + "]";
        String sevenSlots = "[{\"attachments\":[1,2,3,4],\"count\":65535},"
                + "{\"attachments\":[0,0,0,65535],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[0,0,0,0],\"count\":0},"
                + "{\"attachments\":[5,6,7,8],\"count\":12}]";
        String nineSlots = fullComp.substring(0, fullComp.length() - 1) + ",{\"attachments\":[0,0,0,0],\"count\":0}]";

        List<Mutation> invalidMutations = List.of(
                new Mutation("\"activity\":\"dormant\"", "\"activity\":0"),
                new Mutation("\"activity\":\"dormant\"", "\"activity\":null"),
                new Mutation("\"activity\":\"stationed\"", "\"activity\":\"flying\""),
                new Mutation("\"mission\":\"stationed\"", "\"mission\":1"),
                new Mutation("\"mission\":\"stationed\"", "\"mission\":null"),
                new Mutation("\"mission\":\"assault\"", "\"mission\":\"raid\""),
                new Mutation("\"nextMission\":\"high-assault\"", "\"nextMission\":4"),
                new Mutation("\"nextMission\":\"high-assault\"", "\"nextMission\":null"),
                new Mutation("\"nextMission\":\"high-space-attack\"", "\"nextMission\":\"orbital\""),
                new Mutation("\"mission\":\"assault\",\"timer\":90", "\"mission\":2,\"timer\":90"),
                new Mutation("\"mission\":\"assault\",\"timer\":90", "\"mission\":null,\"timer\":90"),
                new Mutation("\"mission\":\"assault\",\"timer\":90", "\"mission\":\"unknown\",\"timer\":90"),
                new Mutation("\"activity\":\"dormant\"", "\"activity\":\"dormant\",\"extra\":1"),
                new Mutation(fullComp, flat40),
                new Mutation(fullComp, sevenSlots),
                new Mutation(fullComp, nineSlots),
                new Mutation("{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":null,\"count\":65535}"),
                new Mutation("{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"count\":65535}"),
                new Mutation(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[1,2,3],\"count\":65535}"),
                new Mutation(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[1,2,3,4,5],\"count\":65535}"),
                new Mutation("{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[1,2,3,4]}"),
                new Mutation(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}",
                        "{\"attachments\":[1,2,3,4],\"count\":65535,\"extra\":1}"),
                new Mutation(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[1,2,3,4],\"count\":null}"),
                new Mutation(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[1,2,3,4],\"count\":\"1\"}"),
                new Mutation("{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[1,2,3,4],\"count\":-1}"),
                new Mutation(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[1,2,3,4],\"count\":65536}"),
                new Mutation("{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[-1,2,3,4],\"count\":1}"),
                new Mutation(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[65536,2,3,4],\"count\":1}"),
                new Mutation(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}", "{\"attachments\":[\"1\",2,3,4],\"count\":1}"));
        for (Mutation mutation : invalidMutations) {
            byte[] mutated = rechecksum(encoded, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(mutated, CATALOGUE))
                    .as("Reject invalid V21c mutation: %s -> %s", mutation.from(), mutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Explicit null inside composition slot attachments array is rejected lexically before checksum check.
        String nullAttachment = new String(encoded, StandardCharsets.UTF_8)
                .replace(
                        "{\"attachments\":[1,2,3,4],\"count\":65535}",
                        "{\"attachments\":[null,2,3,4],\"count\":65535}");
        assertThatThrownBy(() -> NativeSaveCodec.decode(nullAttachment.getBytes(StandardCharsets.UTF_8), CATALOGUE))
                .as("Reject explicit null inside FleetComposition slot attachments array")
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec preserves canonical bytes/SHA-256 for spaceLocal.availability and rejects unknown actor keys and negative counts")
    void validatesLocalAvailabilityKeysCountsAndRoundTripDigest() {
        CampaignSnapshot base = sampleSnapshot(ImprovementSelections.allOff(), ContinuationKind.AWAITING_INPUT, 1);
        byte[] encoded1 = NativeSaveCodec.encode(SaveKind.MANUAL, base);
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(encoded1, CATALOGUE);
        byte[] encoded2 = NativeSaveCodec.encode(SaveKind.MANUAL, decoded.snapshot());

        assertThat(encoded2).isEqualTo(encoded1);
        assertThat(NativeSaveCodec.decode(encoded2, CATALOGUE).sha256()).isEqualTo(decoded.sha256());

        byte[] unknownActor = rechecksum(encoded1, new Mutation("\"bartender\":0", "\"unknown-actor\":0"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(unknownActor, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("LocalActor");

        byte[] negativeCount = rechecksum(encoded1, new Mutation("\"bartender\":0", "\"bartender\":-1"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(negativeCount, CATALOGUE))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("local availability");
    }

    private static OpeningRecords withLocalAvailability(OpeningRecords r, Map<LocalActor, Integer> overrides) {
        var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
        avail.putAll(r.localAvailability());
        avail.putAll(overrides);
        return new OpeningRecords(
                r.colonies(),
                r.deployments(),
                r.retainedConstructionPower(),
                r.candidateMemory(),
                r.researchWork(),
                r.queue(),
                r.pieceWork(),
                r.items(),
                avail);
    }
}
