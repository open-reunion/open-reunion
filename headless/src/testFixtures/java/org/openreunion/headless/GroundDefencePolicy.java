package org.openreunion.headless;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.BattleSide;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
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
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;

/**
 * Completes the campaign from {@link PaidIntelligenceLandmark#OFFENSIVE_ASSAULT_READY} strictly through public
 * {@link SessionProjection} observations and player {@link GameCommand}s: clears Mirach 3 orbit, commits ground forces
 * through tactical combat and settlement, dismisses the victory briefing, and exits cleanly.
 */
public final class GroundDefencePolicy {
    private static final GroundDefenceLandmark[] LANDMARKS = GroundDefenceLandmark.values();

    private static final String MIRACH = "mirach";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String VANGUARD = DefenceSupport.VANGUARD;

    private final PaidIntelligencePolicy prefix;
    private int nextLandmark;
    private long formedBattleId = -1L;
    private int initialEnemyTanksForBattle;
    private int initialMainCountForBattle;

    public GroundDefencePolicy() {
        this.prefix = new PaidIntelligencePolicy();
    }

    private GroundDefencePolicy(GroundDefencePolicy source) {
        this.prefix = source.prefix.copy();
        this.nextLandmark = source.nextLandmark;
        this.formedBattleId = source.formedBattleId;
        this.initialEnemyTanksForBattle = source.initialEnemyTanksForBattle;
        this.initialMainCountForBattle = source.initialMainCountForBattle;
    }

    /** Returns an independent copy holding identical public policy history. */
    public GroundDefencePolicy copy() {
        return new GroundDefencePolicy(this);
    }

    /** Advances to {@code target} or stops on exhaustion/unrecoverable rejection. */
    public RunResult advanceTo(PlaySession session, GroundDefenceLandmark target, int maxSteps) {
        return advanceUntil(session, target, _ -> false, maxSteps);
    }

    /** Advances to {@code target} or until {@code pause} evaluates true on public state. */
    public RunResult advanceUntil(
            PlaySession session, GroundDefenceLandmark target, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, target, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            GroundDefenceLandmark target,
            Predicate<SessionProjection> pause,
            int maxSteps,
            PolicyRunHook hook) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(pause, "pause");
        Objects.requireNonNull(hook, "hook");
        if (maxSteps < 1) {
            throw new IllegalArgumentException("maxSteps must be positive");
        }
        var gateway = session.gateway();
        SessionProjection projection = gateway.readProjection();
        long baseCount = hook.commandsExecuted();
        while (true) {
            while (nextLandmark <= target.ordinal() && reached(LANDMARKS[nextLandmark], projection)) {
                nextLandmark++;
            }
            if (nextLandmark > target.ordinal() || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached requested observation", projection);
            }
            GroundDefenceLandmark goal = LANDMARKS[nextLandmark];
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && target != GroundDefenceLandmark.CLEAN_EXIT) {
                return hook.finish(false, baseCount, goal + ": Reached DEFEAT_ENDING", projection);
            }
            if (hook.remainingSteps(baseCount, maxSteps) == 0L) {
                String visible = projection.campaign() instanceof CampaignView.Active active
                        ? " at hour " + active.elapsedHours() + ", " + active.resources()
                                + DefenceSupport.findFleet(active, VANGUARD)
                                        .map(v -> ", vanguard="
                                                + v.status()
                                                + "@"
                                                + v.targetBodyId()
                                                + "(h="
                                                + DefenceSupport.fleetUnitCount(v, 0, 0)
                                                + ",sf="
                                                + DefenceSupport.fleetUnitCount(v, 0, 1)
                                                + ",dest="
                                                + DefenceSupport.fleetUnitCount(v, 0, 2)
                                                + ",tanks="
                                                + DefenceSupport.fleetUnitCount(v, 1, 1)
                                                + ")")
                                        .orElse(", vanguard=none")
                                + ", notice "
                                + active.pendingNotice()
                        : "";
                return hook.finish(
                        false,
                        baseCount,
                        "Step budget exhausted before " + goal + " on " + projection.activeScreen() + visible,
                        projection);
            }
            if (goal == GroundDefenceLandmark.OFFENSIVE_ASSAULT_READY) {
                var run = prefix.advanceUntil(
                        session,
                        PaidIntelligenceLandmark.OFFENSIVE_ASSAULT_READY,
                        pause,
                        hook.remainingDelegateSteps(baseCount, maxSteps),
                        hook);
                projection = run.projection();
                if (!run.stopped()) {
                    return hook.finish(false, baseCount, run.detail(), projection);
                }
                if (pause.test(projection) && !reached(goal, projection)) {
                    return hook.finish(true, baseCount, run.detail(), projection);
                }
                continue;
            }
            var before = projection;
            GameCommand command = choose(goal, projection);
            var outcome = gateway.submit(CommandEnvelope.atRevision(
                    projection.sessionId(), projection.revision(), CommandSource.HEADLESS, command));
            projection = outcome.projection();
            hook.record(command, before, outcome, false);
            if (projection.activeScreen() == NavigationScreen.EXITED && goal != GroundDefenceLandmark.CLEAN_EXIT) {
                return hook.finish(
                        false,
                        baseCount,
                        goal + ": Campaign exited before reaching goal after " + (hook.commandsExecuted() - baseCount)
                                + " cmds (last=" + command + ")",
                        projection);
            }
            if (outcome.status() != CommandStatus.APPLIED
                    && !(command instanceof GameCommand.RequestExit && outcome.status() == CommandStatus.TERMINAL)) {
                return hook.finish(false, baseCount, goal + ": " + command + ": " + outcome.detail(), projection);
            }
        }
    }

    static boolean reached(GroundDefenceLandmark goal, SessionProjection projection) {
        if (goal == GroundDefenceLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || projection.activeScreen() == NavigationScreen.ALIEN_SCENE
                || projection.activeScreen() == NavigationScreen.SPACE_COMBAT
                || projection.activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT
                || projection.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT
                || projection.activeScreen() == NavigationScreen.GROUND_COMBAT
                || projection.activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                || projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                || active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk) {
            return false;
        }
        return switch (goal) {
            case OFFENSIVE_ASSAULT_READY -> PaidIntelligencePolicy.isOffensiveAssaultReady(active);
            case MORGRUL_CONQUERED ->
                DefenceSupport.body(active, MIRACH_3)
                                .map(BodyEconomyView::ownedByPlayer)
                                .orElse(false)
                        && active.storyGrade() >= 5;
            case CLEAN_EXIT -> throw new AssertionError(goal);
        };
    }

    private GameCommand choose(GroundDefenceLandmark goal, SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        if (goal == GroundDefenceLandmark.CLEAN_EXIT) {
            if (screen == NavigationScreen.COMMAND_ROOM) {
                return new GameCommand.RequestExit();
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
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
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            return new GameCommand.RequestExit();
        }
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (DefenceSupport.body(active, MIRACH_3)
                .map(BodyEconomyView::ownedByPlayer)
                .orElse(false)) {
            return DefenceSupport.waitForHour(active, screen);
        }
        PlayerFleetView vanguard = DefenceSupport.findFleet(active, VANGUARD)
                .orElseThrow(() -> new IllegalStateException("Missing assault fleet " + VANGUARD));
        if (vanguard.status() != FleetStatus.ORBITING || !MIRACH_3.equals(vanguard.targetBodyId())) {
            GameCommand move =
                    PaidIntelligencePolicy.travelInterstellarToBody(active, screen, vanguard, MIRACH, MIRACH_3);
            return move != null ? move : DefenceSupport.waitForHour(active, screen);
        }
        if (screen != NavigationScreen.STAR_MAP) {
            return new GameCommand.OpenStarMap();
        }
        if (!MIRACH.equals(active.economy().starMap().selectedSystemId())) {
            return new GameCommand.SwitchStarMapSystem(MIRACH);
        }
        if (!MIRACH_3.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(MIRACH_3);
        }
        return new GameCommand.InitiateGroundAssault(vanguard.id(), MIRACH_3);
    }

    private static GameCommand handleGroundAssignment(PendingGroundAssignmentView assign) {
        boolean enemyHasTanks = assign.defenderSlots().stream()
                .anyMatch(s -> s.unitType() == GroundUnitType.BATTLE_TANK && s.count() > 0);
        if (assign.active() && assign.playerAttack() && enemyHasTanks) {
            List<GroundSlotView> tankSlots = assign.attackerSlots().stream()
                    .filter(s -> s.unitType() == GroundUnitType.BATTLE_TANK)
                    .toList();
            if (tankSlots.size() > 2) {
                return new GameCommand.RemoveGroundUnitSlot(tankSlots.getLast().slotIndex());
            }
            if (tankSlots.size() == 2 && tankSlots.get(1).count() > 1) {
                return new GameCommand.AdjustGroundUnitSlot(tankSlots.get(1).slotIndex(), -1);
            }
        }
        return new GameCommand.StartGroundBattle();
    }

    private GameCommand handleGroundCombat(PendingGroundEncounterView encounter) {
        if (encounter.paused()) {
            return new GameCommand.ToggleGroundCombatPause(false);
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
        if (formedBattleId != encounter.battleId()) {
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
            formedBattleId = encounter.battleId();
            initialEnemyTanksForBattle = curEnemyTanks;
            initialMainCountForBattle = curMainCount;
        }
        if (encounter.playerAttack()
                && initialEnemyTanksForBattle > 0
                && curEnemyTanks > 0
                && (curEnemyTanks < initialEnemyTanksForBattle || curMainCount < initialMainCountForBattle)) {
            return new GameCommand.RetreatFromGroundCombat();
        }
        boolean anyEnemyAdvancing = false;
        for (GroundUnitView candidate : encounter.units()) {
            if (candidate.side() == BattleSide.DEFENDER
                    && candidate.count() > 0
                    && candidate.mode() != GroundUnitMode.HOLD) {
                anyEnemyAdvancing = true;
                break;
            }
        }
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
        return new GameCommand.StepGroundCombat(initialEnemyTanksForBattle > 0 ? 5 : 10);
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
}
