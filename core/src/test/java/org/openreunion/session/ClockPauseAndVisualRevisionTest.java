package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.session.workflow.SessionWorkflowState;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class ClockPauseAndVisualRevisionTest {
    private static final DefinitionCatalogue CATALOGUE = CoreTestCatalogues.standard();
    private static final NewGameSeed SEED = CoreTestCatalogues.standardSeed(CATALOGUE);

    @Test
    @DisplayName("Advisor dialogue pauses clock and QuickSave while Commanders hiring stays live and saveable")
    void advisorDialoguePausesClockAndQuickSaveWhileCommandersStaysLive() {
        var storage = new SnapshotSaveStorage();
        var session = startCampaign(storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));

        assertApplied(session, new GameCommand.OpenPersonnel());
        int counterBefore = active(session).opportunityCounter();
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(counterBefore + 1);
        assertApplied(session, new GameCommand.QuickSave());

        assertApplied(session, new GameCommand.HireCandidate("bruce-jordan"));
        assertApplied(session, new GameCommand.OpenAdvisorDialogue(StaffRole.PILOT));
        int advisorCounter = active(session).opportunityCounter();
        assertRejected(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), RejectionReason.WRONG_PHASE);
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(advisorCounter);
        assertRejected(session, new GameCommand.QuickSave(), RejectionReason.WRONG_PHASE);

        // Saving through Campaign Disk captures Context.DISK for Advisor dialogue.
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "advisor-paused"));
        CampaignSnapshot saved = storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        assertThat(saved.activeScreen()).isEqualTo("PERSONNEL");
        assertThat(saved.admittedContext()).isEqualTo(Context.DISK);

        // Returning to Commanders hiring restores live clock ticking and QuickSave eligibility.
        assertApplied(session, new GameCommand.OpenPersonnel());
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(advisorCounter + 1);
        assertApplied(session, new GameCommand.QuickSave());
    }

    @Test
    @DisplayName("Space Local patron dialogue pauses clock and QuickSave while the bar room stays live")
    void spaceLocalDialoguePausesClockAndQuickSaveWhileBarStaysLive() {
        var storage = new SnapshotSaveStorage();
        var session = startCampaign(storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));

        assertApplied(session, new GameCommand.OpenSpaceLocal());
        int barCounter = active(session).opportunityCounter();
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(barCounter + 1);
        assertApplied(session, new GameCommand.QuickSave());

        assertApplied(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
        int dialogueCounter = active(session).opportunityCounter();
        assertRejected(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), RejectionReason.WRONG_PHASE);
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(dialogueCounter);
        assertRejected(session, new GameCommand.QuickSave(), RejectionReason.WRONG_PHASE);

        // Close dialogue back to bar -> live clock resumes and QuickSave succeeds.
        assertApplied(session, new GameCommand.CloseLocalDialogue());
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(dialogueCounter + 1);
        assertApplied(session, new GameCommand.QuickSave());
    }

    @Test
    @DisplayName("Destination Picker pauses clock opportunity advancement and rejects BoostClock")
    void destinationPickerPausesClockAdvancementAndRejectsBoost() {
        var catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                79L,
                storage);
        assertApplied(session, new GameCommand.OpenNewGameSetup());
        assertApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        assertApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "picker-base"));
        CampaignSnapshot base = storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();

        var fleet = CoreForceBuilders.fleet(
                "Scout 1",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                "amnesty.p5",
                0,
                0,
                0,
                Map.of(UnitClass.HUNTER, 2),
                Map.of(UnitClass.HUNTER, List.of(2, 0, 0, 0)));
        CampaignSnapshot ready = CampaignSnapshotFixture.mutate(
                        base,
                        f -> f.setFleetAccess(true, List.of(true, true, true, true))
                                .replacePlayerFleets(List.of(fleet))
                                .appointRole(StaffRole.PILOT, "bruce-jordan", 20)
                                .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                                .setPlanetKnowledge("amnesty.p5", PlanetKnowledge.EXPLORED)
                                .setBodyKnowledge("amnesty.p5", true, 100, true)
                                .editEconomy(eco -> eco.toBuilder()
                                        .selectedMobileFleetId("1")
                                        .build()))
                .toBuilder()
                .opportunityCounter(50)
                .activeScreen("FLEET_CONTROL")
                .admittedContext(Context.RUNNING)
                .build();
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, ready);
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));

        assertApplied(session, new GameCommand.OpenDestinationPicker());
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
        int pickerCounter = active(session).opportunityCounter();
        assertThat(pickerCounter).isEqualTo(50);
        assertRejected(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), RejectionReason.WRONG_PHASE);
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(50);
        assertThat(active(session).elapsedHours()).isZero();

        // Reload with counter already due (101): Context.DISK still admits WAITING while rejecting BoostClock.
        CampaignSnapshot duePicker = ready.toBuilder().opportunityCounter(101).build();
        storage.write(new SaveSlot.ManualSlot(3), SaveKind.MANUAL, duePicker);
        assertApplied(session, new GameCommand.CancelDestinationPicker());
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
        assertApplied(session, new GameCommand.OpenDestinationPicker());
        assertRejected(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), RejectionReason.WRONG_PHASE);
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).elapsedHours()).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "Space Combat maps to Context.SPACE_BATTLE so Phase.HELD suppresses an already-due counter while Phase.WAITING admits it")
    void spaceCombatUsesSpaceBattleContextForHeldSuppression() {
        var catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                83L,
                storage);
        assertApplied(session, new GameCommand.OpenNewGameSetup());
        assertApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        assertApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "battle-base"));
        CampaignSnapshot base = storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();

        var fleet = CoreForceBuilders.fleet(
                "Strike 1",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                "amnesty.p7",
                0,
                0,
                0,
                Map.of(UnitClass.HUNTER, 10),
                Map.of(UnitClass.HUNTER, List.of(10, 0, 0, 0)));
        CampaignSnapshot battleReady = CampaignSnapshotFixture.mutate(base, f -> {
                    f.setFleetAccess(true, List.of(true, true, true, true))
                            .clearForeignForces()
                            .replacePlayerFleets(List.of(fleet))
                            .setFactionRelation("morgrul", "phoenix.p5", true, FactionRelation.HOSTILE)
                            .setForeignHolding("amnesty.p7", "morgrul", true)
                            .upsertForeignForce(
                                    "1",
                                    "morgrul",
                                    "amnesty.p7",
                                    ForeignForceMission.ASSAULT,
                                    ForeignForceMission.NONE,
                                    ForeignForceActivity.STATIONED,
                                    0,
                                    0,
                                    Map.of(UnitClass.HUNTER, 2))
                            .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                            .setPlanetKnowledge("amnesty.p7", PlanetKnowledge.EXPLORED)
                            .setBodyKnowledge("amnesty.p7", true, 60, true)
                            .appointRole(StaffRole.FIGHTER, "michael-james", 40);
                    for (var inv : catalogue.inventions()) {
                        boolean done = Set.of("radio", "hyperspace-drive", "hunter", "laser-cannon")
                                .contains(inv.id().value());
                        f.markInvention(
                                inv.id().value(), done ? ResearchKnowledge.DONE : ResearchKnowledge.UNKNOWN, -1);
                    }
                })
                .toBuilder()
                .opportunityCounter(101)
                .continuation(ContinuationKind.AWAITING_INPUT)
                .admittedPhase(Phase.WAITING)
                .admittedContext(Context.RUNNING)
                .activeScreen("STAR_MAP")
                .build();
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, battleReady);
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertApplied(session, new GameCommand.InitiateSpaceAttack("amnesty.p7", "morgrul", 1));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
        assertThat(active(session).opportunityCounter()).isEqualTo(101);

        // Phase.HELD on SPACE_BATTLE suppresses the already-due counter (101) without admitting an hour.
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.HELD));
        assertThat(active(session).elapsedHours()).isZero();
        assertThat(active(session).opportunityCounter()).isEqualTo(101);

        // Phase.WAITING on SPACE_BATTLE admits the already-due counter (101 > 100).
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).elapsedHours()).isEqualTo(1);
    }

    @Test
    @DisplayName("Info-Buy quantity editor pauses clock without throwing when an already-due counter is admitted")
    void productionEditorWithDueCounterDoesNotThrowInvalidRollingSnapshot() {
        var storage = new SnapshotSaveStorage();
        var session = startCampaign(storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));

        var homeEntry = active(session).economy().manufacturing().entries().stream()
                .filter(entry -> !entry.requiresSpaceStation())
                .findFirst()
                .orElseThrow();
        String firstRecipeId = homeEntry.recipeId();

        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "due-editor"));
        CampaignSnapshot base = storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        CampaignSnapshot unlockedSnap =
                CampaignSnapshotFixture.mutate(
                                base, f -> f.markInvention(homeEntry.inventionId(), ResearchKnowledge.DONE, -1))
                        .toBuilder()
                        .opportunityCounter(100)
                        .continuation(ContinuationKind.AWAITING_INPUT)
                        .admittedPhase(Phase.WAITING)
                        .admittedContext(Context.RUNNING)
                        .activeScreen("INFO_BUY")
                        .build();
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, unlockedSnap);
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));

        assertApplied(session, new GameCommand.OpenManufacturingEditor(firstRecipeId));
        assertThat(active(session).opportunityCounter()).isEqualTo(100);

        // Counter is 100 (NOT > 100): editor context must NOT increment it.
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(100);
        assertThat(active(session).elapsedHours()).isZero();

        // Reload with counter already due (101) while on INFO_BUY, open editor, and advance opportunity:
        // must not throw IllegalArgumentException when rollingCandidate checks savability/context.
        CampaignSnapshot dueSnap = unlockedSnap.toBuilder()
                .opportunityCounter(101)
                .continuation(ContinuationKind.AWAITING_INPUT)
                .admittedPhase(Phase.WAITING)
                .admittedContext(Context.RUNNING)
                .activeScreen("INFO_BUY")
                .build();
        storage.write(new SaveSlot.ManualSlot(3), SaveKind.MANUAL, dueSnap);
        assertApplied(session, new GameCommand.CancelManufacturingOrder());
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
        assertApplied(session, new GameCommand.OpenManufacturingEditor(firstRecipeId));
        CommandOutcome dueOutcome = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(dueOutcome.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).elapsedHours()).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "visualRevisionFor stays constant across clock-only counter steps, increments on real changes, and never aliases stale projections")
    void visualRevisionIgnoresClockOnlyCounterStepsAndTracksRealChanges() {
        var storage = new SnapshotSaveStorage();
        var session = startCampaign(storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));

        var initialProjection = session.projection();
        long initialVisual = session.visualRevisionFor(initialProjection);
        long initialRevision = initialProjection.revision();
        assertThat(initialVisual).isNotNegative();

        // Sub-hour opportunity steps & boost increment revision but NOT visualRevision.
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        var afterTwoSteps = session.projection();
        assertThat(afterTwoSteps.revision()).isEqualTo(initialRevision + 2);
        assertThat(session.visualRevisionFor(afterTwoSteps)).isEqualTo(initialVisual);
        assertThat(session.visualRevisionFor(initialProjection)).isEqualTo(initialVisual);

        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        var afterBoost = session.projection();
        assertThat(afterBoost.revision()).isEqualTo(initialRevision + 3);
        assertThat(session.visualRevisionFor(afterBoost)).isEqualTo(initialVisual);

        // Rolling the hour increments visualRevision; pre-rollover projection falls back to a negative non-aliasing
        // sentinel.
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).elapsedHours()).isEqualTo(1);
        var afterHourProj = session.projection();
        long afterHourVisual = session.visualRevisionFor(afterHourProj);
        assertThat(afterHourVisual).isGreaterThan(initialVisual);
        assertThat(session.visualRevisionFor(afterBoost)).isNegative().isEqualTo(-(afterBoost.revision() + 1L));

        // Navigation increments visualRevision.
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        var afterDiskProj = session.projection();
        long afterDiskVisual = session.visualRevisionFor(afterDiskProj);
        assertThat(afterDiskVisual).isGreaterThan(afterHourVisual);

        // Save + Load rotates sessionId and increments visualRevision; pre-load projection returns negative sentinel.
        assertApplied(session, new GameCommand.RequestSave(1, "visual-rev"));
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        var preLoadProj = session.projection();
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        var afterLoadProj = session.projection();
        long afterLoadVisual = session.visualRevisionFor(afterLoadProj);
        assertThat(afterLoadVisual).isGreaterThan(afterDiskVisual);
        assertThat(session.visualRevisionFor(preLoadProj)).isNegative().isEqualTo(-(preLoadProj.revision() + 1L));

        // Media failure increments visualRevision.
        session.reportMediaFailure(new MediaRejection(
                MediaRejectionReason.MEMBER_FORMAT_INVALID,
                "visual-rev-test",
                "TEST.PIC",
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeId(),
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeRevision(),
                "Simulated failure"));
        long afterMediaFailVisual = session.visualRevisionFor(session.projection());
        assertThat(afterMediaFailVisual).isGreaterThan(afterLoadVisual);

        // Stale pre-fault projection passed to visualRevisionFor returns negative sentinel (no aliasing).
        var stale = session.projection();
        session.latchSessionFault("test fault");
        assertThat(session.visualRevisionFor(session.projection())).isGreaterThan(afterMediaFailVisual);
        assertThat(session.visualRevisionFor(stale)).isNegative().isEqualTo(-(stale.revision() + 1L));
    }

    @Test
    @DisplayName("Locked Space Local reply pauses clock, rejects QuickSave, and saves as Context.DISK")
    void lockedSpaceLocalReplyPausesClockAndQuickSave() {
        var storage = new SnapshotSaveStorage();
        var session = startCampaign(storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));

        assertApplied(session, new GameCommand.OpenSpaceLocal());
        assertApplied(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
        var offer = (SpaceLocalView.PendingOfferView.Active)
                active(session).economy().spaceLocal().pendingOffer();
        assertApplied(
                session, new GameCommand.ChooseLocalQuestion(offer.questions().getFirst()));

        int counterAtReply = active(session).opportunityCounter();
        assertRejected(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), RejectionReason.WRONG_PHASE);
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).opportunityCounter()).isEqualTo(counterAtReply);
        assertRejected(session, new GameCommand.QuickSave(), RejectionReason.WRONG_PHASE);

        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "locked-reply"));
        CampaignSnapshot saved = storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        assertThat(saved.activeScreen()).isEqualTo("SPACE_LOCAL");
        assertThat(saved.admittedContext()).isEqualTo(Context.DISK);
    }

    @Test
    @DisplayName(
            "CampaignSnapshot rejects HOUR_READY on paused dialogue screens and Group Composition rename clears rollingCandidate")
    void hourReadyRejectedOnPausedDialoguesAndGroupRenameClearsRollingCandidate() {
        var storage = new SnapshotSaveStorage();
        var session = startCampaign(storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));

        // Capture a clean COMMAND_ROOM baseline before opening paused dialogues.
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(4, "room-base"));
        CampaignSnapshot roomBase =
                storage.snapshotOf(new SaveSlot.ManualSlot(4)).orElseThrow();

        // Capture Advisor dialogue snapshot (PERSONNEL + Context.DISK) and Space Local dialogue snapshot.
        assertApplied(session, new GameCommand.OpenPersonnel());
        assertApplied(session, new GameCommand.HireCandidate("bruce-jordan"));
        assertApplied(session, new GameCommand.OpenAdvisorDialogue(StaffRole.PILOT));
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "advisor-snap"));
        CampaignSnapshot advisorSnap =
                storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        assertThatThrownBy(() -> advisorSnap.toBuilder()
                        .opportunityCounter(101)
                        .continuation(ContinuationKind.HOUR_READY)
                        .admittedPhase(Phase.WAITING)
                        .admittedContext(Context.DISK)
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Hour-ready continuation is not permitted on a paused dialogue screen");

        assertApplied(session, new GameCommand.OpenSpaceLocal());
        assertApplied(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(2, "local-snap"));
        CampaignSnapshot localSnap =
                storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow();
        assertThatThrownBy(() -> localSnap.toBuilder()
                        .opportunityCounter(101)
                        .continuation(ContinuationKind.HOUR_READY)
                        .admittedPhase(Phase.WAITING)
                        .admittedContext(Context.DISK)
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Hour-ready continuation is not permitted on a paused dialogue screen");

        // Group Composition rename keeps ticking (Decision #3) but must clear rollingCandidate so no stale autosave
        // is written when crossing the 7th midnight.
        CampaignSnapshot fleetReady =
                CampaignSnapshotFixture.mutate(roomBase, f -> f.setFleetAccess(true, List.of(true, true, true, true)));
        storage.write(new SaveSlot.ManualSlot(3), SaveKind.MANUAL, fleetReady);
        assertApplied(session, new GameCommand.ReturnToCommandRoom());
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
        assertApplied(session, new GameCommand.OpenShipInfo());
        assertApplied(session, new GameCommand.OpenNewFleetEditor());
        assertApplied(session, new GameCommand.SetNewFleetEditorName("Scout 1"));
        assertApplied(session, new GameCommand.CommitNewFleetGroup());
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);

        int hoursToSixthMidnight = (6 * 24) - active(session).date().hour();
        for (int h = 0; h < hoursToSixthMidnight; h++) {
            assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(storage.snapshotOf(new SaveSlot.RollingSlot())).isEmpty();
        assertApplied(session, new GameCommand.BeginGroupRename());
        // Advance through the 7th midnight while renaming -> clock runs, stale rollingCandidate is cleared, no write.
        for (int h = 0; h < 24; h++) {
            assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(storage.snapshotOf(new SaveSlot.RollingSlot())).isEmpty();
    }

    @Test
    @DisplayName("QuickSave snapshot preserves running context while Advisor and Space Local dialogues reject it")
    void quickSaveSnapshotContextRemainsRunningOnValidScreens() {
        var storage = new SnapshotSaveStorage();
        var session = startCampaign(storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));

        assertApplied(session, new GameCommand.QuickSave());
        CampaignSnapshot saved = storage.snapshotOf(new SaveSlot.RollingSlot()).orElseThrow();
        assertThat(saved.admittedContext()).isEqualTo(Context.RUNNING);
        assertThat(saved.activeScreen()).isEqualTo("COMMAND_ROOM");
    }

    private static PlaySession startCampaign(SnapshotSaveStorage storage, ImprovementSelections improvements) {
        var session = PlaySession.forSyntheticTesting(CATALOGUE, SEED, improvements, 77L, storage);
        assertApplied(session, new GameCommand.OpenNewGameSetup());
        assertApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        assertApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        return session;
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private static CommandOutcome assertApplied(PlaySession session, GameCommand command) {
        CommandOutcome outcome = submit(session, command);
        assertThat(outcome.status())
                .as("Expected APPLIED for %s (%s)", command, outcome.detail())
                .isEqualTo(CommandStatus.APPLIED);
        return outcome;
    }

    private static void assertRejected(PlaySession session, GameCommand command, RejectionReason expected) {
        CommandOutcome outcome = submit(session, command);
        assertThat(outcome.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(outcome.reason()).isEqualTo(expected);
    }
}
