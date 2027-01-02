package org.openreunion.headless.playthrough;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.model.UnitClass;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;

/**
 * Collects bounded, structured public-observation diagnostics across a playthrough so terminal defeats retain full
 * pre-wipe economy, facility, fleet, weapon, garrison, and battle context.
 */
public final class CampaignDiagnosticCollector implements PolicyRunHook.PolicyStepObserver {
    public static final String HOME_BODY_ID = "amnesty.p5";
    public static final String APOLLO_BODY_ID = "amnesty.p5.m1";
    public static final int MAX_EVENTS = 64;
    public static final int MAX_UNEXPECTED_REJECTIONS = 64;

    private static final String VANGUARD = "Vanguard";
    private static final String STRIKE = "Strike";
    private static final String OBSERVATORY = "observatory";
    private static final String UNIVERSITY = "university";
    private static final CampaignResources ZERO_RESOURCES = new CampaignResources(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0);

    private int highestStoryGrade;
    private int highestElapsedHours;
    private String highestMilestone = "START";
    private int spaceBattlesEntered;
    private int spaceBattlesWon;
    private int spaceBattlesLost;
    private int groundBattlesEntered;
    private int groundBattlesWon;
    private int groundBattlesLost;
    private int homeGroundBattlesWon;
    private boolean defeatSnapshotCaptured;
    private long lastSpaceBattleId;
    private long lastGroundBattleId;
    private int lastSpaceBattleHour = -1;
    private int lastGroundBattleHour = -1;
    private String lastGroundBattleBodyId = "";
    private DiagnosticSnapshot lastActiveSnapshot;
    private DiagnosticSnapshot preDefeatSnapshot;
    private List<FleetSlotSummary> lastBattleVanguardShips = List.of();
    private List<FleetSlotSummary> lastBattleStrikeShips = List.of();
    private List<FleetSlotSummary> lastBattleStrikeGround = List.of();
    private Map<UnitClass, Integer> lastBattleHomeGround = UnmodifiableEnumMap.empty(UnitClass.class);
    private final ArrayDeque<String> events = new ArrayDeque<>(MAX_EVENTS);
    private final ArrayDeque<UnexpectedRejection> unexpectedRejections = new ArrayDeque<>(MAX_UNEXPECTED_REJECTIONS);
    private long totalUnexpectedRejections;

    /** Status summary of a key starting or strategic facility on New Earth. */
    public record FacilityStatus(boolean present, boolean finished, boolean powered) {}

    /** Compact summary of one fleet slot including unit count and weapon attachment counts. */
    public record FleetSlotSummary(int row, int slotIndex, int count, List<Integer> attachments) {
        public FleetSlotSummary {
            Objects.requireNonNull(attachments, "attachments");
            attachments = List.copyOf(attachments);
        }
    }

    /** Structured record of an unexpected {@link CommandStatus#REJECTED} outcome outside spatial scans. */
    public record UnexpectedRejection(long commandHour, String commandType, String reason, String detail) {}

    /** Immutable snapshot of campaign economy, fleets, weapons, garrisons, and key facilities. */
    public record DiagnosticSnapshot(
            int elapsedHours,
            int storyGrade,
            long credits,
            int homePopulation,
            double homeMorale,
            CampaignResources homeOres,
            CampaignResources apolloOres,
            FacilityStatus observatory,
            FacilityStatus university,
            List<FleetSlotSummary> vanguardShips,
            List<FleetSlotSummary> strikeShips,
            List<FleetSlotSummary> strikeGroundUnits,
            Map<UnitClass, Integer> homeGroundUnits,
            boolean mergedFromPriorBattle,
            int priorBattleHour,
            String priorBattleBodyId) {
        public DiagnosticSnapshot {
            Objects.requireNonNull(homeOres, "homeOres");
            Objects.requireNonNull(apolloOres, "apolloOres");
            Objects.requireNonNull(observatory, "observatory");
            Objects.requireNonNull(university, "university");
            Objects.requireNonNull(priorBattleBodyId, "priorBattleBodyId");
            vanguardShips = List.copyOf(vanguardShips);
            strikeShips = List.copyOf(strikeShips);
            strikeGroundUnits = List.copyOf(strikeGroundUnits);
            homeGroundUnits = UnmodifiableEnumMap.copyOf(UnitClass.class, homeGroundUnits);
        }
    }

    @Override
    public void onCommandExecuted(
            GameCommand command, SessionProjection before, CommandOutcome outcome, boolean whitelistedSpatialRetry) {
        SessionProjection after = outcome.projection();
        if (outcome.status() == CommandStatus.REJECTED && !whitelistedSpatialRetry) {
            totalUnexpectedRejections++;
            int hour = before.campaign() instanceof CampaignView.Active active ? active.elapsedHours() : -1;
            if (unexpectedRejections.size() == MAX_UNEXPECTED_REJECTIONS) {
                unexpectedRejections.removeFirst();
            }
            unexpectedRejections.addLast(new UnexpectedRejection(
                    hour, command.getClass().getSimpleName(), outcome.reason().name(), outcome.detail()));
            recordEvent("REJECTED@" + hour + ":" + command.getClass().getSimpleName() + ":" + outcome.reason());
        }

        if (before.campaign() instanceof CampaignView.Active beforeActive) {
            observeProgress(beforeActive);
            if (before.activeScreen() != NavigationScreen.DEFEAT_ENDING
                    && before.activeScreen() != NavigationScreen.EXITED
                    && before.activeScreen() != NavigationScreen.VICTORY_ENDING) {
                boolean hourChanged = after.campaign() instanceof CampaignView.Active afterActive
                        && afterActive.elapsedHours() != beforeActive.elapsedHours();
                boolean enteringBattle = isEnteringBattle(before.activeScreen(), after.activeScreen());
                boolean enteringDefeat = after.activeScreen() == NavigationScreen.DEFEAT_ENDING;
                if (lastActiveSnapshot == null || hourChanged || enteringBattle || enteringDefeat) {
                    lastActiveSnapshot = captureSnapshot(beforeActive, false);
                }
            }
        }

        if (after.campaign() instanceof CampaignView.Active afterActive) {
            observeProgress(afterActive);
            observeBattles(before, after, afterActive, command, outcome);
        }

        if (!defeatSnapshotCaptured
                && after.activeScreen() == NavigationScreen.DEFEAT_ENDING
                && before.activeScreen() != NavigationScreen.DEFEAT_ENDING) {
            defeatSnapshotCaptured = true;
            if (before.campaign() instanceof CampaignView.Active beforeActive) {
                preDefeatSnapshot = captureSnapshot(beforeActive, true);
            } else {
                preDefeatSnapshot = lastActiveSnapshot;
            }
            int defeatHour = preDefeatSnapshot != null ? preDefeatSnapshot.elapsedHours() : -1;
            recordEvent("DEFEAT_ENTERED@" + defeatHour + ":sb=" + spaceBattlesEntered + ":gb=" + groundBattlesEntered);
        }
    }

    /** Returns the highest-fidelity failure snapshot, preferring pre-defeat state captured before Home wipe. */
    public DiagnosticSnapshot bestFailureSnapshot() {
        return preDefeatSnapshot != null ? preDefeatSnapshot : lastActiveSnapshot;
    }

    /** Returns the highest story grade observed during the run. */
    public int highestStoryGrade() {
        return highestStoryGrade;
    }

    /** Returns the highest elapsed campaign hour observed during the run. */
    public int highestElapsedHours() {
        return highestElapsedHours;
    }

    /** Returns the compact highest-milestone label reached during the run. */
    public String highestMilestone() {
        return highestMilestone;
    }

    /** Returns the number of distinct space battles entered. */
    public int spaceBattlesEntered() {
        return spaceBattlesEntered;
    }

    /** Returns the number of settled space battle victories. */
    public int spaceBattlesWon() {
        return spaceBattlesWon;
    }

    /** Returns the number of settled space battle defeats. */
    public int spaceBattlesLost() {
        return spaceBattlesLost;
    }

    /** Returns the number of distinct ground battles entered. */
    public int groundBattlesEntered() {
        return groundBattlesEntered;
    }

    /** Returns the number of settled ground battle victories. */
    public int groundBattlesWon() {
        return groundBattlesWon;
    }

    /** Returns the number of settled ground battle defeats. */
    public int groundBattlesLost() {
        return groundBattlesLost;
    }

    /** Returns the number of defensive ground battle victories at New Earth. */
    public int homeGroundBattlesWon() {
        return homeGroundBattlesWon;
    }

    /** Returns the bounded FIFO log of milestone, battle, and rejection events. */
    public List<String> milestoneAndBattleEvents() {
        return List.copyOf(events);
    }

    /** Returns the bounded list of unexpected non-spatial rejections observed. */
    public List<UnexpectedRejection> unexpectedRejections() {
        return List.copyOf(unexpectedRejections);
    }

    /** Returns the exact count of unexpected non-spatial rejections observed. */
    public long totalUnexpectedRejections() {
        return totalUnexpectedRejections;
    }

    private void observeProgress(CampaignView.Active active) {
        if (active.elapsedHours() > highestElapsedHours) {
            highestElapsedHours = active.elapsedHours();
        }
        if (active.storyGrade() > highestStoryGrade) {
            highestStoryGrade = active.storyGrade();
            highestMilestone = "GRADE_" + highestStoryGrade;
            recordEvent("GRADE_" + highestStoryGrade + "@" + active.elapsedHours());
        }
    }

    private void observeBattles(
            SessionProjection before,
            SessionProjection after,
            CampaignView.Active afterActive,
            GameCommand command,
            CommandOutcome outcome) {
        if (after.activeScreen() == NavigationScreen.SPACE_COMBAT
                && before.activeScreen() != NavigationScreen.SPACE_COMBAT) {
            PendingSpaceEncounterView enc = afterActive.economy().spaceCombat().pendingEncounter();
            if (enc.active() && enc.battleId() != lastSpaceBattleId) {
                lastSpaceBattleId = enc.battleId();
                lastSpaceBattleHour = afterActive.elapsedHours();
                spaceBattlesEntered++;
                if (before.campaign() instanceof CampaignView.Active beforeActive) {
                    lastBattleVanguardShips = fleetSlots(beforeActive, VANGUARD, 0);
                    lastBattleStrikeShips = fleetSlots(beforeActive, STRIKE, 0);
                }
                recordEvent(String.format(
                        Locale.ROOT,
                        "SPACE_START#%d@%d:%s(%dvs%d)",
                        enc.battleId(),
                        afterActive.elapsedHours(),
                        enc.attackerFactionId(),
                        enc.defenderShipCount(),
                        enc.attackerShipCount()));
            }
        }
        if ((after.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT
                        && before.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT)
                || (after.activeScreen() == NavigationScreen.GROUND_COMBAT
                        && before.activeScreen() != NavigationScreen.GROUND_COMBAT
                        && before.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT)) {
            PendingGroundAssignmentView assign =
                    afterActive.economy().groundCombat().pendingAssignment();
            PendingGroundEncounterView enc =
                    afterActive.economy().groundCombat().pendingEncounter();
            long battleId = assign.active() ? assign.battleId() : enc.battleId();
            if (battleId > 0L && battleId != lastGroundBattleId) {
                lastGroundBattleId = battleId;
                String body = assign.active() ? assign.battleBodyId() : enc.battleBodyId();
                lastGroundBattleHour = afterActive.elapsedHours();
                lastGroundBattleBodyId = body;
                groundBattlesEntered++;
                if (before.campaign() instanceof CampaignView.Active beforeActive) {
                    if (HOME_BODY_ID.equals(body)) {
                        lastBattleHomeGround = homeGroundUnits(beforeActive);
                    }
                    lastBattleStrikeGround = fleetSlots(beforeActive, STRIKE, 1);
                }
                String faction = assign.active() ? assign.attackerFactionId() : enc.attackerFactionId();
                recordEvent(String.format(
                        Locale.ROOT, "GROUND_START#%d@%d:%s@%s", battleId, afterActive.elapsedHours(), faction, body));
            }
        }
        if (outcome.status() == CommandStatus.APPLIED
                && command instanceof GameCommand.EndSpaceBattle
                && before.campaign() instanceof CampaignView.Active beforeActive) {
            SpaceCombatResultView result = beforeActive.economy().spaceCombat().result();
            if (result.active()) {
                if (result.playerWon()) {
                    spaceBattlesWon++;
                } else {
                    spaceBattlesLost++;
                }
                recordEvent(String.format(
                        Locale.ROOT,
                        "SPACE_END#%d@%d:win=%s:loss=%s:hostileLoss=%s",
                        result.battleId(),
                        afterActive.elapsedHours(),
                        result.playerWon(),
                        result.playerLosses(),
                        result.hostileLosses()));
            }
        }
        if (outcome.status() == CommandStatus.APPLIED
                && command instanceof GameCommand.EndGroundBattle
                && before.campaign() instanceof CampaignView.Active beforeActive) {
            GroundCombatResultView result =
                    beforeActive.economy().groundCombat().result();
            if (result.active()) {
                if (result.playerWon()) {
                    groundBattlesWon++;
                    if (!result.playerAttack() && HOME_BODY_ID.equals(result.battleBodyId())) {
                        homeGroundBattlesWon++;
                    }
                } else {
                    groundBattlesLost++;
                }
                recordEvent(String.format(
                        Locale.ROOT,
                        "GROUND_END#%d@%d:win=%s:loss=%s:hostileLoss=%s",
                        result.battleId(),
                        afterActive.elapsedHours(),
                        result.playerWon(),
                        result.playerLosses(),
                        result.hostileLosses()));
            }
        }
    }

    private DiagnosticSnapshot captureSnapshot(CampaignView.Active active, boolean mergePreBattle) {
        CampaignResources homeOres =
                active.economy().body(HOME_BODY_ID).map(BodyEconomyView::ores).orElse(ZERO_RESOURCES);
        CampaignResources apolloOres =
                active.economy().body(APOLLO_BODY_ID).map(BodyEconomyView::ores).orElse(ZERO_RESOURCES);
        BodyEconomyView homeBody = active.economy().body(HOME_BODY_ID).orElse(null);
        int homePop = homeBody != null ? homeBody.population() : 0;
        double homeMorale = homeBody != null ? homeBody.morale() : 0.0;

        List<FleetSlotSummary> vanguardShips = fleetSlots(active, VANGUARD, 0);
        List<FleetSlotSummary> strikeShips = fleetSlots(active, STRIKE, 0);
        List<FleetSlotSummary> strikeGround = fleetSlots(active, STRIKE, 1);
        Map<UnitClass, Integer> homeGround = homeGroundUnits(active);

        boolean merged = false;
        int priorBattleHour = -1;
        String priorBattleBodyId = "";
        if (mergePreBattle) {
            if (vanguardShips.isEmpty() && !lastBattleVanguardShips.isEmpty()) {
                vanguardShips = lastBattleVanguardShips;
                merged = true;
                priorBattleHour = Math.max(priorBattleHour, lastSpaceBattleHour);
            }
            if (strikeShips.isEmpty() && !lastBattleStrikeShips.isEmpty()) {
                strikeShips = lastBattleStrikeShips;
                merged = true;
                priorBattleHour = Math.max(priorBattleHour, lastSpaceBattleHour);
            }
            if (strikeGround.isEmpty() && !lastBattleStrikeGround.isEmpty()) {
                strikeGround = lastBattleStrikeGround;
                merged = true;
                priorBattleHour = Math.max(priorBattleHour, lastGroundBattleHour);
                priorBattleBodyId = lastGroundBattleBodyId;
            }
            if (homeGround.isEmpty()
                    && !lastBattleHomeGround.isEmpty()
                    && HOME_BODY_ID.equals(lastGroundBattleBodyId)) {
                homeGround = lastBattleHomeGround;
                merged = true;
                priorBattleHour = Math.max(priorBattleHour, lastGroundBattleHour);
                priorBattleBodyId = HOME_BODY_ID;
            }
        }

        return new DiagnosticSnapshot(
                active.elapsedHours(),
                active.storyGrade(),
                active.resources().credits(),
                homePop,
                homeMorale,
                homeOres,
                apolloOres,
                facilityStatus(active, HOME_BODY_ID, OBSERVATORY),
                facilityStatus(active, HOME_BODY_ID, UNIVERSITY),
                vanguardShips,
                strikeShips,
                strikeGround,
                homeGround,
                merged,
                priorBattleHour,
                priorBattleBodyId);
    }

    private static FacilityStatus facilityStatus(CampaignView.Active active, String bodyId, String typeId) {
        boolean present = false;
        boolean finished = false;
        boolean powered = false;
        for (FacilityView f : active.economy().facilities()) {
            if (bodyId.equals(f.bodyId()) && typeId.equals(f.typeId())) {
                present = true;
                if (f.remainingWork() == 0) {
                    finished = true;
                    if (f.powered()) {
                        powered = true;
                    }
                }
            }
        }
        return new FacilityStatus(present, finished, powered);
    }

    private static List<FleetSlotSummary> fleetSlots(CampaignView.Active active, String fleetName, int row) {
        PlayerFleetView fleet = active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetName.equals(f.name()))
                .findFirst()
                .orElse(null);
        if (fleet == null) {
            return List.of();
        }
        var result = new ArrayList<FleetSlotSummary>();
        for (FleetSlotRowView slot : fleet.slots()) {
            if (slot.row() == row && slot.count() > 0) {
                result.add(new FleetSlotSummary(slot.row(), slot.slotIndex(), slot.count(), slot.attachments()));
            }
        }
        return List.copyOf(result);
    }

    private static Map<UnitClass, Integer> homeGroundUnits(CampaignView.Active active) {
        LocalForceView homeForce = active.localForces().stream()
                .filter(lf -> HOME_BODY_ID.equals(lf.bodyId()))
                .findFirst()
                .orElse(null);
        if (homeForce == null) {
            return UnmodifiableEnumMap.empty(UnitClass.class);
        }
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (Map.Entry<UnitClass, Integer> entry : homeForce.units().entrySet()) {
            if (entry.getKey().domain() == UnitClass.Domain.GROUND && entry.getValue() > 0) {
                counts.put(entry.getKey(), entry.getValue());
            }
        }
        return UnmodifiableEnumMap.copyOf(UnitClass.class, counts);
    }

    private static boolean isEnteringBattle(NavigationScreen before, NavigationScreen after) {
        return (after == NavigationScreen.SPACE_COMBAT && before != NavigationScreen.SPACE_COMBAT)
                || (after == NavigationScreen.GROUND_ASSIGNMENT && before != NavigationScreen.GROUND_ASSIGNMENT)
                || (after == NavigationScreen.GROUND_COMBAT
                        && before != NavigationScreen.GROUND_COMBAT
                        && before != NavigationScreen.GROUND_ASSIGNMENT);
    }

    private void recordEvent(String event) {
        if (events.size() == MAX_EVENTS) {
            events.removeFirst();
        }
        events.addLast(event);
    }
}
