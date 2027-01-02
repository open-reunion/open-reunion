package org.openreunion.headless.playthrough;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.model.BattleSide;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.GroundSlotView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.CourseSlotView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterGroupView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterSourceKind;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Pure public-observation invariant checker invoked strictly on settled post-hour, battle-end, story-grade-change,
 * reload, and terminal boundaries.
 *
 * <p>Never inspects privileged diagnostics or RNG state. Recognises the unclamped {@code [-10.0, 69.0]} morale window
 * while a {@code METEOR_DESTRUCTIVE} civil notice is pending and verifies projection-observable combat conservation on
 * {@code *_COMBAT_RESULT} before post-battle settlement wipes defeated holdings.
 */
public final class SessionInvariantObserver implements PolicyRunHook.PolicyStepObserver {
    public static final String HOME_BODY_ID = "amnesty.p5";
    public static final String EARTH_BODY_ID = "sun.p3";
    public static final String METEOR_DESTRUCTIVE_KIND = "METEOR_DESTRUCTIVE";
    public static final int MAX_RECORDED_VIOLATIONS = 64;
    private static final double MIN_SETTLED_MORALE = 0.0;
    private static final double MIN_METEOR_MORALE = -10.0;
    private static final double MAX_MORALE = 69.0;

    private final List<InvariantViolation> violations = new ArrayList<>();
    private final Set<String> verifiedInvariants = new LinkedHashSet<>();
    private long boundariesChecked;
    private int highestStoryGrade;
    private SpaceBattleEntry activeSpaceBattle;
    private GroundBattleEntry activeGroundBattle;
    private Map<StaffRole, Integer> previousCourseHours = new EnumMap<>(StaffRole.class);
    private boolean concurrentCoursesObserved;
    private boolean stationExpansionObserved;
    private boolean tradeRouteObserved;

    /** Single detected invariant violation on a settled boundary. */
    public record InvariantViolation(String invariantId, int elapsedHours, String detail) {
        public InvariantViolation {
            Objects.requireNonNull(invariantId, "invariantId");
            Objects.requireNonNull(detail, "detail");
        }
    }

    private record SpaceBattleEntry(
            long battleId,
            String battlePlanet,
            boolean hasAlliedForeignOnPlayerSide,
            boolean playerWon,
            int preBattlePlayerShips,
            int preBattleHostileShips,
            Map<String, Integer> participatingFleetShips,
            Map<String, Integer> participatingLocalShips,
            Map<String, Integer> postResultFleetShips,
            Map<String, Integer> postResultLocalShips) {}

    private record GroundBattleEntry(
            long battleId,
            String bodyId,
            boolean hostileSlotCapped,
            int preBattlePlayerGround,
            int preBattleHostileGround,
            int preStrategicPlayerGround,
            int playerSourceCount) {}

    @Override
    public void onCommandExecuted(
            GameCommand command, SessionProjection before, CommandOutcome outcome, boolean whitelistedSpatialRetry) {
        SessionProjection after = outcome.projection();
        if (!(after.campaign() instanceof CampaignView.Active afterActive)) {
            return;
        }
        CampaignView.Active beforeActive = before.campaign() instanceof CampaignView.Active b ? b : null;

        boolean enteringSpaceCombat = after.activeScreen() == NavigationScreen.SPACE_COMBAT
                && before.activeScreen() != NavigationScreen.SPACE_COMBAT;
        boolean enteringSpaceResult = after.activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT
                && before.activeScreen() != NavigationScreen.SPACE_COMBAT_RESULT;
        boolean enteringGroundAssign = after.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT
                && before.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT;
        boolean enteringGroundCombat = after.activeScreen() == NavigationScreen.GROUND_COMBAT
                && before.activeScreen() != NavigationScreen.GROUND_COMBAT
                && before.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT;
        boolean enteringGroundResult = after.activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                && before.activeScreen() != NavigationScreen.GROUND_COMBAT_RESULT;

        if (enteringSpaceCombat) {
            recordSpaceBattleEntry(afterActive);
        }
        if (enteringSpaceResult) {
            checkSpaceBattleResult(afterActive);
        }
        if (outcome.status() == CommandStatus.APPLIED
                && command instanceof GameCommand.EndSpaceBattle
                && after.activeScreen() != NavigationScreen.DEFEAT_ENDING) {
            checkSpaceBattleEndNoRescale(afterActive);
        }
        if (enteringGroundAssign || enteringGroundCombat) {
            recordGroundBattleEntry(afterActive);
        }
        if (enteringGroundResult) {
            checkGroundBattleResult(afterActive);
        }
        if (outcome.status() == CommandStatus.APPLIED && command instanceof GameCommand.EndGroundBattle) {
            activeGroundBattle = null;
        }

        boolean hourChanged = beforeActive != null && afterActive.elapsedHours() != beforeActive.elapsedHours();
        boolean gradeChanged = beforeActive != null && afterActive.storyGrade() != beforeActive.storyGrade();
        boolean meteorPending = afterActive.pendingNotice() instanceof PendingNoticeView.CivilNotice civil
                && METEOR_DESTRUCTIVE_KIND.equals(civil.kind());

        if (hourChanged || gradeChanged || meteorPending) {
            boundariesChecked++;
            checkEconomyNonNegative(afterActive);
            checkCivilBounds(afterActive, after.activeScreen());
            if (gradeChanged) {
                checkStoryGradeMonotonic(afterActive);
            }
            if (hourChanged) {
                checkEnhancedFeatureInvariants(afterActive);
            }
        }
        if (afterActive.storyGrade() > highestStoryGrade) {
            highestStoryGrade = afterActive.storyGrade();
        }
    }

    /** Verifies session health, non-negative economy, and settled civil bounds immediately after a save reload. */
    public void onReload(SessionProjection reloadedProjection) {
        Objects.requireNonNull(reloadedProjection, "reloadedProjection");
        boundariesChecked++;
        if (reloadedProjection.health() != SessionHealth.HEALTHY) {
            recordViolation("RELOAD_HEALTH", -1, "Reloaded session health=" + reloadedProjection.health());
            return;
        }
        verifiedInvariants.add("RELOAD_HEALTH");
        if (!(reloadedProjection.campaign() instanceof CampaignView.Active active)) {
            recordViolation("RELOAD_ACTIVE_CAMPAIGN", -1, "Reloaded session lacks active campaign");
            return;
        }
        verifiedInvariants.add("RELOAD_ACTIVE_CAMPAIGN");
        // Rewinding to an earlier saved hour (such as Act-4 rolling AUTOSAVE HOUR_READY) resets temporal trackers
        // so legitimate pre-reload course hours and cleared battles do not trigger false monotonicity violations.
        previousCourseHours.clear();
        activeSpaceBattle = null;
        activeGroundBattle = null;
        checkEconomyNonNegative(active);
        checkCivilBounds(active, reloadedProjection.activeScreen());
        checkEnhancedFeatureInvariants(active);
    }

    /** Records an external invariant failure (such as a reload parity mismatch) against the current hour. */
    public void recordExternalViolation(String invariantId, int elapsedHours, String detail) {
        recordViolation(invariantId, elapsedHours, detail);
    }

    /** Verifies terminal defeat contract, post-terminal mutation refusal, and clean {@code RequestExit}. */
    public void verifyTerminalDefeat(PlaySession session) {
        Objects.requireNonNull(session, "session");
        boundariesChecked++;
        SessionProjection proj = session.gateway().readProjection();
        int hour = proj.campaign() instanceof CampaignView.Active a ? a.elapsedHours() : -1;
        if (proj.health() != SessionHealth.HEALTHY) {
            recordViolation("TERMINAL_DEFEAT_HEALTH", hour, "Expected HEALTHY on DEFEAT_ENDING, got " + proj.health());
        } else {
            verifiedInvariants.add("TERMINAL_DEFEAT_HEALTH");
        }
        if (proj.activeScreen() != NavigationScreen.DEFEAT_ENDING) {
            recordViolation("TERMINAL_DEFEAT_SCREEN", hour, "Expected DEFEAT_ENDING, got " + proj.activeScreen());
            return;
        }
        if (proj.campaign() instanceof CampaignView.Active active) {
            TerminalOutcome outcome = active.economy().terminalOutcome();
            if (!(outcome instanceof TerminalOutcome.Defeat(String cause))) {
                recordViolation("TERMINAL_DEFEAT_OUTCOME", hour, "Expected TerminalOutcome.Defeat, got " + outcome);
            } else {
                verifiedInvariants.add("TERMINAL_DEFEAT_OUTCOME");
                if ("HOME_COLONY_LOST_GROUND".equals(cause)) {
                    int homePop = active.economy()
                            .body(HOME_BODY_ID)
                            .map(BodyEconomyView::population)
                            .orElse(0);
                    if (homePop != 0) {
                        recordViolation(
                                "TERMINAL_DEFEAT_HOME_POP",
                                hour,
                                "Expected homePop == 0 on HOME_COLONY_LOST_GROUND, got " + homePop);
                    } else {
                        verifiedInvariants.add("TERMINAL_DEFEAT_HOME_POP");
                    }
                }
            }
        }
        verifyPostTerminalRefusalAndExit(session, hour, "TERMINAL_DEFEAT");
    }

    /** Verifies terminal victory contract, post-terminal mutation refusal, and clean {@code RequestExit}. */
    public void verifyTerminalVictory(PlaySession session) {
        Objects.requireNonNull(session, "session");
        boundariesChecked++;
        SessionProjection proj = session.gateway().readProjection();
        int hour = proj.campaign() instanceof CampaignView.Active a ? a.elapsedHours() : -1;
        if (proj.health() != SessionHealth.HEALTHY) {
            recordViolation(
                    "TERMINAL_VICTORY_HEALTH", hour, "Expected HEALTHY on VICTORY_ENDING, got " + proj.health());
        } else {
            verifiedInvariants.add("TERMINAL_VICTORY_HEALTH");
        }
        if (proj.activeScreen() != NavigationScreen.VICTORY_ENDING) {
            recordViolation("TERMINAL_VICTORY_SCREEN", hour, "Expected VICTORY_ENDING, got " + proj.activeScreen());
            return;
        }
        if (proj.campaign() instanceof CampaignView.Active active) {
            TerminalOutcome outcome = active.economy().terminalOutcome();
            if (!(outcome instanceof TerminalOutcome.Victory)) {
                recordViolation("TERMINAL_VICTORY_OUTCOME", hour, "Expected TerminalOutcome.Victory, got " + outcome);
            } else {
                verifiedInvariants.add("TERMINAL_VICTORY_OUTCOME");
            }
            if (active.storyGrade() < 6) {
                recordViolation(
                        "TERMINAL_VICTORY_STORY_GRADE",
                        hour,
                        "Expected storyGrade >= 6 on VICTORY_ENDING, got " + active.storyGrade());
            } else {
                verifiedInvariants.add("TERMINAL_VICTORY_STORY_GRADE");
            }
            boolean earthOwned = active.economy()
                    .body(EARTH_BODY_ID)
                    .map(BodyEconomyView::ownedByPlayer)
                    .orElse(false);
            if (!earthOwned) {
                recordViolation("TERMINAL_VICTORY_EARTH_OWNED", hour, "Earth (sun.p3) must be owned on VICTORY_ENDING");
            } else {
                verifiedInvariants.add("TERMINAL_VICTORY_EARTH_OWNED");
            }
        }
        verifyPostTerminalRefusalAndExit(session, hour, "TERMINAL_VICTORY");
    }

    /** Verifies that any populated rolling autosave slot decodes cleanly under {@code catalogue}. */
    public boolean verifyRollingAutosaveDecodes(SaveStorage saveStorage, DefinitionCatalogue catalogue) {
        Objects.requireNonNull(saveStorage, "saveStorage");
        Objects.requireNonNull(catalogue, "catalogue");
        var slot = new SaveSlot.RollingSlot();
        if (saveStorage.listSummaries(catalogue).stream()
                .noneMatch(s -> s.slot().equals(slot))) {
            return false;
        }
        boundariesChecked++;
        SaveStorage.LoadResult load = saveStorage.read(slot, catalogue);
        if (load instanceof SaveStorage.LoadResult.Loaded) {
            verifiedInvariants.add("ENHANCED_AUTOSAVE_DECODE");
            return true;
        }
        recordViolation("ENHANCED_AUTOSAVE_DECODE", -1, "Rolling autosave failed decode: " + load);
        return false;
    }

    /** Returns {@code true} when zero invariant violations have been recorded. */
    public boolean isClean() {
        return violations.isEmpty();
    }

    /** Returns the immutable list of recorded invariant violations. */
    public List<InvariantViolation> violations() {
        return List.copyOf(violations);
    }

    /** Returns the total number of settled boundaries checked so far. */
    public long boundariesChecked() {
        return boundariesChecked;
    }

    /** Returns the immutable set of invariant identifiers that passed at least once during this run. */
    public Set<String> verifiedInvariants() {
        return Set.copyOf(verifiedInvariants);
    }

    /** Returns whether {@code >= 2} concurrent university courses were observed. */
    public boolean concurrentCoursesObserved() {
        return concurrentCoursesObserved;
    }

    /** Returns whether {@code >= 2} miner stations on an unfounded body were observed. */
    public boolean stationExpansionObserved() {
        return stationExpansionObserved;
    }

    /** Returns whether an active automated trade route was observed. */
    public boolean tradeRouteObserved() {
        return tradeRouteObserved;
    }

    private void verifyPostTerminalRefusalAndExit(PlaySession session, int hour, String prefix) {
        SessionProjection current = session.gateway().readProjection();
        CommandOutcome refused = session.gateway()
                .submit(CommandEnvelope.atRevision(
                        current.sessionId(),
                        current.revision(),
                        CommandSource.HEADLESS,
                        new GameCommand.AdvanceOpportunity(Phase.WAITING)));
        if (refused.status() != CommandStatus.REJECTED || refused.projection().health() != SessionHealth.HEALTHY) {
            recordViolation(
                    prefix + "_MUTATION_REFUSAL",
                    hour,
                    "Expected REJECTED+HEALTHY on post-terminal AdvanceOpportunity, got " + refused.status() + "/"
                            + refused.projection().health());
        } else {
            verifiedInvariants.add(prefix + "_MUTATION_REFUSAL");
        }

        SessionProjection afterRefusal = refused.projection();
        CommandOutcome exited = session.gateway()
                .submit(CommandEnvelope.atRevision(
                        afterRefusal.sessionId(),
                        afterRefusal.revision(),
                        CommandSource.HEADLESS,
                        new GameCommand.RequestExit()));
        if (exited.status() != CommandStatus.TERMINAL
                || exited.projection().health() != SessionHealth.HEALTHY
                || exited.projection().activeScreen() != NavigationScreen.EXITED) {
            recordViolation(
                    prefix + "_CLEAN_EXIT",
                    hour,
                    "Expected TERMINAL+HEALTHY+EXITED on RequestExit, got "
                            + exited.status() + "/" + exited.projection().health() + "/"
                            + exited.projection().activeScreen());
        } else {
            verifiedInvariants.add(prefix + "_CLEAN_EXIT");
        }
    }

    private void checkEconomyNonNegative(CampaignView.Active active) {
        int hour = active.elapsedHours();
        if (active.resources().credits() < 0L) {
            recordViolation(
                    "ECONOMY_NON_NEGATIVE_CREDITS",
                    hour,
                    "credits=" + active.resources().credits());
        }
        checkOresNonNegative("home", active.resources(), hour);
        for (BodyEconomyView body : active.economy().bodies()) {
            checkOresNonNegative(body.bodyId(), body.ores(), hour);
        }
        verifiedInvariants.add("ECONOMY_NON_NEGATIVE");
    }

    private void checkOresNonNegative(String label, CampaignResources res, int hour) {
        if (res.detoxin() < 0L
                || res.energon() < 0L
                || res.kremir() < 0L
                || res.lepitium() < 0L
                || res.raenium() < 0L
                || res.texon() < 0L) {
            recordViolation("ECONOMY_NON_NEGATIVE_ORES", hour, label + " ores=" + res);
        }
    }

    private void checkCivilBounds(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.DEFEAT_ENDING || screen == NavigationScreen.EXITED) {
            return;
        }
        int hour = active.elapsedHours();
        String meteorBodyId = null;
        boolean civilNoticePending = active.pendingNotice() instanceof PendingNoticeView.CivilNotice;
        if (active.pendingNotice() instanceof PendingNoticeView.CivilNotice civil
                && METEOR_DESTRUCTIVE_KIND.equals(civil.kind())) {
            meteorBodyId = civil.bodyId();
        }
        for (BodyEconomyView body : active.economy().bodies()) {
            // Foreign colonies expose founded=true at infoLevel > 30 while masking population=0 and morale=0.0 until
            // infoLevel >= 40 (ColonyAndFacilityProjector); civil bounds apply strictly to owned player colonies.
            if (!body.ownedByPlayer() || !body.founded()) {
                continue;
            }
            double morale = body.morale();
            boolean isMeteorBody = body.bodyId().equals(meteorBodyId);
            double minAllowed = isMeteorBody ? MIN_METEOR_MORALE : MIN_SETTLED_MORALE;
            if (!Double.isFinite(morale) || morale < minAllowed || morale > MAX_MORALE) {
                recordViolation(
                        isMeteorBody ? "CIVIL_METEOR_MORALE_BOUNDS" : "CIVIL_MORALE_BOUNDS",
                        hour,
                        body.bodyId() + " morale=" + morale + " (allowed [" + minAllowed + ", " + MAX_MORALE + "])");
            } else if (isMeteorBody) {
                verifiedInvariants.add("CIVIL_METEOR_MORALE_BOUNDS");
            }
            if (!civilNoticePending && active.pendingNotice() instanceof PendingNoticeView.None) {
                if (body.population() <= 0) {
                    recordViolation(
                            "CIVIL_FOUNDED_POSITIVE_POP",
                            hour,
                            body.bodyId() + " founded=true with population=" + body.population());
                }
            }
        }
        if (active.pendingNotice() instanceof PendingNoticeView.None) {
            verifiedInvariants.add("CIVIL_SETTLED_BOUNDS");
        }
    }

    private void checkStoryGradeMonotonic(CampaignView.Active active) {
        if (active.storyGrade() < highestStoryGrade) {
            recordViolation(
                    "STORY_GRADE_MONOTONIC",
                    active.elapsedHours(),
                    "storyGrade regressed from " + highestStoryGrade + " to " + active.storyGrade());
        } else {
            verifiedInvariants.add("STORY_GRADE_MONOTONIC");
        }
    }

    private void recordSpaceBattleEntry(CampaignView.Active after) {
        PendingSpaceEncounterView enc = after.economy().spaceCombat().pendingEncounter();
        if (!enc.active()) {
            return;
        }
        int playerShips = 0;
        int hostileShips = 0;
        boolean hasAlliedForeignOnPlayerSide = false;
        var fleetShips = new HashMap<String, Integer>();
        var localShips = new HashMap<String, Integer>();
        for (SpaceEncounterGroupView group : enc.groups()) {
            // Match SpaceBattleBooker: player fleets/local forces always feed playerLosses regardless of side; foreign
            // forces and garrisons feed playerLosses when ATTACKER and hostileLosses when DEFENDER.
            if (group.sourceKind() == SpaceEncounterSourceKind.PLAYER_MOBILE_FLEET) {
                playerShips += group.count();
                fleetShips.putIfAbsent(group.sourceId(), playerFleetSpaceShips(after, group.sourceId()));
            } else if (group.sourceKind() == SpaceEncounterSourceKind.PLAYER_LOCAL_FORCE) {
                playerShips += group.count();
                localShips.putIfAbsent(group.sourceId(), localForceSpaceShips(after, group.sourceId()));
            } else if (group.side() == BattleSide.ATTACKER) {
                playerShips += group.count();
                hasAlliedForeignOnPlayerSide = true;
            } else {
                hostileShips += group.count();
            }
        }
        if (enc.groups().isEmpty()) {
            playerShips = enc.attackerShipCount();
            hostileShips = enc.defenderShipCount();
        }
        activeSpaceBattle = new SpaceBattleEntry(
                enc.battleId(),
                enc.battlePlanetId(),
                hasAlliedForeignOnPlayerSide,
                false,
                playerShips,
                hostileShips,
                fleetShips,
                localShips,
                Map.of(),
                Map.of());
    }

    private void checkSpaceBattleResult(CampaignView.Active after) {
        SpaceCombatResultView result = after.economy().spaceCombat().result();
        if (!result.active()) {
            return;
        }
        int hour = after.elapsedHours();
        int playerLoss = sumInts(result.playerLosses());
        int hostileLoss = sumInts(result.hostileLosses());
        if (activeSpaceBattle == null || result.battleId() != activeSpaceBattle.battleId()) {
            // Instant 1-tick battles (e.g., 0 defending player ships) jump straight to SPACE_COMBAT_RESULT without
            // visiting SPACE_COMBAT; verify non-negative loss bounds and 0-ship auto-defeat consistency.
            boundariesChecked++;
            if (playerLoss < 0 || hostileLoss < 0) {
                recordViolation(
                        "SPACE_COMBAT_INSTANT_RESULT_BOUNDS",
                        hour,
                        "instant battle#" + result.battleId() + " negative loss player=" + playerLoss + " hostile="
                                + hostileLoss);
            } else if (!result.playerWon()
                    && playerLoss > 0
                    && playerShipsAtPlanet(after, result.battlePlanetId()) == 0) {
                recordViolation(
                        "SPACE_COMBAT_INSTANT_RESULT_BOUNDS",
                        hour,
                        "instant battle#" + result.battleId() + " zero-ship defeat reported playerLoss=" + playerLoss);
            } else {
                verifiedInvariants.add("SPACE_COMBAT_INSTANT_RESULT_BOUNDS");
            }
            return;
        }
        boundariesChecked++;
        if (playerLoss < 0 || playerLoss > activeSpaceBattle.preBattlePlayerShips()) {
            recordViolation(
                    "SPACE_COMBAT_PLAYER_LOSS_BOUNDS",
                    hour,
                    "battle#" + result.battleId() + " playerLoss=" + playerLoss + " pre="
                            + activeSpaceBattle.preBattlePlayerShips());
        }
        if (hostileLoss < 0 || hostileLoss > activeSpaceBattle.preBattleHostileShips()) {
            recordViolation(
                    "SPACE_COMBAT_HOSTILE_LOSS_BOUNDS",
                    hour,
                    "battle#" + result.battleId() + " hostileLoss=" + hostileLoss + " pre="
                            + activeSpaceBattle.preBattleHostileShips());
        }
        if (!activeSpaceBattle.participatingFleetShips().isEmpty()
                || !activeSpaceBattle.participatingLocalShips().isEmpty()) {
            int preTotal = sumMap(activeSpaceBattle.participatingFleetShips())
                    + sumMap(activeSpaceBattle.participatingLocalShips());
            var postFleets = new HashMap<String, Integer>();
            var postLocals = new HashMap<String, Integer>();
            int postTotal = 0;
            for (String fleetId : activeSpaceBattle.participatingFleetShips().keySet()) {
                int count = playerFleetSpaceShips(after, fleetId);
                postFleets.put(fleetId, count);
                postTotal += count;
            }
            for (String forceId : activeSpaceBattle.participatingLocalShips().keySet()) {
                int count = localForceSpaceShips(after, forceId);
                postLocals.put(forceId, count);
                postTotal += count;
            }
            int delta = preTotal - postTotal;
            boolean conserved = activeSpaceBattle.hasAlliedForeignOnPlayerSide()
                    ? (delta >= 0 && delta <= playerLoss)
                    : (delta == playerLoss);
            if (!conserved) {
                recordViolation(
                        "SPACE_COMBAT_CONSERVATION",
                        hour,
                        "battle#" + result.battleId() + " strategic delta=" + delta + " != playerLoss=" + playerLoss
                                + (activeSpaceBattle.hasAlliedForeignOnPlayerSide() ? " (allied present)" : ""));
            } else {
                verifiedInvariants.add("SPACE_COMBAT_CONSERVATION");
            }
            activeSpaceBattle = new SpaceBattleEntry(
                    activeSpaceBattle.battleId(),
                    activeSpaceBattle.battlePlanet(),
                    activeSpaceBattle.hasAlliedForeignOnPlayerSide(),
                    result.playerWon(),
                    activeSpaceBattle.preBattlePlayerShips(),
                    activeSpaceBattle.preBattleHostileShips(),
                    activeSpaceBattle.participatingFleetShips(),
                    activeSpaceBattle.participatingLocalShips(),
                    Map.copyOf(postFleets),
                    Map.copyOf(postLocals));
        } else {
            activeSpaceBattle = new SpaceBattleEntry(
                    activeSpaceBattle.battleId(),
                    activeSpaceBattle.battlePlanet(),
                    activeSpaceBattle.hasAlliedForeignOnPlayerSide(),
                    result.playerWon(),
                    activeSpaceBattle.preBattlePlayerShips(),
                    activeSpaceBattle.preBattleHostileShips(),
                    activeSpaceBattle.participatingFleetShips(),
                    activeSpaceBattle.participatingLocalShips(),
                    Map.of(),
                    Map.of());
        }
    }

    private void checkSpaceBattleEndNoRescale(CampaignView.Active after) {
        if (activeSpaceBattle == null) {
            return;
        }
        int resultLocalTotal = sumMap(activeSpaceBattle.postResultLocalShips());
        int endLocalTotal = 0;
        for (String forceId : activeSpaceBattle.postResultLocalShips().keySet()) {
            endLocalTotal += localForceSpaceShips(after, forceId);
        }
        int resultFleetTotal = sumMap(activeSpaceBattle.postResultFleetShips());
        int endFleetTotal = 0;
        for (String fleetId : activeSpaceBattle.postResultFleetShips().keySet()) {
            endFleetTotal += playerFleetSpaceShips(after, fleetId);
        }
        // Forces.applySpaceBattleEndReactions explicitly disbands stationary fleets at New Earth on a space defeat;
        // local forces must never drop and mobile fleets must never drop on a win or away from Home.
        boolean homeDefeatDisbandment =
                !activeSpaceBattle.playerWon() && HOME_BODY_ID.equals(activeSpaceBattle.battlePlanet());
        boolean localDropped = endLocalTotal < resultLocalTotal;
        boolean fleetDropped = !homeDefeatDisbandment && endFleetTotal < resultFleetTotal;
        if (localDropped || fleetDropped) {
            recordViolation(
                    "SPACE_COMBAT_END_NO_RESCALE",
                    after.elapsedHours(),
                    "battle#" + activeSpaceBattle.battleId() + " EndSpaceBattle reduced player ships"
                            + " (local " + resultLocalTotal + "->" + endLocalTotal
                            + ", fleet " + resultFleetTotal + "->" + endFleetTotal + ")");
        } else if (resultLocalTotal > 0 || resultFleetTotal > 0) {
            verifiedInvariants.add("SPACE_COMBAT_END_NO_RESCALE");
        }
        activeSpaceBattle = null;
    }

    private void recordGroundBattleEntry(CampaignView.Active after) {
        PendingGroundAssignmentView assign = after.economy().groundCombat().pendingAssignment();
        PendingGroundEncounterView enc = after.economy().groundCombat().pendingEncounter();
        long battleId = assign.active() ? assign.battleId() : enc.battleId();
        if (battleId <= 0L || (activeGroundBattle != null && activeGroundBattle.battleId() == battleId)) {
            return;
        }
        String bodyId = assign.active() ? assign.battleBodyId() : enc.battleBodyId();
        // In GroundEncounterCollector/GroundBattleBooker/CombatProjector, ATTACKER is always the player-allied side
        // and DEFENDER is always the hostile side regardless of playerAttack.
        int playerGround;
        int hostileGround;
        boolean hostileSlotCapped;
        if (assign.active()) {
            playerGround = sumSlots(assign.attackerSlots()) + sumInts(assign.attackerPool());
            hostileGround = sumSlots(assign.defenderSlots());
            hostileSlotCapped = assign.defenderSlots().size() >= 20;
        } else {
            playerGround = sumGroundUnits(enc.units(), BattleSide.ATTACKER) + sumInts(enc.attackerPool());
            hostileGround = sumGroundUnits(enc.units(), BattleSide.DEFENDER);
            hostileSlotCapped = countSideUnits(enc.units(), BattleSide.DEFENDER) >= 20;
        }
        int fleetGround = fleetGroundAtBody(after, bodyId);
        int localGround = localForceGroundAtBody(after, bodyId);
        int preStrategicPlayerGround = fleetGround + localGround;
        int playerSourceCount = countStationaryArmySources(after, bodyId) + (localGround > 0 ? 1 : 0);
        activeGroundBattle = new GroundBattleEntry(
                battleId,
                bodyId,
                hostileSlotCapped,
                playerGround,
                hostileGround,
                preStrategicPlayerGround,
                playerSourceCount);
    }

    private void checkGroundBattleResult(CampaignView.Active after) {
        GroundCombatResultView result = after.economy().groundCombat().result();
        if (!result.active() || activeGroundBattle == null || result.battleId() != activeGroundBattle.battleId()) {
            return;
        }
        boundariesChecked++;
        int hour = after.elapsedHours();
        int playerLoss = sumInts(result.playerLosses());
        int hostileLoss = sumInts(result.hostileLosses());
        if (playerLoss < 0 || playerLoss > activeGroundBattle.preBattlePlayerGround()) {
            recordViolation(
                    "GROUND_COMBAT_PLAYER_LOSS_BOUNDS",
                    hour,
                    "battle#" + result.battleId() + " playerLoss=" + playerLoss + " pre="
                            + activeGroundBattle.preBattlePlayerGround());
        }
        if (hostileLoss < 0
                || (!activeGroundBattle.hostileSlotCapped()
                        && activeGroundBattle.preBattleHostileGround() > 0
                        && hostileLoss > activeGroundBattle.preBattleHostileGround())) {
            recordViolation(
                    "GROUND_COMBAT_HOSTILE_LOSS_BOUNDS",
                    hour,
                    "battle#" + result.battleId() + " hostileLoss=" + hostileLoss + " pre="
                            + activeGroundBattle.preBattleHostileGround());
        }
        int preStrategic = activeGroundBattle.preStrategicPlayerGround();
        if (preStrategic > 0) {
            int postStrategic = fleetGroundAtBody(after, activeGroundBattle.bodyId())
                    + localForceGroundAtBody(after, activeGroundBattle.bodyId());
            int delta = preStrategic - postStrategic;
            int sources = activeGroundBattle.playerSourceCount();
            boolean conserved;
            if (preStrategic == activeGroundBattle.preBattlePlayerGround()) {
                // Pure player side: integer-division floor truncation can add at most 1 extra lost unit per unit type
                // per additional source beyond the first.
                int maxDelta = sources <= 1 ? playerLoss : Math.min(preStrategic, playerLoss + 4 * (sources - 1));
                conserved = delta >= playerLoss && delta <= maxDelta;
            } else {
                // Allied foreign/garrison ground units also participated on ATTACKER side.
                conserved = delta >= 0 && delta <= preStrategic && delta <= playerLoss + 4 * sources;
            }
            if (!conserved) {
                recordViolation(
                        "GROUND_COMBAT_CONSERVATION",
                        hour,
                        "battle#" + result.battleId() + " strategic delta=" + delta + " != playerLoss=" + playerLoss
                                + " (preStrategic=" + preStrategic + ", preSide="
                                + activeGroundBattle.preBattlePlayerGround() + ", sources=" + sources + ")");
            } else {
                verifiedInvariants.add("GROUND_COMBAT_CONSERVATION");
            }
        }
    }

    private void checkEnhancedFeatureInvariants(CampaignView.Active active) {
        int hour = active.elapsedHours();
        // UNIVERSITY_COURSES: active course remaining hours must be non-negative and progress cleanly.
        List<CourseSlotView> courses = active.economy().personnel().courses();
        if (courses.size() >= 2) {
            concurrentCoursesObserved = true;
        }
        var currentCourseHours = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (CourseSlotView course : courses) {
            if (course.remainingHours() < 0) {
                recordViolation(
                        "ENHANCED_UNIVERSITY_COURSE_HOURS",
                        hour,
                        course.role() + " remainingHours=" + course.remainingHours());
            } else {
                Integer prev = previousCourseHours.get(course.role());
                if (prev != null && course.remainingHours() > prev) {
                    recordViolation(
                            "ENHANCED_UNIVERSITY_COURSE_PROGRESS",
                            hour,
                            course.role() + " remainingHours increased " + prev + " -> " + course.remainingHours());
                }
                currentCourseHours.put(course.role(), course.remainingHours());
            }
        }
        if (concurrentCoursesObserved) {
            verifiedInvariants.add("ENHANCED_UNIVERSITY_COURSES");
        }
        previousCourseHours = currentCourseHours;

        // STATION_EXPANSION: >= 2 miner stations on an unfounded body.
        var minerCountsByBody = new HashMap<String, Integer>();
        for (FacilityView f : active.economy().facilities()) {
            if ("miner-station".equals(f.typeId())) {
                minerCountsByBody.merge(f.bodyId(), 1, Integer::sum);
            }
        }
        for (Map.Entry<String, Integer> entry : minerCountsByBody.entrySet()) {
            if (entry.getValue() >= 2) {
                boolean founded = active.economy()
                        .body(entry.getKey())
                        .map(BodyEconomyView::founded)
                        .orElse(false);
                if (!founded) {
                    stationExpansionObserved = true;
                    verifiedInvariants.add("ENHANCED_STATION_EXPANSION");
                }
            }
        }

        // TRADE_ROUTES: active automated route cargo must be non-negative and valid stop index.
        for (PlayerFleetView fleet : active.economy().fleets().playerFleets()) {
            if (fleet.tradeRoute() instanceof TradeRouteAssignment.Active route) {
                tradeRouteObserved = true;
                checkOresNonNegative("fleet:" + fleet.name(), fleet.cargoOres(), hour);
                if (fleet.usedCargoSpaceTonnes() < 0L) {
                    recordViolation(
                            "ENHANCED_TRADE_ROUTE_CARGO",
                            hour,
                            fleet.name() + " usedCargoSpaceTonnes=" + fleet.usedCargoSpaceTonnes());
                }
                if (route.stopBodyIds().isEmpty()
                        || route.currentStopIndex() < 0
                        || route.currentStopIndex() >= route.stopBodyIds().size()) {
                    recordViolation(
                            "ENHANCED_TRADE_ROUTE_STOP",
                            hour,
                            fleet.name() + " invalid currentStopIndex=" + route.currentStopIndex() + " stops="
                                    + route.stopBodyIds().size());
                } else {
                    verifiedInvariants.add("ENHANCED_TRADE_ROUTES");
                }
            }
        }
    }

    private void recordViolation(String invariantId, int elapsedHours, String detail) {
        if (violations.size() < MAX_RECORDED_VIOLATIONS) {
            violations.add(new InvariantViolation(invariantId, elapsedHours, detail));
        }
    }

    private static int playerShipsAtPlanet(CampaignView.Active active, String planetId) {
        int sum = 0;
        for (PlayerFleetView fleet : active.economy().fleets().playerFleets()) {
            if ((fleet.kind() == FleetKind.ARMY || fleet.kind() == FleetKind.PIRATE)
                    && !fleet.status().isTravelling()
                    && fleet.targetBodyId() != null
                    && (planetId.equals(fleet.targetBodyId())
                            || fleet.targetBodyId().startsWith(planetId + "."))) {
                for (FleetSlotRowView slot : fleet.slots()) {
                    if (slot.row() == 0) {
                        sum += slot.count();
                    }
                }
            }
        }
        for (LocalForceView lf : active.localForces()) {
            if (planetId.equals(lf.bodyId()) || lf.bodyId().startsWith(planetId + ".")) {
                for (Map.Entry<UnitClass, Integer> entry : lf.units().entrySet()) {
                    if (entry.getKey().domain() == UnitClass.Domain.SPACE) {
                        sum += entry.getValue();
                    }
                }
            }
        }
        return sum;
    }

    private static int playerFleetSpaceShips(CampaignView.Active active, String fleetId) {
        for (PlayerFleetView fleet : active.economy().fleets().playerFleets()) {
            if (fleetId.equals(fleet.id())) {
                int sum = 0;
                for (FleetSlotRowView slot : fleet.slots()) {
                    if (slot.row() == 0) {
                        sum += slot.count();
                    }
                }
                return sum;
            }
        }
        return 0;
    }

    private static int localForceSpaceShips(CampaignView.Active active, String bodyId) {
        for (LocalForceView lf : active.localForces()) {
            // CombatProjector emits local-force sourceId as the body's tagged key.
            if (bodyId.equals(lf.bodyId())) {
                int sum = 0;
                for (Map.Entry<UnitClass, Integer> entry : lf.units().entrySet()) {
                    if (entry.getKey().domain() == UnitClass.Domain.SPACE) {
                        sum += entry.getValue();
                    }
                }
                return sum;
            }
        }
        return 0;
    }

    private static int localForceGroundAtBody(CampaignView.Active active, String bodyId) {
        for (LocalForceView lf : active.localForces()) {
            if (bodyId.equals(lf.bodyId())) {
                int sum = 0;
                for (Map.Entry<UnitClass, Integer> entry : lf.units().entrySet()) {
                    if (entry.getKey().domain() == UnitClass.Domain.GROUND) {
                        sum += entry.getValue();
                    }
                }
                return sum;
            }
        }
        return 0;
    }

    private static int fleetGroundAtBody(CampaignView.Active active, String bodyId) {
        int sum = 0;
        for (PlayerFleetView fleet : active.economy().fleets().playerFleets()) {
            if (fleet.kind() == FleetKind.ARMY
                    && fleet.status() != FleetStatus.IN_TRANSIT
                    && fleet.status() != FleetStatus.HYPERSPACE_JUMP
                    && fleet.status() != FleetStatus.APPROACHING_JUMP
                    && bodyId.equals(fleet.targetBodyId())) {
                for (FleetSlotRowView slot : fleet.slots()) {
                    if (slot.row() == 1) {
                        sum += slot.count();
                    }
                }
            }
        }
        return sum;
    }

    private static int countStationaryArmySources(CampaignView.Active active, String bodyId) {
        int sources = 0;
        for (PlayerFleetView fleet : active.economy().fleets().playerFleets()) {
            if (fleet.kind() == FleetKind.ARMY
                    && !fleet.status().isTravelling()
                    && bodyId.equals(fleet.targetBodyId())) {
                int count = 0;
                for (FleetSlotRowView slot : fleet.slots()) {
                    if (slot.row() == 1) {
                        count += slot.count();
                    }
                }
                if (count > 0) {
                    sources++;
                }
            }
        }
        return sources;
    }

    private static int countSideUnits(List<GroundUnitView> units, BattleSide side) {
        int count = 0;
        for (GroundUnitView unit : units) {
            if (unit.side() == side) {
                count++;
            }
        }
        return count;
    }

    private static int sumSlots(List<GroundSlotView> slots) {
        int sum = 0;
        for (GroundSlotView s : slots) {
            sum += s.count();
        }
        return sum;
    }

    private static int sumGroundUnits(List<GroundUnitView> units, BattleSide side) {
        int sum = 0;
        for (GroundUnitView unit : units) {
            if (unit.side() == side) {
                sum += unit.count();
            }
        }
        return sum;
    }

    private static int sumInts(List<Integer> values) {
        int sum = 0;
        for (int v : values) {
            sum += v;
        }
        return sum;
    }

    private static int sumMap(Map<String, Integer> map) {
        int sum = 0;
        for (int v : map.values()) {
            sum += v;
        }
        return sum;
    }
}
