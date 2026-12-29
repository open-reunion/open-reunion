package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.ForeignStart;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.politics.Politics.Faction;
import org.openreunion.politics.Politics.Foreign;
import org.openreunion.politics.Politics.Holding;
import org.openreunion.politics.Politics.Player;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class JadeEncounterCoreTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId MIRACH = new SystemId("mirach");
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Planet JADE = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef JADE_M1 = BodyRef.moon(AMNESTY, 7, 1);
    private static final BodyRef JADE_M2 = BodyRef.moon(AMNESTY, 7, 2);
    private static final BodyRef JADE_M4 = BodyRef.moon(AMNESTY, 7, 4);
    private static final BodyRef JADE_M8 = BodyRef.moon(AMNESTY, 7, 8);
    private static final BodyRef.Planet MIRACH_3 = BodyRef.planet(MIRACH, 3);
    private static final InventionId COMMUNICATOR = new InventionId("communicator");

    @Test
    @DisplayName(
            "Multi-fleet Jade arrival runs MoonExploration, FirstContact, and line-5 ACKs with exact draws before Carrier continues")
    void multiFleetArrivalCommitsContactRelationCommunicatorAndStoryClocksInExactOrder() {
        TestRig rig = buildJadeRig(
                StoryClockState.builder().jaanosianSosTimer(6141).build(),
                6141,
                Map.of(JADE, PlanetKnowledge.DISCOVERED),
                Map.of(JADE, 0),
                true,
                0,
                List.of(travellingTradeFleet(JADE), travellingCarrierFleet(JADE)),
                new ReunionLcg32(7777L));

        assertThat(active(rig).economy().diplomacy().contactedFactions()).isEmpty();
        assertThat(active(rig).economy().diplomacy().visibleForeignFleets()).isEmpty();
        assertThat(sampledDeadline(rig)).isEqualTo(6141);

        // Advance 1 hour: Trade fleet arrives, Carrier still has leg2Work == 1 until resumption finishes
        advanceOneHour(rig);

        PendingNoticeView n1 = active(rig).pendingNotice();
        assertThat(n1).isInstanceOf(PendingNoticeView.MoonExploration.class);
        var moonNotice = (PendingNoticeView.MoonExploration) n1;
        assertThat(moonNotice.bodyId()).isEqualTo("amnesty.p7");
        assertThat(moonNotice.byCarrier()).isFalse();
        assertThat(relationOf(rig, JAANOSIAN)).isEqualTo(FactionRelation.UNCONTACTED);
        assertThat(active(rig).economy().fleets().playerFleets().get(0).status())
                .isEqualTo(FleetStatus.ORBITING);
        assertThat(active(rig).economy().fleets().playerFleets().get(1).leg2Work())
                .isEqualTo(1);

        // ACK MoonExploration -> yields FirstContact on the same fleet before Carrier advances
        assertApplied(rig, new GameCommand.AcknowledgeNotice(moonNotice.noticeId()));
        PendingNoticeView n2 = active(rig).pendingNotice();
        assertThat(n2).isInstanceOf(PendingNoticeView.FirstContact.class);
        var fc = (PendingNoticeView.FirstContact) n2;
        assertThat(fc.factionId()).isEqualTo("jaanosian");
        assertThat(fc.factionName()).isEqualTo(LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN));
        assertThat(fc.systemName()).isEqualTo("Amnesty");
        assertThat(fc.bodyId()).isEqualTo("amnesty.p7");
        LocalisedText expectedContact = LocalisedText.of(
                TextKey.NOTICE_FIRST_CONTACT_TRADE,
                Map.of("system", "Amnesty", "faction", LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN)));
        assertThat(fc.text()).isEqualTo(expectedContact);
        assertThat(relationOf(rig, JAANOSIAN)).isEqualTo(FactionRelation.UNCONTACTED);
        assertThat(active(rig).economy().diplomacy().contactedFactions()).isEmpty();
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().knowledge(COMMUNICATOR)))
                .isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(COMMUNICATOR)))
                .isEqualTo(-1);
        long drawsBeforeFirstContactAck = rig.random.drawCount();

        // Save request must defer while FirstContact is blocking
        CommandDispatchResult saveDuringContact = submit(rig, new GameCommand.RequestSave(1, "mid-contact"));
        assertThat(saveDuringContact).isInstanceOf(CommandDispatchResult.Applied.class);
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(1))).isEmpty();

        // Wrong noticeId is rejected without side effects or draws
        assertRejected(rig, new GameCommand.AcknowledgeNotice("notice#99999"));
        assertThat(rig.random.drawCount()).isEqualTo(drawsBeforeFirstContactAck);

        // ACK FirstContact -> commits relation=4, draws 1 for Communicator (20..39), yields StoryMessageLine(5)
        assertApplied(rig, new GameCommand.AcknowledgeNotice(fc.noticeId()));
        assertThat(relationOf(rig, JAANOSIAN)).isEqualTo(FactionRelation.NEUTRAL);
        assertThat(rig.random.drawCount()).isEqualTo(drawsBeforeFirstContactAck + 1);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().knowledge(COMMUNICATOR)))
                .isEqualTo(ResearchKnowledge.UNKNOWN);
        int commHours = rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(COMMUNICATOR));
        assertThat(commHours).isBetween(20, 39);
        assertThat(active(rig).economy().diplomacy().contactedFactions())
                .singleElement()
                .satisfies(cf -> {
                    assertThat(cf.factionId()).isEqualTo("jaanosian");
                    assertThat(cf.relation()).isEqualTo(FactionRelation.NEUTRAL);
                    assertThat(cf.alive()).isTrue();
                });

        PendingNoticeView n3 = active(rig).pendingNotice();
        assertThat(n3).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
        var line5 = (PendingNoticeView.StoryMessageLine) n3;
        assertThat(line5.lineNumber()).isEqualTo(5);
        assertThat(line5.subjectId()).isEqualTo("jaanosian");

        // Timers 1..4 are NOT yet initialised until line-5 ACK (though Step 4 decremented Timer3 6141 -> 6140 earlier
        // in the same hour)
        StoryClockState beforeLine5Ack = clocks(rig);
        assertThat(beforeLine5Ack.jaanosianMeeting1Timer()).isZero();
        assertThat(beforeLine5Ack.jaanosianSosTimer()).isEqualTo(6140);
        assertThat(sampledDeadline(rig)).isEqualTo(6141);
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(1))).isEmpty();

        // Duplicate ACK on stale FirstContact id is rejected
        assertRejected(rig, new GameCommand.AcknowledgeNotice(fc.noticeId()));

        // ACK StoryMessageLine(5) -> initialises Timer1..4 (4 draws), resumes Carrier, settles hour, services save
        long drawsBeforeLine5Ack = rig.random.drawCount();
        assertApplied(rig, new GameCommand.AcknowledgeNotice(line5.noticeId()));
        assertThat(rig.random.drawCount()).isEqualTo(drawsBeforeLine5Ack + 4);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active(rig).economy().fleets().playerFleets().get(1).status())
                .isEqualTo(FleetStatus.ORBITING);
        assertThat(active(rig).economy().fleets().playerFleets().get(1).leg2Work())
                .isZero();
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().knowledge(COMMUNICATOR)))
                .isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(sampledDeadline(rig)).isEqualTo(6141);

        StoryClockState settledClocks = clocks(rig);
        assertThat(settledClocks.jaanosianMeeting1Timer()).isBetween(650, 719);
        assertThat(settledClocks.jaanosianMeeting2Timer())
                .isBetween(settledClocks.jaanosianMeeting1Timer() + 720, settledClocks.jaanosianMeeting1Timer() + 769);
        assertThat(settledClocks.jaanosianSosTimer())
                .isBetween(
                        settledClocks.jaanosianMeeting2Timer() + 1220, settledClocks.jaanosianMeeting2Timer() + 1319);
        assertThat(settledClocks.jaanosianFallTimer())
                .isBetween(settledClocks.jaanosianSosTimer() + 100, settledClocks.jaanosianSosTimer() + 119);
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(1))).isPresent();
        assertThat(active(rig).economy().messages())
                .extracting(m -> m.kind())
                .contains("FLEET_ARRIVED", "FIRST_CONTACT", "MESSAGE_LINE");

        // Re-selecting Jade and advancing an ordinary settled hour never replays contact or resamples deadline
        assertApplied(rig, new GameCommand.SelectBody("amnesty.p7"));
        advanceOneHour(rig);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(sampledDeadline(rig)).isEqualTo(6141);
    }

    @Test
    @DisplayName(
            "Jaanosian moon arrival triggers contact whereas view selection, in-transit fleets, and Carriers do not")
    void jadeMoonArrivalTriggersContactWhileNegativeControlsDoNot() {
        // Control 1: Arrival at Jaanosian-owned moon amnesty.p7.m1
        TestRig moonRig = buildJadeRig(
                StoryClockState.empty(),
                6200,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(JADE_M1, 0),
                true,
                0,
                List.of(travellingTradeFleet(JADE_M1)),
                new ReunionLcg32(101L));
        advanceOneHour(moonRig);
        PendingNoticeView moonContact = active(moonRig).pendingNotice();
        assertThat(moonContact).isInstanceOf(PendingNoticeView.FirstContact.class);
        assertThat(((PendingNoticeView.FirstContact) moonContact).bodyId()).isEqualTo("amnesty.p7.m1");

        // Control 2: Selecting Jade view, in-transit fleet (leg2Work=3 -> 2), and Carrier arrival at Jade
        TestRig controlRig = buildJadeRig(
                StoryClockState.empty(),
                6200,
                Map.of(JADE, PlanetKnowledge.DISCOVERED),
                Map.of(JADE, 0),
                true,
                0,
                List.of(
                        new PlayerFleet(
                                "Transit 1",
                                FleetKind.TRADE,
                                FleetStatus.IN_TRANSIT,
                                JADE,
                                0,
                                0,
                                25,
                                FleetComposition.empty(),
                                FleetCargo.empty()),
                        travellingCarrierFleet(JADE)),
                new ReunionLcg32(202L));

        assertApplied(controlRig, new GameCommand.SelectBody("amnesty.p7"));
        assertThat(active(controlRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(relationOf(controlRig, JAANOSIAN)).isEqualTo(FactionRelation.UNCONTACTED);

        advanceOneHour(controlRig);
        PendingNoticeView carrierMoonNotice = active(controlRig).pendingNotice();
        assertThat(carrierMoonNotice).isInstanceOf(PendingNoticeView.MoonExploration.class);
        assertThat(((PendingNoticeView.MoonExploration) carrierMoonNotice).byCarrier())
                .isTrue();
        assertApplied(
                controlRig,
                new GameCommand.AcknowledgeNotice(((PendingNoticeView.MoonExploration) carrierMoonNotice).noticeId()));

        assertThat(active(controlRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(relationOf(controlRig, JAANOSIAN)).isEqualTo(FactionRelation.UNCONTACTED);
        assertThat(active(controlRig).economy().diplomacy().contactedFactions()).isEmpty();
        assertThat(active(controlRig).economy().fleets().playerFleets().get(0).leg2Work())
                .isEqualTo(14);
    }

    @Test
    @DisplayName(
            "Opening pressure expiry before contact emits line 6, arms and decrements Fall in the same hour, retargets Morgrul Force 1, and executes silent Fall")
    void openingPressureExpiryLeadsToSameHourFallDecrementAndSilentFallElimination() {
        TestRig rig = buildJadeRig(
                StoryClockState.builder().jaanosianSosTimer(1).build(),
                6141,
                Map.of(JADE, PlanetKnowledge.HIDDEN),
                Map.of(JADE, 0),
                true,
                0,
                List.of(),
                new ReunionLcg32(303L));

        // Opening pressure expiry hour (Timer3: 1 -> 0 while relation == 0)
        advanceOneHour(rig);
        PendingNoticeView n1 = active(rig).pendingNotice();
        assertThat(n1).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
        var line6 = (PendingNoticeView.StoryMessageLine) n1;
        assertThat(line6.lineNumber()).isEqualTo(6);
        assertThat(line6.subjectId()).isEqualTo("jaanosian");

        StoryClockState beforeAck = clocks(rig);
        assertThat(beforeAck.jaanosianSosDone()).isFalse();
        assertThat(beforeAck.jaanosianSosTimer()).isZero();
        assertThat(beforeAck.jaanosianFallTimer()).isZero();
        ForeignForce morgrulBeforeAck = rig.lock.supplyLocked(() -> rig.campaign
                .diagnostics()
                .strategic()
                .forces()
                .foreignForce(MORGRUL, 1)
                .orElseThrow());
        assertThat(morgrulBeforeAck.location()).contains(MIRACH_3);

        // ACK line 6: draws fallTimer (1) + retarget travel (1) + hourly staff passive exp for 2 hired staff (2) = 4
        // draws
        long drawsBeforeAck = rig.random.drawCount();
        assertApplied(rig, new GameCommand.AcknowledgeNotice(line6.noticeId()));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(rig.random.drawCount()).isEqualTo(drawsBeforeAck + 4);

        StoryClockState afterAck = clocks(rig);
        assertThat(afterAck.jaanosianSosDone()).isTrue();
        assertThat(afterAck.jaanosianFallDone()).isFalse();
        assertThat(afterAck.jaanosianFallTimer()).isBetween(199, 248);

        ForeignForce morgrulAfterAck = rig.lock.supplyLocked(() -> rig.campaign
                .diagnostics()
                .strategic()
                .forces()
                .foreignForce(MORGRUL, 1)
                .orElseThrow());
        assertThat(morgrulAfterAck.location()).contains(JADE);
        assertThat(morgrulAfterAck.activity()).isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(morgrulAfterAck.travel()).isBetween(50, 69);

        // Advance until 1 hour remaining on Fall
        int remainingBeforeFall = afterAck.jaanosianFallTimer();
        for (int i = 0; i < remainingBeforeFall - 1; i++) {
            advanceOneHour(rig);
            assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        }
        assertThat(clocks(rig).jaanosianFallTimer()).isEqualTo(1);
        assertThat(active(rig).storyGrade()).isEqualTo(1);

        // Final hour executes SILENT Fall (no line 11 modal, no message log line 11)
        long drawsBeforeFall = rig.random.drawCount();
        advanceOneHour(rig);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active(rig).storyGrade()).isEqualTo(2);
        // 1 (pop) + 16 (Race3Stores + Race3StoresEarly) + 3 (attack1, device, attack2 timers) + 2 (hourly staff exp) =
        // 22 draws
        assertThat(rig.random.drawCount()).isEqualTo(drawsBeforeFall + 22);

        Politics postFallPolitics = rig.lock.supplyLocked(
                () -> rig.campaign.diagnostics().strategic().politics());
        Forces postFallForces = rig.lock.supplyLocked(
                () -> rig.campaign.diagnostics().strategic().forces());
        Faction deadJaanosian = postFallPolitics.faction(JAANOSIAN).orElseThrow();
        assertThat(deadJaanosian.alive()).isFalse();
        assertThat(deadJaanosian.relation()).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(deadJaanosian.currentHome()).isEmpty();
        assertThat(postFallPolitics.bodiesOwnedBy(JAANOSIAN)).isEmpty();
        assertThat(postFallForces.foreignForce(JAANOSIAN, 1)).isEmpty();
        for (BodyRef jBody : List.of(JADE_M1, JADE_M2, JADE_M4, JADE_M8)) {
            assertThat(postFallPolitics.ownerOf(jBody)).isEmpty();
            assertThat(postFallForces.garrisonAt(jBody)).isEmpty();
        }

        // Morgrul claimed Jade with population, stats, disease preservation (90), and early garrison
        assertThat(postFallPolitics.ownerOf(JADE)).contains(new Foreign(MORGRUL));
        assertThat(active(rig).economy().diplomacy().contactedFactions()).isEmpty();
        OpeningRecords.Colony jadeColony =
                rig.lock.supplyLocked(() -> rig.campaign.diagnostics().strategic().records().colonies().stream()
                        .filter(c -> c.body().equals("amnesty.p7"))
                        .findFirst()
                        .orElseThrow());
        assertThat(jadeColony.founded()).isTrue();
        assertThat(jadeColony.population()).isBetween(2000, 4999);
        assertThat(jadeColony.development()).isEqualTo(20);
        assertThat(jadeColony.tax()).isEqualTo(3);
        assertThat(Double.longBitsToDouble(Long.parseUnsignedLong(jadeColony.morale(), 16)))
                .isEqualTo(30.0);
        assertThat(jadeColony.hazard()).isEqualTo(new ColonyHazardState.ActiveDisease(90));

        UnitCounts jadeGarrison = postFallForces.garrisonAt(JADE).orElseThrow().units();
        assertThat(jadeGarrison.counts().get(UnitClass.HUNTER)).isBetween(10, 14);
        assertThat(jadeGarrison.counts().get(UnitClass.STARFIGHTER)).isBetween(3, 5);
        assertThat(jadeGarrison.counts().get(UnitClass.TROOPER)).isBetween(10, 19);
        assertThat(jadeGarrison.counts().get(UnitClass.BATTLE_TANK)).isBetween(0, 4);

        StoryClockState afterFall = clocks(rig);
        assertThat(afterFall.jaanosianFallDone()).isTrue();
        assertThat(afterFall.jaanosianFallTimer()).isZero();
        assertThat(afterFall.morgrulAttack1Timer()).isBetween(600, 649);
        assertThat(afterFall.deviceRevealTimer()).isBetween(300, 349);
        assertThat(afterFall.morgrulAttack2Timer()).isBetween(1800, 1999);
    }

    @Test
    @DisplayName(
            "Post-contact meeting1 enforces hired Developer guard while meeting2 updates Done2 and contacted Fall emits line 11 before elimination")
    void postContactTimersEnforceDeveloperGuardAndContactedFallEmitsLine11() {
        TestRig noDevRig = buildJadeRig(
                StoryClockState.builder()
                        .jaanosianMeeting1Timer(1)
                        .jaanosianMeeting2Timer(2)
                        .jaanosianSosTimer(50)
                        .jaanosianFallTimer(4)
                        .build(),
                6100,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(JADE, 40),
                false,
                4,
                List.of(),
                new ReunionLcg32(404L));

        // Without Developer hired: Timer1 stays 1, Timer2 ticks 2 -> 1, Timer4 ticks 4 -> 3
        advanceOneHour(noDevRig);
        assertThat(active(noDevRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(clocks(noDevRig).jaanosianMeeting1Timer()).isEqualTo(1);
        assertThat(clocks(noDevRig).jaanosianMeeting2Timer()).isEqualTo(1);
        assertThat(clocks(noDevRig).jaanosianFallTimer()).isEqualTo(3);

        // Second rig WITH Developer hired: Timer1 fires line 6 on hour 1, Timer2 fires line 6 on hour 2, contacted Fall
        // fires line 11 on hour 3
        TestRig withDevRig = buildJadeRig(
                StoryClockState.builder()
                        .jaanosianMeeting1Timer(1)
                        .jaanosianMeeting2Timer(2)
                        .jaanosianSosTimer(50)
                        .jaanosianFallTimer(3)
                        .build(),
                6100,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(JADE, 40),
                true,
                4,
                List.of(),
                new ReunionLcg32(505L));

        advanceOneHour(withDevRig);
        PendingNoticeView m1Notice = active(withDevRig).pendingNotice();
        assertThat(m1Notice).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
        assertThat(((PendingNoticeView.StoryMessageLine) m1Notice).lineNumber()).isEqualTo(6);
        assertApplied(
                withDevRig,
                new GameCommand.AcknowledgeNotice(((PendingNoticeView.StoryMessageLine) m1Notice).noticeId()));
        assertThat(clocks(withDevRig).jaanosianMeeting1Timer()).isZero();
        assertThat(clocks(withDevRig).jaanosianMeeting2Timer()).isEqualTo(1);

        advanceOneHour(withDevRig);
        PendingNoticeView m2Notice = active(withDevRig).pendingNotice();
        assertThat(m2Notice).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
        assertThat(((PendingNoticeView.StoryMessageLine) m2Notice).lineNumber()).isEqualTo(6);
        assertThat(clocks(withDevRig).jaanosianMeeting2Done()).isTrue();
        assertApplied(
                withDevRig,
                new GameCommand.AcknowledgeNotice(((PendingNoticeView.StoryMessageLine) m2Notice).noticeId()));

        // Third hour: Timer4 reaches 0 while relation == 4 (> 0) -> line 11 notice precedes elimination
        advanceOneHour(withDevRig);
        PendingNoticeView fallNotice = active(withDevRig).pendingNotice();
        assertThat(fallNotice).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
        assertThat(((PendingNoticeView.StoryMessageLine) fallNotice).lineNumber())
                .isEqualTo(11);
        assertThat(relationOf(withDevRig, JAANOSIAN)).isEqualTo(FactionRelation.NEUTRAL);
        assertThat(active(withDevRig).storyGrade()).isEqualTo(1);

        assertApplied(
                withDevRig,
                new GameCommand.AcknowledgeNotice(((PendingNoticeView.StoryMessageLine) fallNotice).noticeId()));
        assertThat(active(withDevRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(relationOf(withDevRig, JAANOSIAN)).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(active(withDevRig).storyGrade()).isEqualTo(2);
    }

    @Test
    @DisplayName(
            "ColonyEconomyView redacts foreign stats, InfoLevel thresholds, cockpit restriction, and zoomed foreign fleets")
    void projectionRedactsForeignDetailsAndExposesZoomedFleetsOnlyWhenStationed() {
        // Info 29: foreign population, name, colony flag all hidden; cockpitRestricted false for Jaanosian Jade
        TestRig info29 = buildJadeRig(
                StoryClockState.empty(),
                6100,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(JADE, 29),
                true,
                0,
                List.of(),
                new ReunionLcg32(1L));
        BodyEconomyView jade29 = active(info29).economy().body("amnesty.p7").orElseThrow();
        assertThat(jade29.cockpitRestrictedArea()).isFalse();
        assertThat(jade29.visibleOwnerOrdinal()).isZero();
        assertThat(jade29.visibleOwnerDisplayName()).isEqualTo(LocalisedText.NONE);
        assertThat(jade29.population()).isZero();
        assertThat(jade29.development()).isZero();
        assertThat(jade29.founded()).isFalse();
        assertThat(jade29.alienColonyVisible()).isFalse();
        assertThat(jade29.starMapOwnerFlag()).isZero();
        assertThat(active(info29).economy().diplomacy().visibleForeignFleets()).isEmpty();

        // Info 30: FAJ13 / ownerFlag 1 / still not alienColonyVisible (>30)
        TestRig info30 = buildJadeRig(
                StoryClockState.empty(),
                6100,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(JADE, 30),
                true,
                0,
                List.of(),
                new ReunionLcg32(1L));
        BodyEconomyView jade30 = active(info30).economy().body("amnesty.p7").orElseThrow();
        assertThat(jade30.visibleOwnerOrdinal()).isEqualTo(13);
        assertThat(jade30.starMapOwnerFlag()).isEqualTo(1);
        assertThat(jade30.alienColonyVisible()).isFalse();
        assertThat(jade30.population()).isZero();

        // Info 40 + orbiting player fleet: reveals Jaanosians ordinal 2, flag 3, stats, and Jaanosian Fleet 1
        TestRig info40 = buildJadeRig(
                StoryClockState.empty(),
                6100,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(JADE, 40),
                true,
                4,
                List.of(new PlayerFleet(
                        "Scout",
                        FleetKind.TRADE,
                        FleetStatus.ORBITING,
                        JADE,
                        0,
                        0,
                        0,
                        FleetComposition.empty(),
                        FleetCargo.empty())),
                new ReunionLcg32(1L));
        BodyEconomyView jade40 = active(info40).economy().body("amnesty.p7").orElseThrow();
        assertThat(jade40.visibleOwnerOrdinal()).isEqualTo(2);
        assertThat(jade40.visibleOwnerDisplayName()).isEqualTo(LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN));
        assertThat(jade40.starMapOwnerFlag()).isEqualTo(3);
        assertThat(jade40.alienColonyVisible()).isTrue();
        assertThat(jade40.population()).isEqualTo(30_000);
        assertThat(jade40.development()).isEqualTo(40);
        assertThat(jade40.hasAlienSurfaceOverlay()).isTrue();
        assertThat(jade40.visibleAlienGarrison()).isEmpty();
        assertThat(active(info40).economy().diplomacy().visibleForeignFleets())
                .singleElement()
                .satisfies(f -> {
                    assertThat(f.factionId()).isEqualTo("jaanosian");
                    assertThat(f.factionDisplayName()).isEqualTo(LocalisedText.of(TextKey.FACTION_SINGULAR_JAANOSIAN));
                    assertThat(f.forceNumber()).isEqualTo(1);
                    assertThat(f.bodyId()).isEqualTo("amnesty.p7");
                });
    }

    @Test
    @DisplayName(
            "Morgrul Force 1 retargeted on SOS expiry counts down travel hourly, becomes visible, and triggers FirstContact on arrival")
    void foreignForceTravelDecrementsHourlyAndTriggersFirstContactOnArrival() {
        TestRig sosRig = buildJadeRig(
                StoryClockState.builder().jaanosianSosTimer(1).build(),
                6141,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(JADE, 40),
                true,
                0,
                List.of(),
                new ReunionLcg32(606L));

        advanceOneHour(sosRig);
        var line6 = (PendingNoticeView.StoryMessageLine) active(sosRig).pendingNotice();
        assertApplied(sosRig, new GameCommand.AcknowledgeNotice(line6.noticeId()));

        ForeignForce initialTransit = sosRig.lock.supplyLocked(() -> sosRig.campaign
                .diagnostics()
                .strategic()
                .forces()
                .foreignForce(MORGRUL, 1)
                .orElseThrow());
        int travelHours = initialTransit.travel();
        assertThat(initialTransit.activity()).isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(travelHours).isBetween(50, 69);

        // One hour less than travelHours keeps Morgrul Force 1 in transit and hidden from zoomed Star Map fleets
        for (int h = 0; h < travelHours - 1; h++) {
            advanceOneHour(sosRig);
        }
        ForeignForce beforeArrival = sosRig.lock.supplyLocked(() -> sosRig.campaign
                .diagnostics()
                .strategic()
                .forces()
                .foreignForce(MORGRUL, 1)
                .orElseThrow());
        assertThat(beforeArrival.activity()).isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(beforeArrival.travel()).isEqualTo(1);

        // Next hour completes Morgrul Force 1 transit -> activity == 1, travel == 0, visible once scout is in orbit
        advanceOneHour(sosRig);
        ForeignForce arrived = sosRig.lock.supplyLocked(() -> sosRig.campaign
                .diagnostics()
                .strategic()
                .forces()
                .foreignForce(MORGRUL, 1)
                .orElseThrow());
        assertThat(arrived.activity()).isEqualTo(ForeignForceActivity.STATIONED);
        assertThat(arrived.travel()).isZero();
        assertThat(arrived.location()).contains(JADE);

        // Second rig: stationary non-carrier player Trade fleet orbiting Jade meets arriving Morgrul Force 1 ->
        // FirstContact("morgrul", "amnesty.p7") + visibleForeignFleets()
        TestRig arrivalContactRig = buildJadeRig(
                StoryClockState.builder()
                        .jaanosianSosDone(true)
                        .jaanosianFallTimer(200)
                        .build(),
                6141,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(JADE, 40),
                true,
                0,
                List.of(new PlayerFleet(
                        "Scout",
                        FleetKind.TRADE,
                        FleetStatus.ORBITING,
                        JADE,
                        0,
                        0,
                        0,
                        FleetComposition.empty(),
                        FleetCargo.empty())),
                new ForeignForce(
                        Optional.of(JADE),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.IN_TRANSIT,
                        ForeignForceMission.NONE,
                        2,
                        0,
                        unitCounts(6, 0, 3, 0)),
                new ReunionLcg32(607L));

        advanceOneHour(arrivalContactRig);
        assertThat(active(arrivalContactRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active(arrivalContactRig).economy().diplomacy().visibleForeignFleets())
                .noneMatch(f -> "morgrul".equals(f.factionId()));

        advanceOneHour(arrivalContactRig);
        assertThat(active(arrivalContactRig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
                    assertThat(fc.factionId()).isEqualTo("morgrul");
                    assertThat(fc.bodyId()).isEqualTo("amnesty.p7");
                });
        var fcNotice =
                (PendingNoticeView.FirstContact) active(arrivalContactRig).pendingNotice();
        assertApplied(arrivalContactRig, new GameCommand.AcknowledgeNotice(fcNotice.noticeId()));
        assertThat(active(arrivalContactRig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(5);
                    assertThat(line.subjectId()).isEqualTo("morgrul");
                });
        var msg5 =
                (PendingNoticeView.StoryMessageLine) active(arrivalContactRig).pendingNotice();
        assertApplied(arrivalContactRig, new GameCommand.AcknowledgeNotice(msg5.noticeId()));
        assertThat(relationOf(arrivalContactRig, MORGRUL)).isEqualTo(FactionRelation.HOSTILE);
        assertThat(active(arrivalContactRig).economy().diplomacy().visibleForeignFleets())
                .anySatisfy(f -> {
                    assertThat(f.factionId()).isEqualTo("morgrul");
                    assertThat(f.forceNumber()).isEqualTo(1);
                    assertThat(f.bodyId()).isEqualTo("amnesty.p7");
                });
    }

    @Test
    @DisplayName(
            "Post-Fall Jade arrival contacts Morgrul at relation 2 without scheduling Communicator and FactionPresentationCatalogue locks exact faction names")
    void postFallJadeArrivalTriggersMorgrulContactAtRelationTwoAndLocksFactionCatalogue() {
        // Lock canonical plural and singular faction presentation TextKeys across all 11 alien factions.
        Map<String, TextKey> expectedPlurals = Map.ofEntries(
                Map.entry("jaanosian", TextKey.FACTION_PLURAL_JAANOSIAN),
                Map.entry("morgrul", TextKey.FACTION_PLURAL_MORGRUL),
                Map.entry("kall", TextKey.FACTION_PLURAL_KALL),
                Map.entry("phelonian", TextKey.FACTION_PLURAL_PHELONIAN),
                Map.entry("eran", TextKey.FACTION_PLURAL_ERAN),
                Map.entry("lisonian", TextKey.FACTION_PLURAL_LISONIAN),
                Map.entry("undorling", TextKey.FACTION_PLURAL_UNDORLING),
                Map.entry("hirachi", TextKey.FACTION_PLURAL_HIRACHI),
                Map.entry("druedian", TextKey.FACTION_PLURAL_DRUEDIAN),
                Map.entry("syonian", TextKey.FACTION_PLURAL_SYONIAN),
                Map.entry("earthling", TextKey.FACTION_PLURAL_EARTHLING));
        Map<String, TextKey> expectedSingulars = Map.ofEntries(
                Map.entry("jaanosian", TextKey.FACTION_SINGULAR_JAANOSIAN),
                Map.entry("morgrul", TextKey.FACTION_SINGULAR_MORGRUL),
                Map.entry("kall", TextKey.FACTION_SINGULAR_KALL),
                Map.entry("phelonian", TextKey.FACTION_SINGULAR_PHELONIAN),
                Map.entry("eran", TextKey.FACTION_SINGULAR_ERAN),
                Map.entry("lisonian", TextKey.FACTION_SINGULAR_LISONIAN),
                Map.entry("undorling", TextKey.FACTION_SINGULAR_UNDORLING),
                Map.entry("hirachi", TextKey.FACTION_SINGULAR_HIRACHI),
                Map.entry("druedian", TextKey.FACTION_SINGULAR_DRUEDIAN),
                Map.entry("syonian", TextKey.FACTION_SINGULAR_SYONIAN),
                Map.entry("earthling", TextKey.FACTION_SINGULAR_EARTHLING));
        expectedPlurals.forEach((slug, pluralKey) -> {
            FactionId fid = new FactionId(slug);
            assertThat(FactionPresentationCatalogue.pluralNameKey(fid)).isEqualTo(pluralKey);
            assertThat(FactionPresentationCatalogue.singularNameKey(fid)).isEqualTo(expectedSingulars.get(slug));
        });

        // Drive silent Fall first (pre-arrival, Trade fleet 2 hours out -> completes Fall on hour 1, arrives hour 2)
        TestRig postFallRig = buildJadeRig(
                StoryClockState.builder()
                        .jaanosianSosDone(true)
                        .jaanosianFallTimer(1)
                        .build(),
                6141,
                Map.of(JADE, PlanetKnowledge.DISCOVERED),
                Map.of(JADE, 40),
                true,
                0,
                List.of(new PlayerFleet(
                        "Trade Late",
                        FleetKind.TRADE,
                        FleetStatus.IN_TRANSIT,
                        JADE,
                        0,
                        0,
                        20,
                        FleetComposition.empty(),
                        FleetCargo.empty())),
                new ReunionLcg32(707L));

        advanceOneHour(postFallRig);
        assertThat(active(postFallRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(clocks(postFallRig).jaanosianFallDone()).isTrue();
        assertThat(active(postFallRig).storyGrade()).isEqualTo(2);

        // Next hour: Trade fleet arrives at Morgrul-owned Jade -> MoonExploration -> FirstContact("morgrul") ->
        // line 5 without scheduling Communicator -> settled at Morgrul relation == 2
        advanceOneHour(postFallRig);
        var moonNotice = (PendingNoticeView.MoonExploration) active(postFallRig).pendingNotice();
        assertThat(moonNotice.bodyId()).isEqualTo("amnesty.p7");
        assertApplied(postFallRig, new GameCommand.AcknowledgeNotice(moonNotice.noticeId()));

        assertThat(active(postFallRig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
                    assertThat(fc.factionId()).isEqualTo("morgrul");
                    assertThat(fc.bodyId()).isEqualTo("amnesty.p7");
                });
        assertThat(relationOf(postFallRig, MORGRUL)).isEqualTo(FactionRelation.UNCONTACTED);

        var fcNotice = (PendingNoticeView.FirstContact) active(postFallRig).pendingNotice();
        assertApplied(postFallRig, new GameCommand.AcknowledgeNotice(fcNotice.noticeId()));
        assertThat(relationOf(postFallRig, MORGRUL)).isEqualTo(FactionRelation.HOSTILE);
        assertThat(active(postFallRig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(5);
                    assertThat(line.subjectId()).isEqualTo("morgrul");
                });

        var msg5 = (PendingNoticeView.StoryMessageLine) active(postFallRig).pendingNotice();
        assertApplied(postFallRig, new GameCommand.AcknowledgeNotice(msg5.noticeId()));
        assertThat(active(postFallRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(postFallRig.lock.supplyLocked(
                        () -> postFallRig.campaign.technology().knowledge(COMMUNICATOR)))
                .isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(postFallRig.lock.supplyLocked(
                        () -> postFallRig.campaign.technology().ideaHours(COMMUNICATOR)))
                .isEqualTo(-1);
    }

    private static PlayerFleet travellingTradeFleet(BodyRef target) {
        return new PlayerFleet(
                "Trade 1",
                FleetKind.TRADE,
                FleetStatus.IN_TRANSIT,
                target,
                0,
                0,
                1,
                FleetComposition.empty(),
                FleetCargo.empty());
    }

    private static PlayerFleet travellingCarrierFleet(BodyRef target) {
        return new PlayerFleet(
                "Carrier 1",
                FleetKind.CARRIER,
                FleetStatus.IN_TRANSIT,
                target,
                0,
                0,
                1,
                FleetComposition.empty(),
                FleetCargo.empty());
    }

    @Test
    @DisplayName("Jaanosian fall preserves player satellites and spy ships on Jaanosian moons while clearing Jade")
    void jaanosianFallPreservesMoonSatellitesAndSpyShipsWhileClearingJade() {
        var clocks = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting2Done(true)
                .jaanosianSosDone(true)
                .jaanosianFallTimer(1)
                .build();
        TestRig rig = buildJadeRigWithDeployments(
                clocks,
                4,
                List.of(),
                new ForeignForce(
                        Optional.of(MIRACH_3),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(6, 0, 3, 0)),
                Map.of(),
                List.of(
                        new OpeningRecords.Deployment("amnesty.p7", 20, 0, SatelliteState.REGULAR, 1),
                        new OpeningRecords.Deployment("amnesty.p7.m1", 0, 0, SatelliteState.REGULAR, 1),
                        new OpeningRecords.Deployment("amnesty.p7.m2", 20, 0, SatelliteState.REGULAR, 1),
                        new OpeningRecords.Deployment("amnesty.p7.m4", 0, 0, SatelliteState.REGULAR, 1)),
                ColonyState.unfounded(ColonyHazardState.NONE),
                Optional.empty(),
                new ReunionLcg32(414L));

        advanceOneHour(rig);
        PendingNoticeView.StoryMessageLine fallNotice =
                (PendingNoticeView.StoryMessageLine) active(rig).pendingNotice();
        assertThat(fallNotice.lineNumber()).isEqualTo(11);
        assertApplied(rig, new GameCommand.AcknowledgeNotice(fallNotice.noticeId()));

        var eco = active(rig).economy();
        assertThat(eco.body("amnesty.p7").orElseThrow().satellite()).isEqualTo(SatelliteState.NONE);
        assertThat(eco.body("amnesty.p7").orElseThrow().spyShips()).isZero();
        assertThat(eco.recon().bodySatellites().getOrDefault("amnesty.p7", SatelliteState.NONE))
                .isEqualTo(SatelliteState.NONE);

        for (String moonId : List.of("amnesty.p7.m1", "amnesty.p7.m2", "amnesty.p7.m4")) {
            var moonView = eco.body(moonId).orElseThrow();
            assertThat(moonView.satellite()).isEqualTo(SatelliteState.REGULAR);
            assertThat(moonView.spyShips()).isEqualTo(1);
            assertThat(eco.recon().bodySatellites().getOrDefault(moonId, SatelliteState.NONE))
                    .isEqualTo(SatelliteState.REGULAR);
        }
    }

    @Test
    @DisplayName(
            "All four FirstContact contexts format distinct Original templates including long body names on foreign arrival at player fleet")
    void allFourFirstContactContextsFormatDistinctOriginalMessages() {
        // 1. Player non-carrier fleet arriving at foreign-owned body
        TestRig bodyRig = buildJadeRig(
                StoryClockState.empty(),
                6141,
                Map.of(JADE, PlanetKnowledge.EXPLORED),
                Map.of(),
                false,
                0,
                List.of(travellingTradeFleet(JADE)),
                new ReunionLcg32(501L));
        advanceOneHour(bodyRig);
        assertThat(active(bodyRig).pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
            LocalisedText expected = LocalisedText.of(
                    TextKey.NOTICE_FIRST_CONTACT_TRADE,
                    Map.of("system", "Amnesty", "faction", LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN)));
            assertThat(fc.text()).isEqualTo(expected);
        });

        // 2. Player non-carrier fleet arriving at neutral body occupied by an active foreign force (no "a ")
        BodyRef neutralPlanet = BodyRef.planet(AMNESTY, 4);
        TestRig forceRig = buildJadeRigWithDeployments(
                StoryClockState.empty(),
                4,
                List.of(new PlayerFleet(
                        "Scout 1",
                        FleetKind.TRADE,
                        FleetStatus.IN_TRANSIT,
                        neutralPlanet,
                        0,
                        0,
                        1,
                        FleetComposition.empty(),
                        FleetCargo.empty())),
                new ForeignForce(
                        Optional.of(neutralPlanet),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(6, 0, 3, 0)),
                Map.of(),
                List.of(),
                ColonyState.unfounded(ColonyHazardState.NONE),
                Optional.empty(),
                new ReunionLcg32(502L));
        advanceOneHour(forceRig);
        assertThat(active(forceRig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
                    LocalisedText expected = LocalisedText.of(
                            TextKey.NOTICE_FIRST_CONTACT_EXPLORE,
                            Map.of("system", "Amnesty", "faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL)));
                    assertThat(fc.text()).isEqualTo(expected);
                });

        // 3. Foreign force arriving at player colony/local-force
        TestRig colonyArrivalRig = buildJadeRigWithDeployments(
                StoryClockState.empty(),
                4,
                List.of(),
                new ForeignForce(
                        Optional.of(HOME),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.IN_TRANSIT,
                        ForeignForceMission.NONE,
                        1,
                        0,
                        unitCounts(6, 0, 3, 0)),
                Map.of(),
                List.of(),
                ColonyState.unfounded(ColonyHazardState.NONE),
                Optional.empty(),
                new ReunionLcg32(503L));
        advanceOneHour(colonyArrivalRig);
        assertThat(active(colonyArrivalRig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
                    LocalisedText expected = LocalisedText.of(
                            TextKey.NOTICE_FIRST_CONTACT_HOME,
                            Map.of("system", "Amnesty", "faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL)));
                    assertThat(fc.text()).isEqualTo(expected);
                });

        // 4. Foreign force arriving at a moon holding only an idle non-carrier player fleet (long body name)
        TestRig fleetArrivalRig = buildJadeRigWithDeployments(
                StoryClockState.empty(),
                4,
                List.of(new PlayerFleet(
                        "Orbit 1",
                        FleetKind.TRADE,
                        FleetStatus.ORBITING,
                        JADE_M1,
                        0,
                        0,
                        0,
                        FleetComposition.empty(),
                        FleetCargo.empty())),
                new ForeignForce(
                        Optional.of(JADE_M1),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.IN_TRANSIT,
                        ForeignForceMission.NONE,
                        1,
                        0,
                        unitCounts(6, 0, 3, 0)),
                Map.of(JADE, "Jade", JADE_M1, "Wright"),
                List.of(),
                ColonyState.unfounded(ColonyHazardState.NONE),
                Optional.of(neutralPlanet),
                new ReunionLcg32(504L));
        advanceOneHour(fleetArrivalRig);
        assertThat(active(fleetArrivalRig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
                    LocalisedText expected = LocalisedText.of(
                            TextKey.NOTICE_FIRST_CONTACT_SYSTEM,
                            Map.of(
                                    "longBody",
                                    LocalisedText.of(
                                            TextKey.COMMON_LONG_BODY_MOON,
                                            Map.of("system", "Amnesty", "planet", "Jade", "moon", "Wright")),
                                    "faction",
                                    LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL)));
                    assertThat(fc.text()).isEqualTo(expected);
                });
    }

    @Test
    @DisplayName("Acknowledging a live CivilNotification appends a matching CIVIL_NOTICE entry to the message log")
    void acknowledgingCivilNotificationAppendsCivilNoticeMessageLogEntry() {
        TestRig rig = buildJadeRigWithDeployments(
                StoryClockState.empty(),
                4,
                List.of(),
                new ForeignForce(
                        Optional.of(MIRACH_3),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(6, 0, 3, 0)),
                Map.of(),
                List.of(),
                ColonyState.founded(10_000, 40, 3, 50.0, ColonyHazardState.NONE),
                Optional.empty(),
                new ReunionLcg32(601L));

        PendingNoticeView.CivilNotice civil = null;
        for (int hour = 0; hour < 48; hour++) {
            advanceOneHour(rig);
            PendingNoticeView pending = active(rig).pendingNotice();
            if (pending instanceof PendingNoticeView.CivilNotice cn) {
                civil = cn;
                break;
            }
            if (!(pending instanceof PendingNoticeView.None)) {
                assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pending)));
            }
        }
        assertThat(civil).isNotNull();
        assertApplied(rig, new GameCommand.AcknowledgeNotice(civil.noticeId()));

        PendingNoticeView.CivilNotice acknowledged = civil;
        assertThat(active(rig).economy().messages()).anySatisfy(msg -> {
            assertThat(msg.kind()).isEqualTo("CIVIL_NOTICE");
            assertThat(msg.bodyId()).isEqualTo(acknowledged.bodyId());
            assertThat(msg.subjectId()).isEqualTo(acknowledged.kind());
            assertThat(msg.detail()).isEqualTo(acknowledged.detail());
        });
    }

    @Test
    @DisplayName(
            "ColonyEconomyProjector sets hasZoomedAlliedForce for active relation-6 foreign force at mission <= 1 without emitting clickable fleet tabs")
    void alliedForeignForceAtMissionZeroSetsHasZoomedAlliedForceWithoutClickableTabs() {
        BodyRef neutralBody = BodyRef.planet(AMNESTY, 4);
        TestRig rig = buildJadeRigWithDeployments(
                StoryClockState.empty(),
                6,
                List.of(),
                new ForeignForce(
                        Optional.of(neutralBody),
                        ForeignForceMission.NONE,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(4, 0, 0, 0)),
                new ForeignForce(
                        Optional.of(MIRACH_3),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(6, 0, 3, 0)),
                Map.of(),
                List.of(),
                ColonyState.unfounded(ColonyHazardState.NONE),
                Optional.empty(),
                new ReunionLcg32(602L));
        var view = active(rig).economy().body("amnesty.p4").orElseThrow();
        assertThat(view.hasZoomedAlliedForce()).isTrue();
        assertThat(view.hasZoomedVisibleBase()).isFalse();
        assertThat(active(rig).economy().diplomacy().visibleForeignFleets())
                .noneMatch(vf -> "amnesty.p4".equals(vf.bodyId()));
    }

    private static String noticeIdOf(PendingNoticeView pending) {
        return switch (pending) {
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.None() -> throw new IllegalStateException("Expected pending notice");
        };
    }

    private static TestRig buildJadeRigWithDeployments(
            StoryClockState storyClocks,
            int jaanosianRelation,
            List<PlayerFleet> playerFleets,
            ForeignForce morgrulForce1,
            Map<BodyRef, String> extraNames,
            List<OpeningRecords.Deployment> customDeployments,
            ColonyState homeColony,
            Optional<BodyRef> emptyLocalForceTarget,
            SemanticRandom random) {
        return buildJadeRigWithDeployments(
                storyClocks,
                jaanosianRelation,
                playerFleets,
                new ForeignForce(
                        Optional.of(JADE),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(10, 0, 0, 0)),
                morgrulForce1,
                extraNames,
                customDeployments,
                homeColony,
                emptyLocalForceTarget,
                random);
    }

    private static TestRig buildJadeRigWithDeployments(
            StoryClockState storyClocks,
            int jaanosianRelation,
            List<PlayerFleet> playerFleets,
            ForeignForce jaanosianForce1,
            ForeignForce morgrulForce1,
            Map<BodyRef, String> extraNames,
            List<OpeningRecords.Deployment> customDeployments,
            ColonyState homeColony,
            Optional<BodyRef> emptyLocalForceTarget,
            SemanticRandom random) {
        DefinitionCatalogue catalogue = jadeTestCatalogue();
        List<Holding> holdings = List.of(
                new Holding(HOME, new Player(), true),
                new Holding(JADE, new Foreign(JAANOSIAN), true),
                new Holding(JADE_M1, new Foreign(JAANOSIAN), false),
                new Holding(JADE_M2, new Foreign(JAANOSIAN), false),
                new Holding(JADE_M4, new Foreign(JAANOSIAN), false),
                new Holding(JADE_M8, new Foreign(JAANOSIAN), false),
                new Holding(MIRACH_3, new Foreign(MORGRUL), true));
        Politics politics = new Politics(
                holdings,
                List.of(
                        new Faction(
                                JAANOSIAN,
                                Optional.of(JADE),
                                true,
                                toRelation(jaanosianRelation),
                                20,
                                Set.of(UnitClass.HUNTER, UnitClass.TROOPER),
                                400_000,
                                IntelligenceReportLevel.NONE),
                        new Faction(
                                MORGRUL,
                                Optional.of(MIRACH_3),
                                true,
                                FactionRelation.UNCONTACTED,
                                70,
                                Set.of(UnitClass.HUNTER, UnitClass.STARFIGHTER),
                                400_000,
                                IntelligenceReportLevel.NONE)));
        var localForces = emptyLocalForceTarget.isPresent()
                ? List.<LocalForce>of()
                : List.of(LocalForce.builder(HOME, UnitCounts.zero(), 0)
                        .name("New Earth forces")
                        .weapons(Forces.UnitWeapons.zero())
                        .build());
        var startingForces = new StartingForces(
                localForces,
                List.of(
                        new Garrison(JADE, unitCounts(10, 0, 10, 0)),
                        new Garrison(JADE_M1, UnitCounts.zero()),
                        new Garrison(JADE_M2, UnitCounts.zero()),
                        new Garrison(JADE_M4, UnitCounts.zero()),
                        new Garrison(JADE_M8, UnitCounts.zero()),
                        new Garrison(MIRACH_3, UnitCounts.zero())),
                List.of(new ForeignStart(JAANOSIAN, jaanosianForce1), new ForeignStart(MORGRUL, morgrulForce1)),
                true,
                List.of(true, true, true, true));
        Forces forces = startingForces.instantiate(List.of(JAANOSIAN, MORGRUL));
        for (PlayerFleet fleet : playerFleets) {
            var created = forces.createPlayerFleet(fleet.name(), fleet.kind(), HOME);
            forces = created.forces().updatePlayerFleet(created.created().id(), _ -> fleet);
        }

        var colonies = new LinkedHashMap<BodyRef, ColonyState>();
        colonies.put(HOME, homeColony);
        colonies.put(JADE, ColonyState.founded(30_000, 40, 3, 50.0, new ColonyHazardState.ActiveDisease(90)));
        colonies.put(JADE_M1, ColonyState.unfounded(ColonyHazardState.NONE));
        colonies.put(JADE_M2, ColonyState.unfounded(ColonyHazardState.NONE));
        colonies.put(JADE_M4, ColonyState.founded(20_000, 30, 3, 50.0, ColonyHazardState.NONE));
        colonies.put(JADE_M8, ColonyState.founded(20_000, 30, 3, 50.0, ColonyHazardState.NONE));
        colonies.put(MIRACH_3, ColonyState.founded(30_000, 40, 3, 50.0, ColonyHazardState.NONE));

        var techStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            boolean isDone = !COMMUNICATOR.equals(def.id());
            techStates.put(def.id(), isDone ? ResearchKnowledge.DONE : ResearchKnowledge.UNKNOWN);
            researchWork.put(def.id().value(), isDone ? 0 : 10_000);
        }
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), techStates);

        var bodyKnown = new ArrayList<BodyKnowledge>();
        var names = new LinkedHashMap<BodyRef, String>();
        for (BodyDefinition b : catalogue.bodies()) {
            BodyRef ref = b.location();
            int info = HOME.equals(ref) ? 100 : 0;
            bodyKnown.add(new BodyKnowledge(ref, HOME.equals(ref), info, false));
            names.put(
                    ref,
                    extraNames.getOrDefault(
                            ref, ref.equals(JADE) ? "Jade" : ref.toBodyId().value()));
        }
        var universe = new UniverseKnowledge(
                names,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, MIRACH, SystemKnowledge.HIDDEN),
                Map.of(JADE, PlanetKnowledge.EXPLORED, BodyRef.planet(AMNESTY, 4), PlanetKnowledge.EXPLORED),
                bodyKnown);
        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole role : StaffRole.values()) {
            expMap.put(role, 0);
        }
        expMap.put(StaffRole.PILOT, 10);
        var personnelSnap = new PersonnelSnapshot(
                Map.of(StaffRole.PILOT, "bruce-jordan"),
                expMap,
                new DisciplineLevels(9, 9, 9, 9),
                List.of(),
                Optional.empty(),
                0);
        var retainedColonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<RetainedEconomyState.ColonyDetail>();
        RetainedEconomyState.exportColonies(colonies, retainedColonyEntries, colonyDetails);

        var records = new OpeningRecords(
                retainedColonyEntries,
                customDeployments,
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(0)
                .remoteOres(Map.of())
                .storageAlertState(List.of())
                .colonyDetails(colonyDetails)
                .personnel(personnelSnap)
                .spaceLocal(SpaceLocalSnapshot.empty())
                .selectedBody(HOME)
                .activeResearchId("")
                .satelliteTheftDone(false)
                .satelliteTheftTimer(0)
                .reconDetails(List.of())
                .messages(List.of())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(storyClocks)
                .build();
        var strategic = new StrategicState(politics, forces, records, economy);
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("jade-core-custom-test".getBytes()),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff(),
                random,
                6141,
                new GameDate(2927, 8, 13, 23),
                0,
                120_000L,
                OreAmounts.ZERO,
                10,
                1,
                universe,
                OrderedEntityRegistry.create(EntityKind.FACILITY),
                tech,
                strategic);
        var lock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults(),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var campaign = new CampaignState(lock, init, catalogue);
        var saves = new SnapshotSaveStorage();
        var rig = new TestRig(lock, catalogue, preState, campaign, saves, random);
        lock.runLocked(() -> {
            preState.installCampaign(campaign);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
        });
        return rig;
    }

    private static TestRig buildJadeRig(
            StoryClockState storyClocks,
            int sampledDeadline,
            Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge,
            Map<BodyRef, Integer> infoOverrides,
            boolean hireDeveloper,
            int jaanosianRelation,
            List<PlayerFleet> playerFleets,
            SemanticRandom random) {
        return buildJadeRig(
                storyClocks,
                sampledDeadline,
                planetKnowledge,
                infoOverrides,
                hireDeveloper,
                jaanosianRelation,
                playerFleets,
                new ForeignForce(
                        Optional.of(MIRACH_3),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(6, 0, 3, 0)),
                random);
    }

    private static TestRig buildJadeRig(
            StoryClockState storyClocks,
            int sampledDeadline,
            Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge,
            Map<BodyRef, Integer> infoOverrides,
            boolean hireDeveloper,
            int jaanosianRelation,
            List<PlayerFleet> playerFleets,
            ForeignForce morgrulForce1,
            SemanticRandom random) {
        DefinitionCatalogue catalogue = jadeTestCatalogue();

        List<Holding> holdings = List.of(
                new Holding(HOME, new Player(), true),
                new Holding(JADE, new Foreign(JAANOSIAN), true),
                new Holding(JADE_M1, new Foreign(JAANOSIAN), false),
                new Holding(JADE_M2, new Foreign(JAANOSIAN), false),
                new Holding(JADE_M4, new Foreign(JAANOSIAN), false),
                new Holding(JADE_M8, new Foreign(JAANOSIAN), false),
                new Holding(MIRACH_3, new Foreign(MORGRUL), true));
        Politics politics = new Politics(
                holdings,
                List.of(
                        new Faction(
                                JAANOSIAN,
                                Optional.of(JADE),
                                true,
                                toRelation(jaanosianRelation),
                                20,
                                Set.of(UnitClass.HUNTER, UnitClass.TROOPER),
                                400_000,
                                IntelligenceReportLevel.NONE),
                        new Faction(
                                MORGRUL,
                                Optional.of(MIRACH_3),
                                true,
                                FactionRelation.UNCONTACTED,
                                70,
                                Set.of(UnitClass.HUNTER, UnitClass.STARFIGHTER),
                                400_000,
                                IntelligenceReportLevel.NONE)));

        var startingForces = new StartingForces(
                List.of(LocalForce.builder(HOME, UnitCounts.zero(), 0)
                        .name("New Earth forces")
                        .weapons(Forces.UnitWeapons.zero())
                        .build()),
                List.of(
                        new Garrison(JADE, unitCounts(10, 0, 10, 0)),
                        new Garrison(JADE_M1, UnitCounts.zero()),
                        new Garrison(JADE_M2, UnitCounts.zero()),
                        new Garrison(JADE_M4, UnitCounts.zero()),
                        new Garrison(JADE_M8, UnitCounts.zero()),
                        new Garrison(MIRACH_3, UnitCounts.zero())),
                List.of(
                        new ForeignStart(
                                JAANOSIAN,
                                new ForeignForce(
                                        Optional.of(JADE),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(10, 0, 0, 0))),
                        new ForeignStart(MORGRUL, morgrulForce1)),
                true,
                List.of(true, true, true, true));
        Forces forces = startingForces.instantiate(List.of(JAANOSIAN, MORGRUL));
        for (PlayerFleet fleet : playerFleets) {
            var created = forces.createPlayerFleet(fleet.name(), fleet.kind(), HOME);
            forces = created.forces().updatePlayerFleet(created.created().id(), _ -> fleet);
        }

        var colonies = new LinkedHashMap<BodyRef, ColonyState>();
        colonies.put(HOME, ColonyState.unfounded(ColonyHazardState.NONE));
        colonies.put(JADE, ColonyState.founded(30_000, 40, 3, 50.0, new ColonyHazardState.ActiveDisease(90)));

        var fullTechStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            boolean isDone = !COMMUNICATOR.equals(def.id());
            fullTechStates.put(def.id(), isDone ? ResearchKnowledge.DONE : ResearchKnowledge.UNKNOWN);
            researchWork.put(def.id().value(), isDone ? 0 : 10_000);
        }
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), fullTechStates);

        var bodyKnown = new ArrayList<BodyKnowledge>();
        var names = new LinkedHashMap<BodyRef, String>();
        for (BodyDefinition b : catalogue.bodies()) {
            BodyRef ref = b.location();
            int info = infoOverrides.getOrDefault(ref, HOME.equals(ref) ? 100 : 0);
            bodyKnown.add(new BodyKnowledge(ref, HOME.equals(ref) || info >= 20, info, false));
            names.put(ref, ref.equals(JADE) ? "Jade" : ref.toBodyId().value());
        }
        var universe = new UniverseKnowledge(
                names,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, MIRACH, SystemKnowledge.HIDDEN),
                new LinkedHashMap<>(planetKnowledge),
                bodyKnown);

        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole role : StaffRole.values()) {
            expMap.put(role, 0);
        }
        expMap.put(StaffRole.PILOT, 10);
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        appointments.put(StaffRole.PILOT, "bruce-jordan");
        if (hireDeveloper) {
            expMap.put(StaffRole.DEVELOPER, 50);
            appointments.put(StaffRole.DEVELOPER, "klaatoo");
        }
        var personnelSnap = new PersonnelSnapshot(
                appointments, expMap, new DisciplineLevels(9, 9, 9, 9), List.of(), Optional.empty(), 0);

        var retainedColonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<RetainedEconomyState.ColonyDetail>();
        RetainedEconomyState.exportColonies(colonies, retainedColonyEntries, colonyDetails);

        var records = new OpeningRecords(
                retainedColonyEntries,
                List.of(
                        new OpeningRecords.Deployment("amnesty.p7", 20, 0, SatelliteState.NONE, 0),
                        new OpeningRecords.Deployment("amnesty.p7.m2", 20, 0, SatelliteState.NONE, 0),
                        new OpeningRecords.Deployment("amnesty.p7.m8", 20, 0, SatelliteState.NONE, 0)),
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(0)
                .remoteOres(Map.of())
                .storageAlertState(List.of())
                .colonyDetails(colonyDetails)
                .personnel(personnelSnap)
                .spaceLocal(SpaceLocalSnapshot.empty())
                .selectedBody(HOME)
                .activeResearchId("")
                .satelliteTheftDone(false)
                .satelliteTheftTimer(0)
                .reconDetails(List.of())
                .messages(List.of())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(storyClocks)
                .build();
        var strategic = new StrategicState(politics, forces, records, economy);
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("jade-core-test".getBytes()),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff(),
                random,
                sampledDeadline,
                new GameDate(2927, 8, 13, 23),
                0,
                120_000L,
                OreAmounts.ZERO,
                10,
                1,
                universe,
                OrderedEntityRegistry.create(EntityKind.FACILITY),
                tech,
                strategic);
        var lock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults(),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var campaign = new CampaignState(lock, init, catalogue);
        var saves = new SnapshotSaveStorage();
        var rig = new TestRig(lock, catalogue, preState, campaign, saves, random);
        lock.runLocked(() -> {
            preState.installCampaign(campaign);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
        });
        return rig;
    }

    private static UnitCounts unitCounts(int hunter, int starfighter, int trooper, int tank) {
        var map = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            map.put(uc, 0);
        }
        map.put(UnitClass.HUNTER, hunter);
        map.put(UnitClass.STARFIGHTER, starfighter);
        map.put(UnitClass.TROOPER, trooper);
        map.put(UnitClass.BATTLE_TANK, tank);
        return new UnitCounts(map);
    }

    private static DefinitionCatalogue jadeTestCatalogue() {
        return CoreTestCatalogues.jadeEncounter();
    }

    private static StoryClockState clocks(TestRig rig) {
        return rig.lock.supplyLocked(
                () -> rig.campaign.diagnostics().strategic().economy().storyClocks());
    }

    private static int sampledDeadline(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.campaign.diagnostics().sampledDeadline());
    }

    private static FactionRelation relationOf(TestRig rig, FactionId faction) {
        return rig.lock.supplyLocked(
                () -> rig.campaign.diagnostics().strategic().politics().relationOf(faction));
    }

    private static CommandDispatchResult submit(TestRig rig, GameCommand cmd) {
        return rig.lock.supplyLocked(() -> SessionCommandHandler.handle(
                rig.preState, rig.catalogue, () -> rig.random, () -> 123L, rig.revision++, false, rig.saves, cmd));
    }

    private static void advanceOneHour(TestRig rig) {
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void assertApplied(TestRig rig, GameCommand cmd) {
        assertThat(submit(rig, cmd)).isInstanceOf(CommandDispatchResult.Applied.class);
    }

    private static void assertRejected(TestRig rig, GameCommand cmd) {
        assertThat(submit(rig, cmd)).isInstanceOf(CommandDispatchResult.Rejected.class);
    }

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static final class TestRig {
        final SessionLock lock;
        final DefinitionCatalogue catalogue;
        final SessionWorkflowState preState;
        final CampaignState campaign;
        final SnapshotSaveStorage saves;
        final SemanticRandom random;
        long revision = 1L;

        TestRig(
                SessionLock lock,
                DefinitionCatalogue catalogue,
                SessionWorkflowState preState,
                CampaignState campaign,
                SnapshotSaveStorage saves,
                SemanticRandom random) {
            this.lock = lock;
            this.catalogue = catalogue;
            this.preState = preState;
            this.campaign = campaign;
            this.saves = saves;
            this.random = random;
        }
    }

    private static FactionRelation toRelation(int code) {
        return switch (code) {
            case -1 -> FactionRelation.ELIMINATED;
            case 0 -> FactionRelation.UNCONTACTED;
            case 1, 2 -> FactionRelation.HOSTILE;
            case 3, 4 -> FactionRelation.NEUTRAL;
            case 6 -> FactionRelation.ALLIED;
            default -> throw new IllegalArgumentException("Unexpected relation code: " + code);
        };
    }
}
