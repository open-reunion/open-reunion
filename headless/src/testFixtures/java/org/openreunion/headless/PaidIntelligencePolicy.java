package org.openreunion.headless;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;

/**
 * Continues the funded campaign from {@link MorgrulDefenceLandmark#WAVE_3_DEFENDED_SPY_UNLOCKED} strictly from
 * player-visible {@link SessionProjection} observations: purchases the Spy reveal of Mirach, conducts Phelonian trade
 * diplomacy for Battle Tank knowledge, expands colonial Texon/Raenium mining on Penelope, deploys Spy Satellite and Spy
 * Ship recon on Mirach 3 to Info {@code >= 40}, docks a Galleon at Explorer 1, builds a Space Station, Destroyers, and
 * armed Battle Tanks, and stages Vanguard in orbit around Mirach 3 for orbital and ground assault.
 */
public final class PaidIntelligencePolicy {
    private static final PaidIntelligenceLandmark[] LANDMARKS = PaidIntelligenceLandmark.values();

    private static final String HOME = DefenceSupport.HOME;
    private static final String MIRACH = "mirach";
    private static final String PHOENIX = "phoenix";
    private static final String PHOENIX_2 = "phoenix.p2";
    private static final String PHOENIX_3 = "phoenix.p3";
    private static final String PHOENIX_5 = "phoenix.p5";
    private static final String OBSERVATORY = "observatory";
    private static final String CONTROL_CENTRE = "control-centre";
    private static final String MIRACH_2 = "mirach.p2";
    private static final String EXPLORER_1 = "mirach.p2.m1";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String PENELOPE_PARENT = "amnesty.p4";
    private static final String PENELOPE = "amnesty.p4.m4";
    private static final String AMNESTY = "amnesty";

    private static final String PATHFINDER = "Pathfinder";
    private static final String ENVOY = "Jade Envoy";
    private static final String VANGUARD = DefenceSupport.VANGUARD;

    private static final String SPY_SATELLITE = "spy-satellite";
    private static final String SPY_SHIP = "spy-ship";
    private static final String BATTLE_TANK = "battle-tank";
    private static final String MISSILE = "missile";
    private static final String DESTROYER = "destroyer";
    private static final String SPACE_STATION = "space-station";
    private static final String GALLEON = "galleon";
    private static final String SATELLITE = "satellite";
    private static final String NUCLEAR = "nuclear-generator";
    private static final String HOUSING = "housing";
    private static final String FARM = "farm";
    private static final String HOSPITAL = "hospital";
    private static final String BUILDER_PLANT = "builder-plant";
    private static final String VEHICLE_PLANT = "vehicle-plant";
    private static final String SPACEPORT = "spaceport";
    private static final String MINE = "mine";
    private static final String UNIVERSITY = "university";
    private static final String MINER_DROID = "miner-droid";

    private static final String PILOT_TWO = "jack-benson";
    private static final String BUILDER_TWO = "elanor-brady";
    private static final String DEVELOPER_TWO = "thomas-dempsey";
    private static final long PILOT_TWO_COST = 25_000L;
    private static final long BUILDER_TWO_COST = 26_000L;
    private static final long DEVELOPER_TWO_COST = 15_000L;
    private static final long BASE_COLONY_COST = 100_000L;
    private static final int PLACEMENT_SLOTS = DefenceSupport.PLACEMENT_COLUMNS * DefenceSupport.PLACEMENT_ROWS;

    private static final int TARGET_HOME_DERRICKS = 10;
    private static final int MAX_HOME_POWER_PLANTS = 10;
    private static final int PRE_WAVE_6_DESTROYERS = 4;
    private static final int TARGET_DESTROYERS = 4;
    private static final int PRE_WAVE_6_STARFIGHTERS = 45;
    private static final int POST_WAVE_6_STARFIGHTERS = 45;
    private static final int TARGET_TANKS = 38;
    private static final int TARGET_COLONY_MINES = 6;

    static final Map<Integer, Map<Integer, Integer>> TALK_PREFERENCES = Map.of(
            5, Map.of(1, 1, 2, 2, 4, 4),
            6, Map.of(1, 2, 2, 4, 3, 5),
            7, Map.of(1, 1, 2, 2, 3, 4, 5, 9));

    private final MorgrulDefencePolicy prefix;
    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private int nextLandmark;
    private int placementCell;
    private boolean bartenderIntroducedSpy;
    private int morgrulAttacksObserved;
    private long lastCountedMorgrulBattleId = -1L;
    private String lastDefeatSummary = "";
    private String lastCombatSnapshot = "";

    public PaidIntelligencePolicy() {
        this(false, null);
    }

    PaidIntelligencePolicy(boolean qualificationMode, EnhancedExerciseTracker tracker) {
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
        this.prefix = new MorgrulDefencePolicy(qualificationMode, tracker);
    }

    private PaidIntelligencePolicy(PaidIntelligencePolicy source, EnhancedExerciseTracker sharedTracker) {
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        this.prefix = source.prefix.copy(sharedTracker);
        this.nextLandmark = source.nextLandmark;
        this.placementCell = source.placementCell;
        this.bartenderIntroducedSpy = source.bartenderIntroducedSpy;
        this.morgrulAttacksObserved = source.morgrulAttacksObserved;
        this.lastCountedMorgrulBattleId = source.lastCountedMorgrulBattleId;
        this.lastDefeatSummary = source.lastDefeatSummary;
        this.lastCombatSnapshot = source.lastCombatSnapshot;
    }

    /** Returns an independent copy holding identical public policy history. */
    public PaidIntelligencePolicy copy() {
        return new PaidIntelligencePolicy(this, tracker != null ? tracker.copy() : null);
    }

    PaidIntelligencePolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new PaidIntelligencePolicy(this, sharedTracker);
    }

    /** Advances to {@code target} or stops on exhaustion/unrecoverable rejection. */
    public RunResult advanceTo(PlaySession session, PaidIntelligenceLandmark target, int maxSteps) {
        return advanceUntil(session, target, _ -> false, maxSteps);
    }

    /** Advances to {@code target} or until {@code pause} evaluates true on public state. */
    public RunResult advanceUntil(
            PlaySession session, PaidIntelligenceLandmark target, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, target, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            PaidIntelligenceLandmark target,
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
            observeProjection(projection);
            while (nextLandmark <= target.ordinal() && reached(LANDMARKS[nextLandmark], projection)) {
                nextLandmark++;
            }
            if (nextLandmark > target.ordinal() || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached requested observation", projection);
            }
            PaidIntelligenceLandmark goal = LANDMARKS[nextLandmark];
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && target != PaidIntelligenceLandmark.CLEAN_EXIT) {
                return hook.finish(false, baseCount, goal + ": Reached DEFEAT_ENDING" + lastDefeatSummary, projection);
            }
            if (hook.remainingSteps(baseCount, maxSteps) == 0L) {
                String visible = projection.campaign() instanceof CampaignView.Active active
                        ? " at hour " + active.elapsedHours() + ", " + active.resources()
                                + ", mirach="
                                + active.economy().starMap().systemKnowledge().get(MIRACH)
                                + ", phelKnown="
                                + active.economy().diplomacy().contactedFactions().stream()
                                        .anyMatch(f -> "phelonian".equals(f.factionId()))
                                + ", tank=" + DefenceSupport.knowledge(active, BATTLE_TANK)
                                + ", activeRes=" + active.economy().research().activeInventionId()
                                + ", p2="
                                + DefenceSupport.body(active, PHOENIX_2)
                                        .map(b -> b.founded() + "/d=" + b.deployedDroids() + "/s="
                                                + active.economy()
                                                        .recon()
                                                        .bodySatellites()
                                                        .getOrDefault(PHOENIX_2, SatelliteState.NONE))
                                        .orElse("none")
                                + ", p2Obs=" + DefenceSupport.countFacilities(active, PHOENIX_2, OBSERVATORY, false)
                                + ", p5=" + knownBody(active, PHOENIX_5).isPresent()
                                + ", pen="
                                + DefenceSupport.body(active, PENELOPE)
                                        .map(b -> "own=" + b.ownedByPlayer() + "/f=" + b.founded() + "/d="
                                                + b.deployedDroids() + "/unp="
                                                + active.economy().facilities().stream()
                                                        .filter(f -> PENELOPE.equals(f.bodyId())
                                                                && f.remainingWork() == 0
                                                                && !f.powered())
                                                        .count()
                                                + "/pop=" + b.population() + "/cap=" + b.livingCapacity()
                                                + "/fm=" + DefenceSupport.countFacilities(active, PENELOPE, MINE, true)
                                                + "/fsp="
                                                + DefenceSupport.countFacilities(active, PENELOPE, SPACEPORT, true)
                                                + "/tx=" + b.ores().texon())
                                        .orElse("none")
                                + ", envoyCargo="
                                + DefenceSupport.findFleet(active, ENVOY)
                                        .map(f ->
                                                DefenceSupport.totalOreTonnes(f.cargoOres()) + "/it=" + f.cargoItems())
                                        .orElse("none")
                                + ", gal=" + DefenceSupport.knowledge(active, GALLEON) + "/s="
                                + DefenceSupport.stock(active, GALLEON) + "/q="
                                + DefenceSupport.queue(active, GALLEON)
                                + ", md=" + DefenceSupport.done(active, MINER_DROID) + "/s="
                                + DefenceSupport.stock(active, MINER_DROID) + "/q="
                                + DefenceSupport.queue(active, MINER_DROID) + "/homeSp="
                                + DefenceSupport.countFacilities(active, HOME, SPACEPORT, true) + "/penLf="
                                + active.localForces().stream().anyMatch(lf -> PENELOPE.equals(lf.bodyId()))
                                + ", sat=" + DefenceSupport.stock(active, SATELLITE) + "/q="
                                + DefenceSupport.queue(active, SATELLITE)
                                + ", hdef=" + countHomeSpaceDefenceHunters(active)
                                + ", mir3=" + knownBodyInfo(active, MIRACH_3) + "/s="
                                + active.economy().recon().bodySatellites().getOrDefault(MIRACH_3, SatelliteState.NONE)
                                + ", envoy="
                                + DefenceSupport.findFleet(active, ENVOY)
                                        .map(f -> f.status() + "@" + f.targetBodyId())
                                        .orElse("none")
                                + ", pathfinder="
                                + DefenceSupport.findFleet(active, PATHFINDER)
                                        .map(f -> f.status() + "@" + f.targetBodyId())
                                        .orElse("none")
                                + ", hauler="
                                + DefenceSupport.findFleet(active, DefenceSupport.HAULER)
                                        .map(f -> f.status() + "@" + f.targetBodyId())
                                        .orElse("none")
                                + ", dev="
                                + active.economy().personnel().appointments().get(StaffRole.DEVELOPER)
                                + "/" + active.economy().personnel().developerSkills()
                                + ", course=" + active.economy().personnel().courses()
                                + ", quote=" + active.economy().personnel().activeQuote()
                                + ", notice " + active.pendingNotice()
                        : "";
                return hook.finish(
                        false,
                        baseCount,
                        "Step budget exhausted before " + goal + " on " + projection.activeScreen() + visible,
                        projection);
            }
            if (goal == PaidIntelligenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED) {
                var run = prefix.advanceUntil(
                        session,
                        MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED,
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
            boolean spatialRetry = recordCommandOutcome(command, outcome, projection);
            hook.record(command, before, outcome, spatialRetry);
            if (spatialRetry) {
                continue;
            }
            if (projection.activeScreen() == NavigationScreen.EXITED && goal != PaidIntelligenceLandmark.CLEAN_EXIT) {
                return hook.finish(
                        false,
                        baseCount,
                        goal
                                + ": Campaign exited before reaching goal after "
                                + (hook.commandsExecuted() - baseCount)
                                + " cmds (last="
                                + command
                                + ")"
                                + lastDefeatSummary,
                        projection);
            }
            if (outcome.status() != CommandStatus.APPLIED
                    && !(command instanceof GameCommand.RequestExit && outcome.status() == CommandStatus.TERMINAL)) {
                return hook.finish(false, baseCount, goal + ": " + command + ": " + outcome.detail(), projection);
            }
        }
    }

    static boolean reached(PaidIntelligenceLandmark goal, SessionProjection projection) {
        if (goal == PaidIntelligenceLandmark.CLEAN_EXIT) {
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
            case WAVE_3_DEFENDED_SPY_UNLOCKED -> MorgrulDefencePolicy.reachedWave3Defended(active, true);
            case MIRACH_AND_BATTLE_TANK_READY ->
                active.economy().starMap().systemKnowledge().getOrDefault(MIRACH, SystemKnowledge.HIDDEN)
                                != SystemKnowledge.HIDDEN
                        && DefenceSupport.done(active, BATTLE_TANK);
            case MIRACH_SPY_RECON_AND_EXPLORER1_READY ->
                knownBodyInfo(active, MIRACH_3) >= 40
                        && DefenceSupport.body(active, MIRACH_3)
                                .map(b -> b.spyShips() >= 1)
                                .orElse(false)
                        && DefenceSupport.knowledge(active, MISSILE) != ResearchKnowledge.UNKNOWN
                        && DefenceSupport.knowledge(active, DESTROYER) != ResearchKnowledge.UNKNOWN;
            case OFFENSIVE_ASSAULT_READY -> isOffensiveAssaultReady(active);
            case CLEAN_EXIT -> throw new AssertionError(goal);
        };
    }

    static boolean isOffensiveAssaultReady(CampaignView.Active active) {
        if (knownBodyInfo(active, MIRACH_3) < 40) {
            return false;
        }
        String fighter = active.economy().personnel().appointments().get(StaffRole.FIGHTER);
        if (!"kyle-douglas".equals(fighter) && !"mach".equals(fighter)) {
            return false;
        }
        PlayerFleetView vanguard = DefenceSupport.findFleet(active, VANGUARD).orElse(null);
        if (vanguard == null
                || vanguard.status() != FleetStatus.ORBITING
                || !MIRACH_3.equals(vanguard.targetBodyId())) {
            return false;
        }
        return DefenceSupport.fleetUnitCount(vanguard, 0, 2) >= TARGET_DESTROYERS
                && DefenceSupport.fleetUnitCount(vanguard, 0, 1) >= 43
                && DefenceSupport.fleetUnitCount(vanguard, 1, 1) >= TARGET_TANKS;
    }

    private void observeProjection(SessionProjection projection) {
        if (tracker != null) {
            tracker.observe(projection);
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        if (active.storyGrade() >= 4 && morgrulAttacksObserved < 3) {
            morgrulAttacksObserved = 3;
        }
        var pending = active.economy().spaceCombat().pendingEncounter();
        if (pending.active()
                && HOME.equals(pending.battleBodyId())
                && "morgrul".equals(pending.attackerFactionId())
                && pending.battleId() != lastCountedMorgrulBattleId) {
            lastCountedMorgrulBattleId = pending.battleId();
            morgrulAttacksObserved++;
        }
        var result = active.economy().spaceCombat().result();
        if (result.active()
                && HOME.equals(result.battleBodyId())
                && "morgrul".equals(result.attackerFactionId())
                && result.battleId() != lastCountedMorgrulBattleId) {
            lastCountedMorgrulBattleId = result.battleId();
            morgrulAttacksObserved++;
        }
    }

    private GameCommand choose(PaidIntelligenceLandmark goal, SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        if (screen == NavigationScreen.SPACE_COMBAT) {
            String marker = "preBattle hr=" + active.elapsedHours() + ",";
            if (!lastCombatSnapshot.contains(marker)) {
                PlayerFleetView combatVanguard =
                        DefenceSupport.findFleet(active, VANGUARD).orElse(null);
                int cH = combatVanguard != null ? DefenceSupport.fleetUnitCount(combatVanguard, 0, 0) : 0;
                int cSf = combatVanguard != null ? DefenceSupport.fleetUnitCount(combatVanguard, 0, 1) : 0;
                int cSfTw = combatVanguard != null ? DefenceSupport.fleetAttachmentCount(combatVanguard, 0, 1, 1) : 0;
                int cSfMs = combatVanguard != null ? DefenceSupport.fleetAttachmentCount(combatVanguard, 0, 1, 2) : 0;
                int cDest = combatVanguard != null ? DefenceSupport.fleetUnitCount(combatVanguard, 0, 2) : 0;
                int cDestTw = combatVanguard != null ? DefenceSupport.fleetAttachmentCount(combatVanguard, 0, 2, 1) : 0;
                int cDestMs = combatVanguard != null ? DefenceSupport.fleetAttachmentCount(combatVanguard, 0, 2, 2) : 0;
                int cTanks = combatVanguard != null ? DefenceSupport.fleetUnitCount(combatVanguard, 1, 1) : 0;
                lastCombatSnapshot = " [preBattle hr="
                        + active.elapsedHours()
                        + ", h="
                        + cH
                        + ", sf="
                        + cSf
                        + "("
                        + cSfTw
                        + "/"
                        + cSfMs
                        + "), dest="
                        + cDest
                        + "("
                        + cDestTw
                        + "/"
                        + cDestMs
                        + "), tanks="
                        + cTanks
                        + ", fighter="
                        + active.economy().personnel().appointments().get(StaffRole.FIGHTER)
                        + "]";
            }
        }
        GameCommand urgent = DefenceSupport.handleUrgentOverlayOrCombat(active, screen, TALK_PREFERENCES);
        if (urgent != null) {
            return urgent;
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            int msgSize = active.economy().messages().size();
            PlayerFleetView defVanguard =
                    DefenceSupport.findFleet(active, VANGUARD).orElse(null);
            int sfCount = defVanguard != null ? DefenceSupport.fleetUnitCount(defVanguard, 0, 1) : 0;
            int destCount = defVanguard != null ? DefenceSupport.fleetUnitCount(defVanguard, 0, 2) : 0;
            int tankCount = defVanguard != null ? DefenceSupport.fleetUnitCount(defVanguard, 1, 1) : 0;
            lastDefeatSummary = " at hour "
                    + active.elapsedHours()
                    + ", hdef="
                    + countHomeSpaceDefenceHunters(active)
                    + ", sf="
                    + sfCount
                    + ", mir3="
                    + knownBodyInfo(active, MIRACH_3)
                    + "/s="
                    + active.economy().recon().bodySatellites().getOrDefault(MIRACH_3, SatelliteState.NONE)
                    + "/sh="
                    + DefenceSupport.body(active, MIRACH_3)
                            .map(BodyEconomyView::spyShips)
                            .orElse(0)
                    + ", dev="
                    + active.economy().personnel().developerSkills()
                    + ", uni="
                    + hasFacility(active, HOME, UNIVERSITY)
                    + ", ss="
                    + DefenceSupport.stock(active, SPACE_STATION)
                    + ", dest="
                    + destCount
                    + ", tanks="
                    + tankCount
                    + ", res="
                    + active.resources()
                    + ", home="
                    + DefenceSupport.body(active, HOME)
                            .map(b -> "pop=" + b.population() + "/cap=" + b.livingCapacity() + "/tax=" + b.taxRate())
                            .orElse("lost")
                    + lastCombatSnapshot
                    + ", msgs="
                    + active.economy().messages().subList(Math.max(0, msgSize - 6), msgSize);
            return new GameCommand.RequestExit();
        }
        if (goal == PaidIntelligenceLandmark.CLEAN_EXIT) {
            if (screen == NavigationScreen.COMMAND_ROOM) {
                return new GameCommand.RequestExit();
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
        }

        int urgentHunters = 30;
        int desiredHunters = 35;

        long phelReserve = phelonianPathReserve(active);
        long preInvasionReserve = Math.max(phelReserve, researchAndReconReserve(active));
        long totalReserve = Math.max(preInvasionReserve, nextInvasionReserve(active));
        long editorCreditReserve = countHomeSpaceDefenceHunters(active) < urgentHunters ? 0L : preInvasionReserve;

        // Complete any in-flight Enhanced overlay before sibling helpers can cancel it.
        if (qualificationMode && tracker != null) {
            GameCommand pendingOverlay = tracker.finishPendingEnhancedOverlay(projection, active, screen);
            if (pendingOverlay != null) {
                return pendingOverlay;
            }
        }

        // Complete any open manufacturing, course quote, colonisation, or carrier deployment overlays cleanly first.
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return finishManufacturingEditor(active, editor, editorCreditReserve);
        }
        if (active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
            GameCommand quoteCmd = handleCourseQuote(active, screen, quote, phelReserve);
            if (quoteCmd != null) {
                return quoteCmd;
            }
        }
        if (active.economy().colonisationEditor().open()) {
            return handleOpenColonisation(active, active.economy().colonisationEditor());
        }

        if (!(active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active)
                && countHomeSpaceDefenceHunters(active) < urgentHunters
                && DefenceSupport.findFleet(active, VANGUARD)
                        .map(f -> HOME.equals(f.targetBodyId()) && f.status() == FleetStatus.DOCKED)
                        .orElse(true)) {
            GameCommand homeDefenceFirst = DefenceSupport.prepareHomeDefenceAndFreight(
                    active, screen, placementCell, 9, desiredHunters, true, false, 0L, 8, qualificationMode);
            if (homeDefenceFirst != null) {
                return homeDefenceFirst;
            }
        }

        if (active.economy().starMap().systemKnowledge().getOrDefault(MIRACH, SystemKnowledge.HIDDEN)
                == SystemKnowledge.HIDDEN) {
            GameCommand spyCmd = unlockMirachViaSpy(active, screen);
            if (spyCmd != null) {
                return spyCmd;
            }
        }
        // Close any leftover Space Local dialogue once Mirach is revealed before running normal operations.
        if (screen == NavigationScreen.SPACE_LOCAL
                && active.economy().starMap().systemKnowledge().getOrDefault(MIRACH, SystemKnowledge.HIDDEN)
                        != SystemKnowledge.HIDDEN) {
            if (active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer) {
                return offer.replied() ? new GameCommand.AcknowledgeLocalReply() : new GameCommand.CloseLocalDialogue();
            }
            return new GameCommand.ReturnToCommandRoom();
        }
        if ((goal == PaidIntelligenceLandmark.MIRACH_AND_BATTLE_TANK_READY || qualificationMode)
                && !DefenceSupport.done(active, BATTLE_TANK)) {
            GameCommand phelonianCmd = contactPheloniansForBattleTank(active, screen);
            if (phelonianCmd != null) {
                return phelonianCmd;
            }
        }

        // Overlap advisors, spaceport, Penelope Texon mining, intel/war research, Carrier recon, and invasion prep
        // once Mirach is unlocked while enforcing phelReserve across lower-priority spenders.
        if (active.economy().starMap().systemKnowledge().getOrDefault(MIRACH, SystemKnowledge.HIDDEN)
                != SystemKnowledge.HIDDEN) {
            GameCommand homeSpaceportCmd = ensureHomeSpaceport(active, screen);
            if (homeSpaceportCmd != null) {
                return homeSpaceportCmd;
            }
            GameCommand intelTechCmd = advanceIntelAndWarResearch(active, screen);
            if (intelTechCmd != null) {
                return intelTechCmd;
            }
            GameCommand staffCmd = maintainSeniorAdvisors(projection, active, screen, placementCell, true, phelReserve);
            if (staffCmd != null) {
                return staffCmd;
            }
            if (qualificationMode && tracker != null && active.resources().credits() >= 90_000L) {
                boolean phelKnownOrTankDone = DefenceSupport.done(active, BATTLE_TANK)
                        || active.economy().diplomacy().contactedFactions().stream()
                                .anyMatch(f -> "phelonian".equals(f.factionId()));
                if (phelKnownOrTankDone) {
                    GameCommand stationCmd = tracker.maybeExpandApolloMinerStation(projection, active, screen, 15_000L);
                    if (stationCmd != null) {
                        return stationCmd;
                    }
                    GameCommand routeCmd = tracker.maybeStartApolloTradeRoute(projection, active, screen);
                    if (routeCmd != null) {
                        return routeCmd;
                    }
                }
            }
            GameCommand penelopeColonyCmd = maintainSingleRemoteColony(active, screen, PENELOPE);
            if (penelopeColonyCmd != null) {
                return penelopeColonyCmd;
            }
            GameCommand carrierCmd = manageCarrierRecon(active, screen, phelReserve);
            if (carrierCmd != null) {
                return carrierCmd;
            }
            if (qualificationMode) {
                GameCommand kallCmd = contactKallForStarfighters(active, screen);
                if (kallCmd != null) {
                    return kallCmd;
                }
            }
            GameCommand envoyCmd = managePenelopeAndExplorer1(active, screen);
            if (envoyCmd != null) {
                return envoyCmd;
            }
            GameCommand homeExpandCmd = expandHomePopulationIfNeeded(active, screen, totalReserve);
            if (homeExpandCmd != null) {
                return homeExpandCmd;
            }
            GameCommand homeDerricksCmd = expandHomeDetoxinDerricks(active, screen, totalReserve);
            if (homeDerricksCmd != null) {
                return homeDerricksCmd;
            }
            GameCommand invasionCmd = prepareAndDeployInvasionFleet(
                    active, screen, goal == PaidIntelligenceLandmark.OFFENSIVE_ASSAULT_READY, preInvasionReserve);
            if (invasionCmd != null) {
                return invasionCmd;
            }
        } else {
            GameCommand staffCmd =
                    maintainSeniorAdvisors(projection, active, screen, placementCell, false, phelReserve);
            if (staffCmd != null) {
                return staffCmd;
            }
            if (qualificationMode) {
                GameCommand kallCmd = contactKallForStarfighters(active, screen);
                if (kallCmd != null) {
                    return kallCmd;
                }
            }
            GameCommand envoyCmd = managePenelopeAndExplorer1(active, screen);
            if (envoyCmd != null) {
                return envoyCmd;
            }
        }

        long reserve = nextCreditReserve(active, urgentHunters);
        int targetHunters = desiredHunters;
        if (countHomeSpaceDefenceHunters(active) >= urgentHunters
                && (needsPriorityInvasionHardware(active)
                        || goal == PaidIntelligenceLandmark.OFFENSIVE_ASSAULT_READY)) {
            targetHunters = 0;
        }
        GameCommand prepCmd = DefenceSupport.prepareHomeDefenceAndFreight(
                active, screen, placementCell, 9, targetHunters, true, false, reserve, 8, qualificationMode);
        if (prepCmd != null) {
            return prepCmd;
        }
        return DefenceSupport.waitForHour(active, screen);
    }

    private GameCommand unlockMirachViaSpy(CampaignView.Active active, NavigationScreen screen) {
        if (active.resources().credits() < 30_000L
                && !(active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active)) {
            return null;
        }
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.SPACE_LOCAL) {
            return new GameCommand.OpenSpaceLocal();
        }
        if (active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer) {
            if (offer.replied()) {
                return new GameCommand.AcknowledgeLocalReply();
            }
            LocalActor actor = offer.actor();
            List<Integer> qs = offer.questions();
            if (actor == LocalActor.BARTENDER) {
                if (qs.contains(11)) {
                    return new GameCommand.ChooseLocalQuestion(11);
                }
                if (qs.contains(12)) {
                    return new GameCommand.ChooseLocalQuestion(12);
                }
                if (qs.contains(13)) {
                    return new GameCommand.ChooseLocalQuestion(13);
                }
                if (qs.contains(7)) {
                    return new GameCommand.ChooseLocalQuestion(7);
                }
                if (qs.contains(8)) {
                    bartenderIntroducedSpy = true;
                    return new GameCommand.ChooseLocalQuestion(8);
                }
                if (qs.contains(10)) {
                    bartenderIntroducedSpy = true;
                    return new GameCommand.ChooseLocalQuestion(10);
                }
                bartenderIntroducedSpy = true;
                return new GameCommand.CloseLocalDialogue();
            }
            if (actor == LocalActor.SPY) {
                if (qs.contains(2)) {
                    return new GameCommand.ChooseLocalQuestion(2);
                }
                if (qs.contains(5)) {
                    return active.resources().credits() >= 30_000L
                            ? new GameCommand.ChooseLocalQuestion(5)
                            : new GameCommand.CloseLocalDialogue();
                }
                if (qs.contains(8)) {
                    return new GameCommand.ChooseLocalQuestion(8);
                }
                bartenderIntroducedSpy = false;
                return new GameCommand.CloseLocalDialogue();
            }
            return new GameCommand.CloseLocalDialogue();
        }
        return new GameCommand.OpenLocalActor(bartenderIntroducedSpy ? LocalActor.SPY : LocalActor.BARTENDER);
    }

    /**
     * Contacts the Kall at {@code phoenix.p3} with {@code Jade Envoy} (a {@code TRADE} ship, since {@code CARRIER}
     * fleets cannot trigger {@code FirstContactNotification} per {@code HourSequence}) whenever Starfighter knowledge
     * is still {@code UNKNOWN}, after Phelonian contact is satisfied or not yet ready.
     */
    private static GameCommand contactKallForStarfighters(CampaignView.Active active, NavigationScreen screen) {
        if (DefenceSupport.knowledge(active, DefenceSupport.STARFIGHTER) != ResearchKnowledge.UNKNOWN) {
            return null;
        }
        boolean kallContacted =
                active.economy().diplomacy().contactedFactions().stream().anyMatch(f -> "kall".equals(f.factionId()));
        if (kallContacted) {
            return null;
        }
        boolean phelonianContacted = active.economy().diplomacy().contactedFactions().stream()
                .anyMatch(f -> "phelonian".equals(f.factionId()));
        // Prioritise Phelonian contact first when phoenix.p5 is already known so Kall timers never cut it off.
        if (!phelonianContacted && knownBody(active, PHOENIX_5).isPresent()) {
            return null;
        }
        PlayerFleetView envoy = DefenceSupport.findFleet(active, ENVOY).orElse(null);
        if (envoy != null
                && DefenceSupport.fleetUnitCount(envoy, 0, 3) > 0
                && !DefenceSupport.isInTransit(envoy)
                && knownBody(active, PHOENIX_3).isPresent()) {
            if (!PHOENIX_3.equals(envoy.targetBodyId())) {
                return travelInterstellarToBody(active, screen, envoy, PHOENIX, PHOENIX_3);
            }
            return null;
        }
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        if (pathfinder != null
                && !DefenceSupport.isInTransit(pathfinder)
                && knownBody(active, PHOENIX_3).isEmpty()
                && !PHOENIX_3.equals(pathfinder.targetBodyId())) {
            return travelInterstellarToBody(active, screen, pathfinder, PHOENIX, PHOENIX_3);
        }
        return null;
    }

    private GameCommand contactPheloniansForBattleTank(CampaignView.Active active, NavigationScreen screen) {
        boolean phelonianKnown = active.economy().diplomacy().contactedFactions().stream()
                .anyMatch(f -> "phelonian".equals(f.factionId()));
        if (!phelonianKnown) {
            PlayerFleetView pathfinder =
                    DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
            if (knownBody(active, PHOENIX_5).isPresent()) {
                PlayerFleetView envoy = DefenceSupport.findFleet(active, ENVOY).orElse(null);
                boolean hasGalleon = envoy != null && DefenceSupport.fleetUnitCount(envoy, 0, 3) > 0;
                if (hasGalleon && !DefenceSupport.isInTransit(envoy)) {
                    if (!PHOENIX_5.equals(envoy.targetBodyId())) {
                        return travelInterstellarToBody(active, screen, envoy, PHOENIX, PHOENIX_5);
                    }
                    return null;
                }
                return null;
            }
            if (knownBody(active, PHOENIX_2).isEmpty()) {
                if (pathfinder != null
                        && !DefenceSupport.isInTransit(pathfinder)
                        && !PHOENIX.equals(pathfinder.targetSystemId())) {
                    return travelInterstellarToBody(active, screen, pathfinder, PHOENIX, PHOENIX_2);
                }
                return null;
            }
            if (!DefenceSupport.body(active, PENELOPE)
                    .map(b -> b.ownedByPlayer() || b.foundingPending())
                    .orElse(false)) {
                return null;
            }
            return maintainPhoenixObservatoryOutpost(active, screen);
        }
        if (DefenceSupport.knowledge(active, BATTLE_TANK) == ResearchKnowledge.AVAILABLE) {
            var skills = active.economy().personnel().developerSkills();
            if (skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0) >= 3
                    && skills.getOrDefault(ResearchDiscipline.PHYSICS, 0) >= 5
                    && skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0) >= 5
                    && active.economy().research().activeInventionId().isEmpty()) {
                return DefenceSupport.startResearch(active, screen, BATTLE_TANK);
            }
        }
        return null;
    }

    private GameCommand maintainPhoenixObservatoryOutpost(CampaignView.Active active, NavigationScreen screen) {
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, CONTROL_CENTRE))
                && active.economy().research().activeInventionId().isEmpty()) {
            return DefenceSupport.startResearch(active, screen, CONTROL_CENTRE);
        }
        KnownBodyView known = knownBody(active, PHOENIX_2).orElse(null);
        BodyEconomyView body = DefenceSupport.body(active, PHOENIX_2).orElse(null);
        if (known == null || body == null) {
            return null;
        }
        SatelliteState sats = active.economy().recon().bodySatellites().getOrDefault(PHOENIX_2, SatelliteState.NONE);
        if (!body.ownedByPlayer()
                && !body.founded()
                && !body.foundingPending()
                && body.deployedDroids() == 0
                && known.infoLevel() < 30
                && sats instanceof SatelliteState.None) {
            return deployNormalSatellite(active, screen, PHOENIX, PHOENIX_2, PHOENIX_2);
        }
        if (!body.ownedByPlayer() && !body.foundingPending()) {
            if (known.infoLevel() >= 30
                    && DefenceSupport.done(active, CONTROL_CENTRE)
                    && builderGrade(active) >= 2
                    && active.resources().credits() >= BASE_COLONY_COST) {
                GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
                return cleared != null ? cleared : new GameCommand.OpenColonisation(PHOENIX_2);
            }
            return null;
        }
        if (!body.founded()) {
            return null;
        }
        boolean hasUnplaced = active.economy().facilities().stream()
                .anyMatch(f -> PHOENIX_2.equals(f.bodyId()) && (f.column() < 0 || f.row() < 0));
        if (hasUnplaced) {
            return openColonySurface(active, screen, PHOENIX_2);
        }
        if (body.taxRate() != 0) {
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.SetColonyTax(PHOENIX_2, 0);
        }
        boolean inBuild = active.economy().facilities().stream()
                .anyMatch(f -> PHOENIX_2.equals(f.bodyId()) && f.remainingWork() > 0);
        if (inBuild) {
            return null;
        }
        long credits = active.resources().credits();
        if (DefenceSupport.countFacilities(active, PHOENIX_2, HOUSING, false) == 0 && credits >= 5_000L) {
            return placeColonyFacility(active, screen, PHOENIX_2, HOUSING, placementCell);
        }
        if (DefenceSupport.countFacilities(active, PHOENIX_2, FARM, false) == 0 && credits >= 6_000L) {
            return placeColonyFacility(active, screen, PHOENIX_2, FARM, placementCell);
        }
        int powerPlants = DefenceSupport.countFacilities(active, PHOENIX_2, NUCLEAR, false);
        int observatories = DefenceSupport.countFacilities(active, PHOENIX_2, OBSERVATORY, false);
        boolean anyUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> PHOENIX_2.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
        if ((powerPlants == 0 || (anyUnpowered && powerPlants < 2) || (observatories >= 2 && powerPlants < 2))
                && credits >= 35_000L) {
            return placeColonyFacility(active, screen, PHOENIX_2, NUCLEAR, placementCell);
        }
        if (observatories < 3 && credits >= 42_000L) {
            return placeColonyFacility(active, screen, PHOENIX_2, OBSERVATORY, placementCell);
        }
        return null;
    }

    private GameCommand deployNormalSatellite(
            CampaignView.Active active,
            NavigationScreen screen,
            String systemId,
            String parentOrBodyId,
            String bodyId) {
        if (!active.economy().recon().satelliteTheftDone()) {
            if (DefenceSupport.stock(active, SATELLITE) > 0) {
                return deployViaStarMap(active, screen, systemId, bodyId, new GameCommand.DeployStockSatellite(bodyId));
            }
            if (hasResources(active, 780L, 37, 31, 12, 5, 0, 0)) {
                return manufactureItem(active, screen, SATELLITE, 1, 780L);
            }
            return null;
        }
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        if (pathfinder == null || DefenceSupport.isInTransit(pathfinder)) {
            return null;
        }
        int carriedSat = DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 0);
        if (carriedSat == 0) {
            if (DefenceSupport.stock(active, SATELLITE) == 0) {
                if (hasResources(active, 780L, 37, 31, 12, 5, 0, 0)) {
                    return manufactureItem(active, screen, SATELLITE, 1, 780L);
                }
                return null;
            }
            if (!HOME.equals(pathfinder.targetBodyId())) {
                return travelInterstellarToBody(active, screen, pathfinder, AMNESTY, HOME);
            }
            if (pathfinder.status() != FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, pathfinder.id());
            }
            GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, pathfinder.id());
            return nav != null
                    ? nav
                    : new GameCommand.AdjustGroupAttachment(
                            pathfinder.id(), FleetEquipmentCategory.SATELLITE_CARRIER, 0, 0, 1);
        }
        if (!systemId.equals(pathfinder.targetSystemId())
                || (!parentOrBodyId.equals(pathfinder.targetBodyId()) && !bodyId.equals(pathfinder.targetBodyId()))) {
            return travelInterstellarToBody(active, screen, pathfinder, systemId, parentOrBodyId);
        }
        return deployViaStarMap(active, screen, systemId, bodyId, new GameCommand.DeployCarriedSatellite(bodyId));
    }

    private GameCommand maintainSeniorAdvisors(
            SessionProjection projection,
            CampaignView.Active active,
            NavigationScreen screen,
            int placementCell,
            boolean allowCourseTraining,
            long creditReserve) {
        var appointments = active.economy().personnel().appointments();
        long credits = active.resources().credits();
        String pilot = appointments.get(StaffRole.PILOT);
        if (!PILOT_TWO.equals(pilot) && !"julie-anne-roxford".equals(pilot) && credits >= PILOT_TWO_COST) {
            return hireCandidate(active, screen, PILOT_TWO);
        }
        String builder = appointments.get(StaffRole.BUILDER);
        if (!BUILDER_TWO.equals(builder) && !"william-forbs".equals(builder) && credits >= BUILDER_TWO_COST) {
            return hireCandidate(active, screen, BUILDER_TWO);
        }
        if (!allowCourseTraining) {
            return null;
        }
        String dev = appointments.get(StaffRole.DEVELOPER);
        if (dev == null && credits >= DEVELOPER_TWO_COST) {
            return hireCandidate(active, screen, DEVELOPER_TWO);
        }
        int desiredCourse = dev != null ? desiredDeveloperCourse(active) : 0;
        if (desiredCourse > 0 && !hasFinishedPoweredFacility(active, HOME, UNIVERSITY)) {
            if (!hasFacility(active, HOME, UNIVERSITY)) {
                if (credits >= 53_000L + creditReserve) {
                    return placeColonyFacility(active, screen, HOME, UNIVERSITY, placementCell);
                }
                return null;
            }
            boolean homeAnyUnpowered = active.economy().facilities().stream()
                    .anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
            boolean homeInBuildNuclear = DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, NUCLEAR, true);
            if (homeAnyUnpowered && !homeInBuildNuclear && credits >= 35_000L) {
                return placeColonyFacility(active, screen, HOME, NUCLEAR, placementCell);
            }
            return null;
        }
        boolean courseOccupied =
                DefenceSupport.isDeveloperOnCourse(active.economy().personnel());
        boolean quoteActive = active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted;
        if (dev != null
                && desiredCourse > 0
                && active.economy().research().activeInventionId().isEmpty()
                && !courseOccupied
                && !quoteActive
                && (!qualificationMode
                        || EnhancedExerciseTracker.canRequestCourseQuote(
                                projection, active, StaffRole.DEVELOPER, desiredCourse))
                && credits >= 80_000L + creditReserve) {
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            if (cleared != null) {
                return cleared;
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, desiredCourse)
                    : new GameCommand.OpenPersonnel();
        }
        return null;
    }

    boolean recordCommandOutcome(GameCommand command, CommandOutcome outcome, SessionProjection projection) {
        boolean trackerRetry = tracker != null && tracker.recordCommandOutcome(command, outcome, projection);
        if (command instanceof GameCommand.PlaceFacility) {
            if (outcome.status() == CommandStatus.APPLIED) {
                placementCell = 0;
            } else if (!trackerRetry
                    && ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail())
                    && placementCell + 1 < PLACEMENT_SLOTS) {
                placementCell++;
                return true;
            }
        }
        if (command instanceof GameCommand.ChooseLocalQuestion(int q)
                && outcome.status() == CommandStatus.APPLIED
                && (q == 8 || q == 10)
                && activeBeforeLocalActor(projection)) {
            bartenderIntroducedSpy = true;
        }
        return trackerRetry;
    }

    GameCommand maintainHomeAndColonyInfrastructure(
            SessionProjection projection,
            CampaignView.Active active,
            NavigationScreen screen,
            long creditReserve,
            int targetHomeHunters) {
        return maintainInfrastructure(projection, active, screen, creditReserve, targetHomeHunters, true);
    }

    GameCommand maintainHomeAndColonyInfrastructure(
            CampaignView.Active active, NavigationScreen screen, long creditReserve, int targetHomeHunters) {
        return maintainInfrastructure(null, active, screen, creditReserve, targetHomeHunters, true);
    }

    GameCommand maintainColonyInfrastructureWithoutCarrier(
            SessionProjection projection,
            CampaignView.Active active,
            NavigationScreen screen,
            long creditReserve,
            int targetHomeHunters) {
        return maintainInfrastructure(projection, active, screen, creditReserve, targetHomeHunters, false);
    }

    GameCommand maintainColonyInfrastructureWithoutCarrier(
            CampaignView.Active active, NavigationScreen screen, long creditReserve, int targetHomeHunters) {
        return maintainInfrastructure(null, active, screen, creditReserve, targetHomeHunters, false);
    }

    private GameCommand maintainInfrastructure(
            SessionProjection projection,
            CampaignView.Active active,
            NavigationScreen screen,
            long creditReserve,
            int targetHomeHunters,
            boolean manageCarrier) {
        GameCommand homeSpaceportCmd = ensureHomeSpaceport(active, screen);
        if (homeSpaceportCmd != null) {
            return homeSpaceportCmd;
        }
        GameCommand intelTechCmd = advanceIntelAndWarResearch(active, screen);
        if (intelTechCmd != null) {
            return intelTechCmd;
        }
        GameCommand staffCmd =
                maintainSeniorAdvisors(projection, active, screen, placementCell, projection != null, creditReserve);
        if (staffCmd != null) {
            return staffCmd;
        }
        GameCommand penelopeColonyCmd = maintainSingleRemoteColony(active, screen, PENELOPE);
        if (penelopeColonyCmd != null) {
            return penelopeColonyCmd;
        }
        if (manageCarrier) {
            GameCommand carrierCmd = manageCarrierRecon(active, screen, creditReserve);
            if (carrierCmd != null) {
                return carrierCmd;
            }
            if (qualificationMode) {
                GameCommand kallCmd = contactKallForStarfighters(active, screen);
                if (kallCmd != null) {
                    return kallCmd;
                }
            }
            GameCommand envoyCmd = managePenelopeAndExplorer1(active, screen);
            if (envoyCmd != null) {
                return envoyCmd;
            }
        }
        GameCommand homeExpandCmd = expandHomePopulationIfNeeded(active, screen, creditReserve);
        if (homeExpandCmd != null) {
            return homeExpandCmd;
        }
        GameCommand homeDerricksCmd = expandHomeDetoxinDerricks(active, screen, creditReserve);
        if (homeDerricksCmd != null) {
            return homeDerricksCmd;
        }
        int neededHunters = countHomeSpaceDefenceHunters(active) < targetHomeHunters ? targetHomeHunters : 0;
        return DefenceSupport.prepareHomeDefenceAndFreight(
                active, screen, placementCell, 9, neededHunters, true, false, creditReserve, 8, qualificationMode);
    }

    static int desiredDeveloperCourse(CampaignView.Active active) {
        var skills = active.economy().personnel().developerSkills();
        int maths = skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
        int phys = skills.getOrDefault(ResearchDiscipline.PHYSICS, 0);
        int elec = skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
        int ai = skills.getOrDefault(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 0);
        if (ai < 4) {
            return 4;
        }
        if (elec < 6) {
            return 3;
        }
        if (phys < 6) {
            return 2;
        }
        if (maths < 7) {
            return 1;
        }
        if (elec < 7) {
            return 3;
        }
        if (ai < 6) {
            return 4;
        }
        return 0;
    }

    static GameCommand handleCourseQuote(
            CampaignView.Active active,
            NavigationScreen screen,
            ActiveCourseQuoteView.Quoted quote,
            long creditReserve) {
        int desiredCourse = desiredDeveloperCourse(active);
        if (desiredCourse == 0 || quote.role() != StaffRole.DEVELOPER || quote.developerCourse() != desiredCourse) {
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.CancelCourseQuote()
                    : new GameCommand.OpenPersonnel();
        }
        if (active.resources().credits() < quote.price() + creditReserve) {
            if (creditReserve > 0) {
                return screen == NavigationScreen.PERSONNEL
                        ? new GameCommand.CancelCourseQuote()
                        : new GameCommand.OpenPersonnel();
            }
            return null;
        }
        return screen == NavigationScreen.PERSONNEL
                ? new GameCommand.ConfirmCourseQuote()
                : new GameCommand.OpenPersonnel();
    }

    private static GameCommand advanceIntelAndWarResearch(CampaignView.Active active, NavigationScreen screen) {
        if (!active.economy().research().activeInventionId().isEmpty()
                || DefenceSupport.isDeveloperOnCourse(active.economy().personnel())) {
            return null;
        }
        var skills = active.economy().personnel().developerSkills();
        int maths = skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
        int phys = skills.getOrDefault(ResearchDiscipline.PHYSICS, 0);
        int elec = skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
        int ai = skills.getOrDefault(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 0);

        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, CONTROL_CENTRE))) {
            return DefenceSupport.startResearch(active, screen, CONTROL_CENTRE);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, BATTLE_TANK))
                && maths >= 3
                && phys >= 5
                && elec >= 5) {
            return DefenceSupport.startResearch(active, screen, BATTLE_TANK);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, SPY_SATELLITE))
                && maths >= 2
                && phys >= 4
                && elec >= 5
                && ai >= 4) {
            return DefenceSupport.startResearch(active, screen, SPY_SATELLITE);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, DefenceSupport.STARFIGHTER))
                && maths >= 2
                && phys >= 4
                && elec >= 4) {
            return DefenceSupport.startResearch(active, screen, DefenceSupport.STARFIGHTER);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, SPY_SHIP))
                && maths >= 6
                && phys >= 6
                && elec >= 7
                && ai >= 6) {
            return DefenceSupport.startResearch(active, screen, SPY_SHIP);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, SPACE_STATION))
                && maths >= 7
                && phys >= 5
                && elec >= 7) {
            return DefenceSupport.startResearch(active, screen, SPACE_STATION);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, DESTROYER))
                && maths >= 6
                && phys >= 6
                && elec >= 5) {
            return DefenceSupport.startResearch(active, screen, DESTROYER);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, MISSILE))
                && maths >= 3
                && phys >= 3
                && elec >= 3
                && ai >= 3) {
            return DefenceSupport.startResearch(active, screen, MISSILE);
        }
        return null;
    }

    private GameCommand manageCarrierRecon(CampaignView.Active active, NavigationScreen screen, long creditReserve) {
        boolean phelonianKnown = active.economy().diplomacy().contactedFactions().stream()
                .anyMatch(f -> "phelonian".equals(f.factionId()));
        if (needsNormalSurveySat(active, PENELOPE)
                || needsNormalSurveySat(active, PHOENIX_2)
                || (!phelonianKnown && knownBody(active, PHOENIX_2).isEmpty())) {
            return null;
        }
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        if (pathfinder == null) {
            return null;
        }
        int mirach3Info = knownBodyInfo(active, MIRACH_3);
        SatelliteState mirach3Sat =
                active.economy().recon().bodySatellites().getOrDefault(MIRACH_3, SatelliteState.NONE);
        int mirach3SpyShips = DefenceSupport.body(active, MIRACH_3)
                .map(BodyEconomyView::spyShips)
                .orElse(0);
        int carriedSpySat = DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 1);
        int carriedSpyShip = DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 2);

        boolean mirach3Owned = DefenceSupport.body(active, MIRACH_3)
                .map(BodyEconomyView::ownedByPlayer)
                .orElse(false);
        if (mirach3Owned) {
            return null;
        }
        boolean needSpySatDeploy = !(mirach3Sat instanceof SatelliteState.Spy) && mirach3Info < 40;
        boolean needSpyShipDeploy = mirach3SpyShips == 0;
        if (!needSpySatDeploy && !needSpyShipDeploy) {
            return null;
        }

        // Manufacture spy-satellite / spy-ship at Home once researched.
        if (needSpySatDeploy
                && carriedSpySat == 0
                && DefenceSupport.stock(active, SPY_SATELLITE) == 0
                && DefenceSupport.done(active, SPY_SATELLITE)
                && hasResources(active, 3_546L + creditReserve, 53, 255, 80, 335, 890, 900)) {
            GameCommand mfg = manufactureItem(active, screen, SPY_SATELLITE, 1, 3_546L + creditReserve);
            if (mfg != null) {
                return mfg;
            }
        }
        if (needSpyShipDeploy
                && carriedSpyShip == 0
                && DefenceSupport.stock(active, SPY_SHIP) == 0
                && DefenceSupport.done(active, SPY_SHIP)
                && hasResources(active, 5_600L + creditReserve, 1_800, 3_600, 870, 800, 550, 75)) {
            GameCommand mfg = manufactureItem(active, screen, SPY_SHIP, 1, 5_600L + creditReserve);
            if (mfg != null) {
                return mfg;
            }
        }

        int carriers = DefenceSupport.fleetUnitCount(pathfinder, 0, 0);
        int totalCarriedPayloads = DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 0)
                + carriedSpySat
                + carriedSpyShip
                + DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 3);
        boolean hasPayloadRoom = !qualificationMode || totalCarriedPayloads < carriers;
        boolean shouldLoadSpySat = hasPayloadRoom
                && needSpySatDeploy
                && carriedSpySat == 0
                && DefenceSupport.stock(active, SPY_SATELLITE) > 0;
        boolean shouldLoadSpyShip = hasPayloadRoom
                && needSpyShipDeploy
                && carriedSpyShip == 0
                && DefenceSupport.stock(active, SPY_SHIP) > 0
                && (!needSpySatDeploy || carriedSpySat > 0 || !HOME.equals(pathfinder.targetBodyId()));

        if (DefenceSupport.isInTransit(pathfinder)) {
            return null;
        }

        if (shouldLoadSpySat || shouldLoadSpyShip) {
            if (!HOME.equals(pathfinder.targetBodyId())) {
                return travelInterstellarToBody(active, screen, pathfinder, AMNESTY, HOME);
            }
            if (pathfinder.status() != FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, pathfinder.id());
            }
            GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, pathfinder.id());
            if (nav != null) {
                return nav;
            }
            if (shouldLoadSpySat) {
                return new GameCommand.AdjustGroupAttachment(
                        pathfinder.id(), FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1, 1);
            }
            return new GameCommand.AdjustGroupAttachment(
                    pathfinder.id(), FleetEquipmentCategory.SATELLITE_CARRIER, 0, 2, 1);
        }

        // Launch & head to Mirach to unlock Explorer 1 early or deploy carried Spy Sat / Spy Ship.
        if (knownBody(active, EXPLORER_1).isEmpty() && !MIRACH_2.equals(pathfinder.targetBodyId())) {
            return travelInterstellarToBody(active, screen, pathfinder, MIRACH, MIRACH_2);
        }
        if ((needSpySatDeploy && carriedSpySat > 0) || (needSpyShipDeploy && carriedSpyShip > 0)) {
            if (!MIRACH_3.equals(pathfinder.targetBodyId())) {
                return travelInterstellarToBody(active, screen, pathfinder, MIRACH, MIRACH_3);
            }
            if (needSpySatDeploy && carriedSpySat > 0) {
                return deployViaStarMap(active, screen, MIRACH, MIRACH_3, new GameCommand.DeploySpySatellite(MIRACH_3));
            }
            if (needSpyShipDeploy && carriedSpyShip > 0 && mirach3Info >= 30) {
                return deployViaStarMap(active, screen, MIRACH, MIRACH_3, new GameCommand.DeploySpyShip(MIRACH_3));
            }
        }
        return null;
    }

    private static GameCommand managePenelopeAndExplorer1(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView envoy = DefenceSupport.findFleet(active, ENVOY).orElse(null);
        if (envoy == null || DefenceSupport.isInTransit(envoy)) {
            return null;
        }
        boolean hasGalleon = DefenceSupport.fleetUnitCount(envoy, 0, 3) > 0;
        boolean needExplorer1 = DefenceSupport.knowledge(active, DESTROYER) == ResearchKnowledge.UNKNOWN
                || DefenceSupport.knowledge(active, MISSILE) == ResearchKnowledge.UNKNOWN;

        // 1. Ensure Penelope (amnesty.p4.m4, Texon 70 / Raenium 90) is known so satellites & colony can supply Texon.
        if (knownBody(active, PENELOPE).isEmpty()) {
            return travelInterstellarToBody(active, screen, envoy, AMNESTY, PENELOPE_PARENT);
        }

        // 2. Build & equip Galleon onto Envoy as soon as Home has 1,936 Texon & prerequisites.
        if (!hasGalleon && DefenceSupport.done(active, GALLEON)) {
            if (DefenceSupport.stock(active, GALLEON) > 0) {
                if (!HOME.equals(envoy.targetBodyId())) {
                    return travelInterstellarToBody(active, screen, envoy, AMNESTY, HOME);
                }
                if (envoy.status() != FleetStatus.DOCKED) {
                    return toggleLaunchOrDock(active, screen, envoy.id());
                }
                GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, envoy.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupUnit(envoy.id(), FleetEquipmentCategory.TRADE_SHIPS, 3, 1);
            }
            if (hasResources(active, 47_000L, 8_750, 12_670, 3_226, 11_000, 1_778, 1_936)) {
                return manufactureItem(active, screen, GALLEON, 1, 47_000L);
            }
        }

        // 3. Once Envoy has Galleon & Pilot grade >= 2, fly Explorer 1 docking for missile/destroyer.
        if (hasGalleon
                && needExplorer1
                && pilotGrade(active) >= 2
                && knownBody(active, EXPLORER_1).isPresent()) {
            if (!EXPLORER_1.equals(envoy.targetBodyId())) {
                return travelInterstellarToBody(active, screen, envoy, MIRACH, EXPLORER_1);
            }
            if (envoy.status() == FleetStatus.ORBITING) {
                return toggleLaunchOrDock(active, screen, envoy.id());
            }
            return null;
        }

        if (hasGalleon
                && knownBody(active, PHOENIX_5).isPresent()
                && active.economy().diplomacy().contactedFactions().stream()
                        .noneMatch(f -> "phelonian".equals(f.factionId()))) {
            return null;
        }

        // 4. Shuttle Penelope Texon/Raenium & MinerDroids continuously back to Home.
        return manageColonyShuttle(active, screen, envoy, PENELOPE, true, true);
    }

    private static GameCommand manageColonyShuttle(
            CampaignView.Active active,
            NavigationScreen screen,
            PlayerFleetView fleet,
            String colonyId,
            boolean loadTexonFirst,
            boolean loadRaeniumFirst) {
        BodyEconomyView colony = DefenceSupport.body(active, colonyId).orElse(null);
        if (colony == null || !colony.founded()) {
            return null;
        }
        int droidCargo = fleet.cargoItems().size() > 12 ? fleet.cargoItems().get(12) : 0;
        int colonyMines = DefenceSupport.countFacilities(active, colonyId, MINE, true);
        int colonyLocalDroids = bodyDroidStock(active, colonyId);
        boolean needDroid = colony.deployedDroids() < Math.min(TARGET_COLONY_MINES, colonyMines);
        boolean spaceportReady = DefenceSupport.countFacilities(active, HOME, SPACEPORT, true) >= 1
                && DefenceSupport.countFacilities(active, colonyId, SPACEPORT, true) >= 1
                && active.localForces().stream().anyMatch(lf -> colonyId.equals(lf.bodyId()))
                && DefenceSupport.done(active, MINER_DROID);
        CampaignResources homeOres =
                DefenceSupport.body(active, HOME).orElseThrow().ores();

        if (HOME.equals(fleet.targetBodyId())) {
            if (DefenceSupport.totalOreTonnes(fleet.cargoOres()) > 0) {
                Optional<String> unload = DefenceSupport.unloadableHomeOre(fleet.cargoOres(), homeOres);
                if (unload.isPresent()) {
                    return DefenceSupport.transferHaulerOre(active, screen, fleet, unload.get(), true);
                }
            }
            if (needDroid && colonyLocalDroids == 0 && droidCargo == 0 && spaceportReady) {
                if (DefenceSupport.stock(active, MINER_DROID) > 0) {
                    return DefenceSupport.transferHaulerItem(active, screen, fleet, false);
                }
                if (DefenceSupport.queue(active, MINER_DROID) == 0) {
                    return DefenceSupport.manufactureBatch(active, screen, MINER_DROID, 2, 3_150, 10, 10, 5, 3, 0, 0L);
                }
            }
            long freeRoom = Math.max(0L, fleet.cargoCapacityTonnes() - fleet.usedCargoSpaceTonnes());
            boolean homeNeedsColonyOre = loadTexonFirst
                    ? ((colony.ores().texon() >= 200 && homeOres.texon() < 75_000L)
                            || (colony.ores().raenium() >= 400 && homeOres.raenium() < 75_000L))
                    : ((colony.ores().energon() >= 300 && homeOres.energon() < 75_000L)
                            || (colony.ores().raenium() >= 300 && homeOres.raenium() < 75_000L));
            if (droidCargo > 0 || (needDroid && colonyLocalDroids > 0) || (freeRoom > 0 && homeNeedsColonyOre)) {
                return travelInterstellarToBody(active, screen, fleet, AMNESTY, colonyId);
            }
            if (screen == NavigationScreen.CARGO_MANIFEST
                    && fleet.id().equals(active.economy().fleets().selectedMobileFleetId())) {
                return new GameCommand.OpenFleetControl();
            }
            return null;
        }

        if (colonyId.equals(fleet.targetBodyId())) {
            if (droidCargo > 0) {
                return DefenceSupport.transferHaulerItem(active, screen, fleet, true);
            }
            if (needDroid && colonyLocalDroids > 0) {
                GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
                return cleared != null ? cleared : new GameCommand.DeployMinerDroid(colonyId);
            }
            long freeRoom = Math.max(0L, fleet.cargoCapacityTonnes() - fleet.usedCargoSpaceTonnes());
            if (freeRoom > 0) {
                long minOreChunk = Math.min(freeRoom, 100L);
                String oreToLoad =
                        selectColonyOreToLoad(colony.ores(), homeOres, loadTexonFirst, loadRaeniumFirst, minOreChunk);
                if (oreToLoad != null) {
                    return DefenceSupport.transferHaulerOre(active, screen, fleet, oreToLoad, false);
                }
            }
            if (DefenceSupport.totalOreTonnes(fleet.cargoOres()) > 0 || (needDroid && spaceportReady)) {
                return travelInterstellarToBody(active, screen, fleet, AMNESTY, HOME);
            }
        } else {
            return travelInterstellarToBody(active, screen, fleet, AMNESTY, HOME);
        }
        return null;
    }

    private static String selectColonyOreToLoad(
            CampaignResources ores,
            CampaignResources homeOres,
            boolean loadTexonFirst,
            boolean loadRaeniumFirst,
            long minChunk) {
        if (loadTexonFirst && ores.texon() >= minChunk && homeOres.texon() < 75_000L) {
            return "texon";
        }
        if (ores.energon() >= minChunk && !loadTexonFirst && homeOres.energon() < 75_000L) {
            return "energon";
        }
        if (loadRaeniumFirst && ores.raenium() >= minChunk && homeOres.raenium() < 75_000L) {
            return "raenium";
        }
        if (ores.energon() >= minChunk && homeOres.energon() < 75_000L) {
            return "energon";
        }
        if (ores.texon() >= minChunk && homeOres.texon() < 75_000L) {
            return "texon";
        }
        if (ores.raenium() >= minChunk && homeOres.raenium() < 75_000L) {
            return "raenium";
        }
        return null;
    }

    private GameCommand maintainSingleRemoteColony(CampaignView.Active active, NavigationScreen screen, String bodyId) {
        KnownBodyView known = knownBody(active, bodyId).orElse(null);
        BodyEconomyView body = DefenceSupport.body(active, bodyId).orElse(null);
        if (known == null || body == null) {
            return null;
        }
        SatelliteState sats = active.economy().recon().bodySatellites().getOrDefault(bodyId, SatelliteState.NONE);
        if (!body.ownedByPlayer()
                && !body.founded()
                && !body.foundingPending()
                && body.deployedDroids() == 0
                && known.infoLevel() < 30
                && sats instanceof SatelliteState.None) {
            return deployNormalSatellite(active, screen, AMNESTY, PENELOPE_PARENT, bodyId);
        }
        if (!body.ownedByPlayer() && !body.foundingPending()) {
            if (known.infoLevel() >= 30
                    && builderGrade(active) >= 2
                    && active.resources().credits() >= BASE_COLONY_COST) {
                GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
                return cleared != null ? cleared : new GameCommand.OpenColonisation(bodyId);
            }
            return null;
        }
        if (!body.founded()) {
            return null;
        }
        boolean hasUnplaced = active.economy().facilities().stream()
                .anyMatch(f -> bodyId.equals(f.bodyId()) && (f.column() < 0 || f.row() < 0));
        if (hasUnplaced) {
            return openColonySurface(active, screen, bodyId);
        }
        if (body.taxRate() != 3) {
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.SetColonyTax(bodyId, 3);
        }

        // Wait if something on this colony is still under construction so we don't starve credits.
        boolean inBuild = active.economy().facilities().stream()
                .anyMatch(f -> bodyId.equals(f.bodyId()) && f.remainingWork() > 0);
        if (inBuild) {
            return null;
        }
        long credits = active.resources().credits();
        int mines = DefenceSupport.countFacilities(active, bodyId, MINE, false);
        int powerPlants = DefenceSupport.countFacilities(active, bodyId, NUCLEAR, false);
        boolean anyUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> bodyId.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
        int maxPowerPlants = 5;
        int powerSlots = 2 * powerPlants;
        if ((anyUnpowered && powerPlants < maxPowerPlants)
                || (mines + 1 >= powerSlots && powerPlants < maxPowerPlants)) {
            if (credits >= 35_000L) {
                return placeColonyFacility(active, screen, bodyId, NUCLEAR, placementCell);
            }
            return null;
        }
        if (DefenceSupport.countFacilities(active, bodyId, HOUSING, false) == 0 && credits >= 5_000L) {
            return placeColonyFacility(active, screen, bodyId, HOUSING, placementCell);
        }
        if (DefenceSupport.countFacilities(active, bodyId, FARM, false) == 0 && credits >= 6_000L) {
            return placeColonyFacility(active, screen, bodyId, FARM, placementCell);
        }
        if (DefenceSupport.countFacilities(active, bodyId, BUILDER_PLANT, false) == 0 && credits >= 21_000L) {
            return placeColonyFacility(active, screen, bodyId, BUILDER_PLANT, placementCell);
        }
        if (DefenceSupport.countFacilities(active, bodyId, VEHICLE_PLANT, false) == 0 && credits >= 35_000L) {
            return placeColonyFacility(active, screen, bodyId, VEHICLE_PLANT, placementCell);
        }
        if (DefenceSupport.countFacilities(active, bodyId, SPACEPORT, false) == 0 && credits >= 50_000L) {
            return placeColonyFacility(active, screen, bodyId, SPACEPORT, placementCell);
        }
        if (mines < TARGET_COLONY_MINES && credits >= 6_000L) {
            return placeColonyFacility(active, screen, bodyId, MINE, placementCell);
        }
        return null;
    }

    private GameCommand expandHomePopulationIfNeeded(
            CampaignView.Active active, NavigationScreen screen, long creditReserve) {
        BodyEconomyView home = DefenceSupport.body(active, HOME).orElse(null);
        if (home == null || home.livingCapacity() >= 90_000) {
            return null;
        }
        long credits = active.resources().credits();
        boolean anyUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
        if (anyUnpowered
                && !DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, NUCLEAR, true)
                && DefenceSupport.countFacilities(active, HOME, NUCLEAR, false) < MAX_HOME_POWER_PLANTS) {
            return credits >= 35_000L + creditReserve
                    ? placeColonyFacility(active, screen, HOME, NUCLEAR, placementCell)
                    : null;
        }
        if (!DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, HOSPITAL, true)
                && home.hospitalCapacity() < 95_000
                && credits >= 7_000L + creditReserve) {
            return placeColonyFacility(active, screen, HOME, HOSPITAL, placementCell);
        }
        if (!DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, FARM, true)
                && home.foodCapacity() < 95_000
                && credits >= 6_000L + creditReserve) {
            return placeColonyFacility(active, screen, HOME, FARM, placementCell);
        }
        if (!DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, HOUSING, true)
                && credits >= 5_000L + creditReserve) {
            return placeColonyFacility(active, screen, HOME, HOUSING, placementCell);
        }
        return null;
    }

    GameCommand expandHomeDetoxinDerricks(CampaignView.Active active, NavigationScreen screen, long creditReserve) {
        long credits = active.resources().credits();
        boolean anyUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
        if (anyUnpowered
                && !DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, NUCLEAR, true)
                && DefenceSupport.countFacilities(active, HOME, NUCLEAR, false) < MAX_HOME_POWER_PLANTS) {
            return credits >= 35_000L + creditReserve
                    ? placeColonyFacility(active, screen, HOME, NUCLEAR, placementCell)
                    : null;
        }
        if (!DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, DefenceSupport.DERRICK, true)
                && DefenceSupport.countFacilities(active, HOME, DefenceSupport.DERRICK, false) < TARGET_HOME_DERRICKS
                && credits >= 7_000L + creditReserve) {
            return placeColonyFacility(active, screen, HOME, DefenceSupport.DERRICK, placementCell);
        }
        return null;
    }

    private GameCommand prepareAndDeployInvasionFleet(
            CampaignView.Active active, NavigationScreen screen, boolean allowJump, long creditReserve) {
        if (DefenceSupport.knowledge(active, DESTROYER) == ResearchKnowledge.UNKNOWN
                && !DefenceSupport.done(active, SPACE_STATION)
                && !DefenceSupport.done(active, BATTLE_TANK)) {
            return null;
        }
        PlayerFleetView vanguard = DefenceSupport.findFleet(active, VANGUARD).orElse(null);
        if (vanguard != null
                && !DefenceSupport.isInTransit(vanguard)
                && HOME.equals(vanguard.targetBodyId())
                && vanguard.status() == FleetStatus.DOCKED) {
            GameCommand equipCmd = equipVanguardForInvasion(active, screen, vanguard);
            if (equipCmd != null) {
                return equipCmd;
            }
        }

        // 1. Space Station first so Destroyer manufacturing at orbital station opens.
        if (DefenceSupport.done(active, SPACE_STATION)
                && DefenceSupport.stock(active, SPACE_STATION) == 0
                && DefenceSupport.queue(active, SPACE_STATION) == 0) {
            if (hasResources(active, 28_500L + creditReserve, 60_000, 48_000, 6_590, 2_585, 2_000, 3_270)) {
                return manufactureItem(active, screen, SPACE_STATION, 1, 28_500L + creditReserve);
            }
            return null;
        }

        if (vanguard == null || DefenceSupport.isInTransit(vanguard)) {
            return null;
        }

        // 4. Arm Destroyers, Starfighters, Missiles, and space Twin Lasers ahead of Battle Tanks.
        int tgtDest = targetDestroyers(active);
        int tgtSf = targetStarfighters(active);
        int destroyersHave = DefenceSupport.fleetUnitCount(vanguard, 0, 2)
                + DefenceSupport.stock(active, DESTROYER)
                + DefenceSupport.queue(active, DESTROYER);
        if (destroyersHave < tgtDest
                && DefenceSupport.done(active, DESTROYER)
                && DefenceSupport.stock(active, SPACE_STATION) >= 1
                && DefenceSupport.queue(active, DESTROYER) == 0) {
            if (hasResources(active, 38_000L + creditReserve, 7_500, 13_500, 2_056, 8_000, 2_000, 1_530)) {
                return manufactureItem(active, screen, DESTROYER, 1, 38_000L + creditReserve);
            }
            return null;
        }

        boolean holdForUniversity =
                desiredDeveloperCourse(active) > 0 && !hasFinishedPoweredFacility(active, HOME, UNIVERSITY);
        boolean reserveStationOres =
                DefenceSupport.stock(active, SPACE_STATION) == 0 && DefenceSupport.queue(active, SPACE_STATION) == 0;
        int detReserve = reserveStationOres ? 60_000 : 0;
        int eneReserve = reserveStationOres ? 48_000 : 0;

        int sfHave = DefenceSupport.fleetUnitCount(vanguard, 0, 1)
                + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);
        if (!holdForUniversity
                && sfHave < tgtSf
                && DefenceSupport.done(active, DefenceSupport.STARFIGHTER)
                && DefenceSupport.queue(active, DefenceSupport.STARFIGHTER) == 0) {
            if (hasResources(
                    active, 8_400L + creditReserve, detReserve + 1_490, eneReserve + 1_730, 506, 490, 120, 515)) {
                return manufactureItem(
                        active, screen, DefenceSupport.STARFIGHTER, tgtSf - sfHave, 8_400L + creditReserve);
            }
            if (DefenceSupport.stock(active, SPACE_STATION) >= 1) {
                return null;
            }
        }

        int targetMissiles = (4 * destroyersHave) + sfHave;
        int missilesHave = DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 2)
                + DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 2)
                + DefenceSupport.stock(active, MISSILE)
                + DefenceSupport.queue(active, MISSILE);
        if (missilesHave < targetMissiles
                && DefenceSupport.done(active, MISSILE)
                && DefenceSupport.queue(active, MISSILE) == 0) {
            if (hasResources(active, 3_000L + creditReserve, detReserve + 40, eneReserve + 50, 60, 50, 80, 300)) {
                return manufactureItem(active, screen, MISSILE, targetMissiles - missilesHave, 3_000L + creditReserve);
            }
            if (DefenceSupport.stock(active, SPACE_STATION) >= 1) {
                return null;
            }
        }

        int huntersHave = DefenceSupport.fleetUnitCount(vanguard, 0, 0)
                + DefenceSupport.stock(active, DefenceSupport.HUNTER)
                + DefenceSupport.queue(active, DefenceSupport.HUNTER);
        int spaceTwinsNeeded = (huntersHave + (2 * destroyersHave) + (4 * sfHave))
                - (DefenceSupport.fleetAttachmentCount(vanguard, 0, 0, 1)
                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 1)
                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 1)
                        + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        + DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN));
        if (!holdForUniversity
                && spaceTwinsNeeded > 0
                && DefenceSupport.done(active, DefenceSupport.TWIN_LASER_GUN)
                && DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN) == 0
                && active.resources().detoxin() >= detReserve + 85
                && active.resources().energon() >= eneReserve + 75) {
            GameCommand mfg = DefenceSupport.manufactureBatch(
                    active,
                    screen,
                    DefenceSupport.TWIN_LASER_GUN,
                    Math.min(8, spaceTwinsNeeded),
                    2_650,
                    85,
                    75,
                    35,
                    25,
                    118,
                    creditReserve);
            if (mfg != null) {
                return mfg;
            }
        }

        boolean spaceFleetArmed =
                destroyersHave >= tgtDest && sfHave >= tgtSf && missilesHave >= targetMissiles && spaceTwinsNeeded <= 0;
        int resSf = Math.min(4, Math.max(0, tgtSf - sfHave));
        int resMissiles = Math.min(8, Math.max(0, targetMissiles - missilesHave));
        int resSpaceTwins = Math.min(8, Math.max(0, spaceTwinsNeeded));
        long weaponCreditReserve = (resSf * 8_400L) + (resSpaceTwins * 2_650L) + (resMissiles * 3_000L);
        int weaponDetReserve = detReserve + (resSf * 1_490) + (resSpaceTwins * 85) + (resMissiles * 40);
        int weaponEneReserve = eneReserve + (resSf * 1_730) + (resSpaceTwins * 75) + (resMissiles * 50);
        int weaponKreReserve = (resSf * 506) + (resSpaceTwins * 35) + (resMissiles * 60);
        int weaponLepReserve = (resSf * 490) + (resSpaceTwins * 25) + (resMissiles * 50);
        int weaponRaeReserve = (resSf * 120) + (resSpaceTwins * 118) + (resMissiles * 80);
        int weaponTexReserve = (resSf * 515) + (resMissiles * 300);

        int tanksHave = DefenceSupport.fleetUnitCount(vanguard, 1, 1)
                + DefenceSupport.stock(active, BATTLE_TANK)
                + DefenceSupport.queue(active, BATTLE_TANK);
        if (!holdForUniversity
                && destroyersHave >= tgtDest
                && sfHave >= 36
                && tanksHave < TARGET_TANKS
                && DefenceSupport.done(active, BATTLE_TANK)
                && DefenceSupport.queue(active, BATTLE_TANK) == 0
                && hasResources(
                        active,
                        6_000L + creditReserve + weaponCreditReserve,
                        weaponDetReserve + 1_300,
                        weaponEneReserve + 1_215,
                        weaponKreReserve + 66,
                        weaponLepReserve + 95,
                        weaponRaeReserve + 780,
                        weaponTexReserve + 150)) {
            return manufactureItem(
                    active,
                    screen,
                    BATTLE_TANK,
                    TARGET_TANKS - tanksHave,
                    6_000L + creditReserve + weaponCreditReserve);
        }

        boolean holdForTank = spaceFleetArmed
                && tanksHave < TARGET_TANKS
                && DefenceSupport.done(active, BATTLE_TANK)
                && DefenceSupport.queue(active, BATTLE_TANK) == 0;
        long tankCreditGuard = holdForTank ? 6_000L : 0L;
        int tankRaeGuard = holdForTank ? 780 : 0;

        int needTwins = (huntersHave + (2 * destroyersHave) + (4 * sfHave) + tanksHave)
                - (DefenceSupport.fleetAttachmentCount(vanguard, 0, 0, 1)
                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 1)
                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 1)
                        + DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 1)
                        + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        + DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN));
        if (!holdForUniversity
                && needTwins > 0
                && DefenceSupport.done(active, DefenceSupport.TWIN_LASER_GUN)
                && DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN) == 0
                && active.resources().detoxin() >= detReserve + 85
                && active.resources().energon() >= eneReserve + 75
                && active.resources().raenium() >= tankRaeGuard + 118) {
            GameCommand mfg = DefenceSupport.manufactureBatch(
                    active,
                    screen,
                    DefenceSupport.TWIN_LASER_GUN,
                    Math.min(8, needTwins),
                    2_650,
                    85,
                    75,
                    35,
                    25,
                    118,
                    creditReserve + tankCreditGuard);
            if (mfg != null) {
                return mfg;
            }
        }

        int needLasers = ((2 * huntersHave) + (3 * tanksHave))
                - (DefenceSupport.fleetAttachmentCount(vanguard, 0, 0, 0)
                        + DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 0)
                        + DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                        + DefenceSupport.queue(active, DefenceSupport.LASER_CANNON));
        if (!holdForUniversity
                && needLasers > 0
                && DefenceSupport.done(active, DefenceSupport.LASER_CANNON)
                && DefenceSupport.queue(active, DefenceSupport.LASER_CANNON) == 0
                && active.resources().detoxin() >= detReserve + 50
                && active.resources().energon() >= eneReserve + 35
                && active.resources().raenium() >= tankRaeGuard + 78) {
            GameCommand mfg = DefenceSupport.manufactureBatch(
                    active,
                    screen,
                    DefenceSupport.LASER_CANNON,
                    Math.min(8, needLasers),
                    1_550,
                    50,
                    35,
                    16,
                    15,
                    78,
                    creditReserve + tankCreditGuard);
            if (mfg != null) {
                return mfg;
            }
        }

        // 5. Once Vanguard is armed and fighter/pilot grades are >= 2 and Recon >= 40, fly Vanguard to Mirach 3!
        int destCount = DefenceSupport.fleetUnitCount(vanguard, 0, 2);
        int sfCount = DefenceSupport.fleetUnitCount(vanguard, 0, 1);
        boolean readyToJump = destCount >= TARGET_DESTROYERS
                && DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 1) >= (2 * destCount)
                && DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 2) >= (4 * destCount)
                && sfCount >= 43
                && DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 1) >= (4 * sfCount)
                && DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 2) >= sfCount
                && DefenceSupport.fleetUnitCount(vanguard, 1, 1) >= TARGET_TANKS
                && DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 1) >= TARGET_TANKS
                && DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 0) >= (3 * TARGET_TANKS)
                && knownBodyInfo(active, MIRACH_3) >= 40
                && pilotGrade(active) >= 2
                && ("kyle-douglas"
                                .equals(active.economy()
                                        .personnel()
                                        .appointments()
                                        .get(StaffRole.FIGHTER))
                        || "mach"
                                .equals(active.economy()
                                        .personnel()
                                        .appointments()
                                        .get(StaffRole.FIGHTER)));
        if (allowJump && readyToJump && !MIRACH_3.equals(vanguard.targetBodyId())) {
            return travelInterstellarToBody(active, screen, vanguard, MIRACH, MIRACH_3);
        }
        return null;
    }

    private GameCommand equipVanguardForInvasion(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView vanguard) {
        int tgtDest = targetDestroyers(active);
        int tgtSf = targetStarfighters(active);
        int destroyers = DefenceSupport.fleetUnitCount(vanguard, 0, 2);
        int destTwins = DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 1);
        int destMissiles = DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 2);
        int starfighters = DefenceSupport.fleetUnitCount(vanguard, 0, 1);
        int sfTwins = DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 1);
        int sfMissiles = DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 2);
        int tanks = DefenceSupport.fleetUnitCount(vanguard, 1, 1);
        int tankTwins = DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 1);
        int tankLasers = DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 0);

        boolean needDest = destroyers < tgtDest && DefenceSupport.stock(active, DESTROYER) > 0;
        boolean needDestTwin =
                destTwins < (2 * destroyers) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needDestMissile = destMissiles < (4 * destroyers) && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needSf = starfighters < tgtSf && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) > 0;
        boolean needSfTwin =
                sfTwins < (4 * starfighters) && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needSfMissile = sfMissiles < starfighters && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needTank = tanks < TARGET_TANKS && DefenceSupport.stock(active, BATTLE_TANK) > 0;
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
            return null;
        }
        GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, vanguard.id());
        if (nav != null) {
            return nav;
        }
        if (needDest) {
            return new GameCommand.AdjustGroupUnit(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1);
        }
        if (needDestTwin) {
            return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1, 1);
        }
        if (needDestMissile) {
            return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 2, 1);
        }
        if (needSf) {
            return new GameCommand.AdjustGroupUnit(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1);
        }
        if (needSfTwin) {
            return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1, 1);
        }
        if (needSfMissile) {
            return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 2, 1);
        }
        if (needTank) {
            return new GameCommand.AdjustGroupUnit(vanguard.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1);
        }
        if (needTankTwin) {
            return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1, 1);
        }
        return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 0, 1);
    }

    GameCommand finishManufacturingEditor(
            CampaignView.Active active, ActiveManufacturingEditorView.Open editor, long preInvasionReserve) {
        PlayerFleetView vanguard = DefenceSupport.findFleet(active, VANGUARD).orElse(null);
        int vanguardHunters = vanguard != null ? DefenceSupport.fleetUnitCount(vanguard, 0, 0) : 0;
        int vanguardSf = vanguard != null ? DefenceSupport.fleetUnitCount(vanguard, 0, 1) : 0;
        int vanguardDest = vanguard != null ? DefenceSupport.fleetUnitCount(vanguard, 0, 2) : 0;
        int vanguardTanks = vanguard != null ? DefenceSupport.fleetUnitCount(vanguard, 1, 1) : 0;

        int huntersHave = vanguardHunters
                + DefenceSupport.stock(active, DefenceSupport.HUNTER)
                + DefenceSupport.queue(active, DefenceSupport.HUNTER);
        int sfHave = vanguardSf
                + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);
        int destroyersHave =
                vanguardDest + DefenceSupport.stock(active, DESTROYER) + DefenceSupport.queue(active, DESTROYER);
        int tanksHave =
                vanguardTanks + DefenceSupport.stock(active, BATTLE_TANK) + DefenceSupport.queue(active, BATTLE_TANK);

        int tgtSf = targetStarfighters(active);
        int targetMissiles = (4 * destroyersHave) + sfHave;
        int missilesHave = (vanguard != null
                        ? DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 2)
                                + DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 2)
                        : 0)
                + DefenceSupport.stock(active, MISSILE)
                + DefenceSupport.queue(active, MISSILE);
        int spaceTwinsNeeded = (huntersHave + (2 * destroyersHave) + (4 * sfHave))
                - ((vanguard != null
                                ? DefenceSupport.fleetAttachmentCount(vanguard, 0, 0, 1)
                                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 1)
                                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 1)
                                : 0)
                        + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        + DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN));
        int desired = switch (editor.recipeId()) {
            case DefenceSupport.STARFIGHTER ->
                tgtSf - sfHave - editor.existingQueue() + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);
            case BATTLE_TANK ->
                TARGET_TANKS - tanksHave - editor.existingQueue() + DefenceSupport.queue(active, BATTLE_TANK);
            case MISSILE ->
                (4 * destroyersHave)
                        + sfHave
                        - (vanguard != null
                                ? DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 2)
                                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 2)
                                : 0)
                        - DefenceSupport.stock(active, MISSILE)
                        - editor.existingQueue();
            case DefenceSupport.TWIN_LASER_GUN ->
                (huntersHave + (2 * destroyersHave) + (4 * sfHave) + tanksHave)
                        - (vanguard != null
                                ? DefenceSupport.fleetAttachmentCount(vanguard, 0, 0, 1)
                                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 1)
                                        + DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 1)
                                        + DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 1)
                                : 0)
                        - DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        - editor.existingQueue();
            case DefenceSupport.LASER_CANNON ->
                ((2 * huntersHave) + (3 * tanksHave))
                        - (vanguard != null
                                ? DefenceSupport.fleetAttachmentCount(vanguard, 0, 0, 0)
                                        + DefenceSupport.fleetAttachmentCount(vanguard, 1, 1, 0)
                                : 0)
                        - DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                        - editor.existingQueue();
            case SPACE_STATION, GALLEON, SPY_SATELLITE, SPY_SHIP, DESTROYER, SATELLITE -> 1;
            default -> 4;
        };
        int batch = Math.min(8, Math.max(0, desired));
        if (DefenceSupport.STARFIGHTER.equals(editor.recipeId())
                || BATTLE_TANK.equals(editor.recipeId())
                || MISSILE.equals(editor.recipeId())
                || DefenceSupport.TWIN_LASER_GUN.equals(editor.recipeId())
                || DefenceSupport.LASER_CANNON.equals(editor.recipeId())) {
            long spareCredits = Math.max(0L, active.resources().credits() - preInvasionReserve);
            int creditCap = editor.unitPrice() <= 0L ? batch : (int) Math.min(batch, spareCredits / editor.unitPrice());
            batch = Math.min(batch, creditCap);
            boolean ssMissing = DefenceSupport.stock(active, SPACE_STATION) == 0
                    && DefenceSupport.queue(active, SPACE_STATION) == 0;
            if (DefenceSupport.STARFIGHTER.equals(editor.recipeId()) && ssMissing) {
                int detCap = (int) Math.max(0L, (active.resources().detoxin() - 60_000L) / 1_490);
                int eneCap = (int) Math.max(0L, (active.resources().energon() - 48_000L) / 1_730);
                batch = Math.min(batch, Math.min(detCap, eneCap));
            } else if (BATTLE_TANK.equals(editor.recipeId())) {
                int resSf = Math.min(4, Math.max(0, tgtSf - sfHave));
                int resMissiles = Math.min(8, Math.max(0, targetMissiles - missilesHave));
                int resSpaceTwins = Math.min(8, Math.max(0, spaceTwinsNeeded));
                long creditRes = (resSf * 8_400L) + (resSpaceTwins * 2_650L) + (resMissiles * 3_000L);
                long detRes =
                        (ssMissing ? 60_000L : 0L) + (resSf * 1_490L) + (resSpaceTwins * 85L) + (resMissiles * 40L);
                long eneRes =
                        (ssMissing ? 48_000L : 0L) + (resSf * 1_730L) + (resSpaceTwins * 75L) + (resMissiles * 50L);
                long kreRes = (resSf * 506L) + (resSpaceTwins * 35L) + (resMissiles * 60L);
                long lepRes = (resSf * 490L) + (resSpaceTwins * 25L) + (resMissiles * 50L);
                long raeRes = (resSf * 120L) + (resSpaceTwins * 118L) + (resMissiles * 80L);
                long texRes = (resSf * 515L) + (resMissiles * 300L);
                int tankCreditCap = (int) Math.max(0L, (spareCredits - creditRes) / 6_000L);
                int detCap = (int) Math.max(0L, (active.resources().detoxin() - detRes) / 1_300);
                int eneCap = (int) Math.max(0L, (active.resources().energon() - eneRes) / 1_215);
                int kreCap = (int) Math.max(0L, (active.resources().kremir() - kreRes) / 66);
                int lepCap = (int) Math.max(0L, (active.resources().lepitium() - lepRes) / 95);
                int raeCap = (int) Math.max(0L, (active.resources().raenium() - raeRes) / 780);
                int texCap = (int) Math.max(0L, (active.resources().texon() - texRes) / 150);
                batch = Math.min(
                        batch,
                        Math.min(
                                Math.min(tankCreditCap, Math.min(detCap, eneCap)),
                                Math.min(Math.min(kreCap, lepCap), Math.min(raeCap, texCap))));
            }
            batch = Math.max(0, batch);
        }
        int targetStaged =
                batch == 0 ? editor.existingQueue() : Math.min(editor.existingQueue() + batch, editor.maxQuantity());
        if (editor.stagedQuantity() < targetStaged) {
            return new GameCommand.AdjustManufacturingQuantity(targetStaged - editor.stagedQuantity());
        }
        return editor.stagedQuantity() > 0
                ? new GameCommand.ConfirmManufacturingOrder()
                : new GameCommand.CancelManufacturingOrder();
    }

    static GameCommand handleOpenColonisation(CampaignView.Active active, ColonisationEditorView editor) {
        return active.resources().credits() >= editor.totalCost()
                ? new GameCommand.ConfirmColonisation()
                : new GameCommand.CancelColonisation();
    }

    static GameCommand travelInterstellarToBody(
            CampaignView.Active active,
            NavigationScreen screen,
            PlayerFleetView fleet,
            String targetSystemId,
            String targetBodyId) {
        if (screen == NavigationScreen.CARGO_MANIFEST) {
            return new GameCommand.OpenFleetControl();
        }
        if (DefenceSupport.isInTransit(fleet)) {
            return null;
        }
        if (fleet.targetSystemId().equals(targetSystemId)) {
            if (fleet.systemStarTarget() || knownBody(active, targetBodyId).isEmpty()) {
                return null;
            }
            return DefenceSupport.travelToBody(active, screen, fleet, targetBodyId);
        }
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            if (active.economy().fleets().destinationPicker() instanceof DestinationPickerView.Open picker
                    && !fleet.id().equals(picker.fleetId())) {
                return new GameCommand.CancelDestinationPicker();
            }
            return fleet.targetSystemId().equals(targetSystemId)
                    ? new GameCommand.OrderFleetMove(fleet.id(), targetBodyId)
                    : new GameCommand.OrderFleetInterstellarMove(fleet.id(), targetSystemId);
        }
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
        if (!fleet.id().equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.SelectFleetGroup(fleet.id());
        }
        if (fleet.status() == FleetStatus.DOCKED) {
            return new GameCommand.ToggleFleetLaunchOrDock(fleet.id());
        }
        return new GameCommand.OpenDestinationPicker();
    }

    static GameCommand deployViaStarMap(
            CampaignView.Active active,
            NavigationScreen screen,
            String systemId,
            String bodyId,
            GameCommand deployCmd) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.STAR_MAP) {
            return new GameCommand.OpenStarMap();
        }
        if (!systemId.equals(active.economy().starMap().selectedSystemId())) {
            return new GameCommand.SwitchStarMapSystem(systemId);
        }
        if (!bodyId.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(bodyId);
        }
        return deployCmd;
    }

    static GameCommand toggleLaunchOrDock(CampaignView.Active active, NavigationScreen screen, String fleetId) {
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

    static GameCommand manufactureItem(
            CampaignView.Active active, NavigationScreen screen, String recipeId, int desired, long unitPrice) {
        if (desired <= 0
                || active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open
                || !DefenceSupport.done(active, recipeId)
                || DefenceSupport.queue(active, recipeId) > 0
                || active.resources().credits() < unitPrice) {
            return null;
        }
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.INFO_BUY
                ? new GameCommand.OpenManufacturingEditor(recipeId)
                : new GameCommand.OpenInfoBuy();
    }

    static GameCommand hireCandidate(CampaignView.Active active, NavigationScreen screen, String candidateId) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.PERSONNEL
                ? new GameCommand.HireCandidate(candidateId)
                : new GameCommand.OpenPersonnel();
    }

    private static GameCommand openColonySurface(CampaignView.Active active, NavigationScreen screen, String bodyId) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (!bodyId.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(bodyId);
        }
        return screen == NavigationScreen.COLONY_SURFACE
                ? new GameCommand.ReturnToCommandRoom()
                : new GameCommand.OpenColonySurface();
    }

    private static GameCommand placeColonyFacility(
            CampaignView.Active active, NavigationScreen screen, String bodyId, String facilityType, int cell) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (!bodyId.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(bodyId);
        }
        if (screen != NavigationScreen.COLONY_SURFACE) {
            return new GameCommand.OpenColonySurface();
        }
        return new GameCommand.PlaceFacility(
                facilityType,
                bodyId,
                cell % DefenceSupport.PLACEMENT_COLUMNS + 1,
                cell / DefenceSupport.PLACEMENT_COLUMNS + 1,
                false);
    }

    private GameCommand ensureHomeSpaceport(CampaignView.Active active, NavigationScreen screen) {
        if (DefenceSupport.countFacilities(active, HOME, SPACEPORT, false) > 0) {
            return null;
        }
        boolean hasUnplaced = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId()) && (f.column() < 0 || f.row() < 0));
        if (hasUnplaced) {
            return openColonySurface(active, screen, HOME);
        }
        boolean inBuild =
                active.economy().facilities().stream().anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() > 0);
        if (inBuild) {
            return null;
        }
        boolean anyUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
        long credits = active.resources().credits();
        if (anyUnpowered
                && !DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, NUCLEAR, true)
                && DefenceSupport.countFacilities(active, HOME, NUCLEAR, false) < MAX_HOME_POWER_PLANTS) {
            return credits >= 35_000L ? placeColonyFacility(active, screen, HOME, NUCLEAR, placementCell) : null;
        }
        if (DefenceSupport.countFacilities(active, HOME, BUILDER_PLANT, false) == 0) {
            return credits >= 21_000L ? placeColonyFacility(active, screen, HOME, BUILDER_PLANT, placementCell) : null;
        }
        if (DefenceSupport.countFacilities(active, HOME, VEHICLE_PLANT, false) == 0) {
            return credits >= 35_000L ? placeColonyFacility(active, screen, HOME, VEHICLE_PLANT, placementCell) : null;
        }
        if (credits >= 50_000L) {
            return placeColonyFacility(active, screen, HOME, SPACEPORT, placementCell);
        }
        return null;
    }

    private boolean needsPriorityInvasionHardware(CampaignView.Active active) {
        if (DefenceSupport.done(active, SPACE_STATION)
                && DefenceSupport.stock(active, SPACE_STATION) == 0
                && DefenceSupport.queue(active, SPACE_STATION) == 0) {
            return true;
        }
        PlayerFleetView vanguard = DefenceSupport.findFleet(active, VANGUARD).orElse(null);
        if (vanguard == null) {
            return false;
        }
        int tgtDest = targetDestroyers(active);
        int tgtSf = targetStarfighters(active);
        int destroyers = DefenceSupport.fleetUnitCount(vanguard, 0, 2)
                + DefenceSupport.stock(active, DESTROYER)
                + DefenceSupport.queue(active, DESTROYER);
        if (destroyers < tgtDest) {
            return true;
        }
        int starfighters = DefenceSupport.fleetUnitCount(vanguard, 0, 1)
                + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);
        if (starfighters < tgtSf) {
            return true;
        }
        int tanks = DefenceSupport.fleetUnitCount(vanguard, 1, 1)
                + DefenceSupport.stock(active, BATTLE_TANK)
                + DefenceSupport.queue(active, BATTLE_TANK);
        if (tanks < TARGET_TANKS) {
            return true;
        }
        int missiles = DefenceSupport.fleetAttachmentCount(vanguard, 0, 2, 2)
                + DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 2)
                + DefenceSupport.stock(active, MISSILE)
                + DefenceSupport.queue(active, MISSILE);
        return missiles < ((4 * tgtDest) + tgtSf);
    }

    private long morgrulAttackCount(CampaignView.Active active) {
        if (qualificationMode) {
            return morgrulAttacksObserved;
        }
        return active.economy().messages().stream()
                .filter(m -> "FOREIGN_ATTACK".equals(m.kind()) && "morgrul".equals(m.subjectId()))
                .count();
    }

    private int targetDestroyers(CampaignView.Active active) {
        return morgrulAttackCount(active) < 4 ? PRE_WAVE_6_DESTROYERS : TARGET_DESTROYERS;
    }

    private int targetStarfighters(CampaignView.Active active) {
        return morgrulAttackCount(active) < 4 ? PRE_WAVE_6_STARFIGHTERS : POST_WAVE_6_STARFIGHTERS;
    }

    private static long phelonianPathReserve(CampaignView.Active active) {
        long reserve = 0L;
        if (DefenceSupport.countFacilities(active, HOME, SPACEPORT, false) == 0) {
            reserve = Math.max(reserve, 50_000L);
        }
        if (active.economy().starMap().systemKnowledge().getOrDefault(MIRACH, SystemKnowledge.HIDDEN)
                == SystemKnowledge.HIDDEN) {
            reserve = Math.max(reserve, 30_000L);
        }
        if (!DefenceSupport.done(active, BATTLE_TANK)) {
            if (knownBodyInfo(active, PENELOPE) >= 30
                    && DefenceSupport.body(active, PENELOPE)
                            .map(b -> !b.ownedByPlayer() && !b.foundingPending())
                            .orElse(false)) {
                reserve = Math.max(reserve, 100_000L);
            } else if (DefenceSupport.body(active, PENELOPE)
                            .map(BodyEconomyView::founded)
                            .orElse(false)
                    && (DefenceSupport.countFacilities(active, PENELOPE, SPACEPORT, false) == 0
                            || DefenceSupport.countFacilities(active, PENELOPE, MINE, false) < TARGET_COLONY_MINES)) {
                reserve = Math.max(reserve, 55_000L);
            }
            if (knownBody(active, PHOENIX_5).isEmpty()) {
                if (knownBodyInfo(active, PHOENIX_2) >= 30
                        && DefenceSupport.body(active, PHOENIX_2)
                                .map(b -> !b.ownedByPlayer() && !b.foundingPending())
                                .orElse(false)) {
                    reserve = Math.max(reserve, 100_000L);
                } else if (DefenceSupport.body(active, PHOENIX_2)
                                .map(BodyEconomyView::founded)
                                .orElse(false)
                        && DefenceSupport.countFacilities(active, PHOENIX_2, OBSERVATORY, false) < 3) {
                    reserve = Math.max(reserve, 45_000L);
                }
            }
            PlayerFleetView envoy = DefenceSupport.findFleet(active, ENVOY).orElse(null);
            boolean hasGalleon = envoy != null && DefenceSupport.fleetUnitCount(envoy, 0, 3) > 0;
            if (!hasGalleon
                    && DefenceSupport.done(active, GALLEON)
                    && active.resources().texon() >= 1_936) {
                reserve = Math.max(reserve, 47_000L);
            }
        }
        return reserve;
    }

    private static long researchAndReconReserve(CampaignView.Active active) {
        long reserve = 0L;
        if (desiredDeveloperCourse(active) > 0) {
            if (!hasFacility(active, HOME, UNIVERSITY)) {
                reserve = Math.max(reserve, 53_000L);
            } else if (!hasFinishedPoweredFacility(active, HOME, UNIVERSITY)) {
                reserve = Math.max(reserve, 35_000L);
            } else if (active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
                reserve = Math.max(reserve, quote.price());
            } else if (!DefenceSupport.isDeveloperOnCourse(active.economy().personnel())) {
                reserve = Math.max(reserve, 80_000L);
            }
        }
        int mirach3Info = knownBodyInfo(active, MIRACH_3);
        SatelliteState mirach3Sat =
                active.economy().recon().bodySatellites().getOrDefault(MIRACH_3, SatelliteState.NONE);
        int mirach3SpyShips = DefenceSupport.body(active, MIRACH_3)
                .map(BodyEconomyView::spyShips)
                .orElse(0);
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        int carriedSpySat = pathfinder != null ? DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 1) : 0;
        int carriedSpyShip = pathfinder != null ? DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 2) : 0;
        if (!(mirach3Sat instanceof SatelliteState.Spy)
                && mirach3Info < 40
                && carriedSpySat == 0
                && DefenceSupport.stock(active, SPY_SATELLITE) == 0
                && DefenceSupport.queue(active, SPY_SATELLITE) == 0) {
            reserve = Math.max(reserve, 5_000L);
        }
        if (mirach3SpyShips == 0
                && carriedSpyShip == 0
                && DefenceSupport.stock(active, SPY_SHIP) == 0
                && DefenceSupport.queue(active, SPY_SHIP) == 0) {
            reserve = Math.max(reserve, 6_000L);
        }
        return reserve;
    }

    long nextInvasionReserve(CampaignView.Active active) {
        long reserve = 0L;
        if (!hasFacility(active, HOME, UNIVERSITY) && desiredDeveloperCourse(active) > 0) {
            reserve = Math.max(reserve, 53_000L);
        }
        if (DefenceSupport.done(active, SPACE_STATION)
                && DefenceSupport.stock(active, SPACE_STATION) == 0
                && DefenceSupport.queue(active, SPACE_STATION) == 0) {
            reserve = Math.max(reserve, 28_500L);
        } else if (needsPriorityInvasionHardware(active)) {
            PlayerFleetView vanguard =
                    DefenceSupport.findFleet(active, VANGUARD).orElse(null);
            int destroyers = vanguard == null
                    ? 0
                    : DefenceSupport.fleetUnitCount(vanguard, 0, 2)
                            + DefenceSupport.stock(active, DESTROYER)
                            + DefenceSupport.queue(active, DESTROYER);
            if (destroyers < targetDestroyers(active)) {
                reserve = Math.max(reserve, 38_000L);
            } else {
                reserve = Math.max(reserve, 18_000L);
            }
        }
        return reserve;
    }

    private long nextCreditReserve(CampaignView.Active active, int urgentHunters) {
        if (countHomeSpaceDefenceHunters(active) < urgentHunters) {
            return 0L;
        }
        return Math.max(
                Math.max(phelonianPathReserve(active), researchAndReconReserve(active)), nextInvasionReserve(active));
    }

    static int countHomeSpaceDefenceHunters(CampaignView.Active active) {
        int localHunters = active.localForces().stream()
                .filter(lf -> HOME.equals(lf.bodyId()))
                .findFirst()
                .map(lf -> lf.units().getOrDefault(UnitClass.HUNTER, 0))
                .orElse(0);
        int parkedHunters = active.economy().fleets().playerFleets().stream()
                .filter(f -> HOME.equals(f.targetBodyId())
                        && !DefenceSupport.isInTransit(f)
                        && (f.kind() == FleetKind.ARMY || f.kind() == FleetKind.PIRATE))
                .mapToInt(f -> DefenceSupport.fleetUnitCount(f, 0, 0)
                        + (DefenceSupport.fleetUnitCount(f, 0, 1) * 3)
                        + (DefenceSupport.fleetUnitCount(f, 0, 2) * 5))
                .sum();
        return localHunters + parkedHunters;
    }

    private static boolean hasFacility(CampaignView.Active active, String bodyId, String type) {
        return DefenceSupport.countFacilities(active, bodyId, type, false) > 0;
    }

    private static boolean hasFinishedPoweredFacility(CampaignView.Active active, String bodyId, String type) {
        return DefenceSupport.countPoweredFinishedFacilities(active, bodyId, type) > 0;
    }

    private static boolean activeBeforeLocalActor(SessionProjection projection) {
        return projection.campaign() instanceof CampaignView.Active active
                && active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                && offer.actor() == LocalActor.BARTENDER;
    }

    static boolean hasResources(
            CampaignView.Active active, long credits, int det, int ene, int kre, int lep, int rae, int tex) {
        CampaignResources r = active.resources();
        return r.credits() >= credits
                && r.detoxin() >= det
                && r.energon() >= ene
                && r.kremir() >= kre
                && r.lepitium() >= lep
                && r.raenium() >= rae
                && r.texon() >= tex;
    }

    private static Optional<KnownBodyView> knownBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst();
    }

    static int knownBodyInfo(CampaignView.Active active, String bodyId) {
        return knownBody(active, bodyId).map(KnownBodyView::infoLevel).orElse(0);
    }

    static int pilotGrade(CampaignView.Active active) {
        String pilot = active.economy().personnel().appointments().get(StaffRole.PILOT);
        if ("julie-anne-roxford".equals(pilot)) {
            return 3;
        }
        if (PILOT_TWO.equals(pilot)) {
            return 2;
        }
        return pilot != null ? 1 : 0;
    }

    private static int builderGrade(CampaignView.Active active) {
        String builder = active.economy().personnel().appointments().get(StaffRole.BUILDER);
        if ("william-forbs".equals(builder)) {
            return 3;
        }
        if (BUILDER_TWO.equals(builder)) {
            return 2;
        }
        return builder != null ? 1 : 0;
    }

    private static boolean needsNormalSurveySat(CampaignView.Active active, String bodyId) {
        return knownBody(active, bodyId).isPresent()
                && knownBodyInfo(active, bodyId) < 30
                && DefenceSupport.body(active, bodyId)
                        .map(b -> !b.ownedByPlayer() && !b.founded() && !b.foundingPending())
                        .orElse(false);
    }

    private static int bodyDroidStock(CampaignView.Active active, String bodyId) {
        return active.localForces().stream()
                .filter(lf -> bodyId.equals(lf.bodyId()))
                .findFirst()
                .map(lf -> lf.items().size() > 12 ? lf.items().get(12) : 0)
                .orElse(0);
    }
}
