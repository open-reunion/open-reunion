package org.openreunion.headless;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.BattleSide;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView.GroundSlotView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.SessionProjection;

/**
 * Lawful player policy composing {@link OffensiveSpaceRetryPolicy} from {@code NewGame} through an initial offensive
 * ground defeat on Mirach 3, settled Star Map return and Home docking, paid replacement ground manufacturing and
 * fitting, decisive ground retry victory, {@code FACTION_ELIMINATED} and Story Message line {@code 35} settlement,
 * Scene {@code 3} dismissal into settled Stage 5 {@link NavigationScreen#COMMAND_ROOM}, and stopping before voluntary
 * Antares, Orionis, or Lyrae exploration.
 */
public final class MorgrulConquestPolicy {

    private static final String HOME = DefenceSupport.HOME;
    private static final String AMNESTY = "amnesty";
    private static final String MIRACH = "mirach";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String STRIKE = "Strike";
    private static final String SPACE_STATION = "space-station";
    private static final String DESTROYER = "destroyer";
    private static final String MISSILE = "missile";
    private static final String BATTLE_TANK = "battle-tank";

    private static final int TARGET_PRE_GROUND_DESTROYERS = 4;
    private static final int TARGET_PRE_GROUND_STARFIGHTERS = 43;
    private static final int TARGET_PRE_GROUND_TANKS = 4;
    private static final int TARGET_PRE_GROUND_BONUS_HUNTERS = 30;
    private static final int TARGET_GROUND_RETRY_TANKS = 20;

    private final OffensiveSpaceRetryPolicy offensiveRetry;
    private final PaidIntelligencePolicy infraHelper;
    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private boolean spaceLossRecalledAtHome;
    private boolean prefixAssignmentCompleted;
    private long groundLossBattleId;
    private boolean groundLossResultObserved;
    private boolean groundLossEndedToStarMap;
    private boolean groundLossDockedAtHome;
    private boolean paidTankOrderConfirmed;
    private boolean paidGroundWeaponOrderConfirmed;
    private boolean groundRetryDispatchedToMirach;
    private boolean directQualificationAssaultAttempted;
    private boolean conquestSettled;
    private long formedRetryBattleId = -1L;
    private int initialRetryEnemyTanks;
    private int initialRetryMainCount;
    private String lastSpaceCombatSnapshot = "";
    private String lastGroundSnapshot = "";

    /** Creates a policy starting from New Game / pre-reconnaissance with fresh conquest state. */
    public MorgrulConquestPolicy() {
        this(false, null);
    }

    MorgrulConquestPolicy(boolean qualificationMode, EnhancedExerciseTracker tracker) {
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
        this.offensiveRetry = new OffensiveSpaceRetryPolicy(qualificationMode, tracker);
        this.infraHelper = new PaidIntelligencePolicy(qualificationMode, tracker);
    }

    private MorgrulConquestPolicy(MorgrulConquestPolicy source, EnhancedExerciseTracker sharedTracker) {
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        this.offensiveRetry = source.offensiveRetry.copy(sharedTracker);
        this.infraHelper = source.infraHelper.copy(sharedTracker);
        this.spaceLossRecalledAtHome = source.spaceLossRecalledAtHome;
        this.prefixAssignmentCompleted = source.prefixAssignmentCompleted;
        this.groundLossBattleId = source.groundLossBattleId;
        this.groundLossResultObserved = source.groundLossResultObserved;
        this.groundLossEndedToStarMap = source.groundLossEndedToStarMap;
        this.groundLossDockedAtHome = source.groundLossDockedAtHome;
        this.paidTankOrderConfirmed = source.paidTankOrderConfirmed;
        this.paidGroundWeaponOrderConfirmed = source.paidGroundWeaponOrderConfirmed;
        this.groundRetryDispatchedToMirach = source.groundRetryDispatchedToMirach;
        this.directQualificationAssaultAttempted = source.directQualificationAssaultAttempted;
        this.conquestSettled = source.conquestSettled;
        this.formedRetryBattleId = source.formedRetryBattleId;
        this.initialRetryEnemyTanks = source.initialRetryEnemyTanks;
        this.initialRetryMainCount = source.initialRetryMainCount;
        this.lastSpaceCombatSnapshot = source.lastSpaceCombatSnapshot;
        this.lastGroundSnapshot = source.lastGroundSnapshot;
    }

    /** Returns an independent copy preserving exact public policy progression state. */
    public MorgrulConquestPolicy copy() {
        return new MorgrulConquestPolicy(this, tracker != null ? tracker.copy() : null);
    }

    MorgrulConquestPolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new MorgrulConquestPolicy(this, sharedTracker);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code maxSteps} expires.
     */
    public RunResult advanceTo(PlaySession session, MorgrulConquestLandmark goal, int maxSteps) {
        return advanceUntil(session, goal, _ -> false, maxSteps);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code pause} evaluates
     * true.
     */
    public RunResult advanceUntil(
            PlaySession session, MorgrulConquestLandmark goal, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, goal, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            MorgrulConquestLandmark goal,
            Predicate<SessionProjection> pause,
            int maxSteps,
            PolicyRunHook hook) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(goal, "goal");
        Objects.requireNonNull(pause, "pause");
        Objects.requireNonNull(hook, "hook");
        if (maxSteps < 1) {
            throw new IllegalArgumentException("maxSteps must be positive");
        }

        var gateway = session.gateway();
        SessionProjection projection = gateway.readProjection();
        long baseCount = hook.commandsExecuted();
        while (true) {
            observeProjection(projection);
            if (reached(goal, projection) || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached " + goal, projection);
            }
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && goal != MorgrulConquestLandmark.CLEAN_EXIT
                    && projection.campaign() instanceof CampaignView.Active activeDefeat) {
                long morgrulAttacks = activeDefeat.economy().messages().stream()
                        .filter(m -> "FOREIGN_ATTACK".equals(m.kind()) && "morgrul".equals(m.subjectId()))
                        .count();
                String detail = goal
                        + ": Reached DEFEAT_ENDING (space=["
                        + lastSpaceCombatSnapshot
                        + "], ground=["
                        + lastGroundSnapshot
                        + "], stage[gLoss="
                        + groundLossEndedToStarMap
                        + ", dock="
                        + groundLossDockedAtHome
                        + ", tankOrd="
                        + paidTankOrderConfirmed
                        + ", weapOrd="
                        + paidGroundWeaponOrderConfirmed
                        + ", retryDisp="
                        + groundRetryDispatchedToMirach
                        + ", conquered="
                        + conquestSettled
                        + "], strike="
                        + fleetSummary(
                                DefenceSupport.findFleet(activeDefeat, STRIKE).orElse(null))
                        + ", vanguard="
                        + fleetSummary(DefenceSupport.findFleet(activeDefeat, DefenceSupport.VANGUARD)
                                .orElse(null))
                        + ", energon="
                        + activeDefeat.resources().energon()
                        + ", credits="
                        + activeDefeat.resources().credits()
                        + ", morgrulAttacks="
                        + morgrulAttacks
                        + ")";
                return hook.finish(false, baseCount, detail, projection);
            }
            if (hook.remainingSteps(baseCount, maxSteps) == 0L) {
                String diag = projection.campaign() instanceof CampaignView.Active a
                        ? " stage[gLoss=" + groundLossEndedToStarMap
                                + ", dock=" + groundLossDockedAtHome
                                + ", tankOrd=" + paidTankOrderConfirmed
                                + ", weapOrd=" + paidGroundWeaponOrderConfirmed
                                + ", retryDisp=" + groundRetryDispatchedToMirach
                                + ", conquered=" + conquestSettled
                                + "] strike="
                                + fleetSummary(
                                        DefenceSupport.findFleet(a, STRIKE).orElse(null))
                                + " ed="
                                + a.economy().manufacturing().editor()
                                + " res="
                                + a.resources()
                        : "";
                return hook.finish(
                        false,
                        baseCount,
                        "Step budget exhausted before " + goal + " on " + projection.activeScreen() + diag,
                        projection);
            }
            if (!spaceLossRecalledAtHome
                    && !prefixAssignmentCompleted
                    && !groundLossResultObserved
                    && !groundLossEndedToStarMap
                    && groundLossBattleId == 0L) {
                RunResult prefixRun = qualificationMode
                        ? infraHelper.advanceUntil(
                                session,
                                PaidIntelligenceLandmark.OFFENSIVE_ASSAULT_READY,
                                p -> pause.test(p) || OffensiveSpaceRetryPolicy.isVanguardStagedAtHome(p),
                                hook.remainingDelegateSteps(baseCount, maxSteps),
                                hook)
                        : offensiveRetry.advanceUntil(
                                session,
                                OffensiveSpaceRetryLandmark.RECALLED_AND_DOCKED_AT_HOME,
                                pause,
                                hook.remainingDelegateSteps(baseCount, maxSteps),
                                hook);
                projection = prefixRun.projection();
                if (!prefixRun.stopped()) {
                    return hook.finish(false, baseCount, prefixRun.detail(), projection);
                }
                observeProjection(projection);
                if (pause.test(projection)) {
                    return hook.finish(true, baseCount, "Paused before " + goal, projection);
                }
                spaceLossRecalledAtHome = true;
                if (qualificationMode) {
                    prefixAssignmentCompleted = true;
                    groundLossEndedToStarMap = true;
                    groundLossDockedAtHome = true;
                    paidTankOrderConfirmed = true;
                    paidGroundWeaponOrderConfirmed = true;
                }
                if (reached(goal, projection)) {
                    return hook.finish(true, baseCount, "Reached " + goal, projection);
                }
            }

            var before = projection;
            GameCommand command = choose(goal, projection);
            CommandOutcome outcome = gateway.submit(CommandEnvelope.atRevision(
                    projection.sessionId(), projection.revision(), CommandSource.HEADLESS, command));
            recordOutcome(command, outcome, projection);
            projection = outcome.projection();
            boolean spatialRetry = infraHelper.recordCommandOutcome(command, outcome, projection);
            hook.record(command, before, outcome, spatialRetry);
            if (spatialRetry) {
                continue;
            }
            if (projection.activeScreen() == NavigationScreen.EXITED && goal != MorgrulConquestLandmark.CLEAN_EXIT) {
                return hook.finish(false, baseCount, goal + ": Campaign exited unexpectedly on " + command, projection);
            }
            if (outcome.status() != CommandStatus.APPLIED
                    && !(command instanceof GameCommand.RequestExit && outcome.status() == CommandStatus.TERMINAL)) {
                return hook.finish(false, baseCount, goal + ": " + command + ": " + outcome.detail(), projection);
            }
        }
    }

    private void observeProjection(SessionProjection projection) {
        if (tracker != null) {
            tracker.observe(projection);
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.SPACE_COMBAT
                && active.economy().spaceCombat().pendingEncounter().active()) {
            var enc = active.economy().spaceCombat().pendingEncounter();
            lastSpaceCombatSnapshot = "date="
                    + active.date()
                    + ",body="
                    + enc.battleBodyId()
                    + ",faction="
                    + enc.attackerFactionId()
                    + ",att="
                    + enc.attackerShipCount()
                    + ",def="
                    + enc.defenderShipCount();
        }
        if (!prefixAssignmentCompleted
                && screen == NavigationScreen.GROUND_ASSIGNMENT
                && active.economy().groundCombat().pendingAssignment().active()
                && MIRACH_3.equals(
                        active.economy().groundCombat().pendingAssignment().battleBodyId())) {
            prefixAssignmentCompleted = true;
        }
        if (screen == NavigationScreen.GROUND_COMBAT
                && active.economy().groundCombat().pendingEncounter().active()) {
            PendingGroundEncounterView enc = active.economy().groundCombat().pendingEncounter();
            lastGroundSnapshot = "date="
                    + active.date()
                    + ",body="
                    + enc.battleBodyId()
                    + ",paused="
                    + enc.paused()
                    + ",units="
                    + enc.units().size();
            if (!groundLossEndedToStarMap && MIRACH_3.equals(enc.battleBodyId())) {
                groundLossBattleId = enc.battleId();
            }
        }
        if (!groundLossEndedToStarMap
                && groundLossBattleId != 0L
                && screen == NavigationScreen.GROUND_COMBAT_RESULT
                && active.economy().groundCombat().result().active()
                && active.economy().groundCombat().result().battleId() == groundLossBattleId
                && !active.economy().groundCombat().result().playerWon()
                && !active.economy().groundCombat().result().retreated()) {
            groundLossResultObserved = true;
        }
        if (groundLossResultObserved && screen == NavigationScreen.STAR_MAP) {
            groundLossEndedToStarMap = true;
        }
        if (groundLossEndedToStarMap && !groundLossDockedAtHome) {
            PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
            if (strike != null && HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.DOCKED) {
                groundLossDockedAtHome = true;
            }
        }
        if (groundLossDockedAtHome && paidTankOrderConfirmed && !conquestSettled) {
            PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
            if (strike != null && HOME.equals(strike.targetBodyId())) {
                groundRetryDispatchedToMirach = false;
                formedRetryBattleId = -1L;
            } else if (strike != null
                    && isStrikeConquestReady(strike)
                    && MIRACH_3.equals(strike.targetBodyId())
                    && strike.status() == FleetStatus.ORBITING) {
                groundRetryDispatchedToMirach = true;
            }
        }
        if (screen == NavigationScreen.GROUND_COMBAT_RESULT
                && qualificationMode
                && active.economy().groundCombat().result().active()
                && MIRACH_3.equals(active.economy().groundCombat().result().battleBodyId())) {
            directQualificationAssaultAttempted = true;
        }
        if (isMirachConqueredSettled(active, screen)) {
            conquestSettled = true;
        }
    }

    private void recordOutcome(GameCommand command, CommandOutcome outcome, SessionProjection preCommandProjection) {
        if (outcome.status() != CommandStatus.APPLIED) {
            return;
        }
        if (command instanceof GameCommand.ConfirmManufacturingOrder
                && groundLossDockedAtHome
                && preCommandProjection.campaign() instanceof CampaignView.Active active
                && active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor
                && editor.stagedQuantity() > editor.existingQueue()) {
            String recipeId = editor.recipeId();
            if (BATTLE_TANK.equals(recipeId)) {
                paidTankOrderConfirmed = true;
            } else if (DefenceSupport.LASER_CANNON.equals(recipeId) || DefenceSupport.TWIN_LASER_GUN.equals(recipeId)) {
                paidGroundWeaponOrderConfirmed = true;
            }
        }
    }

    private boolean reached(MorgrulConquestLandmark goal, SessionProjection projection) {
        if (goal == MorgrulConquestLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (goal == MorgrulConquestLandmark.OFFENSIVE_RETRY_GROUND_ASSIGNMENT_READY) {
            return projection.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT
                    && projection.campaign() instanceof CampaignView.Active active
                    && active.economy().groundCombat().pendingAssignment().active()
                    && MIRACH_3.equals(
                            active.economy().groundCombat().pendingAssignment().battleBodyId());
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || isBusyTransientScreen(projection.activeScreen(), active)) {
            return false;
        }
        return switch (goal) {
            case OFFENSIVE_GROUND_DEFEAT_RETURNED_TO_STAR_MAP ->
                groundLossEndedToStarMap && projection.activeScreen() == NavigationScreen.STAR_MAP;
            case GROUND_LOSS_DOCKED_AT_HOME -> groundLossDockedAtHome;
            case PAID_GROUND_REPLACEMENTS_FITTED_AND_DISPATCHED -> groundRetryDispatchedToMirach;
            case MORGRUL_CONQUERED -> isMirachConqueredSettled(active, projection.activeScreen());
            case OFFENSIVE_RETRY_GROUND_ASSIGNMENT_READY, CLEAN_EXIT -> throw new AssertionError(goal);
        };
    }

    private static boolean isMirachConqueredSettled(CampaignView.Active active, NavigationScreen screen) {
        return screen == NavigationScreen.COMMAND_ROOM
                && DefenceSupport.body(active, MIRACH_3)
                        .map(BodyEconomyView::ownedByPlayer)
                        .orElse(false)
                && active.storyGrade() >= 5
                && active.economy().starMap().systemKnowledge().get("antares") == SystemKnowledge.DISCOVERED
                && active.economy().starMap().systemKnowledge().get("orionis") == SystemKnowledge.DISCOVERED
                && active.economy().starMap().systemKnowledge().get("lyrae") == SystemKnowledge.DISCOVERED;
    }

    private static boolean isBusyTransientScreen(NavigationScreen screen, CampaignView.Active active) {
        return screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.SPACE_COMBAT
                || screen == NavigationScreen.SPACE_COMBAT_RESULT
                || screen == NavigationScreen.GROUND_ASSIGNMENT
                || screen == NavigationScreen.GROUND_COMBAT
                || screen == NavigationScreen.GROUND_COMBAT_RESULT
                || screen == NavigationScreen.DEFEAT_ENDING
                || active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk;
    }

    private GameCommand choose(MorgrulConquestLandmark goal, SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        if (goal == MorgrulConquestLandmark.CLEAN_EXIT) {
            if (screen == NavigationScreen.COMMAND_ROOM || screen == NavigationScreen.GROUND_ASSIGNMENT) {
                return new GameCommand.RequestExit();
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            return new GameCommand.RequestExit();
        }
        if (active.pendingNotice() instanceof PendingNoticeView.None) {
            if (screen == NavigationScreen.GROUND_ASSIGNMENT) {
                return handleGroundAssignment(active.economy().groundCombat().pendingAssignment());
            }
            if (screen == NavigationScreen.GROUND_COMBAT) {
                return handleGroundCombat(active.economy().groundCombat().pendingEncounter());
            }
        }
        GameCommand urgent =
                DefenceSupport.handleUrgentOverlayOrCombat(active, screen, PaidIntelligencePolicy.TALK_PREFERENCES);
        if (urgent != null) {
            return urgent;
        }
        if (screen == NavigationScreen.GROUND_COMBAT_RESULT
                && qualificationMode
                && active.economy().groundCombat().result().active()
                && MIRACH_3.equals(active.economy().groundCombat().result().battleBodyId())) {
            directQualificationAssaultAttempted = true;
        }
        if (isMirachConqueredSettled(active, screen)) {
            return DefenceSupport.waitForHour(active, screen);
        }
        if (qualificationMode && tracker != null) {
            GameCommand pendingOverlay = tracker.finishPendingEnhancedOverlay(projection, active, screen);
            if (pendingOverlay != null) {
                return pendingOverlay;
            }
        }
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return finishGroundOrSupportEditor(active, editor);
        }
        if (active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
            GameCommand quoteCmd = PaidIntelligencePolicy.handleCourseQuote(active, screen, quote, 0L);
            if (quoteCmd != null) {
                return quoteCmd;
            }
        }
        if (active.economy().colonisationEditor().open()) {
            return PaidIntelligencePolicy.handleOpenColonisation(
                    active, active.economy().colonisationEditor());
        }

        if (!prefixAssignmentCompleted) {
            GameCommand preGroundAction = managePreGroundRefitAndDispatch(active, screen);
            if (preGroundAction != null) {
                return preGroundAction;
            }
            boolean strikeAtHome = DefenceSupport.findFleet(active, STRIKE)
                    .map(f -> HOME.equals(f.targetBodyId()) && !DefenceSupport.isInTransit(f))
                    .orElse(false);
            if (strikeAtHome && active.resources().energon() < 35_000) {
                GameCommand apolloEnergonCmd = haulApolloEnergon(active, screen);
                if (apolloEnergonCmd != null) {
                    return apolloEnergonCmd;
                }
            }
        } else if (!groundLossDockedAtHome) {
            GameCommand returnHome = manageReturnHomeAfterGroundLoss(active, screen);
            if (returnHome != null) {
                return returnHome;
            }
        } else {
            boolean strikeOrbitingMirach = DefenceSupport.findFleet(active, STRIKE)
                    .map(f -> MIRACH_3.equals(f.targetBodyId()) && f.status() == FleetStatus.ORBITING)
                    .orElse(false);
            if (!strikeOrbitingMirach && active.resources().detoxin() < 6_000) {
                GameCommand derrickCmd = infraHelper.expandHomeDetoxinDerricks(active, screen, 45_000L);
                if (derrickCmd != null) {
                    return derrickCmd;
                }
            }
            GameCommand retryAction = manageGroundRefitAndConquest(active, screen);
            if (retryAction != null) {
                return retryAction;
            }
            if (!strikeOrbitingMirach && active.resources().energon() < 35_000) {
                GameCommand apolloEnergonCmd = haulApolloEnergon(active, screen);
                if (apolloEnergonCmd != null) {
                    return apolloEnergonCmd;
                }
            }
            if (qualificationMode && tracker != null && !strikeOrbitingMirach) {
                GameCommand uniCmd = tracker.maybeRunConcurrentUniversityCourse(projection, active, screen, 120_000L);
                if (uniCmd != null) {
                    return uniCmd;
                }
            }
        }
        GameCommand infra = infraHelper.maintainHomeAndColonyInfrastructure(projection, active, screen, 45_000L, 0);
        return infra != null ? infra : DefenceSupport.waitForHour(active, screen);
    }

    private GameCommand handleGroundAssignment(PendingGroundAssignmentView assign) {
        if (!groundLossEndedToStarMap) {
            return new GameCommand.StartGroundBattle();
        }
        if (assign.active() && assign.playerAttack()) {
            boolean enemyHasTanks = assign.defenderSlots().stream()
                    .anyMatch(s -> s.unitType() == GroundUnitType.BATTLE_TANK && s.count() > 0);
            List<GroundSlotView> tankSlots = assign.attackerSlots().stream()
                    .filter(s -> s.unitType() == GroundUnitType.BATTLE_TANK)
                    .toList();
            int tankPool =
                    assign.attackerPool().size() > 1 ? assign.attackerPool().get(1) : 0;
            if (enemyHasTanks) {
                if (tankSlots.size() > 2) {
                    return new GameCommand.RemoveGroundUnitSlot(
                            tankSlots.getLast().slotIndex());
                }
                if (tankSlots.size() == 2 && tankSlots.get(1).count() > 1) {
                    return new GameCommand.AdjustGroundUnitSlot(tankSlots.get(1).slotIndex(), -1);
                }
                if (tankSlots.size() == 1 && tankPool > 0) {
                    return new GameCommand.AssignGroundUnitSlot(GroundUnitType.BATTLE_TANK);
                }
                if (tankSlots.size() == 1 && tankSlots.getFirst().count() >= 3) {
                    return new GameCommand.AdjustGroundUnitSlot(
                            tankSlots.getFirst().slotIndex(), -1);
                }
            }
        }
        return new GameCommand.StartGroundBattle();
    }

    private GameCommand handleGroundCombat(PendingGroundEncounterView encounter) {
        if (encounter.paused()) {
            return new GameCommand.ToggleGroundCombatPause(false);
        }
        if (!groundLossEndedToStarMap || !encounter.playerAttack()) {
            for (GroundUnitView unit : encounter.units()) {
                if (unit.side() != BattleSide.ATTACKER || unit.count() <= 0 || unit.mode() == GroundUnitMode.MOVE) {
                    continue;
                }
                GroundUnitView target = selectPriorityEnemyGroundUnit(encounter.units());
                if (target != null
                        && (unit.mode() != GroundUnitMode.ATTACK || unit.targetSlot() != target.slotIndex())) {
                    return new GameCommand.IssueGroundAttackOrder(unit.slotIndex(), target.slotIndex());
                }
            }
            return new GameCommand.StepGroundCombat(encounter.playerAttack() ? 20 : 10);
        }

        int curEnemyTanks = 0;
        int curMainCount = 0;
        int enemyBtY = 5;
        boolean foundEnemyBt = false;
        GroundUnitView u1 = null;
        GroundUnitView u2 = null;
        for (GroundUnitView unit : encounter.units()) {
            if (unit.count() <= 0) {
                continue;
            }
            if (unit.side() == BattleSide.ATTACKER) {
                if (unit.slotIndex() == 1) {
                    u1 = unit;
                    curMainCount = unit.count();
                } else if (unit.slotIndex() == 2) {
                    u2 = unit;
                }
            } else if (unit.unitKind() == GroundUnitType.BATTLE_TANK) {
                curEnemyTanks += unit.count();
                if (!foundEnemyBt) {
                    enemyBtY = unit.y();
                    foundEnemyBt = true;
                }
            }
        }
        if (formedRetryBattleId != encounter.battleId()) {
            if (encounter.playerAttack()
                    && curEnemyTanks > 0
                    && u1 != null
                    && u2 != null
                    && u1.count() > 0
                    && u2.count() > 0) {
                int mainTargetX = 3;
                int mainTargetY = enemyBtY;
                int decoyTargetX = 4;
                int decoyTargetY = enemyBtY > 0 ? enemyBtY - 1 : 1;
                if (u1.mode() == GroundUnitMode.HOLD && (u1.x() != mainTargetX || u1.y() != mainTargetY)) {
                    return new GameCommand.IssueGroundMoveOrder(1, mainTargetX, mainTargetY);
                }
                if (u2.mode() == GroundUnitMode.HOLD && (u2.x() != decoyTargetX || u2.y() != decoyTargetY)) {
                    return new GameCommand.IssueGroundMoveOrder(2, decoyTargetX, decoyTargetY);
                }
            }
            formedRetryBattleId = encounter.battleId();
            initialRetryEnemyTanks = curEnemyTanks;
            initialRetryMainCount = curMainCount;
        }
        if (encounter.playerAttack()
                && initialRetryEnemyTanks > 0
                && curEnemyTanks > 0
                && (curEnemyTanks < initialRetryEnemyTanks || curMainCount < initialRetryMainCount)) {
            return new GameCommand.RetreatFromGroundCombat();
        }
        boolean anyEnemyAdvancing = encounter.units().stream()
                .anyMatch(c -> c.side() == BattleSide.DEFENDER && c.count() > 0 && c.mode() != GroundUnitMode.HOLD);
        for (GroundUnitView unit : encounter.units()) {
            if (unit.side() != BattleSide.ATTACKER || unit.count() <= 0 || unit.mode() == GroundUnitMode.MOVE) {
                continue;
            }
            GroundUnitView target = anyEnemyAdvancing
                    ? selectInRangePriorityEnemy(unit, encounter.units())
                    : selectPriorityEnemyGroundUnit(encounter.units());
            if (target != null && (unit.mode() != GroundUnitMode.ATTACK || unit.targetSlot() != target.slotIndex())) {
                return new GameCommand.IssueGroundAttackOrder(unit.slotIndex(), target.slotIndex());
            }
        }
        return new GameCommand.StepGroundCombat(initialRetryEnemyTanks > 0 ? 5 : 10);
    }

    private static GameCommand haulApolloEnergon(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView hauler =
                DefenceSupport.findFleet(active, DefenceSupport.HAULER).orElse(null);
        if (hauler == null
                || DefenceSupport.isInTransit(hauler)
                || EnhancedExerciseTracker.isTradeRouteActive(hauler)) {
            return null;
        }
        BodyEconomyView apollo =
                DefenceSupport.body(active, DefenceSupport.APOLLO).orElse(null);
        if (HOME.equals(hauler.targetBodyId())) {
            if (hauler.cargoOres().energon() > 0) {
                return DefenceSupport.transferHaulerOre(active, screen, hauler, "energon", true);
            }
            if (hauler.usedCargoSpaceTonnes() > 0) {
                if (hauler.cargoOres().raenium() > 0) {
                    return DefenceSupport.transferHaulerOre(active, screen, hauler, "raenium", true);
                }
                if (hauler.cargoOres().detoxin() > 0) {
                    return DefenceSupport.transferHaulerOre(active, screen, hauler, "detoxin", true);
                }
                if (hauler.cargoOres().kremir() > 0) {
                    return DefenceSupport.transferHaulerOre(active, screen, hauler, "kremir", true);
                }
                if (hauler.cargoOres().lepitium() > 0) {
                    return DefenceSupport.transferHaulerOre(active, screen, hauler, "lepitium", true);
                }
                if (hauler.cargoOres().texon() > 0) {
                    return DefenceSupport.transferHaulerOre(active, screen, hauler, "texon", true);
                }
            }
            if (apollo != null && apollo.ores().energon() >= 200) {
                return DefenceSupport.travelToBody(active, screen, hauler, DefenceSupport.APOLLO);
            }
            return null;
        }
        if (DefenceSupport.APOLLO.equals(hauler.targetBodyId())) {
            long freeRoom = Math.max(0L, hauler.cargoCapacityTonnes() - hauler.usedCargoSpaceTonnes());
            if (freeRoom > 0 && apollo != null && apollo.ores().energon() > 0) {
                return DefenceSupport.transferHaulerOre(active, screen, hauler, "energon", false);
            }
            if (hauler.cargoOres().energon() > 0
                    && (freeRoom == 0 || apollo == null || apollo.ores().energon() == 0)) {
                return DefenceSupport.travelToBody(active, screen, hauler, HOME);
            }
            return null;
        }
        if (apollo != null && apollo.ores().energon() >= 200) {
            return DefenceSupport.travelToBody(active, screen, hauler, DefenceSupport.APOLLO);
        }
        return null;
    }

    private static GroundUnitView selectInRangePriorityEnemy(GroundUnitView unit, List<GroundUnitView> units) {
        GroundUnitView best = null;
        for (GroundUnitView candidate : units) {
            if (candidate.side() == BattleSide.ATTACKER || candidate.count() <= 0) {
                continue;
            }
            int dx = Math.abs(unit.x() - candidate.x());
            int dy = Math.abs(unit.y() - candidate.y());
            boolean inRange = unit.unitKind() == GroundUnitType.TROOPER ? Math.max(dx, dy) <= 1 : (dx + dy) <= 2;
            if (inRange && (best == null || isHigherPriorityTarget(candidate, best))) {
                best = candidate;
            }
        }
        return best;
    }

    private static GroundUnitView selectPriorityEnemyGroundUnit(List<GroundUnitView> units) {
        GroundUnitView best = null;
        for (GroundUnitView candidate : units) {
            if (candidate.side() == BattleSide.ATTACKER || candidate.count() <= 0) {
                continue;
            }
            if (best == null || isHigherPriorityTarget(candidate, best)) {
                best = candidate;
            }
        }
        return best;
    }

    private static boolean isHigherPriorityTarget(GroundUnitView candidate, GroundUnitView current) {
        boolean candTank = candidate.unitKind() == GroundUnitType.BATTLE_TANK;
        boolean curTank = current.unitKind() == GroundUnitType.BATTLE_TANK;
        if (candTank != curTank) {
            return candTank;
        }
        if (candidate.count() != current.count()) {
            return candidate.count() > current.count();
        }
        return candidate.slotIndex() < current.slotIndex();
    }

    private GameCommand managePreGroundRefitAndDispatch(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null || DefenceSupport.isInTransit(strike)) {
            return null;
        }
        if (HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.DOCKED) {
            GameCommand equipCmd = equipStrikePreGround(active, screen, strike);
            if (equipCmd != null) {
                return equipCmd;
            }
            if (!isStrikePreGroundReady(strike)) {
                return manufacturePreGroundStock(active, screen, strike);
            }
            if (PaidIntelligencePolicy.pilotGrade(active) >= 2
                    && PaidIntelligencePolicy.knownBodyInfo(active, MIRACH_3) >= 40) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
            }
            return null;
        }
        if (HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.ORBITING) {
            if (!isStrikePreGroundReady(strike)) {
                return toggleDock(active, screen, strike.id());
            }
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
        }
        if (!MIRACH_3.equals(strike.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
        }
        if (PaidIntelligencePolicy.pilotGrade(active) >= 2
                && PaidIntelligencePolicy.knownBodyInfo(active, MIRACH_3) >= 40) {
            return PaidIntelligencePolicy.deployViaStarMap(
                    active, screen, MIRACH, MIRACH_3, new GameCommand.InitiateGroundAssault(strike.id(), MIRACH_3));
        }
        return null;
    }

    private GameCommand equipStrikePreGround(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int destTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1);
        int destMissiles = DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int sfTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1);
        int sfMissiles = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int tankTwins = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1);
        int tankLasers = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0);
        int hunters = DefenceSupport.fleetUnitCount(strike, 0, 0);
        int hunterLasers = DefenceSupport.fleetAttachmentCount(strike, 0, 0, 0);
        int hunterTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 0, 1);

        boolean needDest = dest < TARGET_PRE_GROUND_DESTROYERS && DefenceSupport.stock(active, DESTROYER) > 0;
        boolean needDestTwins =
                destTwins < (2 * dest) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needDestMissiles = destMissiles < (4 * dest) && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needSf =
                sf < TARGET_PRE_GROUND_STARFIGHTERS && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) > 0;
        boolean needSfTwins = sfTwins < (4 * sf) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needSfMissiles = sfMissiles < sf && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needTank = tanks < TARGET_PRE_GROUND_TANKS && DefenceSupport.stock(active, BATTLE_TANK) > 0;
        boolean needTankTwins = tankTwins < tanks && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needTankLasers =
                tankLasers < (3 * tanks) && DefenceSupport.stock(active, DefenceSupport.LASER_CANNON) > 0;

        boolean coreReady = isStrikePreGroundReady(strike);
        boolean needHunter = coreReady
                && hunters < TARGET_PRE_GROUND_BONUS_HUNTERS
                && DefenceSupport.stock(active, DefenceSupport.HUNTER) > 0;
        boolean needHunterTwins =
                coreReady && hunterTwins < hunters && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needHunterLasers = coreReady
                && hunterLasers < (2 * hunters)
                && DefenceSupport.stock(active, DefenceSupport.LASER_CANNON) > 0;

        if (!needDest
                && !needDestTwins
                && !needDestMissiles
                && !needSf
                && !needSfTwins
                && !needSfMissiles
                && !needTank
                && !needTankTwins
                && !needTankLasers
                && !needHunter
                && !needHunterTwins
                && !needHunterLasers) {
            if (dest < TARGET_PRE_GROUND_DESTROYERS && DefenceSupport.stock(active, DESTROYER) == 0) {
                GameCommand pull = pullVanguardUnitIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 2);
                if (pull != null) {
                    return pull;
                }
            }
            if (sf < TARGET_PRE_GROUND_STARFIGHTERS && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) == 0) {
                GameCommand pull = pullVanguardUnitIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 1);
                if (pull != null) {
                    return pull;
                }
            }
            if (tanks < TARGET_PRE_GROUND_TANKS && DefenceSupport.stock(active, BATTLE_TANK) == 0) {
                GameCommand pull = pullVanguardUnitIfDocked(active, screen, FleetEquipmentCategory.GROUND_UNITS, 1);
                if (pull != null) {
                    return pull;
                }
            }
            if (coreReady
                    && hunters < TARGET_PRE_GROUND_BONUS_HUNTERS
                    && DefenceSupport.stock(active, DefenceSupport.HUNTER) == 0) {
                return pullVanguardUnitIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 0);
            }
            return null;
        }
        GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
        if (nav != null) {
            return nav;
        }
        if (needDest) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1);
        }
        if (needDestTwins) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1, 1);
        }
        if (needDestMissiles) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 2, 1);
        }
        if (needSf) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1);
        }
        if (needSfTwins) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1, 1);
        }
        if (needSfMissiles) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 2, 1);
        }
        if (needTank) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1);
        }
        if (needTankTwins) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1, 1);
        }
        if (needTankLasers) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 0, 1);
        }
        if (needHunter) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 1);
        }
        if (needHunterTwins) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 1, 1);
        }
        return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 0, 1);
    }

    private static GameCommand pullVanguardUnitIfDocked(
            CampaignView.Active active, NavigationScreen screen, FleetEquipmentCategory category, int slot) {
        PlayerFleetView vanguard =
                DefenceSupport.findFleet(active, DefenceSupport.VANGUARD).orElse(null);
        int row = category == FleetEquipmentCategory.SPACE_SHIPS ? 0 : 1;
        if (vanguard == null
                || !HOME.equals(vanguard.targetBodyId())
                || vanguard.status() != FleetStatus.DOCKED
                || DefenceSupport.fleetUnitCount(vanguard, row, slot) <= 0) {
            return null;
        }
        GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, vanguard.id());
        return nav != null ? nav : new GameCommand.AdjustGroupUnit(vanguard.id(), category, slot, -1);
    }

    private GameCommand manufacturePreGroundStock(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        if (DefenceSupport.done(active, SPACE_STATION)
                && DefenceSupport.stock(active, SPACE_STATION) == 0
                && DefenceSupport.queue(active, SPACE_STATION) == 0) {
            if (PaidIntelligencePolicy.hasResources(active, 28_500L, 60_000, 48_000, 6_590, 2_585, 2_000, 3_270)) {
                return PaidIntelligencePolicy.manufactureItem(active, screen, SPACE_STATION, 1, 28_500L);
            }
            return null;
        }
        boolean ssMissing =
                DefenceSupport.stock(active, SPACE_STATION) == 0 && DefenceSupport.queue(active, SPACE_STATION) == 0;
        int detReserve = ssMissing ? 60_000 : 0;
        int eneReserve = ssMissing ? 48_000 : 0;

        int destOwned = DefenceSupport.fleetUnitCount(strike, 0, 2)
                + DefenceSupport.stock(active, DESTROYER)
                + DefenceSupport.queue(active, DESTROYER);
        int sfOwned = DefenceSupport.fleetUnitCount(strike, 0, 1)
                + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);

        // Arm existing space hulls first so docked Strike ships have full firepower for Home defence.
        int missilesForOwned = ((4 * destOwned) + sfOwned)
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2)
                        + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2)
                        + DefenceSupport.stock(active, MISSILE)
                        + DefenceSupport.queue(active, MISSILE));
        if (missilesForOwned > 0
                && DefenceSupport.done(active, MISSILE)
                && DefenceSupport.queue(active, MISSILE) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 3_000L, detReserve + 40, eneReserve + 50, 60, 50, 80, 300)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, MISSILE, Math.min(8, missilesForOwned), 3_000L);
        }
        int twinsForOwned = ((2 * destOwned) + (4 * sfOwned) + DefenceSupport.fleetUnitCount(strike, 1, 1))
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1)
                        + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1)
                        + DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1)
                        + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        + DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN));
        if (twinsForOwned > 0
                && DefenceSupport.done(active, DefenceSupport.TWIN_LASER_GUN)
                && DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 2_650L, detReserve + 85, eneReserve + 75, 35, 25, 118, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.TWIN_LASER_GUN, Math.min(8, twinsForOwned), 2_650L);
        }

        if (destOwned < TARGET_PRE_GROUND_DESTROYERS
                && DefenceSupport.done(active, DESTROYER)
                && DefenceSupport.stock(active, SPACE_STATION) >= 1
                && DefenceSupport.queue(active, DESTROYER) == 0
                && PaidIntelligencePolicy.hasResources(active, 38_000L, 7_500, 13_500, 2_056, 8_000, 2_000, 1_530)) {
            return PaidIntelligencePolicy.manufactureItem(active, screen, DESTROYER, 1, 38_000L);
        }
        if (sfOwned < TARGET_PRE_GROUND_STARFIGHTERS
                && missilesForOwned <= 0
                && twinsForOwned <= 0
                && DefenceSupport.done(active, DefenceSupport.STARFIGHTER)
                && DefenceSupport.queue(active, DefenceSupport.STARFIGHTER) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 8_400L, detReserve + 1_490, eneReserve + 1_730, 506, 490, 120, 515)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active,
                    screen,
                    DefenceSupport.STARFIGHTER,
                    Math.min(8, TARGET_PRE_GROUND_STARFIGHTERS - sfOwned),
                    8_400L);
        }
        if (destOwned < TARGET_PRE_GROUND_DESTROYERS
                || sfOwned < TARGET_PRE_GROUND_STARFIGHTERS
                || missilesForOwned > 0
                || twinsForOwned > 0) {
            return null;
        }

        int tanksHave = DefenceSupport.fleetUnitCount(strike, 1, 1)
                + DefenceSupport.stock(active, BATTLE_TANK)
                + DefenceSupport.queue(active, BATTLE_TANK);
        if (tanksHave < TARGET_PRE_GROUND_TANKS
                && DefenceSupport.done(active, BATTLE_TANK)
                && DefenceSupport.queue(active, BATTLE_TANK) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 6_000L, detReserve + 1_300, eneReserve + 1_215, 66, 95, 780, 150)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, BATTLE_TANK, TARGET_PRE_GROUND_TANKS - tanksHave, 6_000L);
        }
        int twinsWithTanksNeed = ((2 * destOwned) + (4 * sfOwned) + tanksHave)
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1)
                        + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1)
                        + DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1)
                        + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        + DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN));
        if (twinsWithTanksNeed > 0
                && DefenceSupport.done(active, DefenceSupport.TWIN_LASER_GUN)
                && DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 2_650L, detReserve + 85, eneReserve + 75, 35, 25, 118, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.TWIN_LASER_GUN, Math.min(8, twinsWithTanksNeed), 2_650L);
        }
        int lasersNeed = (3 * tanksHave)
                - (DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0)
                        + DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                        + DefenceSupport.queue(active, DefenceSupport.LASER_CANNON));
        if (lasersNeed > 0
                && DefenceSupport.done(active, DefenceSupport.LASER_CANNON)
                && DefenceSupport.queue(active, DefenceSupport.LASER_CANNON) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 1_550L, detReserve + 50, eneReserve + 35, 16, 15, 78, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.LASER_CANNON, Math.min(8, lasersNeed), 1_550L);
        }
        return null;
    }

    private static boolean isStrikePreGroundReady(PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        return dest >= TARGET_PRE_GROUND_DESTROYERS
                && sf >= TARGET_PRE_GROUND_STARFIGHTERS
                && tanks >= TARGET_PRE_GROUND_TANKS
                && DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1) >= (2 * dest)
                && DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2) >= (4 * dest)
                && DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1) >= (4 * sf)
                && DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2) >= sf
                && DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1) >= tanks
                && DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0) >= (3 * tanks);
    }

    private static GameCommand manageReturnHomeAfterGroundLoss(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null || DefenceSupport.isInTransit(strike)) {
            return null;
        }
        if (HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.ORBITING) {
            return toggleDock(active, screen, strike.id());
        }
        if (!HOME.equals(strike.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, AMNESTY, HOME);
        }
        return null;
    }

    private GameCommand manageGroundRefitAndConquest(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null) {
            return qualificationMode ? DefenceSupport.createFleetGroup(active, screen, "army", STRIKE) : null;
        }
        if (DefenceSupport.isInTransit(strike)) {
            return null;
        }
        if (HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.DOCKED) {
            groundRetryDispatchedToMirach = false;
            formedRetryBattleId = -1L;
            if (qualificationMode && !directQualificationAssaultAttempted) {
                int destCount = DefenceSupport.fleetUnitCount(strike, 0, 2);
                int sfCount = DefenceSupport.fleetUnitCount(strike, 0, 1);
                boolean spaceShort = destCount + DefenceSupport.stock(active, DESTROYER) < TARGET_PRE_GROUND_DESTROYERS
                        || sfCount + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                                < TARGET_PRE_GROUND_STARFIGHTERS;
                if (spaceShort) {
                    GameCommand preOrder = manufacturePreGroundStock(active, screen, strike);
                    if (preOrder != null) {
                        return preOrder;
                    }
                }
            }
            if (!paidTankOrderConfirmed || !isStrikeConquestReady(strike)) {
                GameCommand orderCmd = manufactureGroundRetryStock(active, screen, strike);
                if (orderCmd != null) {
                    return orderCmd;
                }
            }
            GameCommand equipCmd = equipStrikeForConquest(active, screen, strike);
            if (equipCmd != null) {
                return equipCmd;
            }
            if (!isStrikeConquestReady(strike) || !paidTankOrderConfirmed) {
                return null;
            }
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
        }
        if (HOME.equals(strike.targetBodyId())
                && strike.status() == FleetStatus.ORBITING
                && (!isStrikeConquestReady(strike) || !paidTankOrderConfirmed)) {
            groundRetryDispatchedToMirach = false;
            formedRetryBattleId = -1L;
            return toggleDock(active, screen, strike.id());
        }
        // Surviving armed tanks (1..19) at MIRACH_3 intentionally remain on station for immediate zero-travel
        // follow-up decoy-retreat volleys; recall to Home only when depleted, disarmed, or lacking flight hulls.
        int tanksAtMirach = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int tankTwinsAtMirach = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1);
        int tankLasersAtMirach = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0);
        if (MIRACH_3.equals(strike.targetBodyId())
                && (tanksAtMirach == 0
                        || !strike.hasFlightCapableShip()
                        || (tankTwinsAtMirach == 0 && tankLasersAtMirach == 0))) {
            groundRetryDispatchedToMirach = false;
            formedRetryBattleId = -1L;
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, AMNESTY, HOME);
        }
        if (!MIRACH_3.equals(strike.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
        }
        return PaidIntelligencePolicy.deployViaStarMap(
                active, screen, MIRACH, MIRACH_3, new GameCommand.InitiateGroundAssault(strike.id(), MIRACH_3));
    }

    private GameCommand equipStrikeForConquest(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int destTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1);
        int destMissiles = DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int sfTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1);
        int sfMissiles = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int tankLasers = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0);
        int tankTwins = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1);
        int hunters = DefenceSupport.fleetUnitCount(strike, 0, 0);
        int hunterTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 0, 1);
        boolean directQualPhase = qualificationMode && !directQualificationAssaultAttempted;

        boolean needTank = tanks < TARGET_GROUND_RETRY_TANKS && DefenceSupport.stock(active, BATTLE_TANK) > 0;
        boolean needTankTwin = tankTwins < tanks && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needTankLaser =
                tankLasers < (3 * tanks) && DefenceSupport.stock(active, DefenceSupport.LASER_CANNON) > 0;
        boolean needDest = (directQualPhase ? dest < TARGET_PRE_GROUND_DESTROYERS : !strike.hasFlightCapableShip())
                && DefenceSupport.stock(active, DESTROYER) > 0;
        boolean needSf = (directQualPhase ? sf < TARGET_PRE_GROUND_STARFIGHTERS : !strike.hasFlightCapableShip())
                && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) > 0;
        boolean needDestTwin =
                destTwins < (2 * dest) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needDestMissile = destMissiles < (4 * dest) && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needSfTwin = sfTwins < (4 * sf) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needSfMissile = sfMissiles < sf && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needHunter = directQualPhase
                && hunters < TARGET_PRE_GROUND_BONUS_HUNTERS
                && DefenceSupport.stock(active, DefenceSupport.HUNTER) > 0;
        boolean needHunterTwin = directQualPhase
                && hunterTwins < hunters
                && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;

        if (!needTank
                && !needTankTwin
                && !needTankLaser
                && !needDest
                && !needSf
                && !needDestTwin
                && !needDestMissile
                && !needSfTwin
                && !needSfMissile
                && !needHunter
                && !needHunterTwin) {
            if (qualificationMode) {
                if (dest < TARGET_PRE_GROUND_DESTROYERS && DefenceSupport.stock(active, DESTROYER) == 0) {
                    GameCommand pull = pullVanguardUnitIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 2);
                    if (pull != null) {
                        return pull;
                    }
                }
                if (sf < TARGET_PRE_GROUND_STARFIGHTERS
                        && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) == 0) {
                    GameCommand pull = pullVanguardUnitIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 1);
                    if (pull != null) {
                        return pull;
                    }
                }
                if (tanks < TARGET_GROUND_RETRY_TANKS && DefenceSupport.stock(active, BATTLE_TANK) == 0) {
                    GameCommand pull = pullVanguardUnitIfDocked(active, screen, FleetEquipmentCategory.GROUND_UNITS, 1);
                    if (pull != null) {
                        return pull;
                    }
                }
                if (directQualPhase
                        && hunters < TARGET_PRE_GROUND_BONUS_HUNTERS
                        && DefenceSupport.stock(active, DefenceSupport.HUNTER) == 0) {
                    return pullVanguardUnitIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 0);
                }
            }
            return null;
        }
        GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
        if (nav != null) {
            return nav;
        }
        if (needTank) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1);
        }
        if (needTankTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1, 1);
        }
        if (needTankLaser) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 0, 1);
        }
        if (needDest) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1);
        }
        if (needSf) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1);
        }
        if (needDestTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1, 1);
        }
        if (needDestMissile) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 2, 1);
        }
        if (needSfTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1, 1);
        }
        if (needSfMissile) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 2, 1);
        }
        if (needHunter) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 1);
        }
        return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 1, 1);
    }

    private GameCommand manufactureGroundRetryStock(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        if (!strike.hasFlightCapableShip()
                && DefenceSupport.stock(active, DESTROYER) == 0
                && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) == 0
                && DefenceSupport.queue(active, DefenceSupport.STARFIGHTER) == 0
                && DefenceSupport.done(active, DefenceSupport.STARFIGHTER)
                && PaidIntelligencePolicy.hasResources(active, 8_400L, 1_490, 1_730, 506, 490, 120, 515)) {
            return PaidIntelligencePolicy.manufactureItem(active, screen, DefenceSupport.STARFIGHTER, 1, 8_400L);
        }
        int tanksOnStrike = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int tanksHave =
                tanksOnStrike + DefenceSupport.stock(active, BATTLE_TANK) + DefenceSupport.queue(active, BATTLE_TANK);
        int tankBatch = Math.max(0, TARGET_GROUND_RETRY_TANKS - tanksHave);
        if (tankBatch > 0
                && DefenceSupport.done(active, BATTLE_TANK)
                && DefenceSupport.queue(active, BATTLE_TANK) == 0
                && PaidIntelligencePolicy.hasResources(active, 6_000L, 1_300, 1_215, 66, 95, 780, 150)) {
            return PaidIntelligencePolicy.manufactureItem(active, screen, BATTLE_TANK, tankBatch, 6_000L);
        }
        int twinsTotalNeed = tanksHave
                - (DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1)
                        + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        + DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN));
        int twinsBatch = Math.max(0, Math.min(8, twinsTotalNeed));
        if (twinsBatch > 0
                && DefenceSupport.done(active, DefenceSupport.TWIN_LASER_GUN)
                && DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN) == 0
                && PaidIntelligencePolicy.hasResources(active, 2_650L, 85, 75, 35, 25, 118, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.TWIN_LASER_GUN, twinsBatch, 2_650L);
        }
        int lasersNeed = (3 * tanksHave)
                - (DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0)
                        + DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                        + DefenceSupport.queue(active, DefenceSupport.LASER_CANNON));
        if (lasersNeed > 0
                && DefenceSupport.done(active, DefenceSupport.LASER_CANNON)
                && DefenceSupport.queue(active, DefenceSupport.LASER_CANNON) == 0
                && PaidIntelligencePolicy.hasResources(active, 1_550L, 50, 35, 16, 15, 78, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.LASER_CANNON, Math.min(8, lasersNeed), 1_550L);
        }
        return null;
    }

    private GameCommand finishGroundOrSupportEditor(
            CampaignView.Active active, ActiveManufacturingEditorView.Open editor) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        int sDest = strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 2) : 0;
        int sSf = strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 1) : 0;
        int sTanks = strike != null ? DefenceSupport.fleetUnitCount(strike, 1, 1) : 0;
        int sDestOwned = sDest + DefenceSupport.stock(active, DESTROYER) + DefenceSupport.queue(active, DESTROYER);
        int sSfOwned = sSf
                + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);
        int tanksTotal = sTanks + DefenceSupport.stock(active, BATTLE_TANK) + DefenceSupport.queue(active, BATTLE_TANK);
        int tankTwins = strike != null ? DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1) : 0;
        int tankLasers = strike != null ? DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0) : 0;
        int desired;
        if (!groundLossDockedAtHome
                || (qualificationMode
                        && !directQualificationAssaultAttempted
                        && !BATTLE_TANK.equals(editor.recipeId()))) {
            int sMissiles = strike != null
                    ? DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2)
                            + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2)
                    : 0;
            int sTwins = strike != null
                    ? DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1)
                            + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1)
                            + tankTwins
                    : 0;
            desired = switch (editor.recipeId()) {
                case SPACE_STATION -> 1 - DefenceSupport.stock(active, SPACE_STATION) - editor.existingQueue();
                case DESTROYER -> TARGET_PRE_GROUND_DESTROYERS - sDestOwned;
                case DefenceSupport.STARFIGHTER ->
                    TARGET_PRE_GROUND_STARFIGHTERS
                            - sSf
                            - DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                            - editor.existingQueue();
                case BATTLE_TANK ->
                    TARGET_PRE_GROUND_TANKS
                            - sTanks
                            - DefenceSupport.stock(active, BATTLE_TANK)
                            - editor.existingQueue();
                case MISSILE ->
                    ((4 * sDestOwned) + sSfOwned)
                            - sMissiles
                            - DefenceSupport.stock(active, MISSILE)
                            - editor.existingQueue();
                case DefenceSupport.TWIN_LASER_GUN ->
                    ((2 * sDestOwned) + (4 * sSfOwned) + tanksTotal)
                            - sTwins
                            - DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                            - editor.existingQueue();
                case DefenceSupport.LASER_CANNON ->
                    (3 * tanksTotal)
                            - tankLasers
                            - DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                            - editor.existingQueue();
                default -> 0;
            };
        } else {
            desired = switch (editor.recipeId()) {
                case BATTLE_TANK ->
                    TARGET_GROUND_RETRY_TANKS
                            - sTanks
                            - DefenceSupport.stock(active, BATTLE_TANK)
                            - editor.existingQueue();
                case DefenceSupport.TWIN_LASER_GUN ->
                    tanksTotal
                            - tankTwins
                            - DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                            - editor.existingQueue();
                case DefenceSupport.LASER_CANNON ->
                    (3 * tanksTotal)
                            - tankLasers
                            - DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                            - editor.existingQueue();
                case DefenceSupport.STARFIGHTER ->
                    strike != null && !strike.hasFlightCapableShip()
                            ? 1 - DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) - editor.existingQueue()
                            : 0;
                default -> 0;
            };
        }
        int batch = Math.min(8, Math.max(0, desired));
        int targetStaged =
                batch == 0 ? editor.existingQueue() : Math.min(editor.existingQueue() + batch, editor.maxQuantity());
        if (editor.stagedQuantity() < targetStaged) {
            return new GameCommand.AdjustManufacturingQuantity(targetStaged - editor.stagedQuantity());
        }
        if (editor.stagedQuantity() > targetStaged) {
            return new GameCommand.AdjustManufacturingQuantity(targetStaged - editor.stagedQuantity());
        }
        return batch > 0 && editor.stagedQuantity() > editor.existingQueue()
                ? new GameCommand.ConfirmManufacturingOrder()
                : new GameCommand.CancelManufacturingOrder();
    }

    private boolean isStrikeConquestReady(PlayerFleetView strike) {
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        boolean baseReady = strike.hasFlightCapableShip()
                && tanks >= TARGET_GROUND_RETRY_TANKS
                && DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1) >= tanks
                && DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0) >= (3 * tanks);
        if (!qualificationMode || directQualificationAssaultAttempted) {
            return baseReady;
        }
        return baseReady
                && dest >= TARGET_PRE_GROUND_DESTROYERS
                && sf >= TARGET_PRE_GROUND_STARFIGHTERS
                && DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1) >= (2 * dest)
                && DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2) >= (4 * dest)
                && DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1) >= (4 * sf)
                && DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2) >= sf;
    }

    private static GameCommand toggleDock(CampaignView.Active active, NavigationScreen screen, String fleetId) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.FLEET_CONTROL) {
            return new GameCommand.OpenFleetControl();
        }
        if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
            return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
        }
        if (!fleetId.equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.SelectFleetGroup(fleetId);
        }
        return new GameCommand.ToggleFleetLaunchOrDock(fleetId);
    }

    private static String fleetSummary(PlayerFleetView fleet) {
        if (fleet == null) {
            return "none";
        }
        return fleet.status()
                + "@"
                + fleet.targetBodyId()
                + "[d="
                + DefenceSupport.fleetUnitCount(fleet, 0, 2)
                + ",sf="
                + DefenceSupport.fleetUnitCount(fleet, 0, 1)
                + ",t="
                + DefenceSupport.fleetUnitCount(fleet, 1, 1)
                + "]";
    }
}
