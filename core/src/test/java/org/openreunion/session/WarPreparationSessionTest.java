package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;

class WarPreparationSessionTest {
    @Test
    @DisplayName(
            "PlaySession defers RequestSave across SPACE_COMBAT and SPACE_COMBAT_RESULT, books losses on Retreat, and flushes save on matching EndSpaceBattle")
    void spaceCombatDefersSaveAcrossCombatAndResultAndFlushesOnMatchingEnd() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.diplomacy();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), ImprovementSelections.allOff(), 23L, storage);

        assertThat(submit(session, new GameCommand.OpenNewGameSetup()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdvanceFromNewGameSetup()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(1, "seed-slot")).status())
                .isEqualTo(CommandStatus.APPLIED);

        CampaignSnapshot base = storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        CampaignSnapshot armedSnap = withArmedEncounterSnapshot(base, catalogue);
        storage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, armedSnap);

        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateSpaceAttack("amnesty.p7", "morgrul", 1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);

        // RequestSave during SPACE_COMBAT must defer cleanly without writing Slot 2 yet.
        CommandOutcome deferredSave = submit(session, new GameCommand.RequestSave(2, "defer-space"));
        assertThat(deferredSave.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(deferredSave.projection().saveRequestStatus())
                .isInstanceOfSatisfying(SaveRequestStatus.Deferred.class, d -> {
                    assertThat(d.slotIndex()).isEqualTo(2);
                    assertThat(d.requestId()).isEqualTo("defer-space");
                    assertThat(d.reason()).isEqualTo("Pending tactical space encounter");
                });
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        // Retreat moves directly to SPACE_COMBAT_RESULT while keeping Slot 2 deferred.
        CommandOutcome retreated = submit(session, new GameCommand.RetreatFromSpaceCombat());
        assertThat(retreated.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(retreated.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();
        CampaignView.Active activeResult =
                (CampaignView.Active) retreated.projection().campaign();
        var resultView = activeResult.economy().spaceCombat().result();
        assertThat(resultView.active()).isTrue();
        assertThat(resultView.retreated()).isTrue();
        assertThat(resultView.playerWon()).isFalse();

        // Matching END after offensive space retreat returns to STAR_MAP and flushes the deferred manual save to Slot
        // 2.
        CommandOutcome settled =
                submit(session, new GameCommand.EndSpaceBattle(resultView.battleId(), resultView.resultId()));
        assertThat(settled.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(settled.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(settled.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isTrue();
        CampaignSnapshot savedSlot2 =
                storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow();
        assertThat(savedSlot2.activeScreen()).isEqualTo("STAR_MAP");
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private static CampaignSnapshot withArmedEncounterSnapshot(CampaignSnapshot base, DefinitionCatalogue catalogue) {
        return CampaignSnapshotFixture.mutate(
                base,
                f -> f.activeScreenRunning("COMMAND_ROOM")
                        .selectedBody("amnesty.p5")
                        .selectedStarMapSystem("amnesty")
                        .selectedMobileFleet("1")
                        .resetAllFactions(
                                catalogue,
                                FactionRelation.UNCONTACTED,
                                Map.of("morgrul", FactionRelation.HOSTILE),
                                Map.of("morgrul", "amnesty.p7"))
                        .setFactionCapabilities("morgrul", Set.of(UnitClass.HUNTER))
                        .setPlayerHolding("amnesty.p5", true)
                        .setForeignHolding("amnesty.p7", "morgrul", true)
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1", "Strike 1", FleetStatus.ORBITING, "amnesty.p7", 0, Map.of(UnitClass.HUNTER, 4))
                        .clearForeignForces()
                        .upsertForeignForce(
                                "1",
                                "morgrul",
                                "amnesty.p7",
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                5)
                        .setFleetAccess(true, List.of(true, true, true, true))
                        .appointRole(StaffRole.FIGHTER, "kyle-douglas", 40)
                        .setPlanetKnowledge("amnesty.p7", PlanetKnowledge.EXPLORED)
                        .setBodyKnowledge("amnesty.p5", true, 100, true)
                        .setBodyKnowledge("amnesty.p7", true, 45, false));
    }
}
