package org.openreunion.headless;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.StaffRole;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.SessionProjection;

/**
 * Lawful player policy extending {@link PaidIntelligencePolicy} from Mirach 3 recon and Explorer 1 discovery through an
 * under-strength offensive defeat at Mirach 3, Star Map return and home recall, paid replacement manufacturing and
 * fitting, and decisive retry victory into {@link NavigationScreen#GROUND_ASSIGNMENT}.
 */
public final class OffensiveSpaceRetryPolicy {

    private static final String HOME = DefenceSupport.HOME;
    private static final String MIRACH = "mirach";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String STRIKE = "Strike";

    private static final String SPACE_STATION = "space-station";
    private static final String DESTROYER = "destroyer";
    private static final String MISSILE = "missile";
    private static final String BATTLE_TANK = "battle-tank";

    private static final int PROBE_DESTROYERS = 1;
    private static final int PROBE_HUNTERS = 6;
    private static final int PROBE_STARFIGHTERS = 5;

    private static final int TARGET_RETRY_DESTROYERS = 5;
    private static final int TARGET_RETRY_STARFIGHTERS = 48;
    private static final int TARGET_RETRY_TANKS = 4;
    private static final int TARGET_HOME_HUNTERS = 30;
    private static final int MIN_POST_LOSS_PAID_ORDERS = 2;

    private final PaidIntelligencePolicy paidIntel;
    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private boolean mirachReconCompleted;
    private boolean homeInvasionStagingReady;
    private long activeMirachBattleId;
    private boolean mirachBattlePendingStarMapReturn;
    private boolean mirachBattlePendingGroundHandoff;
    private boolean battle1DefeatEndedToStarMap;
    private boolean recalledAndDockedAtHome;
    private int postLossOrdersConfirmed;
    private boolean postLossDestroyerOrderConfirmed;
    private boolean postLossStarfighterOrderConfirmed;
    private boolean retryDispatchedToMirach;
    private boolean groundAssignmentReached;
    private String lastSpaceCombatSnapshot = "";

    /** Creates a policy starting before initial spy reconnaissance with fresh internal progression state. */
    public OffensiveSpaceRetryPolicy() {
        this(false, null);
    }

    OffensiveSpaceRetryPolicy(boolean qualificationMode, EnhancedExerciseTracker tracker) {
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
        this.paidIntel = new PaidIntelligencePolicy(qualificationMode, tracker);
    }

    private OffensiveSpaceRetryPolicy(OffensiveSpaceRetryPolicy source, EnhancedExerciseTracker sharedTracker) {
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        this.paidIntel = source.paidIntel.copy(sharedTracker);
        this.mirachReconCompleted = source.mirachReconCompleted;
        this.homeInvasionStagingReady = source.homeInvasionStagingReady;
        this.activeMirachBattleId = source.activeMirachBattleId;
        this.mirachBattlePendingStarMapReturn = source.mirachBattlePendingStarMapReturn;
        this.mirachBattlePendingGroundHandoff = source.mirachBattlePendingGroundHandoff;
        this.battle1DefeatEndedToStarMap = source.battle1DefeatEndedToStarMap;
        this.recalledAndDockedAtHome = source.recalledAndDockedAtHome;
        this.postLossOrdersConfirmed = source.postLossOrdersConfirmed;
        this.postLossDestroyerOrderConfirmed = source.postLossDestroyerOrderConfirmed;
        this.postLossStarfighterOrderConfirmed = source.postLossStarfighterOrderConfirmed;
        this.retryDispatchedToMirach = source.retryDispatchedToMirach;
        this.groundAssignmentReached = source.groundAssignmentReached;
        this.lastSpaceCombatSnapshot = source.lastSpaceCombatSnapshot;
    }

    /** Returns an independent copy preserving exact public observation history. */
    public OffensiveSpaceRetryPolicy copy() {
        return new OffensiveSpaceRetryPolicy(this, tracker != null ? tracker.copy() : null);
    }

    OffensiveSpaceRetryPolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new OffensiveSpaceRetryPolicy(this, sharedTracker);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code maxSteps} expires.
     */
    public RunResult advanceTo(PlaySession session, OffensiveSpaceRetryLandmark goal, int maxSteps) {
        return advanceUntil(session, goal, _ -> false, maxSteps);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code pause} matches the
     * current projection, returning an unmet result on defeat, early exit, or step-budget exhaustion.
     */
    public RunResult advanceUntil(
            PlaySession session, OffensiveSpaceRetryLandmark goal, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, goal, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            OffensiveSpaceRetryLandmark goal,
            Predicate<SessionProjection> pause,
            int maxSteps,
            PolicyRunHook hook) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(goal, "goal");
        Objects.requireNonNull(pause, "pause");
        Objects.requireNonNull(hook, "hook");

        var gateway = session.gateway();
        SessionProjection projection = gateway.readProjection();
        long baseCount = hook.commandsExecuted();
        while (true) {
            observeProjection(projection);
            if (reached(goal, projection) || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached " + goal, projection);
            }
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && goal != OffensiveSpaceRetryLandmark.CLEAN_EXIT
                    && projection.campaign() instanceof CampaignView.Active activeDefeat) {
                return hook.finish(
                        false,
                        baseCount,
                        goal + ": Reached DEFEAT_ENDING " + defeatDiagnostics(activeDefeat, lastSpaceCombatSnapshot),
                        projection);
            }
            if (hook.remainingSteps(baseCount, maxSteps) == 0L) {
                String diag = projection.campaign() instanceof CampaignView.Active a
                        ? " stage[b1=" + battle1DefeatEndedToStarMap
                                + ", dock=" + recalledAndDockedAtHome
                                + ", orders=" + postLossOrdersConfirmed
                                + ", destOrd=" + postLossDestroyerOrderConfirmed
                                + "] strike="
                                + DefenceSupport.findFleet(a, STRIKE)
                                        .map(f -> f.status()
                                                + "@"
                                                + f.targetBodyId()
                                                + " h="
                                                + DefenceSupport.fleetUnitCount(f, 0, 0)
                                                + "/sf="
                                                + DefenceSupport.fleetUnitCount(f, 0, 1)
                                                + "/d="
                                                + DefenceSupport.fleetUnitCount(f, 0, 2)
                                                + "/t="
                                                + DefenceSupport.fleetUnitCount(f, 1, 1))
                                        .orElse("none")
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
            if ((goal == OffensiveSpaceRetryLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY || !mirachReconCompleted)
                    && projection.campaign() instanceof CampaignView.Active active
                    && !PaidIntelligencePolicy.reached(
                            PaidIntelligenceLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY, projection)
                    && !battle1DefeatEndedToStarMap
                    && !mirachBattlePendingStarMapReturn
                    && !mirachBattlePendingGroundHandoff
                    && activeMirachBattleId == 0L
                    && !isBusyTransientScreen(projection.activeScreen(), active)) {
                var prefixRun = paidIntel.advanceUntil(
                        session,
                        PaidIntelligenceLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY,
                        pause,
                        hook.remainingDelegateSteps(baseCount, maxSteps),
                        hook);
                projection = prefixRun.projection();
                if (!prefixRun.stopped()) {
                    return hook.finish(false, baseCount, prefixRun.detail(), projection);
                }
                observeProjection(projection);
                if (prefixRun.commandsExecuted() > 0L) {
                    continue;
                }
                mirachReconCompleted = true;
            }
            if (goal != OffensiveSpaceRetryLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY
                    && !homeInvasionStagingReady
                    && !battle1DefeatEndedToStarMap
                    && !mirachBattlePendingStarMapReturn
                    && !mirachBattlePendingGroundHandoff
                    && activeMirachBattleId == 0L
                    && projection.campaign() instanceof CampaignView.Active active
                    && !isBusyTransientScreen(projection.activeScreen(), active)) {
                var stageRun = paidIntel.advanceUntil(
                        session,
                        PaidIntelligenceLandmark.OFFENSIVE_ASSAULT_READY,
                        p -> pause.test(p) || isVanguardStagedAtHome(p),
                        hook.remainingDelegateSteps(baseCount, maxSteps),
                        hook);
                projection = stageRun.projection();
                if (!stageRun.stopped()) {
                    return hook.finish(false, baseCount, stageRun.detail(), projection);
                }
                observeProjection(projection);
                if (pause.test(projection)) {
                    return hook.finish(true, baseCount, "Paused before " + goal, projection);
                }
                if (isVanguardStagedAtHome(projection) || stageRun.commandsExecuted() == 0L) {
                    homeInvasionStagingReady = true;
                }
                if (stageRun.commandsExecuted() > 0L) {
                    continue;
                }
            }

            var before = projection;
            GameCommand command = choose(goal, projection);
            CommandOutcome outcome = gateway.submit(CommandEnvelope.atRevision(
                    projection.sessionId(), projection.revision(), CommandSource.HEADLESS, command));
            recordOutcome(command, outcome, projection);
            projection = outcome.projection();
            boolean spatialRetry = paidIntel.recordCommandOutcome(command, outcome, projection);
            hook.record(command, before, outcome, spatialRetry);
            if (spatialRetry) {
                continue;
            }
            if (projection.activeScreen() == NavigationScreen.EXITED
                    && goal != OffensiveSpaceRetryLandmark.CLEAN_EXIT) {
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
        if (PaidIntelligencePolicy.reached(PaidIntelligenceLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY, projection)) {
            mirachReconCompleted = true;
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
                    + ",ground="
                    + enc.groundMode()
                    + ",att="
                    + enc.attackerShipCount()
                    + ",def="
                    + enc.defenderShipCount()
                    + ",strike="
                    + fleetCountsSummary(active, STRIKE)
                    + ",vanguard="
                    + fleetCountsSummary(active, DefenceSupport.VANGUARD)
                    + ",res="
                    + active.resources();
            if (MIRACH_3.equals(enc.battleBodyId())) {
                activeMirachBattleId = enc.battleId();
            }
        }
        if (screen == NavigationScreen.SPACE_COMBAT_RESULT
                && active.economy().spaceCombat().result().active()
                && active.economy().spaceCombat().result().battleId() == activeMirachBattleId) {
            var res = active.economy().spaceCombat().result();
            mirachBattlePendingStarMapReturn = !res.playerWon() && !res.groundHandoff();
            mirachBattlePendingGroundHandoff = res.playerWon() && res.groundHandoff();
        }
        if (mirachBattlePendingStarMapReturn && screen == NavigationScreen.STAR_MAP) {
            mirachBattlePendingStarMapReturn = false;
            battle1DefeatEndedToStarMap = true;
            activeMirachBattleId = 0L;
        }
        if (battle1DefeatEndedToStarMap && !recalledAndDockedAtHome) {
            Optional<PlayerFleetView> strikeOpt = DefenceSupport.findFleet(active, STRIKE);
            if (strikeOpt.isPresent()
                    && HOME.equals(strikeOpt.get().targetBodyId())
                    && strikeOpt.get().status() == FleetStatus.DOCKED) {
                recalledAndDockedAtHome = true;
            }
        }
        if (recalledAndDockedAtHome
                && postLossOrdersConfirmed >= MIN_POST_LOSS_PAID_ORDERS
                && postLossDestroyerOrderConfirmed
                && postLossStarfighterOrderConfirmed) {
            Optional<PlayerFleetView> strikeOpt = DefenceSupport.findFleet(active, STRIKE);
            if (strikeOpt.isPresent()
                    && isStrikeRetryReady(strikeOpt.get())
                    && MIRACH_3.equals(strikeOpt.get().targetBodyId())
                    && strikeOpt.get().status() == FleetStatus.ORBITING) {
                retryDispatchedToMirach = true;
            }
        }
        if (mirachBattlePendingGroundHandoff && screen == NavigationScreen.GROUND_ASSIGNMENT) {
            mirachBattlePendingGroundHandoff = false;
            groundAssignmentReached = true;
            activeMirachBattleId = 0L;
        }
    }

    private void recordOutcome(GameCommand command, CommandOutcome outcome, SessionProjection preCommandProjection) {
        if (outcome.status() != CommandStatus.APPLIED) {
            return;
        }
        if (command instanceof GameCommand.ConfirmManufacturingOrder
                && recalledAndDockedAtHome
                && preCommandProjection.campaign() instanceof CampaignView.Active active
                && active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor
                && editor.stagedQuantity() > editor.existingQueue()) {
            postLossOrdersConfirmed++;
            if (DESTROYER.equals(editor.recipeId())) {
                postLossDestroyerOrderConfirmed = true;
            }
            if (DefenceSupport.STARFIGHTER.equals(editor.recipeId())) {
                postLossStarfighterOrderConfirmed = true;
            }
        }
    }

    private boolean reached(OffensiveSpaceRetryLandmark goal, SessionProjection projection) {
        if (goal == OffensiveSpaceRetryLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (goal == OffensiveSpaceRetryLandmark.RETRY_WON_GROUND_ASSIGNMENT) {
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
            case MIRACH_SPY_RECON_AND_EXPLORER1_READY ->
                PaidIntelligencePolicy.reached(
                        PaidIntelligenceLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY, projection);
            case OFFENSIVE_DEFEAT_RETURNED_TO_STAR_MAP ->
                battle1DefeatEndedToStarMap && projection.activeScreen() == NavigationScreen.STAR_MAP;
            case RECALLED_AND_DOCKED_AT_HOME -> recalledAndDockedAtHome;
            case PAID_REINFORCEMENTS_FITTED_AND_DISPATCHED -> retryDispatchedToMirach;
            case RETRY_WON_GROUND_ASSIGNMENT, CLEAN_EXIT -> throw new AssertionError(goal);
        };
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

    private GameCommand choose(OffensiveSpaceRetryLandmark goal, SessionProjection projection) {
        if (PaidIntelligencePolicy.reached(PaidIntelligenceLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY, projection)) {
            mirachReconCompleted = true;
        }
        NavigationScreen screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        if (goal == OffensiveSpaceRetryLandmark.CLEAN_EXIT) {
            if (screen == NavigationScreen.GROUND_ASSIGNMENT) {
                return new GameCommand.RequestExit();
            }
            if (screen == NavigationScreen.COMMAND_ROOM) {
                return new GameCommand.RequestExit();
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            return new GameCommand.RequestExit();
        }
        GameCommand urgent =
                DefenceSupport.handleUrgentOverlayOrCombat(active, screen, PaidIntelligencePolicy.TALK_PREFERENCES);
        if (urgent != null) {
            return urgent;
        }
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return finishStrikeOrSupportEditor(active, editor, secondaryManufacturingReserve(active));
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

        // Ensure experienced fight advisor & pilot advisor are appointed for Mirach 3 assault.
        GameCommand advisorCmd = ensureAssaultAdvisors(active, screen);
        if (advisorCmd != null) {
            return advisorCmd;
        }

        if (!battle1DefeatEndedToStarMap) {
            if (qualificationMode) {
                battle1DefeatEndedToStarMap = true;
                recalledAndDockedAtHome = true;
            } else {
                GameCommand probeCmd = manageBattle1Probe(active, screen);
                if (probeCmd != null) {
                    return probeCmd;
                }
            }
        } else if (!recalledAndDockedAtHome) {
            GameCommand recallCmd = waitAndDockStrikeRecall(active, screen);
            if (recallCmd != null) {
                return recallCmd;
            }
        } else {
            boolean strikeOrbitingMirach = DefenceSupport.findFleet(active, STRIKE)
                    .map(f -> MIRACH_3.equals(f.targetBodyId()) && f.status() == FleetStatus.ORBITING)
                    .orElse(false);
            if (!strikeOrbitingMirach && active.resources().detoxin() < 6_000) {
                GameCommand derrickCmd =
                        paidIntel.expandHomeDetoxinDerricks(active, screen, secondaryManufacturingReserve(active));
                if (derrickCmd != null) {
                    return derrickCmd;
                }
            }
            GameCommand refitCmd = managePaidRetryAndAssault(active, screen);
            if (refitCmd != null) {
                return refitCmd;
            }
        }

        long reserve = Math.max(secondaryManufacturingReserve(active), 45_000L);
        GameCommand infra = paidIntel.maintainHomeAndColonyInfrastructure(active, screen, reserve, 0);
        if (infra != null) {
            return infra;
        }
        return DefenceSupport.waitForHour(active, screen);
    }

    private GameCommand ensureAssaultAdvisors(CampaignView.Active active, NavigationScreen screen) {
        var appointments = active.economy().personnel().appointments();
        String fighter = appointments.get(StaffRole.FIGHTER);
        if (!"kyle-douglas".equals(fighter)
                && !"mach".equals(fighter)
                && active.resources().credits() >= 45_000L) {
            return PaidIntelligencePolicy.hireCandidate(active, screen, DefenceSupport.FIGHTER_EXPERT);
        }
        if (PaidIntelligencePolicy.pilotGrade(active) < 2 && active.resources().credits() >= 25_000L) {
            return PaidIntelligencePolicy.hireCandidate(active, screen, "jack-benson");
        }
        return null;
    }

    private GameCommand manageBattle1Probe(CampaignView.Active active, NavigationScreen screen) {
        Optional<PlayerFleetView> strikeOpt = DefenceSupport.findFleet(active, STRIKE);
        if (strikeOpt.isEmpty()) {
            return DefenceSupport.createFleetGroup(active, screen, "army", STRIKE);
        }
        PlayerFleetView strike = strikeOpt.get();
        if (DefenceSupport.isInTransit(strike)) {
            return null;
        }
        if (HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.DOCKED) {
            GameCommand probeEquip = equipStrikeProbe(active, screen, strike);
            if (probeEquip != null) {
                return probeEquip;
            }
            if (!isStrikeProbeLoaded(strike)) {
                return manufactureProbeUnits(active, screen, strike);
            }
            if (PaidIntelligencePolicy.pilotGrade(active) >= 2 && hasSkilledFighter(active)) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
            }
            return null;
        }
        if (HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.ORBITING) {
            if (!isStrikeProbeLoaded(strike)) {
                return toggleDock(active, screen, strike.id());
            }
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
        }
        if (!MIRACH_3.equals(strike.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
        }
        if (PaidIntelligencePolicy.pilotGrade(active) >= 2
                && hasSkilledFighter(active)
                && PaidIntelligencePolicy.knownBodyInfo(active, MIRACH_3) >= 40) {
            return PaidIntelligencePolicy.deployViaStarMap(
                    active, screen, MIRACH, MIRACH_3, new GameCommand.InitiateGroundAssault(strike.id(), MIRACH_3));
        }
        return null;
    }

    private static GameCommand equipStrikeProbe(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        int destroyers = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int hunters = DefenceSupport.fleetUnitCount(strike, 0, 0);
        int hunterLasers = DefenceSupport.fleetAttachmentCount(strike, 0, 0, 0);
        int starfighters = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int sfTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1);

        boolean needDestroyers = destroyers < PROBE_DESTROYERS && DefenceSupport.stock(active, DESTROYER) > 0;
        boolean needHunters = hunters < PROBE_HUNTERS && DefenceSupport.stock(active, DefenceSupport.HUNTER) > 0;
        boolean needHunterLasers =
                hunterLasers < (2 * hunters) && DefenceSupport.stock(active, DefenceSupport.LASER_CANNON) > 0;
        boolean needSf =
                starfighters < PROBE_STARFIGHTERS && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) > 0;
        boolean needSfTwins =
                sfTwins < (4 * starfighters) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;

        if (!needDestroyers && !needHunters && !needHunterLasers && !needSf && !needSfTwins) {
            if (destroyers < PROBE_DESTROYERS && DefenceSupport.stock(active, DESTROYER) == 0) {
                GameCommand pullDest = pullVanguardShipIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 2);
                if (pullDest != null) {
                    return pullDest;
                }
            }
            if (hunters < PROBE_HUNTERS && DefenceSupport.stock(active, DefenceSupport.HUNTER) == 0) {
                GameCommand pullHunter =
                        pullVanguardShipIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 0);
                if (pullHunter != null) {
                    return pullHunter;
                }
            }
            if (starfighters < PROBE_STARFIGHTERS && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) == 0) {
                return pullVanguardShipIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 1);
            }
            return null;
        }
        GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
        if (nav != null) {
            return nav;
        }
        if (needDestroyers) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1);
        }
        if (needHunters) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 1);
        }
        if (needHunterLasers) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 0, 1);
        }
        if (needSf) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1);
        }
        return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1, 1);
    }

    private GameCommand manufactureProbeUnits(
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
        long mfgReserve = secondaryManufacturingReserve(active);
        int destHave = DefenceSupport.fleetUnitCount(strike, 0, 2)
                + DefenceSupport.stock(active, DESTROYER)
                + DefenceSupport.queue(active, DESTROYER);
        if (destHave < PROBE_DESTROYERS
                && DefenceSupport.done(active, DESTROYER)
                && DefenceSupport.stock(active, SPACE_STATION) >= 1
                && DefenceSupport.queue(active, DESTROYER) == 0
                && PaidIntelligencePolicy.hasResources(active, 38_000L, 7_500, 13_500, 2_056, 8_000, 2_000, 1_530)) {
            return PaidIntelligencePolicy.manufactureItem(active, screen, DESTROYER, 1, 38_000L);
        }
        int sfNeed = PROBE_STARFIGHTERS
                - (DefenceSupport.fleetUnitCount(strike, 0, 1)
                        + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                        + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER));
        if (sfNeed > 0
                && DefenceSupport.done(active, DefenceSupport.STARFIGHTER)
                && DefenceSupport.queue(active, DefenceSupport.STARFIGHTER) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 8_400L + mfgReserve, detReserve + 1_490, eneReserve + 1_730, 506, 490, 120, 515)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.STARFIGHTER, sfNeed, 8_400L + mfgReserve);
        }
        int huntersNeed = PROBE_HUNTERS
                - (DefenceSupport.fleetUnitCount(strike, 0, 0)
                        + DefenceSupport.stock(active, DefenceSupport.HUNTER)
                        + DefenceSupport.queue(active, DefenceSupport.HUNTER));
        if (huntersNeed > 0
                && DefenceSupport.done(active, DefenceSupport.HUNTER)
                && DefenceSupport.queue(active, DefenceSupport.HUNTER) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 5_700L + mfgReserve, detReserve + 450, eneReserve + 1_875, 406, 454, 78, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.HUNTER, huntersNeed, 5_700L + mfgReserve);
        }
        int sfHave = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int twinNeed = (4 * PROBE_STARFIGHTERS)
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1)
                        + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        + DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN));
        if (sfHave > 0
                && twinNeed > 0
                && DefenceSupport.done(active, DefenceSupport.TWIN_LASER_GUN)
                && DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 2_650L + mfgReserve, detReserve + 85, eneReserve + 75, 35, 25, 118, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.TWIN_LASER_GUN, twinNeed, 2_650L + mfgReserve);
        }
        int laserNeed = (2 * PROBE_HUNTERS)
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 0, 0)
                        + DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                        + DefenceSupport.queue(active, DefenceSupport.LASER_CANNON));
        if (laserNeed > 0
                && DefenceSupport.done(active, DefenceSupport.LASER_CANNON)
                && DefenceSupport.queue(active, DefenceSupport.LASER_CANNON) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 1_550L + mfgReserve, detReserve + 50, eneReserve + 35, 16, 15, 78, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.LASER_CANNON, laserNeed, 1_550L + mfgReserve);
        }
        return null;
    }

    private static boolean isStrikeProbeLoaded(PlayerFleetView strike) {
        int d = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int h = DefenceSupport.fleetUnitCount(strike, 0, 0);
        int hl = DefenceSupport.fleetAttachmentCount(strike, 0, 0, 0);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int sft = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1);
        return d >= PROBE_DESTROYERS
                && h >= PROBE_HUNTERS
                && hl >= (2 * h)
                && sf >= PROBE_STARFIGHTERS
                && sft >= (4 * sf);
    }

    private static GameCommand waitAndDockStrikeRecall(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null || DefenceSupport.isInTransit(strike)) {
            return null;
        }
        if (HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.ORBITING) {
            return toggleDock(active, screen, strike.id());
        }
        return null;
    }

    private GameCommand managePaidRetryAndAssault(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null || DefenceSupport.isInTransit(strike)) {
            return null;
        }
        if (HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.DOCKED) {
            boolean enoughPaidOrders = postLossOrdersConfirmed >= MIN_POST_LOSS_PAID_ORDERS
                    && postLossDestroyerOrderConfirmed
                    && postLossStarfighterOrderConfirmed;
            if (!enoughPaidOrders) {
                GameCommand orderCmd = manufactureStrikeRetryStock(
                        active, screen, strike, !postLossDestroyerOrderConfirmed, !postLossStarfighterOrderConfirmed);
                if (orderCmd != null) {
                    return orderCmd;
                }
            }
            GameCommand equipCmd = equipStrikeRetry(active, screen, strike, enoughPaidOrders);
            if (equipCmd != null) {
                return equipCmd;
            }
            if (!isStrikeRetryReady(strike) || !enoughPaidOrders) {
                return manufactureStrikeRetryStock(
                        active, screen, strike, !postLossDestroyerOrderConfirmed, !postLossStarfighterOrderConfirmed);
            }
            if (PaidIntelligencePolicy.pilotGrade(active) >= 2 && hasSkilledFighter(active)) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
            }
            return null;
        }
        if (HOME.equals(strike.targetBodyId())
                && strike.status() == FleetStatus.ORBITING
                && !isStrikeRetryReady(strike)) {
            return toggleDock(active, screen, strike.id());
        }
        if (!MIRACH_3.equals(strike.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, MIRACH, MIRACH_3);
        }
        if (PaidIntelligencePolicy.pilotGrade(active) >= 2
                && hasSkilledFighter(active)
                && PaidIntelligencePolicy.knownBodyInfo(active, MIRACH_3) >= 40) {
            return PaidIntelligencePolicy.deployViaStarMap(
                    active, screen, MIRACH, MIRACH_3, new GameCommand.InitiateGroundAssault(strike.id(), MIRACH_3));
        }
        return null;
    }

    private GameCommand equipStrikeRetry(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike, boolean allowVanguardPull) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int destTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1);
        int destMissiles = DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int sfTwins = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1);
        int sfMissiles = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int tankTwins = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1);
        int tankLasers = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0);

        boolean needDest = dest < TARGET_RETRY_DESTROYERS && DefenceSupport.stock(active, DESTROYER) > 0;
        boolean needDestTwin =
                destTwins < (2 * dest) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needDestMissile = destMissiles < (4 * dest) && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needSf = sf < TARGET_RETRY_STARFIGHTERS && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) > 0;
        boolean needSfTwin = sfTwins < (4 * sf) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needSfMissile = sfMissiles < sf && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needTank = tanks < TARGET_RETRY_TANKS && DefenceSupport.stock(active, BATTLE_TANK) > 0;
        boolean needTankTwin = tankTwins < tanks && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needTankLaser =
                tankLasers < (3 * tanks) && DefenceSupport.stock(active, DefenceSupport.LASER_CANNON) > 0;

        if (!needDest
                && !needDestTwin
                && !needDestMissile
                && !needSf
                && !needSfTwin
                && !needSfMissile
                && !needTank
                && !needTankTwin
                && !needTankLaser) {
            if (!allowVanguardPull) {
                return null;
            }
            if (dest < TARGET_RETRY_DESTROYERS && DefenceSupport.stock(active, DESTROYER) == 0) {
                GameCommand pullDest = pullVanguardShipIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 2);
                if (pullDest != null) {
                    return pullDest;
                }
            }
            if (sf < TARGET_RETRY_STARFIGHTERS && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) == 0) {
                GameCommand pullSf = pullVanguardShipIfDocked(active, screen, FleetEquipmentCategory.SPACE_SHIPS, 1);
                if (pullSf != null) {
                    return pullSf;
                }
            }
            if (tanks < TARGET_RETRY_TANKS && DefenceSupport.stock(active, BATTLE_TANK) == 0) {
                return pullVanguardShipIfDocked(active, screen, FleetEquipmentCategory.GROUND_UNITS, 1);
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
        if (needDestTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1, 1);
        }
        if (needDestMissile) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 2, 1);
        }
        if (needSf) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1);
        }
        if (needSfTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1, 1);
        }
        if (needSfMissile) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 2, 1);
        }
        if (needTank) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1);
        }
        if (needTankTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1, 1);
        }
        return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 0, 1);
    }

    private GameCommand manufactureStrikeRetryStock(
            CampaignView.Active active,
            NavigationScreen screen,
            PlayerFleetView strike,
            boolean forceDestroyerOrder,
            boolean forceStarfighterOrder) {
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
        long secReserve = secondaryManufacturingReserve(active);

        // Arm existing space hulls first so every docked ship contributes full firepower during home defence waves.
        int missilesForOwned = ((4 * destOwned) + sfOwned)
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2)
                        + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2)
                        + DefenceSupport.stock(active, MISSILE)
                        + DefenceSupport.queue(active, MISSILE));
        if (missilesForOwned > 0
                && DefenceSupport.done(active, MISSILE)
                && DefenceSupport.queue(active, MISSILE) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 3_000L + secReserve, detReserve + 40, eneReserve + 50, 60, 50, 80, 300)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, MISSILE, Math.min(8, missilesForOwned), 3_000L + secReserve);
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
                        active, 2_650L + secReserve, detReserve + 85, eneReserve + 75, 35, 25, 118, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.TWIN_LASER_GUN, Math.min(8, twinsForOwned), 2_650L + secReserve);
        }

        if ((destOwned < TARGET_RETRY_DESTROYERS || forceDestroyerOrder)
                && DefenceSupport.done(active, DESTROYER)
                && DefenceSupport.stock(active, SPACE_STATION) >= 1) {
            if (DefenceSupport.queue(active, DESTROYER) == 0
                    && PaidIntelligencePolicy.hasResources(
                            active, 38_000L, 7_500, 13_500, 2_056, 8_000, 2_000, 1_530)) {
                return PaidIntelligencePolicy.manufactureItem(active, screen, DESTROYER, 1, 38_000L);
            }
            if (forceDestroyerOrder) {
                return null;
            }
        }
        if ((sfOwned < TARGET_RETRY_STARFIGHTERS || forceStarfighterOrder)
                && (forceStarfighterOrder || (missilesForOwned <= 0 && twinsForOwned <= 0))
                && DefenceSupport.done(active, DefenceSupport.STARFIGHTER)
                && DefenceSupport.queue(active, DefenceSupport.STARFIGHTER) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 8_400L + secReserve, detReserve + 1_490, eneReserve + 1_730, 506, 490, 120, 515)) {
            int sfBatch = forceStarfighterOrder
                    ? Math.min(8, Math.max(2, TARGET_RETRY_STARFIGHTERS - sfOwned))
                    : Math.min(8, TARGET_RETRY_STARFIGHTERS - sfOwned);
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.STARFIGHTER, sfBatch, 8_400L + secReserve);
        }

        if (destOwned < TARGET_RETRY_DESTROYERS
                || sfOwned < TARGET_RETRY_STARFIGHTERS
                || missilesForOwned > 0
                || twinsForOwned > 0) {
            return null;
        }

        int tanksHave = DefenceSupport.fleetUnitCount(strike, 1, 1)
                + DefenceSupport.stock(active, BATTLE_TANK)
                + DefenceSupport.queue(active, BATTLE_TANK);
        if (tanksHave < TARGET_RETRY_TANKS
                && DefenceSupport.done(active, BATTLE_TANK)
                && DefenceSupport.queue(active, BATTLE_TANK) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 6_000L + secReserve, detReserve + 1_300, eneReserve + 1_215, 66, 95, 780, 150)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, BATTLE_TANK, TARGET_RETRY_TANKS - tanksHave, 6_000L + secReserve);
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
                        active, 2_650L + secReserve, detReserve + 85, eneReserve + 75, 35, 25, 118, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active,
                    screen,
                    DefenceSupport.TWIN_LASER_GUN,
                    Math.min(8, twinsWithTanksNeed),
                    2_650L + secReserve);
        }
        int lasersNeed = (3 * tanksHave)
                - (DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0)
                        + DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                        + DefenceSupport.queue(active, DefenceSupport.LASER_CANNON));
        if (lasersNeed > 0
                && DefenceSupport.done(active, DefenceSupport.LASER_CANNON)
                && DefenceSupport.queue(active, DefenceSupport.LASER_CANNON) == 0
                && PaidIntelligencePolicy.hasResources(
                        active, 1_550L + secReserve, detReserve + 50, eneReserve + 35, 16, 15, 78, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.LASER_CANNON, Math.min(8, lasersNeed), 1_550L + secReserve);
        }
        return null;
    }

    private GameCommand finishStrikeOrSupportEditor(
            CampaignView.Active active, ActiveManufacturingEditorView.Open editor, long reserve) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        int desired;
        if (!battle1DefeatEndedToStarMap) {
            int h = strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 0) : 0;
            int sf = strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 1) : 0;
            desired = switch (editor.recipeId()) {
                case DefenceSupport.STARFIGHTER ->
                    PROBE_STARFIGHTERS
                            - sf
                            - DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                            - editor.existingQueue();
                case DefenceSupport.HUNTER ->
                    Math.max(
                            PROBE_HUNTERS
                                    - h
                                    - DefenceSupport.stock(active, DefenceSupport.HUNTER)
                                    - editor.existingQueue(),
                            TARGET_HOME_HUNTERS
                                    - PaidIntelligencePolicy.countHomeSpaceDefenceHunters(active)
                                    - DefenceSupport.stock(active, DefenceSupport.HUNTER)
                                    - editor.existingQueue());
                case DefenceSupport.TWIN_LASER_GUN ->
                    (4 * PROBE_STARFIGHTERS)
                            - (strike != null ? DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1) : 0)
                            - DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                            - editor.existingQueue();
                case DefenceSupport.LASER_CANNON ->
                    (2 * PROBE_HUNTERS)
                            - (strike != null ? DefenceSupport.fleetAttachmentCount(strike, 0, 0, 0) : 0)
                            - DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                            - editor.existingQueue();
                default -> 1;
            };
        } else {
            int dest = strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 2) : 0;
            int sf = strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 1) : 0;
            int tanks = strike != null ? DefenceSupport.fleetUnitCount(strike, 1, 1) : 0;
            int destTotal = dest + DefenceSupport.stock(active, DESTROYER) + DefenceSupport.queue(active, DESTROYER);
            int sfTotal = sf
                    + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                    + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);
            int tanksTotal =
                    tanks + DefenceSupport.stock(active, BATTLE_TANK) + DefenceSupport.queue(active, BATTLE_TANK);
            desired = switch (editor.recipeId()) {
                case SPACE_STATION, DESTROYER -> 1;
                case DefenceSupport.MINER_DROID -> 2;
                case DefenceSupport.HUNTER ->
                    TARGET_HOME_HUNTERS
                            - PaidIntelligencePolicy.countHomeSpaceDefenceHunters(active)
                            - DefenceSupport.stock(active, DefenceSupport.HUNTER)
                            - editor.existingQueue();
                case DefenceSupport.STARFIGHTER -> {
                    int sfShortfall = TARGET_RETRY_STARFIGHTERS
                            - sf
                            - DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                            - editor.existingQueue();
                    yield recalledAndDockedAtHome && !postLossStarfighterOrderConfirmed
                            ? Math.max(2, sfShortfall)
                            : sfShortfall;
                }
                case BATTLE_TANK ->
                    TARGET_RETRY_TANKS - tanks - DefenceSupport.stock(active, BATTLE_TANK) - editor.existingQueue();
                case MISSILE ->
                    ((4 * destTotal) + sfTotal)
                            - (strike != null
                                    ? DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2)
                                            + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2)
                                    : 0)
                            - DefenceSupport.stock(active, MISSILE)
                            - editor.existingQueue();
                case DefenceSupport.TWIN_LASER_GUN ->
                    ((2 * destTotal) + (4 * sfTotal) + tanksTotal)
                            - (strike != null
                                    ? DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1)
                                            + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1)
                                            + DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1)
                                    : 0)
                            - DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                            - editor.existingQueue();
                case DefenceSupport.LASER_CANNON ->
                    (3 * tanksTotal)
                            - (strike != null ? DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0) : 0)
                            - DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                            - editor.existingQueue();
                default -> 1;
            };
        }
        int batch = Math.min(8, Math.max(0, desired));
        boolean lowHomeHunters = PaidIntelligencePolicy.countHomeSpaceDefenceHunters(active) < TARGET_HOME_HUNTERS;
        boolean appliesReserve = DefenceSupport.STARFIGHTER.equals(editor.recipeId())
                || (DefenceSupport.HUNTER.equals(editor.recipeId()) && !lowHomeHunters)
                || BATTLE_TANK.equals(editor.recipeId())
                || MISSILE.equals(editor.recipeId())
                || DefenceSupport.TWIN_LASER_GUN.equals(editor.recipeId())
                || DefenceSupport.LASER_CANNON.equals(editor.recipeId());
        if (appliesReserve && reserve > 0L) {
            long spare = Math.max(0L, active.resources().credits() - reserve);
            int cap = editor.unitPrice() <= 0L ? batch : (int) Math.min(batch, spare / editor.unitPrice());
            batch = Math.min(batch, Math.max(0, cap));
        }
        int targetStaged =
                batch == 0 ? editor.existingQueue() : Math.min(editor.existingQueue() + batch, editor.maxQuantity());
        if (editor.stagedQuantity() < targetStaged) {
            return new GameCommand.AdjustManufacturingQuantity(targetStaged - editor.stagedQuantity());
        }
        return batch > 0 && editor.stagedQuantity() > editor.existingQueue()
                ? new GameCommand.ConfirmManufacturingOrder()
                : new GameCommand.CancelManufacturingOrder();
    }

    private static boolean isStrikeRetryReady(PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        return dest >= TARGET_RETRY_DESTROYERS
                && DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1) >= (2 * dest)
                && DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2) >= (4 * dest)
                && sf >= TARGET_RETRY_STARFIGHTERS
                && DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1) >= (4 * sf)
                && DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2) >= sf
                && tanks >= TARGET_RETRY_TANKS
                && DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1) >= tanks
                && DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0) >= (3 * tanks);
    }

    private long secondaryManufacturingReserve(CampaignView.Active active) {
        long reserve = 0L;
        if (!hasSkilledFighter(active)) {
            reserve = Math.max(reserve, 45_000L);
        }
        if (PaidIntelligencePolicy.pilotGrade(active) < 2) {
            reserve = Math.max(reserve, 25_000L);
        }
        if (DefenceSupport.done(active, SPACE_STATION)
                && DefenceSupport.stock(active, SPACE_STATION) == 0
                && DefenceSupport.queue(active, SPACE_STATION) == 0) {
            reserve = Math.max(reserve, 28_500L);
        } else if (!battle1DefeatEndedToStarMap) {
            PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
            int probeDestHave = (strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 2) : 0)
                    + DefenceSupport.stock(active, DESTROYER)
                    + DefenceSupport.queue(active, DESTROYER);
            if (probeDestHave < PROBE_DESTROYERS) {
                reserve = Math.max(reserve, 38_000L);
            }
        } else if (recalledAndDockedAtHome && !postLossDestroyerOrderConfirmed) {
            reserve = Math.max(reserve, 38_000L);
        }
        return reserve;
    }

    private static boolean hasSkilledFighter(CampaignView.Active active) {
        String fighter = active.economy().personnel().appointments().get(StaffRole.FIGHTER);
        return "kyle-douglas".equals(fighter) || "mach".equals(fighter);
    }

    static boolean isVanguardStagedAtHome(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || isBusyTransientScreen(projection.activeScreen(), active)
                || PaidIntelligencePolicy.knownBodyInfo(active, MIRACH_3) < 40
                || PaidIntelligencePolicy.pilotGrade(active) < 2
                || !hasSkilledFighter(active)) {
            return false;
        }
        PlayerFleetView vanguard =
                DefenceSupport.findFleet(active, DefenceSupport.VANGUARD).orElse(null);
        if (vanguard == null || !HOME.equals(vanguard.targetBodyId()) || vanguard.status() != FleetStatus.DOCKED) {
            return false;
        }
        int dest = DefenceSupport.fleetUnitCount(vanguard, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(vanguard, 0, 1);
        int tanks = DefenceSupport.fleetUnitCount(vanguard, 1, 1);
        return dest >= 4
                && DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 1) >= (2 * dest)
                && DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 2) >= (4 * dest)
                && sf >= 43
                && DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 1) >= (4 * sf)
                && DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 2) >= sf
                && tanks >= 4
                && DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 1) >= tanks
                && DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 0) >= (3 * tanks);
    }

    private static GameCommand pullVanguardShipIfDocked(
            CampaignView.Active active, NavigationScreen screen, FleetEquipmentCategory category, int shipSlot) {
        PlayerFleetView vanguard =
                DefenceSupport.findFleet(active, DefenceSupport.VANGUARD).orElse(null);
        int row = category == FleetEquipmentCategory.SPACE_SHIPS ? 0 : 1;
        if (vanguard == null
                || !HOME.equals(vanguard.targetBodyId())
                || vanguard.status() != FleetStatus.DOCKED
                || DefenceSupport.fleetUnitCount(vanguard, row, shipSlot) <= 0) {
            return null;
        }
        GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, vanguard.id());
        return nav != null ? nav : new GameCommand.AdjustGroupUnit(vanguard.id(), category, shipSlot, -1);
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

    private static String defeatDiagnostics(CampaignView.Active active, String lastCombat) {
        long morgrulAttacks = active.economy().messages().stream()
                .filter(m -> "FOREIGN_ATTACK".equals(m.kind()) && "morgrul".equals(m.subjectId()))
                .count();
        String homeLocal = active.localForces().stream()
                .filter(lf -> HOME.equals(lf.bodyId()))
                .findFirst()
                .map(lf -> lf.units().toString())
                .orElse("{}");
        return "[date="
                + active.date()
                + ", morgrulAttacks="
                + morgrulAttacks
                + ", homeLocal="
                + homeLocal
                + ", vanguard="
                + fleetCountsSummary(active, DefenceSupport.VANGUARD)
                + ", strike="
                + fleetCountsSummary(active, STRIKE)
                + ", credits="
                + active.resources().credits()
                + ", lastCombat="
                + lastCombat
                + "]";
    }

    private static String fleetCountsSummary(CampaignView.Active active, String fleetName) {
        return DefenceSupport.findFleet(active, fleetName)
                .map(f -> f.status()
                        + "@"
                        + f.targetBodyId()
                        + "[h="
                        + DefenceSupport.fleetUnitCount(f, 0, 0)
                        + ",sf="
                        + DefenceSupport.fleetUnitCount(f, 0, 1)
                        + ",d="
                        + DefenceSupport.fleetUnitCount(f, 0, 2)
                        + ",t="
                        + DefenceSupport.fleetUnitCount(f, 1, 1)
                        + "]")
                .orElse("none");
    }
}
