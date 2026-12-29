package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.CivilNoticeEpisode;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityInstallation.Operation;
import org.openreunion.facilities.FacilityInstallation.Site;
import org.openreunion.facilities.FacilityInstallation.Work;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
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
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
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
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.RetainedEconomyState.ReconDetail;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.PendingLocalOffer;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class AntaresAndLeaguePersistenceTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId ANTARES = new SystemId("antares");
    private static final BodyRef AMNESTY_P5 = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef ANTARES_P1 = BodyRef.planet(ANTARES, 1);
    private static final BodyRef ANTARES_P2 = BodyRef.planet(ANTARES, 2);
    private static final BodyRef ANTARES_P3 = BodyRef.planet(ANTARES, 3);
    private static final BodyRef APOLLO = BodyRef.moon(AMNESTY, 5, 1);
    private static final FactionId ERAN = new FactionId("eran");
    private static final FactionId LISONIAN = new FactionId("lisonian");
    private static final FactionId UNDORLING = new FactionId("undorling");

    @Test
    @DisplayName(
            "NativeSaveCodec rejects missing, null, unknown, and out-of-range Antares/League story fields under closed RULE_SET_REVISION 1")
    void enforcesClosedStorySchemaValidation() {
        CampaignSnapshot base = basePreDestroySnapshot(ImprovementSelections.allOff());
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, base);

        for (String fieldSpec : List.of(
                "\"antaresWarned\":false",
                "\"antaresWarnTimer\":0",
                "\"antaresRescueTalkArmed\":false",
                "\"antaresDestroyed\":false",
                "\"antaresDestroyTimer\":0",
                "\"leagueFirstAttackDone\":false",
                "\"leagueFirstAttackTimer\":0")) {
            int colon = fieldSpec.indexOf(':');
            String keyOnly = fieldSpec.substring(0, colon + 1);
            String json = new String(encoded, StandardCharsets.UTF_8);
            Mutation missingMutation = json.contains(fieldSpec + ",")
                    ? new Mutation(fieldSpec + ",", "")
                    : new Mutation("," + fieldSpec, "");
            byte[] missing = rechecksum(encoded, missingMutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(missing, CATALOGUE))
                    .as("Missing story field %s", keyOnly)
                    .isInstanceOf(StrictJsonException.class);

            byte[] nullField = rechecksum(encoded, new Mutation(fieldSpec, keyOnly + "null"));
            assertThatThrownBy(() -> NativeSaveCodec.decode(nullField, CATALOGUE))
                    .as("Null story field %s", keyOnly)
                    .isInstanceOf(StrictJsonException.class);
        }

        byte[] extraField = rechecksum(
                encoded,
                new Mutation("\"leagueFirstAttackTimer\":0", "\"leagueFirstAttackTimer\":0,\"unexpectedFlag\":true"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(extraField, CATALOGUE)).isInstanceOf(StrictJsonException.class);

        for (String timerName : List.of("antaresWarnTimer", "antaresDestroyTimer", "leagueFirstAttackTimer")) {
            String baseToken = "\"" + timerName + "\":0";
            byte[] negative = rechecksum(encoded, new Mutation(baseToken, "\"" + timerName + "\":-1"));
            assertThatThrownBy(() -> NativeSaveCodec.decode(negative, CATALOGUE))
                    .as("Negative %s", timerName)
                    .isInstanceOf(StrictJsonException.class);

            byte[] tooHigh = rechecksum(encoded, new Mutation(baseToken, "\"" + timerName + "\":32768"));
            assertThatThrownBy(() -> NativeSaveCodec.decode(tooHigh, CATALOGUE))
                    .as("Over-max %s", timerName)
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips Antares/League clocks, Talk 9 choice-ready and locked replies, Bartender League tip, Eran rescue job, surviving/allied factions, and rejects invalid Talk 9 tuples")
    void roundTripsAntaresAndLeagueClocksTalk9SpaceLocalAndFactionStates() {
        CampaignSnapshot base = basePreDestroySnapshot(ImprovementSelections.allOff());
        StoryClockState activeClocks = StoryClockState.builder()
                .morgrulBeaten(true)
                .antaresWarned(true)
                .antaresWarnTimer(1042)
                .antaresRescueTalkArmed(false)
                .antaresDestroyed(false)
                .antaresDestroyTimer(18)
                .leagueFirstAttackDone(true)
                .leagueFirstAttackTimer(412)
                .build();

        Politics rescuedPolitics = base.strategic()
                .politics()
                .withoutCurrentHome(ERAN)
                .withRelation(LISONIAN, FactionRelation.ALLIED)
                .withRelation(ERAN, FactionRelation.ALLIED);
        Forces rescuedForces = base.strategic().forces().clearForeignForces(UNDORLING);
        for (BodyRef held : rescuedPolitics.bodiesOwnedBy(UNDORLING)) {
            rescuedForces = rescuedForces.withoutGarrison(held);
        }
        rescuedPolitics = rescuedPolitics.eliminateFaction(UNDORLING);
        var flags = Set.of(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID, SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED);
        var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
        avail.putAll(base.strategic().records().localAvailability());
        avail.put(LocalActor.ERAN, 2);

        OpeningRecords updatedRecords = withLocalAvailability(base.strategic().records(), avail);

        for (EranMissionTarget target : EranMissionTarget.values()) {
            SpaceLocalSnapshot slSnap = new SpaceLocalSnapshot(
                    List.of(new ActiveLocalJob.EranMission(77, target)), flags, Optional.empty(), List.of());
            SettledInteraction.AlienTalk rescueTalk = new SettledInteraction.AlienTalk(9, 3, true, 3, 4, 0);
            RetainedEconomyState baseEco = base.strategic().economy();
            RetainedEconomyState eco = new RetainedEconomyState(
                    baseEco.treasuryCarry(),
                    baseEco.remoteOres(),
                    baseEco.storageAlertState(),
                    baseEco.colonyDetails(),
                    baseEco.personnel(),
                    slSnap,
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
                    activeClocks,
                    rescueTalk,
                    "antares",
                    baseEco.starterTasks());
            CampaignSnapshot snap = replaceState(
                    base,
                    Context.DISK,
                    "ALIEN_TALK",
                    new StrategicState(rescuedPolitics, rescuedForces, updatedRecords, eco));
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
            CampaignSnapshot decoded =
                    NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
            assertThat(decoded).isEqualTo(snap);
            assertThat(decoded.ruleSetRevision()).isEqualTo(1);
            assertThat(decoded.strategic()
                            .politics()
                            .faction(ERAN)
                            .orElseThrow()
                            .alive())
                    .isTrue();
            assertThat(decoded.strategic()
                            .politics()
                            .faction(ERAN)
                            .orElseThrow()
                            .currentHome())
                    .isEmpty();
            assertThat(decoded.strategic()
                            .politics()
                            .faction(UNDORLING)
                            .orElseThrow()
                            .alive())
                    .isFalse();
            assertThat(decoded.strategic()
                            .politics()
                            .faction(UNDORLING)
                            .orElseThrow()
                            .currentHome())
                    .isEmpty();
        }

        Politics preRescuePolitics = base.strategic().politics().withRelation(ERAN, FactionRelation.NEUTRAL);
        SpaceLocalSnapshot emptySpaceLocal = new SpaceLocalSnapshot(List.of(), Set.of(), Optional.empty(), List.of());
        for (SettledInteraction.AlienTalk talk9 : List.of(
                new SettledInteraction.AlienTalk(9, 1, false, 0, 0, 0),
                new SettledInteraction.AlienTalk(9, 2, false, 0, 0, 0),
                new SettledInteraction.AlienTalk(9, 3, false, 0, 0, 0),
                new SettledInteraction.AlienTalk(9, 1, true, 1, 2, 2),
                new SettledInteraction.AlienTalk(9, 2, true, 2, 3, 3),
                new SettledInteraction.AlienTalk(9, 3, true, 4, 5, 0))) {
            RetainedEconomyState baseEco = base.strategic().economy();
            RetainedEconomyState eco = new RetainedEconomyState(
                    baseEco.treasuryCarry(),
                    baseEco.remoteOres(),
                    baseEco.storageAlertState(),
                    baseEco.colonyDetails(),
                    baseEco.personnel(),
                    emptySpaceLocal,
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
                    activeClocks,
                    talk9,
                    "antares",
                    baseEco.starterTasks());
            CampaignSnapshot snap = replaceState(
                    base,
                    Context.DISK,
                    "ALIEN_TALK",
                    new StrategicState(
                            preRescuePolitics,
                            base.strategic().forces(),
                            base.strategic().records(),
                            eco));
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
            assertThat(NativeSaveCodec.decode(encoded, CATALOGUE).snapshot()).isEqualTo(snap);
        }

        byte[] validTalkBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                replaceState(
                        base,
                        Context.DISK,
                        "ALIEN_TALK",
                        new StrategicState(
                                rescuedPolitics,
                                rescuedForces,
                                updatedRecords,
                                withInteraction(
                                        base.strategic().economy(),
                                        activeClocks,
                                        new SettledInteraction.AlienTalk(9, 3, true, 3, 4, 0)))));
        for (Mutation invalidTalk : List.of(
                new Mutation(
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":3,\"talkId\":9}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":4,\"nextMenuNumber\":0,\"phase\":\"choice-ready\",\"talkId\":9}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":3,\"talkId\":9}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":99,\"selectedQuestion\":3,\"talkId\":9}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":3,\"talkId\":9}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":2,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":3,\"talkId\":9}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":3,\"talkId\":9}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":4,\"talkId\":9}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":4,\"selectedQuestion\":3,\"talkId\":9}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":4,\"talkId\":9}"))) {
            byte[] bad = rechecksum(validTalkBytes, invalidTalk);
            assertThatThrownBy(() -> NativeSaveCodec.decode(bad, CATALOGUE))
                    .as("Invalid Talk 9 mutation %s", invalidTalk.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName(
            "Destroyed Antares admits preserved disease clocks, historical knowledge, TRADE_ROUTE_ENDED log, and hidden frozen routes")
    void admitsDestroyedAntaresHistoricalFactsAndFrozenTradeRoutes() {
        CampaignSnapshot base = baseDestroyedSnapshot(ImprovementSelections.allOff(), true, true, true);
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, base);
        CampaignSnapshot decoded = NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
        assertThat(decoded).isEqualTo(base);
        assertThat(decoded.strategic().economy().storyClocks().antaresDestroyed())
                .isTrue();
        assertThat(decoded.strategic().economy().selectedStarMapSystemId()).isEqualTo("antares");
        assertThat(decoded.strategic().economy().messages())
                .extracting(MessageLogEntry::kind, MessageLogEntry::bodyId, MessageLogEntry::detail)
                .containsExactly(Tuple.tuple(
                        "TRADE_ROUTE_ENDED", "antares.p2", new LocalisedText.Plain("waypoint-2-unavailable-fixture")));
        assertThat(decoded.strategic().forces().tradeRoutes()).hasSize(1);
    }

    @Test
    @DisplayName(
            "Destroyed Antares rejects every live operational reference across economy, politics, facilities, and forces")
    void rejectsOperationalAntaresReferencesWhenDestroyed() {
        CampaignSnapshot basePre = basePreDestroySnapshot(ImprovementSelections.allOff());

        // 1. selectedBody in antares
        assertRejectsOnAntaresDestroyedFlip(withSelectedBody(basePre, ANTARES_P1));

        // 2. ownership holding in antares
        assertRejectsOnAntaresDestroyedFlip(
                withPolitics(basePre, basePre.strategic().politics().claimBodyForPlayer(ANTARES_P1, false)));

        // 3. faction currentHome in antares
        var seedPolitics = NewGameSeedLoader.loadStandard(CATALOGUE).politics();
        assertRejectsOnAntaresDestroyedFlip(withPolitics(basePre, cleanHoldingsExcept(seedPolitics, ANTARES_P2)));

        // 4. facility installed on antares
        var facilitiesWithAntares = new ArrayList<>(basePre.facilities());
        facilitiesWithAntares.add(new FacilityEntry(
                2L,
                new FacilityInstallation(
                        new FacilityTypeId("command-centre"),
                        new FacilityInstallation.Site(ANTARES_P1, 2, 2),
                        new FacilityInstallation.Work(0, 10),
                        new FacilityInstallation.Operation(true, 100, 10, 0))));
        assertRejectsOnAntaresDestroyedFlip(replaceFacilities(basePre, facilitiesWithAntares, 2L));

        // 5. starterTasks referencing antares
        assertRejectsOnAntaresDestroyedFlip(withStarterTasksSnapshot(
                basePre,
                new Colony(
                        ANTARES_P1.toBodyId().value(), false, 0, 0, 0, "0000000000000000", ColonyHazardState.NONE, 12),
                new ColonyDetail(ANTARES_P1, 0, 0, 0, false, 0, 0, List.of(), true),
                ColonySetupTask.inactive(ANTARES_P1, List.of(false, true, false, false, false, false))));
        RetainedEconomyState baseEco = basePre.strategic().economy();

        // 6. remoteOres in antares
        var oresMap = new LinkedHashMap<>(baseEco.remoteOres());
        oresMap.put(ANTARES_P1, new OreStock(5, 0, 0, 0, 0, 0));
        assertRejectsOnAntaresDestroyedFlip(replaceEconomy(basePre, withRemoteOres(baseEco, oresMap)));

        // 7. storageAlertState in antares
        var alerts = new ArrayList<>(baseEco.storageAlertState());
        alerts.add(new StorageAlertState.Entry(ANTARES_P1, EnumSet.of(OreKind.DETOXIN), false));
        assertRejectsOnAntaresDestroyedFlip(replaceEconomy(basePre, withStorageAlerts(baseEco, alerts)));

        // 8. non-zero deployment on antares
        for (Deployment nonzero : List.of(
                new Deployment(ANTARES_P1.toBodyId().value(), 1, 0, SatelliteState.NONE, 0),
                new Deployment(ANTARES_P1.toBodyId().value(), 0, 1, SatelliteState.NONE, 0),
                new Deployment(ANTARES_P1.toBodyId().value(), 0, 0, SatelliteState.REGULAR, 0),
                new Deployment(ANTARES_P1.toBodyId().value(), 0, 0, SatelliteState.NONE, 1))) {
            assertRejectsOnAntaresDestroyedFlip(replaceDeployment(basePre, ANTARES_P1, nonzero));
        }

        // 9. retainedConstructionPower on antares
        var retainedPower = new LinkedHashMap<>(basePre.strategic().records().retainedConstructionPower());
        retainedPower.put(ANTARES_P1.toBodyId().value(), 15);
        assertRejectsOnAntaresDestroyedFlip(replaceRetainedPower(basePre, retainedPower));

        // 10. founded colony and active colonyDetail remainders/episodes on antares
        assertRejectsOnAntaresDestroyedFlip(replaceColony(
                basePre,
                new Colony(
                        ANTARES_P1.toBodyId().value(), true, 120, 10, 2, "403e000000000000", ColonyHazardState.NONE, 0),
                Optional.of(new ColonyDetail(
                        ANTARES_P1,
                        3,
                        1,
                        2,
                        true,
                        1,
                        0,
                        List.of(new CivilNoticeEpisode(CivilCondition.LOW_MORALE, 1, 0)),
                        false))));

        // 11. localForces in antares
        var antaresPlayerPolitics = basePre.strategic().politics().claimBodyForPlayer(ANTARES_P1, false);
        var baseForces = basePre.strategic().forces();
        var antaresLocal = new LocalForce(
                ANTARES_P1, "Antares Force", UnitCounts.zero(), UnitWeapons.zero(), 0, LocalForce.ZERO_ITEMS);
        Forces withAntaresLocal = new Forces(
                List.of(
                        baseForces.localForces().getFirst(),
                        new Entry<>(EntityId.of(EntityKind.LOCAL_FORCE, 99L), antaresLocal)),
                baseForces.garrisons(),
                baseForces.foreignForces(),
                baseForces.playerFleets(),
                99L,
                baseForces.foreignAllocators(),
                baseForces.playerFleetAllocator(),
                baseForces.fleetAccess(),
                baseForces.groupKindPermissions(),
                baseForces.pendingLaunch(),
                baseForces.tradeRoutes());
        assertRejectsOnAntaresDestroyedFlip(replaceState(
                basePre,
                basePre.admittedContext(),
                basePre.activeScreen(),
                new StrategicState(
                        antaresPlayerPolitics,
                        withAntaresLocal,
                        basePre.strategic().records(),
                        baseEco)));

        // 12. garrisons in antares
        var antaresForeignPolitics = basePre.strategic().politics().claimBodyForFaction(ANTARES_P1, ERAN, false);
        var garrisonsWithAntares = new ArrayList<>(baseForces.garrisons());
        garrisonsWithAntares.add(new Garrison(ANTARES_P1, UnitCounts.zero()));
        Forces withAntaresGarrison = new Forces(
                baseForces.localForces(),
                garrisonsWithAntares,
                baseForces.foreignForces(),
                baseForces.playerFleets(),
                baseForces.localAllocator(),
                baseForces.foreignAllocators(),
                baseForces.playerFleetAllocator(),
                baseForces.fleetAccess(),
                baseForces.groupKindPermissions(),
                baseForces.pendingLaunch(),
                baseForces.tradeRoutes());
        assertRejectsOnAntaresDestroyedFlip(replaceState(
                basePre,
                basePre.admittedContext(),
                basePre.activeScreen(),
                new StrategicState(
                        antaresForeignPolitics,
                        withAntaresGarrison,
                        basePre.strategic().records(),
                        baseEco)));

        // 13. foreignForces located in antares
        var updatedForeign = new ArrayList<Entry<ForeignForce>>();
        boolean replacedEran = false;
        for (Entry<ForeignForce> entry : baseForces.foreignForces()) {
            if (!replacedEran && ERAN.value().equals(entry.id().ownerScope())) {
                updatedForeign.add(new Entry<>(
                        entry.id(),
                        new ForeignForce(
                                Optional.of(ANTARES_P1),
                                ForeignForceMission.STATIONED,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                entry.value().units())));
                replacedEran = true;
            } else {
                updatedForeign.add(entry);
            }
        }
        assertThat(replacedEran).isTrue();
        Forces withAntaresForeign = new Forces(
                baseForces.localForces(),
                baseForces.garrisons(),
                updatedForeign,
                baseForces.playerFleets(),
                baseForces.localAllocator(),
                baseForces.foreignAllocators(),
                baseForces.playerFleetAllocator(),
                baseForces.fleetAccess(),
                baseForces.groupKindPermissions(),
                baseForces.pendingLaunch(),
                baseForces.tradeRoutes());
        assertRejectsOnAntaresDestroyedFlip(replaceState(
                basePre,
                basePre.admittedContext(),
                basePre.activeScreen(),
                new StrategicState(
                        basePre.strategic().politics(),
                        withAntaresForeign,
                        basePre.strategic().records(),
                        baseEco)));

        // 14. playerFleets targeting antares
        var antaresFleet = new PlayerFleet(
                "Scout 1",
                FleetKind.ARMY,
                FleetStatus.HYPERSPACE_JUMP,
                new FleetDestination.SystemStar(ANTARES),
                0,
                18,
                14,
                FleetComposition.empty(),
                FleetCargo.empty());
        Forces withAntaresFleet = new Forces(
                baseForces.localForces(),
                baseForces.garrisons(),
                baseForces.foreignForces(),
                List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), antaresFleet)),
                baseForces.localAllocator(),
                baseForces.foreignAllocators(),
                1L,
                true,
                List.of(true, true, false, false),
                new PendingForeignLaunch.None(),
                List.of());
        assertRejectsOnAntaresDestroyedFlip(replaceState(
                basePre,
                basePre.admittedContext(),
                basePre.activeScreen(),
                new StrategicState(
                        basePre.strategic().politics(),
                        withAntaresFleet,
                        basePre.strategic().records(),
                        baseEco)));

        // 15. active trade route stopping in antares when improvement.trade-routes is enabled
        var tradeImprovements = ImprovementSelections.of(List.of(Improvement.TRADE_ROUTES));
        CampaignSnapshot baseTradePre = basePreDestroySnapshot(tradeImprovements);
        EntityId tradeId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var tradeFleet = new PlayerFleet(
                "Trade Group 1",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                AMNESTY_P5,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        Forces withActiveAntaresRoute = new Forces(
                baseTradePre.strategic().forces().localForces(),
                baseTradePre.strategic().forces().garrisons(),
                baseTradePre.strategic().forces().foreignForces(),
                List.of(new Entry<>(tradeId, tradeFleet)),
                baseTradePre.strategic().forces().localAllocator(),
                baseTradePre.strategic().forces().foreignAllocators(),
                1L,
                true,
                List.of(true, true, false, false),
                new PendingForeignLaunch.None(),
                List.of(new TradeRoute(
                        tradeId, List.of(AMNESTY_P5, ANTARES_P2), 0, 1, TradeRoutePhase.DOCKED, 4, false)));
        assertRejectsOnAntaresDestroyedFlip(replaceState(
                baseTradePre,
                baseTradePre.admittedContext(),
                baseTradePre.activeScreen(),
                new StrategicState(
                        baseTradePre.strategic().politics(),
                        withActiveAntaresRoute,
                        baseTradePre.strategic().records(),
                        baseTradePre.strategic().economy())));
    }

    private static void assertRejectsOnAntaresDestroyedFlip(CampaignSnapshot validPreDestroy) {
        byte[] preBytes = NativeSaveCodec.encode(SaveKind.MANUAL, validPreDestroy);
        assertThat(NativeSaveCodec.decode(preBytes, CATALOGUE).snapshot()).isEqualTo(validPreDestroy);
        byte[] flipped = rechecksum(preBytes, new Mutation("\"antaresDestroyed\":false", "\"antaresDestroyed\":true"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(flipped, CATALOGUE))
                .as("Flipped antaresDestroyed=true invariant")
                .isInstanceOf(StrictJsonException.class);
    }

    private static CampaignSnapshot basePreDestroySnapshot(ImprovementSelections improvements) {
        return baseDestroyedSnapshot(improvements, false, false, false, false);
    }

    private static CampaignSnapshot baseDestroyedSnapshot(
            ImprovementSelections improvements,
            boolean selectAntaresOnMap,
            boolean includeFrozenTradeRoute,
            boolean includeTradeRouteEndedMsg) {
        return baseDestroyedSnapshot(
                improvements, true, selectAntaresOnMap, includeFrozenTradeRoute, includeTradeRouteEndedMsg);
    }

    private static CampaignSnapshot baseDestroyedSnapshot(
            ImprovementSelections improvements,
            boolean antaresDestroyed,
            boolean selectAntaresOnMap,
            boolean includeFrozenTradeRoute,
            boolean includeTradeRouteEndedMsg) {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var opening = seed.universe();
        var updatedSystems = new LinkedHashMap<>(opening.systems());
        updatedSystems.put(ANTARES, SystemKnowledge.EXPLORED);
        var updatedBodies = opening.bodies().stream()
                .map(entry -> entry.body().equals(ANTARES_P2) ? new BodyKnowledge(ANTARES_P2, true, 20, true) : entry)
                .toList();
        var universe = new UniverseKnowledge(opening.names(), updatedSystems, opening.planets(), updatedBodies);

        var homeFacility = List.of(new FacilityEntry(
                1L,
                new FacilityInstallation(
                        new FacilityTypeId("command-centre"),
                        new FacilityInstallation.Site(AMNESTY_P5, 1, 1),
                        new FacilityInstallation.Work(0, 10),
                        new FacilityInstallation.Operation(true, 900, 25, 0))));
        var inventions = new ArrayList<InventionEntry>(CATALOGUE.inventions().size());
        for (var inv : CATALOGUE.inventions()) {
            inventions.add(new InventionEntry(inv.id(), ResearchKnowledge.UNKNOWN, -1));
        }

        Politics cleanPolitics = cleanAntaresPolitics(seed.politics());
        Forces cleanForces = seed.forces()
                .instantiate(seed.politics().factions().stream()
                        .map(Politics.Faction::id)
                        .toList())
                .annihilateSystem(ANTARES, AMNESTY_P5, new DrawTapeRandom(List.of()));

        List<TradeRoute> routes = List.of();
        var playerFleets = new ArrayList<>(cleanForces.playerFleets());
        long nextFleetId = cleanForces.playerFleetAllocator();
        boolean fleetAccess = cleanForces.fleetAccess();
        if (includeFrozenTradeRoute) {
            EntityId tradeId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
            playerFleets.add(new Entry<>(
                    tradeId,
                    new PlayerFleet(
                            "Trade Group 1",
                            FleetKind.TRADE,
                            FleetStatus.DOCKED,
                            AMNESTY_P5,
                            0,
                            0,
                            0,
                            FleetComposition.empty(),
                            FleetCargo.empty())));
            routes = List.of(
                    new TradeRoute(tradeId, List.of(AMNESTY_P5, ANTARES_P2), 0, 1, TradeRoutePhase.DOCKED, 4, false));
            nextFleetId = 1L;
            fleetAccess = true;
        }
        cleanForces = new Forces(
                cleanForces.localForces(),
                cleanForces.garrisons(),
                cleanForces.foreignForces(),
                playerFleets,
                cleanForces.localAllocator(),
                cleanForces.foreignAllocators(),
                nextFleetId,
                fleetAccess,
                List.of(true, true, false, false),
                cleanForces.pendingLaunch(),
                routes);

        var cleanedColonies = seed.records().colonies().stream()
                .map(c -> c.body().startsWith("antares.")
                        ? new Colony(c.body(), false, 0, 0, 0, "0000000000000000", c.hazard(), 0)
                        : c)
                .toList();
        var cleanedDeployments = seed.records().deployments().stream()
                .map(d -> d.body().startsWith("antares.") ? new Deployment(d.body(), 0, 0, SatelliteState.NONE, 0) : d)
                .toList();
        var cleanRecords = new OpeningRecords(
                cleanedColonies,
                cleanedDeployments,
                seed.records().retainedConstructionPower(),
                seed.records().candidateMemory(),
                seed.records().researchWork(),
                seed.records().queue(),
                seed.records().pieceWork(),
                seed.records().items(),
                seed.records().localAvailability());

        StoryClockState clocks = StoryClockState.builder()
                .morgrulBeaten(true)
                .antaresWarned(antaresDestroyed)
                .antaresWarnTimer(0)
                .antaresRescueTalkArmed(false)
                .antaresDestroyed(antaresDestroyed)
                .antaresDestroyTimer(0)
                .leagueFirstAttackDone(antaresDestroyed)
                .leagueFirstAttackTimer(0)
                .build();
        List<ColonyDetail> details = antaresDestroyed
                ? List.of(new ColonyDetail(ANTARES_P2, 0, 0, 0, false, 0, 17, List.of(), false))
                : List.of();
        List<ReconDetail> recon =
                antaresDestroyed ? List.of(new ReconDetail(ANTARES_P2, 4, new DateSamples.Empty())) : List.of();
        List<MessageLogEntry> msgs = includeTradeRouteEndedMsg
                ? List.of(new MessageLogEntry(
                        2927,
                        8,
                        13,
                        23,
                        "TRADE_ROUTE_ENDED",
                        "antares.p2",
                        "Trade Group 1",
                        new LocalisedText.Plain("waypoint-2-unavailable-fixture"),
                        0))
                : List.of();

        RetainedEconomyState baseEco = RetainedEconomyState.empty();
        RetainedEconomyState eco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                Map.of(),
                List.of(),
                details,
                baseEco.personnel(),
                baseEco.spaceLocal(),
                Optional.empty(),
                AMNESTY_P5,
                "",
                false,
                0,
                recon,
                msgs,
                FleetListMode.LOCAL,
                "",
                "",
                clocks,
                new SettledInteraction.None(),
                selectAntaresOnMap ? "antares" : "amnesty",
                List.of());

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
                0,
                universe,
                homeFacility,
                1L,
                inventions,
                1L,
                new StrategicState(cleanPolitics, cleanForces, cleanRecords, eco));
    }

    private static Politics cleanAntaresPolitics(Politics politics) {
        Politics next = cleanHoldingsExcept(politics, null);
        for (Politics.Faction faction : politics.factions()) {
            if (faction.currentHome().isPresent()
                    && ANTARES.equals(faction.currentHome().get().system())) {
                next = next.withoutCurrentHome(faction.id());
            }
        }
        return next;
    }

    private static Politics cleanHoldingsExcept(Politics politics, BodyRef keepBody) {
        Politics next = politics;
        for (Politics.Holding holding : politics.ownership()) {
            if (ANTARES.equals(holding.body().system()) && !holding.body().equals(keepBody)) {
                next = next.withoutHolding(holding.body());
            }
        }
        return next;
    }

    private static OpeningRecords withLocalAvailability(OpeningRecords r, Map<LocalActor, Integer> availability) {
        return new OpeningRecords(
                r.colonies(),
                r.deployments(),
                r.retainedConstructionPower(),
                r.candidateMemory(),
                r.researchWork(),
                r.queue(),
                r.pieceWork(),
                r.items(),
                availability);
    }

    private static RetainedEconomyState withInteraction(
            RetainedEconomyState e, StoryClockState clocks, SettledInteraction interaction) {
        return new RetainedEconomyState(
                e.treasuryCarry(),
                e.remoteOres(),
                e.storageAlertState(),
                e.colonyDetails(),
                e.personnel(),
                e.spaceLocal(),
                e.lastDiscoveryDate(),
                e.selectedBody(),
                e.activeResearchId(),
                e.satelliteTheftDone(),
                e.satelliteTheftTimer(),
                e.reconDetails(),
                e.messages(),
                e.activeFleetListMode(),
                e.selectedMobileFleetId(),
                e.selectedPlanetForceId(),
                clocks,
                interaction,
                e.selectedStarMapSystemId(),
                e.starterTasks());
    }

    private static CampaignSnapshot withStarterTasksSnapshot(
            CampaignSnapshot base, Colony colony, ColonyDetail detail, ColonySetupTask task) {
        CampaignSnapshot withCol = replaceColony(base, colony, Optional.of(detail));
        return replaceEconomy(withCol, withStarterTasks(withCol.strategic().economy(), List.of(task)));
    }

    private static RetainedEconomyState withStarterTasks(RetainedEconomyState e, List<ColonySetupTask> tasks) {
        return new RetainedEconomyState(
                e.treasuryCarry(),
                e.remoteOres(),
                e.storageAlertState(),
                e.colonyDetails(),
                e.personnel(),
                e.spaceLocal(),
                e.lastDiscoveryDate(),
                e.selectedBody(),
                e.activeResearchId(),
                e.satelliteTheftDone(),
                e.satelliteTheftTimer(),
                e.reconDetails(),
                e.messages(),
                e.activeFleetListMode(),
                e.selectedMobileFleetId(),
                e.selectedPlanetForceId(),
                e.storyClocks(),
                e.interaction(),
                e.selectedStarMapSystemId(),
                tasks);
    }

    private static RetainedEconomyState withRemoteOres(RetainedEconomyState e, Map<BodyRef, OreStock> ores) {
        return new RetainedEconomyState(
                e.treasuryCarry(),
                ores,
                e.storageAlertState(),
                e.colonyDetails(),
                e.personnel(),
                e.spaceLocal(),
                e.lastDiscoveryDate(),
                e.selectedBody(),
                e.activeResearchId(),
                e.satelliteTheftDone(),
                e.satelliteTheftTimer(),
                e.reconDetails(),
                e.messages(),
                e.activeFleetListMode(),
                e.selectedMobileFleetId(),
                e.selectedPlanetForceId(),
                e.storyClocks(),
                e.interaction(),
                e.selectedStarMapSystemId(),
                e.starterTasks());
    }

    private static RetainedEconomyState withStorageAlerts(
            RetainedEconomyState e, List<StorageAlertState.Entry> alerts) {
        return new RetainedEconomyState(
                e.treasuryCarry(),
                e.remoteOres(),
                alerts,
                e.colonyDetails(),
                e.personnel(),
                e.spaceLocal(),
                e.lastDiscoveryDate(),
                e.selectedBody(),
                e.activeResearchId(),
                e.satelliteTheftDone(),
                e.satelliteTheftTimer(),
                e.reconDetails(),
                e.messages(),
                e.activeFleetListMode(),
                e.selectedMobileFleetId(),
                e.selectedPlanetForceId(),
                e.storyClocks(),
                e.interaction(),
                e.selectedStarMapSystemId(),
                e.starterTasks());
    }

    private static CampaignSnapshot withSelectedBody(CampaignSnapshot base, BodyRef selectedBody) {
        RetainedEconomyState e = base.strategic().economy();
        return replaceEconomy(
                base,
                new RetainedEconomyState(
                        e.treasuryCarry(),
                        e.remoteOres(),
                        e.storageAlertState(),
                        e.colonyDetails(),
                        e.personnel(),
                        e.spaceLocal(),
                        e.lastDiscoveryDate(),
                        selectedBody,
                        e.activeResearchId(),
                        e.satelliteTheftDone(),
                        e.satelliteTheftTimer(),
                        e.reconDetails(),
                        e.messages(),
                        e.activeFleetListMode(),
                        e.selectedMobileFleetId(),
                        e.selectedPlanetForceId(),
                        e.storyClocks(),
                        e.interaction(),
                        e.selectedStarMapSystemId(),
                        e.starterTasks()));
    }

    private static CampaignSnapshot withPolitics(CampaignSnapshot base, Politics politics) {
        return replaceState(
                base,
                base.admittedContext(),
                base.activeScreen(),
                new StrategicState(
                        politics,
                        base.strategic().forces(),
                        base.strategic().records(),
                        base.strategic().economy()));
    }

    private static CampaignSnapshot replaceFacilities(
            CampaignSnapshot base, List<FacilityEntry> facilities, long lastSeq) {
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
                facilities,
                lastSeq,
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                base.strategic());
    }

    private static CampaignSnapshot replaceDeployment(CampaignSnapshot base, BodyRef body, Deployment replacement) {
        String key = body.toBodyId().value();
        var updated = new ArrayList<Deployment>();
        boolean replaced = false;
        for (Deployment d : base.strategic().records().deployments()) {
            if (d.body().equals(key)) {
                updated.add(replacement);
                replaced = true;
            } else {
                updated.add(d);
            }
        }
        if (!replaced) {
            updated.add(replacement);
        }
        OpeningRecords r = base.strategic().records();
        return replaceState(
                base,
                base.admittedContext(),
                base.activeScreen(),
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces(),
                        new OpeningRecords(
                                r.colonies(),
                                updated,
                                r.retainedConstructionPower(),
                                r.candidateMemory(),
                                r.researchWork(),
                                r.queue(),
                                r.pieceWork(),
                                r.items(),
                                r.localAvailability()),
                        base.strategic().economy()));
    }

    private static CampaignSnapshot replaceRetainedPower(CampaignSnapshot base, Map<String, Integer> retained) {
        OpeningRecords r = base.strategic().records();
        return replaceState(
                base,
                base.admittedContext(),
                base.activeScreen(),
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces(),
                        new OpeningRecords(
                                r.colonies(),
                                r.deployments(),
                                retained,
                                r.candidateMemory(),
                                r.researchWork(),
                                r.queue(),
                                r.pieceWork(),
                                r.items(),
                                r.localAvailability()),
                        base.strategic().economy()));
    }

    private static CampaignSnapshot replaceColony(
            CampaignSnapshot base, Colony replacement, Optional<ColonyDetail> detailReplacement) {
        var updatedColonies =
                new ArrayList<Colony>(base.strategic().records().colonies().size() + 1);
        boolean replaced = false;
        for (Colony c : base.strategic().records().colonies()) {
            if (c.body().equals(replacement.body())) {
                updatedColonies.add(replacement);
                replaced = true;
            } else {
                updatedColonies.add(c);
            }
        }
        if (!replaced) {
            updatedColonies.add(replacement);
        }
        OpeningRecords r = base.strategic().records();
        RetainedEconomyState e = base.strategic().economy();
        var updatedDetails = new ArrayList<ColonyDetail>(e.colonyDetails());
        detailReplacement.ifPresent(updatedDetails::add);
        RetainedEconomyState nextEco = new RetainedEconomyState(
                e.treasuryCarry(),
                e.remoteOres(),
                e.storageAlertState(),
                updatedDetails,
                e.personnel(),
                e.spaceLocal(),
                e.lastDiscoveryDate(),
                e.selectedBody(),
                e.activeResearchId(),
                e.satelliteTheftDone(),
                e.satelliteTheftTimer(),
                e.reconDetails(),
                e.messages(),
                e.activeFleetListMode(),
                e.selectedMobileFleetId(),
                e.selectedPlanetForceId(),
                e.storyClocks(),
                e.interaction(),
                e.selectedStarMapSystemId(),
                e.starterTasks());
        return replaceState(
                base,
                base.admittedContext(),
                base.activeScreen(),
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces(),
                        new OpeningRecords(
                                updatedColonies,
                                r.deployments(),
                                r.retainedConstructionPower(),
                                r.candidateMemory(),
                                r.researchWork(),
                                r.queue(),
                                r.pieceWork(),
                                r.items(),
                                r.localAvailability()),
                        nextEco));
    }

    private static CampaignSnapshot replaceEconomy(CampaignSnapshot base, RetainedEconomyState eco) {
        return replaceState(
                base,
                base.admittedContext(),
                base.activeScreen(),
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces(),
                        base.strategic().records(),
                        eco));
    }

    private static CampaignSnapshot replaceState(
            CampaignSnapshot base, Context context, String screen, StrategicState strategic) {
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

    @Test
    @DisplayName("Destroyed Antares rejects active Talk 9 interactions and non-zero pre-destruction Antares clocks")
    void rejectsDestroyedAntaresWithActiveTalk9OrStoryClocks() {
        CampaignSnapshot base = baseDestroyedSnapshot(ImprovementSelections.allOff(), false, false, false);
        byte[] cleanBytes = NativeSaveCodec.encode(SaveKind.MANUAL, base);

        for (Mutation forbiddenClock : List.of(
                new Mutation("\"antaresRescueTalkArmed\":false", "\"antaresRescueTalkArmed\":true"),
                new Mutation("\"antaresWarnTimer\":0", "\"antaresWarnTimer\":50"),
                new Mutation("\"antaresDestroyTimer\":0", "\"antaresDestroyTimer\":10"))) {
            byte[] invalid = rechecksum(cleanBytes, forbiddenClock);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Destroyed Antares clock mutation %s", forbiddenClock.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        byte[] invalidTalk9 = rechecksum(
                cleanBytes,
                new Mutation(
                        "\"context\":{\"clock\":\"running\",\"screen\":\"command-room\"}",
                        "\"context\":{\"clock\":\"disk\",\"screen\":\"alien-talk\"}"),
                new Mutation(
                        "\"interaction\":{\"kind\":\"none\"}",
                        "\"interaction\":{\"kind\":\"alien-talk\",\"menuNumber\":3,\"phase\":\"choice-ready\",\"talkId\":9}"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(invalidTalk9, CATALOGUE))
                .as("Destroyed Antares cannot retain active Talk 9")
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec and SpaceLocalState enforce uniform PendingLocalOffer and Eran persistence invariants while round-tripping valid Eran Menu 5 locked reply")
    void roundTripsValidEranSpaceLocalOfferAndRejectsInvalidPendingOffersAndEranInvariants() {
        CampaignSnapshot base = basePreDestroySnapshot(ImprovementSelections.allOff());
        Politics bothHostile = base.strategic()
                .politics()
                .withRelation(LISONIAN, FactionRelation.HOSTILE)
                .withRelation(UNDORLING, FactionRelation.HOSTILE);
        var eranAvail = new EnumMap<LocalActor, Integer>(LocalActor.class);
        eranAvail.putAll(base.strategic().records().localAvailability());
        eranAvail.put(LocalActor.ERAN, 2);
        OpeningRecords readyRecords = withLocalAvailability(base.strategic().records(), eranAvail);

        var flagsMenu5Locked =
                Set.of(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID, SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED);
        SpaceLocalSnapshot validEranLockedSnap = new SpaceLocalSnapshot(
                List.of(new ActiveLocalJob.EranMission(138, EranMissionTarget.UNDORLING)),
                flagsMenu5Locked,
                Optional.of(new PendingLocalOffer(LocalActor.ERAN, 5, List.of(5, 6), true, 6, 6, 0, 0, 0L, 0, 0)),
                List.of());
        RetainedEconomyState baseEco = base.strategic().economy();
        RetainedEconomyState lockedEco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                baseEco.remoteOres(),
                baseEco.storageAlertState(),
                baseEco.colonyDetails(),
                baseEco.personnel(),
                validEranLockedSnap,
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
                new SettledInteraction.SpaceLocal(true),
                baseEco.selectedStarMapSystemId(),
                baseEco.starterTasks());
        CampaignSnapshot validLockedCampaign = replaceState(
                base,
                Context.RUNNING,
                "SPACE_LOCAL",
                new StrategicState(bothHostile, base.strategic().forces(), readyRecords, lockedEco));
        byte[] encodedValidLocked = NativeSaveCodec.encode(SaveKind.MANUAL, validLockedCampaign);
        assertThat(NativeSaveCodec.decode(encodedValidLocked, CATALOGUE).snapshot())
                .isEqualTo(validLockedCampaign);

        var flagsTipOnly = Set.of(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID);
        SpaceLocalSnapshot bartenderTipLocked = new SpaceLocalSnapshot(
                List.of(),
                flagsTipOnly,
                Optional.of(
                        new PendingLocalOffer(LocalActor.BARTENDER, 9, List.of(13, 14), true, 13, 15, 0, 0, 0L, 0, 0)),
                List.of());
        RetainedEconomyState bartenderEco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                baseEco.remoteOres(),
                baseEco.storageAlertState(),
                baseEco.colonyDetails(),
                baseEco.personnel(),
                bartenderTipLocked,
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
                new SettledInteraction.SpaceLocal(true),
                baseEco.selectedStarMapSystemId(),
                baseEco.starterTasks());
        CampaignSnapshot validBartenderCampaign = replaceState(
                base,
                Context.RUNNING,
                "SPACE_LOCAL",
                new StrategicState(bothHostile, base.strategic().forces(), readyRecords, bartenderEco));
        byte[] bartenderBytes = NativeSaveCodec.encode(SaveKind.MANUAL, validBartenderCampaign);
        assertThat(NativeSaveCodec.decode(bartenderBytes, CATALOGUE).snapshot()).isEqualTo(validBartenderCampaign);

        // Forged PendingLocalOffer states rejected directly by SpaceLocalState and NativeSaveCodec.
        Map<LocalActor, Integer> baseActorAvail = new LinkedHashMap<>();
        for (LocalActor actor : LocalActor.values()) {
            baseActorAvail.put(actor, 2);
        }
        Set<SpaceLocalFlag> emptyFlags = Set.of();
        for (PendingLocalOffer forgedOffer : List.of(
                new PendingLocalOffer(LocalActor.PIRATE, 4, List.of(1), false, 0, 0, 0, 0, 100_000L, 0, 6),
                new PendingLocalOffer(LocalActor.ERAN, 5, List.of(5, 5), false, 0, 0, 0, 0, 0L, 0, 0),
                new PendingLocalOffer(LocalActor.ERAN, 5, List.of(5, 6), false, 6, 0, 0, 0, 0L, 0, 0),
                new PendingLocalOffer(LocalActor.ERAN, 5, List.of(5, 6), false, 0, 6, 0, 0, 0L, 0, 0),
                new PendingLocalOffer(LocalActor.ERAN, 5, List.of(5, 6), false, 0, 0, 5, 0, 0L, 0, 0),
                new PendingLocalOffer(LocalActor.ERAN, 5, List.of(5, 6), true, 6, 99, 0, 0, 0L, 0, 0),
                new PendingLocalOffer(LocalActor.ERAN, 5, List.of(5, 6), true, 6, 6, 4, 0, 0L, 0, 0),
                new PendingLocalOffer(LocalActor.SPY, 6, List.of(99), false, 0, 0, 0, 0, 0L, 0, 0))) {
            assertThatThrownBy(() -> SpaceLocalState.restore(
                            baseActorAvail, emptyFlags, List.of(), List.of(), Optional.of(forgedOffer)))
                    .as("SpaceLocalState rejects forged offer %s", forgedOffer)
                    .isInstanceOf(IllegalArgumentException.class);
        }

        for (Mutation badLocked : List.of(
                new Mutation("\"questions\":[5,6]", "\"questions\":[5,5]"),
                new Mutation("\"replyLine\":6", "\"replyLine\":99"),
                new Mutation("\"nextMenuIndex\":0", "\"nextMenuIndex\":4"),
                new Mutation("\"eran\":2", "\"eran\":1"),
                new Mutation("\"target\":\"undorling\"", "\"target\":\"unknown\""),
                new Mutation(
                        "\"localFlags\":[\"bartender-league-tip-paid\",\"eran-league-mission-accepted\"]",
                        "\"localFlags\":[\"eran-league-mission-accepted\"]"),
                new Mutation(
                        "\"localFlags\":[\"bartender-league-tip-paid\",\"eran-league-mission-accepted\"]",
                        "\"localFlags\":[\"bartender-league-tip-paid\"]"))) {
            byte[] invalid = rechecksum(encodedValidLocked, badLocked);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid Eran locked mutation %s", badLocked.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Unanswered Eran Menu 5 rejects eran-league-mission-accepted, concurrent ERAN job, missing tip flag, or
        // non-hostile League.
        var flagsTipOnlyOpen = Set.of(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID);
        SpaceLocalSnapshot validEranOpenSnap = new SpaceLocalSnapshot(
                List.of(),
                flagsTipOnlyOpen,
                Optional.of(new PendingLocalOffer(LocalActor.ERAN, 5, List.of(5, 6), false, 0, 0, 0, 0, 0L, 0, 0)),
                List.of());
        RetainedEconomyState openEco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                baseEco.remoteOres(),
                baseEco.storageAlertState(),
                baseEco.colonyDetails(),
                baseEco.personnel(),
                validEranOpenSnap,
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
                new SettledInteraction.SpaceLocal(false),
                baseEco.selectedStarMapSystemId(),
                baseEco.starterTasks());
        CampaignSnapshot validOpenCampaign = replaceState(
                base,
                Context.RUNNING,
                "SPACE_LOCAL",
                new StrategicState(bothHostile, base.strategic().forces(), readyRecords, openEco));
        byte[] encodedOpen = NativeSaveCodec.encode(SaveKind.MANUAL, validOpenCampaign);
        assertThat(NativeSaveCodec.decode(encodedOpen, CATALOGUE).snapshot()).isEqualTo(validOpenCampaign);

        for (Mutation badOpen : List.of(
                new Mutation(
                        "\"localFlags\":[\"bartender-league-tip-paid\"]",
                        "\"localFlags\":[\"bartender-league-tip-paid\",\"eran-league-mission-accepted\"]"),
                new Mutation("\"localFlags\":[\"bartender-league-tip-paid\"]", "\"localFlags\":[]"),
                new Mutation(
                        "\"jobs\":[]",
                        "\"jobs\":[{\"kind\":\"eran-mission\",\"remainingHours\":50,\"target\":\"undorling\"}]"),
                new Mutation("\"eran\":2", "\"eran\":0"))) {
            byte[] invalid = rechecksum(encodedOpen, badOpen);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid Eran open mutation %s", badOpen.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        for (Politics nonHostileLeague : List.of(
                bothHostile.withRelation(LISONIAN, FactionRelation.NEUTRAL),
                bothHostile.withRelation(UNDORLING, FactionRelation.ALLIED))) {
            byte[] nonHostileBytes = NativeSaveCodec.encode(
                    SaveKind.MANUAL,
                    replaceState(
                            base,
                            Context.RUNNING,
                            "SPACE_LOCAL",
                            new StrategicState(
                                    nonHostileLeague, base.strategic().forces(), readyRecords, openEco)));
            assertThatThrownBy(() -> NativeSaveCodec.decode(nonHostileBytes, CATALOGUE))
                    .as("Reject non-hostile League relation on ERAN Menu 5 open state")
                    .isInstanceOf(StrictJsonException.class);
        }

        // Menu 2..4 replied must still have flags[5]=false.
        SpaceLocalSnapshot eranMenu2Locked = new SpaceLocalSnapshot(
                List.of(),
                flagsTipOnlyOpen,
                Optional.of(new PendingLocalOffer(LocalActor.ERAN, 2, List.of(2), true, 2, 3, 3, 0, 0L, 0, 0)),
                List.of());
        RetainedEconomyState menu2Eco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                baseEco.remoteOres(),
                baseEco.storageAlertState(),
                baseEco.colonyDetails(),
                baseEco.personnel(),
                eranMenu2Locked,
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
                new SettledInteraction.SpaceLocal(true),
                baseEco.selectedStarMapSystemId(),
                baseEco.starterTasks());
        byte[] encodedMenu2 = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                replaceState(
                        base,
                        Context.RUNNING,
                        "SPACE_LOCAL",
                        new StrategicState(bothHostile, base.strategic().forces(), readyRecords, menu2Eco)));
        byte[] badMenu2WithFlag5 = rechecksum(
                encodedMenu2,
                new Mutation(
                        "\"localFlags\":[\"bartender-league-tip-paid\"]",
                        "\"localFlags\":[\"bartender-league-tip-paid\",\"eran-league-mission-accepted\"]"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(badMenu2WithFlag5, CATALOGUE))
                .as("Eran Menu 2 replied must not already set eran-league-mission-accepted")
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips pre-destruction founded Antares 1 active starter, foundingPending Antares 3 inactive starter, and operating Apollo")
    void roundTripsPreDestructionAntaresAndApolloStartersAndCivilState() {
        CampaignSnapshot base = basePreDestroySnapshot(ImprovementSelections.allOff());
        var ownership = new ArrayList<>(base.strategic()
                .politics()
                .withoutHolding(ANTARES_P1)
                .withoutHolding(APOLLO)
                .ownership());
        ownership.add(new Politics.Holding(ANTARES_P1, new Politics.Player(), false));
        ownership.add(new Politics.Holding(APOLLO, new Politics.Player(), false));
        Politics withHoldings =
                new Politics(ownership, base.strategic().politics().factions());
        CampaignSnapshot withPol = withPolitics(base, withHoldings);

        var facilities = new ArrayList<>(withPol.facilities());
        facilities.add(new FacilityEntry(
                2L,
                new FacilityInstallation(
                        new FacilityTypeId("command-centre"),
                        new Site(ANTARES_P1, 1, 1),
                        new Work(0, 100),
                        new Operation(true, 900, 600, 100))));
        facilities.add(new FacilityEntry(
                3L,
                new FacilityInstallation(
                        new FacilityTypeId("command-centre"),
                        new Site(APOLLO, 1, 1),
                        new Work(0, 100),
                        new Operation(true, 900, 600, 100))));
        CampaignSnapshot withFacs = replaceFacilities(withPol, facilities, 3L);

        CampaignSnapshot withAntares3 = replaceColony(
                withFacs,
                new Colony(
                        ANTARES_P3.toBodyId().value(), false, 0, 0, 0, "0000000000000000", ColonyHazardState.NONE, 24),
                Optional.of(new ColonyDetail(ANTARES_P3, 0, 0, 0, false, 0, 0, List.of(), true)));
        CampaignSnapshot withApollo = replaceColony(
                withAntares3,
                new Colony(
                        APOLLO.toBodyId().value(),
                        true,
                        4_000,
                        20,
                        3,
                        "4049000000000000",
                        new ColonyHazardState.ActiveDisease(35),
                        0),
                Optional.of(new ColonyDetail(APOLLO, 5, 3, 7, false, 2, 6, List.of(), false)));
        CampaignSnapshot withAntares1 = replaceColony(
                withApollo,
                new Colony(
                        ANTARES_P1.toBodyId().value(),
                        true,
                        6_500,
                        20,
                        3,
                        "4049000000000000",
                        new ColonyHazardState.ActiveDisease(42),
                        0),
                Optional.of(new ColonyDetail(ANTARES_P1, 0, 0, 0, false, 0, 8, List.of(), false)));

        List<ColonySetupTask> starterTasks = List.of(
                new ColonySetupTask(ANTARES_P1, true, List.of(1, 0, 0, 0, 0, 0)),
                ColonySetupTask.inactive(ANTARES_P3, List.of(true, false, false, false, false, false)),
                new ColonySetupTask(APOLLO, true, List.of(4, 0, 0, 0, 0, 0)));
        CampaignSnapshot preDestructionRigSnapshot = replaceEconomy(
                withAntares1, withStarterTasks(withAntares1.strategic().economy(), starterTasks));

        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, preDestructionRigSnapshot);
        CampaignSnapshot decoded = NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
        assertThat(decoded).isEqualTo(preDestructionRigSnapshot);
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
