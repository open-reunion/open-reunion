package org.openreunion.headless;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView.ColonisationSlotView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Shared public-observation helper actions for Apollo mining/freight, Home military production, fleet equipping, and
 * tactical space-battle stepping across {@link WarPrepPolicy} and {@link MorgrulDefencePolicy}.
 */
final class DefenceSupport {
    static final String HOME = ApolloSurveyPolicy.HOME_BODY_ID;
    static final String APOLLO = ApolloSurveyPolicy.TARGET_BODY_ID;
    static final String MINER_STATION = "miner-station";
    static final String MINER_DROID = "miner-droid";
    static final String TRADE_SHIP = "trade-ship";
    static final String STARFIGHTER = "starfighter";
    static final String RADIO = "radio";
    static final String HUNTER = "hunter";
    static final String LASER_CANNON = "laser-cannon";
    static final String TWIN_LASER_GUN = "twin-laser-gun";
    static final String CONTROL_CENTRE = "control-centre";
    static final String NUCLEAR_GENERATOR = "nuclear-generator";
    static final String MINE = "mine";
    static final String DERRICK = "derrick";
    static final String SPACEPORT = "spaceport";
    static final String FARM = "farm";
    static final String HOUSING = "housing";
    static final String BUILDER_PLANT = "builder-plant";
    static final String VEHICLE_PLANT = "vehicle-plant";
    static final String CHURCH = "church";
    static final String PARK = "park";
    static final String LEISURE_CENTRE = "leisure-centre";
    static final String HOSPITAL = "hospital";
    static final String HAULER = "Hauler";
    static final String VANGUARD = "Vanguard";
    static final String FIGHTER_JUNIOR = "michael-james";
    static final String FIGHTER_EXPERT = "kyle-douglas";
    static final String BUILDER_RANK_TWO = "elanor-brady";
    static final int PLACEMENT_COLUMNS = 42;
    static final int PLACEMENT_ROWS = 22;

    private static final long FIGHTER_JUNIOR_COST = 3_800L;
    private static final long FIGHTER_EXPERT_COST = 45_000L;
    private static final long BUILDER_RANK_TWO_COST = 26_000L;
    private static final long APOLLO_COLONY_COST = 100_000L;
    private static final long NUCLEAR_GENERATOR_COST = 35_000L;
    private static final long MINE_COST = 6_000L;
    private static final long DERRICK_COST = 7_000L;
    private static final long FARM_COST = 6_000L;
    private static final long HOUSING_COST = 5_000L;
    private static final long BUILDER_PLANT_COST = 21_000L;
    private static final long VEHICLE_PLANT_COST = 35_000L;
    private static final long CHURCH_COST = 17_000L;
    private static final long PARK_COST = 8_000L;
    private static final long LEISURE_CENTRE_COST = 27_000L;
    private static final long HOSPITAL_COST = 7_000L;
    private static final int TARGET_HOME_DERRICKS = 6;
    private static final int MAX_BODY_DROIDS = 9;
    private static final int COMBAT_STEP_TICKS = 40;
    private static final int MINER_DROID_CARGO_SLOT = 12;
    private static final List<Integer> APOLLO_STARTER_SLOTS = List.of();
    private static final int UNPLACED_COORD = -1;

    private DefenceSupport() {}

    static GameCommand handleUrgentOverlayOrCombat(
            CampaignView.Active active, NavigationScreen screen, Map<Integer, Map<Integer, Integer>> talkPreferences) {
        if (active.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt prompt) {
            return new GameCommand.AcknowledgeDiscoveryNaming(prompt.noticeId(), prompt.currentName());
        }
        if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return ApolloSurveyPolicy.acknowledgeNoticeCommand(active.pendingNotice());
        }
        if (screen == NavigationScreen.ALIEN_SCENE) {
            return new GameCommand.DismissAlienScene();
        }
        if (screen == NavigationScreen.ALIEN_TALK
                && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk) {
            if (talk.locked()) {
                return new GameCommand.AcknowledgeAlienTalkReply();
            }
            Map<Integer, Integer> menuMap = talkPreferences.getOrDefault(talk.talkId(), Map.of());
            int preferred = menuMap.getOrDefault(talk.menuNumber(), -1);
            int question = talk.questions().contains(preferred)
                    ? preferred
                    : talk.questions().getFirst();
            return new GameCommand.AnswerAlienTalk(question);
        }
        if (screen == NavigationScreen.SPACE_COMBAT) {
            return new GameCommand.StepSpaceCombat(COMBAT_STEP_TICKS);
        }
        if (screen == NavigationScreen.SPACE_COMBAT_RESULT) {
            var result = active.economy().spaceCombat().result();
            if (result.active()) {
                return new GameCommand.EndSpaceBattle(result.battleId(), result.resultId());
            }
        }
        if (screen == NavigationScreen.GROUND_ASSIGNMENT) {
            return new GameCommand.StartGroundBattle();
        }
        if (screen == NavigationScreen.GROUND_COMBAT) {
            if (active.economy().groundCombat().pendingEncounter().paused()) {
                return new GameCommand.ToggleGroundCombatPause(false);
            }
            return new GameCommand.StepGroundCombat(COMBAT_STEP_TICKS);
        }
        if (screen == NavigationScreen.GROUND_COMBAT_RESULT) {
            var result = active.economy().groundCombat().result();
            if (result.active()) {
                return new GameCommand.EndGroundBattle(result.battleId(), result.resultId());
            }
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            return null;
        }
        return null;
    }

    static GameCommand prepareHomeDefenceAndFreight(
            CampaignView.Active active,
            NavigationScreen screen,
            int placementCell,
            int targetHomeMines,
            int targetHunters,
            boolean enableTwinLaser,
            boolean allowApolloColony,
            long reserveCredits,
            int maxManufactureBatch) {
        return prepareHomeDefenceAndFreight(
                active,
                screen,
                placementCell,
                targetHomeMines,
                targetHunters,
                enableTwinLaser,
                allowApolloColony,
                reserveCredits,
                maxManufactureBatch,
                false);
    }

    static GameCommand prepareHomeDefenceAndFreight(
            CampaignView.Active active,
            NavigationScreen screen,
            int placementCell,
            int targetHomeMines,
            int targetHunters,
            boolean enableTwinLaser,
            boolean allowApolloColony,
            long reserveCredits,
            int maxManufactureBatch,
            boolean qualificationMode) {
        // 0. Always complete any open manufacturing editor or active Hauler picker/cargo screen first.
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return finishOpenManufacturingEditor(
                    active, editor, targetHunters, maxManufactureBatch, enableTwinLaser, qualificationMode);
        }
        PlayerFleetView activeHauler = findFleet(active, HAULER).orElse(null);
        if (activeHauler != null
                && !EnhancedExerciseTracker.isTradeRouteActive(activeHauler)
                && ((screen == NavigationScreen.DESTINATION_PICKER
                                && active.economy().fleets().destinationPicker()
                                        instanceof DestinationPickerView.Open picker
                                && activeHauler.id().equals(picker.fleetId()))
                        || (screen == NavigationScreen.CARGO_MANIFEST
                                && activeHauler
                                        .id()
                                        .equals(active.economy().fleets().selectedMobileFleetId())))) {
            GameCommand haulerCmd = manageApolloHauler(active, screen, allowApolloColony, reserveCredits);
            if (haulerCmd != null) {
                return haulerCmd;
            }
        }

        Optional<BodyEconomyView> apolloOpt = body(active, APOLLO);
        String builder = active.economy().personnel().appointments().get(StaffRole.BUILDER);
        boolean shouldColoniseApollo = allowApolloColony && active.storyGrade() >= 3;
        long colonyReserve = 0L;
        if (shouldColoniseApollo
                && done(active, TWIN_LASER_GUN)
                && apolloOpt.isPresent()
                && (done(active, CONTROL_CENTRE)
                        || CONTROL_CENTRE.equals(active.economy().research().activeInventionId()))) {
            BodyEconomyView apollo = apolloOpt.get();
            if (apollo.ownedByPlayer() && !apollo.founded() && !apollo.foundingPending()) {
                colonyReserve = (!BUILDER_RANK_TWO.equals(builder) ? BUILDER_RANK_TWO_COST : 0L) + APOLLO_COLONY_COST;
            }
        }
        int equippedHunters =
                findFleet(active, VANGUARD).map(f -> fleetUnitCount(f, 0, 0)).orElse(0);

        // 1. Ensure a Fighter advisor is appointed (michael-james initially, kyle-douglas once Vanguard reaches
        // Wave 3 strength without competing with early Hunters or Apollo founding).
        String fighter = active.economy().personnel().appointments().get(StaffRole.FIGHTER);
        long baseReserve = Math.max(reserveCredits, colonyReserve);
        boolean eligibleForExpert = targetHunters > 0
                && enableTwinLaser
                && done(active, TWIN_LASER_GUN)
                && !FIGHTER_EXPERT.equals(fighter)
                && !"mach".equals(fighter);
        boolean reserveForExpert = eligibleForExpert && active.storyGrade() >= 3;
        long effectiveReserve = reserveForExpert ? Math.max(baseReserve, FIGHTER_EXPERT_COST) : baseReserve;
        if (targetHunters > 0
                && fighter == null
                && active.resources().credits() >= FIGHTER_JUNIOR_COST + Math.min(reserveCredits, 20_000L)) {
            GameCommand cleared = clearBlockingOverlay(active, screen);
            if (cleared != null) {
                return cleared;
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.HireCandidate(FIGHTER_JUNIOR)
                    : new GameCommand.OpenPersonnel();
        }
        if ((reserveForExpert || (eligibleForExpert && equippedHunters >= 35))
                && active.resources().credits() >= FIGHTER_EXPERT_COST + baseReserve) {
            GameCommand cleared = clearBlockingOverlay(active, screen);
            if (cleared != null) {
                return cleared;
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.HireCandidate(FIGHTER_EXPERT)
                    : new GameCommand.OpenPersonnel();
        }
        if (targetHunters > 0
                && equippedHunters >= 55
                && enableTwinLaser
                && done(active, TWIN_LASER_GUN)
                && !"mach".equals(fighter)
                && active.resources().credits() >= 300_000L + effectiveReserve) {
            GameCommand cleared = clearBlockingOverlay(active, screen);
            if (cleared != null) {
                return cleared;
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.HireCandidate("mach")
                    : new GameCommand.OpenPersonnel();
        }

        // 2. Colonise Apollo once Wave 2 is passed and control-centre is done, and finalise unplaced starters.
        if (shouldColoniseApollo && done(active, CONTROL_CENTRE)) {
            GameCommand colonyCmd = maintainApolloColony(active, screen, reserveCredits);
            if (colonyCmd != null) {
                return colonyCmd;
            }
        }

        // 3. Home civil stability, power, mines, and miner droids.
        GameCommand infraCmd = maintainHomeMiningAndPower(
                active,
                screen,
                placementCell,
                targetHomeMines,
                effectiveReserve,
                targetHunters,
                equippedHunters,
                qualificationMode);
        if (infraCmd != null) {
            return infraCmd;
        }

        // 4. Advance idle research slots when affordable tech is waiting.
        if (active.economy().research().activeInventionId().isEmpty()
                && (!qualificationMode || active.economy().research().developerAvailable())
                && !isDeveloperOnCourse(active.economy().personnel())) {
            var devSkills = active.economy().personnel().developerSkills();
            int maths = devSkills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
            int phys = devSkills.getOrDefault(ResearchDiscipline.PHYSICS, 0);
            int elec = devSkills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
            if (isResearchable(knowledge(active, MINER_DROID))) {
                return startResearch(active, screen, MINER_DROID);
            }
            if (isResearchable(knowledge(active, MINER_STATION))) {
                return startResearch(active, screen, MINER_STATION);
            }
            if (enableTwinLaser
                    && maths >= 2
                    && phys >= 3
                    && elec >= 2
                    && knowledge(active, TWIN_LASER_GUN) == ResearchKnowledge.AVAILABLE) {
                return startResearch(active, screen, TWIN_LASER_GUN);
            }
            if (allowApolloColony
                    && phys >= 4
                    && elec >= 2
                    && knowledge(active, CONTROL_CENTRE) == ResearchKnowledge.AVAILABLE) {
                return startResearch(active, screen, CONTROL_CENTRE);
            }
            if (enableTwinLaser && isResearchable(knowledge(active, RADIO))) {
                return startResearch(active, screen, RADIO);
            }
            if (enableTwinLaser && isResearchable(knowledge(active, STARFIGHTER)) && stock(active, STARFIGHTER) > 0) {
                return startResearch(active, screen, STARFIGHTER);
            }
        }

        // 5. Ensure Vanguard exists and equip any manufactured Hunters / Twin Lasers / Laser Cannons immediately.
        if (targetHunters > 0) {
            GameCommand equipCmd =
                    ensureVanguardEquipped(active, screen, targetHunters, enableTwinLaser, qualificationMode);
            if (equipCmd != null) {
                return equipCmd;
            }
        }

        // 6. Once miner-station is researched, deploy Apollo station and haul raenium / miner-droids via Hauler.
        if (done(active, MINER_STATION)) {
            GameCommand haulerCmd = manageApolloHauler(active, screen, allowApolloColony, effectiveReserve);
            if (haulerCmd != null) {
                return haulerCmd;
            }
        }

        // 7. Manufacture Hunters and weapon attachments up to targetHunters (respecting effectiveReserve).
        if (targetHunters <= 0) {
            return null;
        }
        return manufactureCombatStock(
                active,
                screen,
                targetHunters,
                enableTwinLaser,
                effectiveReserve,
                maxManufactureBatch,
                qualificationMode);
    }

    private static GameCommand maintainApolloColony(
            CampaignView.Active active, NavigationScreen screen, long reserveCredits) {
        Optional<BodyEconomyView> apolloOpt = body(active, APOLLO);
        if (apolloOpt.isEmpty()) {
            return null;
        }
        BodyEconomyView apollo = apolloOpt.get();
        if (apollo.ownedByPlayer() && !apollo.founded() && !apollo.foundingPending()) {
            String builder = active.economy().personnel().appointments().get(StaffRole.BUILDER);
            if (!BUILDER_RANK_TWO.equals(builder)) {
                if (active.resources().credits() >= BUILDER_RANK_TWO_COST + APOLLO_COLONY_COST) {
                    GameCommand cleared = clearBlockingOverlay(active, screen);
                    if (cleared != null) {
                        return cleared;
                    }
                    return screen == NavigationScreen.PERSONNEL
                            ? new GameCommand.HireCandidate(BUILDER_RANK_TWO)
                            : new GameCommand.OpenPersonnel();
                }
                return null;
            }
            if (screen == NavigationScreen.COLONISATION
                    && APOLLO.equals(active.economy().colonisationEditor().bodyId())) {
                var editor = active.economy().colonisationEditor();
                for (int slotIdx : APOLLO_STARTER_SLOTS) {
                    ColonisationSlotView slot = editor.slots().stream()
                            .filter(s -> s.slotIndex() == slotIdx)
                            .findFirst()
                            .orElseThrow();
                    if (!slot.selected()
                            && slot.available()
                            && active.resources().credits() >= editor.totalCost() + slot.cost()) {
                        return new GameCommand.ToggleColonisationStarter(slotIdx);
                    }
                }
                return active.resources().credits() >= editor.totalCost()
                        ? new GameCommand.ConfirmColonisation()
                        : new GameCommand.CancelColonisation();
            }
            if (active.resources().credits() >= APOLLO_COLONY_COST + reserveCredits
                    && !hasStarterTask(active, APOLLO)) {
                GameCommand cleared = clearBlockingOverlay(active, screen);
                if (cleared != null) {
                    return cleared;
                }
                return screen == NavigationScreen.COMMAND_ROOM
                        ? new GameCommand.OpenColonisation(APOLLO)
                        : new GameCommand.ReturnToCommandRoom();
            }
        }
        if (apollo.founded() && apollo.taxRate() != 3) {
            GameCommand cleared = clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.SetColonyTax(APOLLO, 3);
        }
        if (apollo.founded() && !hasStarterTask(active, APOLLO)) {
            boolean hasUnplaced = active.economy().facilities().stream()
                    .anyMatch(f ->
                            APOLLO.equals(f.bodyId()) && (f.column() == UNPLACED_COORD || f.row() == UNPLACED_COORD));
            if (hasUnplaced) {
                GameCommand cleared = clearBlockingOverlay(active, screen);
                if (cleared != null) {
                    return cleared;
                }
                if (!APOLLO.equals(active.economy().selectedBodyId())) {
                    return new GameCommand.SelectBody(APOLLO);
                }
                if (screen != NavigationScreen.COLONY_SURFACE) {
                    return new GameCommand.OpenColonySurface();
                }
            }
        }
        return null;
    }

    private static GameCommand maintainHomeMiningAndPower(
            CampaignView.Active active,
            NavigationScreen screen,
            int placementCell,
            int targetHomeMines,
            long reserveCredits,
            int targetHunters,
            int equippedHunters,
            boolean qualificationMode) {
        BodyEconomyView home = body(active, HOME).orElse(null);
        if (home == null) {
            return null;
        }
        boolean hasPoweredBuilderPlant = countPoweredFinishedFacilities(active, HOME, BUILDER_PLANT) >= 1;
        boolean hasPoweredVehiclePlant = countPoweredFinishedFacilities(active, HOME, VEHICLE_PLANT) >= 1;
        int moraleBonusCount = (countPoweredFinishedFacilities(active, HOME, CHURCH) > 0 ? 1 : 0)
                + (countPoweredFinishedFacilities(active, HOME, PARK) > 0 ? 1 : 0)
                + (countPoweredFinishedFacilities(active, HOME, LEISURE_CENTRE) > 0 ? 1 : 0);
        int baseMaxTax = home.population() > 60_000 ? 2 : 3;
        int desiredHomeTax = Math.min(5, baseMaxTax + moraleBonusCount);
        if (home.taxRate() != desiredHomeTax) {
            GameCommand cleared = clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.SetColonyTax(HOME, desiredHomeTax);
        }
        long credits = active.resources().credits();
        int totalMines = countFacilities(active, HOME, MINE, false);
        int finishedMines = countFacilities(active, HOME, MINE, true);
        int finishedStations = countFacilities(active, HOME, MINER_STATION, true);
        int powerCapacitySlots = 2 * countFacilities(active, HOME, NUCLEAR_GENERATOR, false);
        boolean anyUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
        boolean inBuildNuclear = hasFacilityQueuedOrBuilt(active, HOME, NUCLEAR_GENERATOR, true);
        boolean inBuildMine = hasFacilityQueuedOrBuilt(active, HOME, MINE, true);

        if (anyUnpowered && !inBuildNuclear && done(active, NUCLEAR_GENERATOR) && credits >= NUCLEAR_GENERATOR_COST) {
            return placeHomeFacility(active, screen, NUCLEAR_GENERATOR, placementCell);
        }
        int cappedTargetMines = Math.min(MAX_BODY_DROIDS, targetHomeMines);
        if (totalMines < cappedTargetMines
                && totalMines >= powerCapacitySlots
                && !inBuildNuclear
                && done(active, NUCLEAR_GENERATOR)
                && credits >= NUCLEAR_GENERATOR_COST + reserveCredits) {
            return placeHomeFacility(active, screen, NUCLEAR_GENERATOR, placementCell);
        }
        if (home.housingShortage()
                && !hasFacilityQueuedOrBuilt(active, HOME, HOUSING, true)
                && credits >= HOUSING_COST) {
            return placeHomeFacility(active, screen, HOUSING, placementCell);
        }
        if (home.foodShortage() && !hasFacilityQueuedOrBuilt(active, HOME, FARM, true) && credits >= FARM_COST) {
            return placeHomeFacility(active, screen, FARM, placementCell);
        }
        if (home.hospitalShortage()
                && hasPoweredBuilderPlant
                && !hasFacilityQueuedOrBuilt(active, HOME, HOSPITAL, true)
                && credits >= HOSPITAL_COST) {
            return placeHomeFacility(active, screen, HOSPITAL, placementCell);
        }
        boolean deferOptionalCivic = qualificationMode
                && targetHunters > 0
                && equippedHunters < Math.min(targetHunters, 35)
                && credits < 25_000L + reserveCredits;
        if (!anyUnpowered) {
            if (countFacilities(active, HOME, BUILDER_PLANT, false) == 0
                    && !inBuildNuclear
                    && credits >= BUILDER_PLANT_COST + reserveCredits) {
                return placeHomeFacility(active, screen, BUILDER_PLANT, placementCell);
            }
            if (hasPoweredBuilderPlant
                    && countFacilities(active, HOME, CHURCH, false) == 0
                    && credits >= CHURCH_COST + reserveCredits) {
                return placeHomeFacility(active, screen, CHURCH, placementCell);
            }
            if (!deferOptionalCivic
                    && hasPoweredBuilderPlant
                    && countFacilities(active, HOME, VEHICLE_PLANT, false) == 0
                    && !inBuildNuclear
                    && credits >= VEHICLE_PLANT_COST + reserveCredits) {
                return placeHomeFacility(active, screen, VEHICLE_PLANT, placementCell);
            }
            if (!deferOptionalCivic
                    && hasPoweredVehiclePlant
                    && countFacilities(active, HOME, PARK, false) == 0
                    && credits >= PARK_COST + reserveCredits) {
                return placeHomeFacility(active, screen, PARK, placementCell);
            }
            if (!deferOptionalCivic
                    && hasPoweredBuilderPlant
                    && hasPoweredVehiclePlant
                    && countFacilities(active, HOME, LEISURE_CENTRE, false) == 0
                    && !inBuildNuclear
                    && credits >= LEISURE_CENTRE_COST + reserveCredits) {
                return placeHomeFacility(active, screen, LEISURE_CENTRE, placementCell);
            }
            if (hasPoweredBuilderPlant
                    && !hasFacilityQueuedOrBuilt(active, HOME, HOSPITAL, true)
                    && home.hospitalCapacity() < 60_000
                    && credits >= HOSPITAL_COST + reserveCredits) {
                return placeHomeFacility(active, screen, HOSPITAL, placementCell);
            }
            if (!hasFacilityQueuedOrBuilt(active, HOME, HOUSING, true)
                    && home.livingCapacity() < 51_000
                    && credits >= HOUSING_COST + reserveCredits) {
                return placeHomeFacility(active, screen, HOUSING, placementCell);
            }
            if (!hasFacilityQueuedOrBuilt(active, HOME, FARM, true)
                    && home.population() + 2_000 >= home.foodCapacity()
                    && home.foodCapacity() < 60_000
                    && credits >= FARM_COST + reserveCredits) {
                return placeHomeFacility(active, screen, FARM, placementCell);
            }
            if (countFacilities(active, HOME, DERRICK, false) < 2
                    && !hasFacilityQueuedOrBuilt(active, HOME, DERRICK, true)
                    && !inBuildNuclear
                    && credits >= DERRICK_COST + reserveCredits) {
                return placeHomeFacility(active, screen, DERRICK, placementCell);
            }
        }
        if (totalMines < cappedTargetMines
                && !inBuildMine
                && !anyUnpowered
                && !inBuildNuclear
                && credits >= MINE_COST + reserveCredits) {
            return placeHomeFacility(active, screen, MINE, placementCell);
        }
        int targetHomeDroids = Math.min(MAX_BODY_DROIDS, finishedMines + finishedStations);
        if (home.deployedDroids() < targetHomeDroids) {
            if (stock(active, MINER_DROID) > 0) {
                GameCommand cleared = clearBlockingOverlay(active, screen);
                return cleared != null ? cleared : new GameCommand.DeployMinerDroid(HOME);
            }
            int neededDroids = targetHomeDroids - home.deployedDroids();
            return manufactureBatch(
                    active, screen, MINER_DROID, Math.min(2, neededDroids), 3_150, 10, 10, 5, 3, 0, reserveCredits);
        }
        if (!deferOptionalCivic
                && !anyUnpowered
                && !inBuildNuclear
                && countFacilities(active, HOME, DERRICK, false) < TARGET_HOME_DERRICKS
                && !hasFacilityQueuedOrBuilt(active, HOME, DERRICK, true)
                && credits >= DERRICK_COST + reserveCredits) {
            return placeHomeFacility(active, screen, DERRICK, placementCell);
        }
        return null;
    }

    private static int targetLasersPerHunter(
            CampaignView.Active active,
            int huntersInScope,
            int targetHunters,
            boolean twinReady,
            boolean qualificationMode) {
        if (!qualificationMode) {
            return 2;
        }
        long raenium = active.resources().raenium();
        if (twinReady) {
            return (huntersInScope >= targetHunters && raenium >= 4_000L) ? 2 : 0;
        }
        return (huntersInScope >= Math.min(targetHunters, 16) && raenium >= 2_000L) ? 2 : 1;
    }

    private static GameCommand ensureVanguardEquipped(
            CampaignView.Active active,
            NavigationScreen screen,
            int targetHunters,
            boolean enableTwinLaser,
            boolean qualificationMode) {
        if (!Boolean.TRUE.equals(
                active.economy().fleets().groupKindPermissions().getFirst())) {
            return null;
        }
        Optional<PlayerFleetView> vanguardOpt = findFleet(active, VANGUARD);
        if (vanguardOpt.isEmpty()) {
            return createFleetGroup(active, screen, "army", VANGUARD);
        }
        PlayerFleetView vanguard = vanguardOpt.get();
        if (vanguard.status() != FleetStatus.DOCKED || !HOME.equals(vanguard.targetBodyId())) {
            return null;
        }
        int currentHunters = fleetUnitCount(vanguard, 0, 0);
        int currentLasers = fleetAttachmentCount(vanguard, 0, 0, 0);
        int currentTwins = fleetAttachmentCount(vanguard, 0, 0, 1);
        int currentStarfighters = fleetUnitCount(vanguard, 0, 1);
        int currentStarfighterTwins = fleetAttachmentCount(vanguard, 0, 1, 1);
        boolean twinReady = enableTwinLaser && done(active, TWIN_LASER_GUN);
        int lasersPerHunter =
                targetLasersPerHunter(active, currentHunters, targetHunters, twinReady, qualificationMode);

        boolean needStarfighter =
                knowledge(active, STARFIGHTER) != ResearchKnowledge.UNKNOWN && stock(active, STARFIGHTER) > 0;
        boolean needStarfighterTwin =
                stock(active, TWIN_LASER_GUN) > 0 && currentStarfighterTwins < (4 * currentStarfighters);
        boolean needHunter = stock(active, HUNTER) > 0
                && currentHunters < targetHunters
                && (!qualificationMode
                        || currentHunters
                                < currentTwins
                                        + currentLasers
                                        + stock(active, TWIN_LASER_GUN)
                                        + stock(active, LASER_CANNON));
        boolean needTwin = stock(active, TWIN_LASER_GUN) > 0 && currentTwins < currentHunters;
        boolean needLaser = stock(active, LASER_CANNON) > 0 && currentLasers < (lasersPerHunter * currentHunters);
        if (!needStarfighter && !needStarfighterTwin && !needHunter && !needTwin && !needLaser) {
            return null;
        }

        GameCommand nav = navigateToGroupComposition(active, screen, vanguard.id());
        if (nav != null) {
            return nav;
        }
        if (needStarfighter) {
            return new GameCommand.AdjustGroupUnit(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1);
        }
        if (needStarfighterTwin) {
            return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1, 1);
        }
        if (needHunter) {
            return new GameCommand.AdjustGroupUnit(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 1);
        }
        if (needTwin) {
            return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 1, 1);
        }
        return new GameCommand.AdjustGroupAttachment(vanguard.id(), FleetEquipmentCategory.SPACE_SHIPS, 0, 0, 1);
    }

    private static GameCommand manageApolloHauler(
            CampaignView.Active active, NavigationScreen screen, boolean allowApolloColony, long reserveCredits) {
        if (!Boolean.TRUE.equals(
                active.economy().fleets().groupKindPermissions().get(1))) {
            return null;
        }
        Optional<BodyEconomyView> apolloOpt = body(active, APOLLO);
        if (apolloOpt.isEmpty()) {
            return null;
        }
        BodyEconomyView apollo = apolloOpt.get();
        Optional<PlayerFleetView> haulerOpt = findFleet(active, HAULER);
        if (haulerOpt.isEmpty()) {
            if (!apollo.ownedByPlayer() && stock(active, TRADE_SHIP) == 0 && queue(active, TRADE_SHIP) == 0) {
                return manufactureBatch(active, screen, TRADE_SHIP, 1, 4_590, 300, 1_625, 366, 355, 0, reserveCredits);
            }
            return createFleetGroup(active, screen, "trade", HAULER);
        }

        PlayerFleetView hauler = haulerOpt.get();
        if (EnhancedExerciseTracker.isTradeRouteActive(hauler)) {
            return null;
        }
        // Stage 1: Outfit Hauler with trade-ship + miner-station until Apollo is owned.
        if (!hauler.hasFlightCapableShip()) {
            if (stock(active, TRADE_SHIP) == 0) {
                return manufactureBatch(active, screen, TRADE_SHIP, 1, 4_590, 300, 1_625, 366, 355, 0, reserveCredits);
            }
            GameCommand nav = navigateToGroupComposition(active, screen, hauler.id());
            return nav != null
                    ? nav
                    : new GameCommand.AdjustGroupUnit(hauler.id(), FleetEquipmentCategory.TRADE_SHIPS, 1, 1);
        }

        int stationOnHauler = fleetAttachmentCount(hauler, 0, 1, 3);
        if (!apollo.ownedByPlayer()) {
            if (stationOnHauler == 0) {
                if (hauler.status() != FleetStatus.DOCKED) {
                    return null;
                }
                if (stock(active, MINER_STATION) == 0) {
                    return manufactureBatch(
                            active, screen, MINER_STATION, 1, 9_700, 1_500, 1_024, 333, 212, 0, reserveCredits);
                }
                GameCommand nav = navigateToGroupComposition(active, screen, hauler.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupAttachment(
                                hauler.id(), FleetEquipmentCategory.TRADE_SHIPS, 1, 3, 1);
            }
            if (isInTransit(hauler)) {
                return null;
            }
            if (APOLLO.equals(hauler.targetBodyId())) {
                GameCommand cleared = clearBlockingOverlay(active, screen);
                if (cleared != null) {
                    return cleared;
                }
                if (screen == NavigationScreen.COLONY_INFO
                        && APOLLO.equals(active.economy().selectedBodyId())) {
                    return new GameCommand.DeployMinerStation(APOLLO);
                }
                if (screen == NavigationScreen.STAR_MAP) {
                    return APOLLO.equals(active.economy().selectedBodyId())
                            ? new GameCommand.OpenColonyInfo()
                            : new GameCommand.SelectBody(APOLLO);
                }
                return new GameCommand.OpenStarMap();
            }
            return travelToBody(active, screen, hauler, APOLLO);
        }

        // Stage 2: Continuous raenium + miner-droid shuttling between Apollo and Home.
        if (isInTransit(hauler)) {
            return null;
        }
        int droidCargo = hauler.cargoItems().size() > MINER_DROID_CARGO_SLOT
                ? hauler.cargoItems().get(MINER_DROID_CARGO_SLOT)
                : 0;
        long cargoRaenium = hauler.cargoOres().raenium();
        boolean hasAnyCargoOre = totalOreTonnes(hauler.cargoOres()) > 0;
        int apolloMiningSlots =
                countFacilities(active, APOLLO, MINE, true) + countFacilities(active, APOLLO, MINER_STATION, true);
        boolean apolloNeedsDroid = allowApolloColony
                && apollo.founded()
                && apollo.deployedDroids() < Math.min(MAX_BODY_DROIDS, apolloMiningSlots);
        int apolloLocalDroids = apolloDroidStock(active);

        boolean apolloReadyForDroid = countFacilities(active, HOME, SPACEPORT, true) >= 1
                && countFacilities(active, APOLLO, SPACEPORT, true) >= 1
                && active.localForces().stream().anyMatch(lf -> APOLLO.equals(lf.bodyId()))
                && done(active, MINER_DROID)
                && (stock(active, MINER_DROID) > 0
                        || (queue(active, MINER_DROID) == 0 && apollo.ores().raenium() < 78L));

        CampaignResources homeOres = body(active, HOME).orElseThrow().ores();
        if (HOME.equals(hauler.targetBodyId())) {
            Optional<String> unloadOre = unloadableHomeOre(hauler.cargoOres(), homeOres);
            if (unloadOre.isPresent()) {
                return transferHaulerOre(active, screen, hauler, unloadOre.get(), true);
            }
            if (apolloNeedsDroid && apolloLocalDroids == 0 && droidCargo == 0 && apolloReadyForDroid) {
                if (stock(active, MINER_DROID) > 0) {
                    return transferHaulerItem(active, screen, hauler, false);
                }
                return manufactureBatch(active, screen, MINER_DROID, 1, 3_150, 10, 10, 5, 3, 0, reserveCredits);
            }
            if (droidCargo > 0
                    || (homeOres.raenium() < 30_000L && apollo.ores().raenium() >= 78L)
                    || (apolloNeedsDroid && apolloLocalDroids > 0)) {
                return travelToBody(active, screen, hauler, APOLLO);
            }
            return null;
        }

        if (APOLLO.equals(hauler.targetBodyId())) {
            if (droidCargo > 0) {
                return transferHaulerItem(active, screen, hauler, true);
            }
            if (apolloNeedsDroid && apolloLocalDroids > 0) {
                GameCommand cleared = clearBlockingOverlay(active, screen);
                return cleared != null ? cleared : new GameCommand.DeployMinerDroid(APOLLO);
            }
            long freeRoom = Math.max(0L, hauler.cargoCapacityTonnes() - hauler.usedCargoSpaceTonnes());
            long bulkThreshold = allowApolloColony ? 156L : 78L;
            if (cargoRaenium >= bulkThreshold
                    || freeRoom == 0
                    || (hasAnyCargoOre && apollo.ores().raenium() == 0 && cargoRaenium > 0)
                    || (apolloNeedsDroid && apolloLocalDroids == 0 && apolloReadyForDroid)) {
                return travelToBody(active, screen, hauler, HOME);
            }
            if (apollo.ores().raenium() > 0 && freeRoom > 0) {
                return transferHaulerOre(active, screen, hauler, "raenium", false);
            }
        }
        return null;
    }

    private static int apolloDroidStock(CampaignView.Active active) {
        return active.localForces().stream()
                .filter(lf -> APOLLO.equals(lf.bodyId()))
                .findFirst()
                .map(lf ->
                        lf.items().size() > MINER_DROID_CARGO_SLOT ? lf.items().get(MINER_DROID_CARGO_SLOT) : 0)
                .orElse(0);
    }

    private static GameCommand manufactureCombatStock(
            CampaignView.Active active,
            NavigationScreen screen,
            int targetHunters,
            boolean enableTwinLaser,
            long reserveCredits,
            int maxBatch,
            boolean qualificationMode) {
        int equippedHunters =
                findFleet(active, VANGUARD).map(f -> fleetUnitCount(f, 0, 0)).orElse(0);
        int equippedLasers = findFleet(active, VANGUARD)
                .map(f -> fleetAttachmentCount(f, 0, 0, 0))
                .orElse(0);
        int equippedTwins = findFleet(active, VANGUARD)
                .map(f -> fleetAttachmentCount(f, 0, 0, 1))
                .orElse(0);
        int starfightersAndStock =
                findFleet(active, VANGUARD).map(f -> fleetUnitCount(f, 0, 1)).orElse(0) + stock(active, STARFIGHTER);
        int equippedStarfighterTwins = findFleet(active, VANGUARD)
                .map(f -> fleetAttachmentCount(f, 0, 1, 1))
                .orElse(0);

        int huntersInPipeline = equippedHunters + stock(active, HUNTER) + queue(active, HUNTER);
        int committedHunters = Math.min(targetHunters, huntersInPipeline);
        boolean twinReady = enableTwinLaser && done(active, TWIN_LASER_GUN);
        if (twinReady) {
            int totalTwinSlots = committedHunters
                    + (knowledge(active, STARFIGHTER) != ResearchKnowledge.UNKNOWN ? (4 * starfightersAndStock) : 0);
            int twinsInPipeline = equippedTwins
                    + equippedStarfighterTwins
                    + stock(active, TWIN_LASER_GUN)
                    + queue(active, TWIN_LASER_GUN);
            int neededTwins = totalTwinSlots - twinsInPipeline;
            if (neededTwins > 0) {
                GameCommand mfg = manufactureBatch(
                        active,
                        screen,
                        TWIN_LASER_GUN,
                        Math.min(maxBatch, neededTwins),
                        2_650,
                        85,
                        75,
                        35,
                        25,
                        118,
                        reserveCredits);
                if (mfg != null) {
                    return mfg;
                }
            }
        }

        int neededHunters = targetHunters - huntersInPipeline;
        if (twinReady && neededHunters > 0) {
            GameCommand hunterMfg = manufactureBatch(
                    active,
                    screen,
                    HUNTER,
                    Math.min(maxBatch, neededHunters),
                    5_700,
                    450,
                    1_875,
                    406,
                    454,
                    78,
                    reserveCredits);
            if (hunterMfg != null) {
                return hunterMfg;
            }
        }

        int lasersPerHunter =
                targetLasersPerHunter(active, equippedHunters, targetHunters, twinReady, qualificationMode);
        int lasersInPipeline = equippedLasers + stock(active, LASER_CANNON) + queue(active, LASER_CANNON);
        int neededLasers = (lasersPerHunter * committedHunters) - lasersInPipeline;
        boolean spareRaeniumForLasers = !twinReady
                || neededHunters <= 0
                || (!qualificationMode && active.resources().raenium() >= 400L)
                || (qualificationMode && active.resources().raenium() >= 4_000L);
        if (spareRaeniumForLasers && neededLasers > 0) {
            GameCommand mfg = manufactureBatch(
                    active,
                    screen,
                    LASER_CANNON,
                    Math.min(maxBatch, neededLasers),
                    1_550,
                    50,
                    35,
                    16,
                    15,
                    78,
                    reserveCredits);
            if (mfg != null) {
                return mfg;
            }
        }

        if (!twinReady && neededHunters > 0) {
            return manufactureBatch(
                    active,
                    screen,
                    HUNTER,
                    Math.min(maxBatch, neededHunters),
                    5_700,
                    450,
                    1_875,
                    406,
                    454,
                    78,
                    reserveCredits);
        }
        return null;
    }

    private static GameCommand finishOpenManufacturingEditor(
            CampaignView.Active active,
            ActiveManufacturingEditorView.Open editor,
            int targetHunters,
            int maxManufactureBatch,
            boolean enableTwinLaser,
            boolean qualificationMode) {
        String recipeId = editor.recipeId();
        int existing = queue(active, recipeId);
        int equippedHunters =
                findFleet(active, VANGUARD).map(f -> fleetUnitCount(f, 0, 0)).orElse(0);
        boolean twinReady = enableTwinLaser && done(active, TWIN_LASER_GUN);
        int lasersPerHunter =
                targetLasersPerHunter(active, equippedHunters, targetHunters, twinReady, qualificationMode);
        int desiredAdditional = switch (recipeId) {
            case HUNTER -> Math.max(0, targetHunters - (equippedHunters + stock(active, HUNTER) + existing));
            case LASER_CANNON ->
                Math.max(
                        0,
                        (lasersPerHunter * targetHunters)
                                - (findFleet(active, VANGUARD)
                                                .map(f -> fleetAttachmentCount(f, 0, 0, 0))
                                                .orElse(0)
                                        + stock(active, LASER_CANNON)
                                        + existing));
            case TWIN_LASER_GUN -> {
                int sf = findFleet(active, VANGUARD)
                                .map(f -> fleetUnitCount(f, 0, 1))
                                .orElse(0)
                        + stock(active, STARFIGHTER);
                int sfTwins = findFleet(active, VANGUARD)
                        .map(f -> fleetAttachmentCount(f, 0, 1, 1))
                        .orElse(0);
                int hTwins = findFleet(active, VANGUARD)
                        .map(f -> fleetAttachmentCount(f, 0, 0, 1))
                        .orElse(0);
                int targetTwins =
                        targetHunters + (knowledge(active, STARFIGHTER) != ResearchKnowledge.UNKNOWN ? (4 * sf) : 0);
                yield Math.max(0, targetTwins - (hTwins + sfTwins + stock(active, TWIN_LASER_GUN) + existing));
            }
            case MINER_DROID -> 2;
            default -> 1;
        };
        int batch = Math.min(maxManufactureBatch, Math.max(1, desiredAdditional));
        int targetStaged = Math.min(existing + batch, editor.maxQuantity());
        if (editor.stagedQuantity() < targetStaged) {
            return new GameCommand.AdjustManufacturingQuantity(targetStaged - editor.stagedQuantity());
        }
        return editor.stagedQuantity() > 0
                ? new GameCommand.ConfirmManufacturingOrder()
                : new GameCommand.CancelManufacturingOrder();
    }

    static GameCommand manufactureBatch(
            CampaignView.Active active,
            NavigationScreen screen,
            String recipeId,
            int desiredAdditional,
            int price,
            int detoxin,
            int energon,
            int kremir,
            int lepitium,
            int raenium,
            long reserveCredits) {
        if (desiredAdditional <= 0) {
            return null;
        }
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open) {
            return null;
        }
        if (!done(active, recipeId) || queue(active, recipeId) > 0) {
            return null;
        }
        CampaignResources r = active.resources();
        if (r.credits() < price + reserveCredits
                || r.detoxin() < detoxin
                || r.energon() < energon
                || r.kremir() < kremir
                || r.lepitium() < lepitium
                || r.raenium() < raenium) {
            return null;
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.INFO_BUY
                ? new GameCommand.OpenManufacturingEditor(recipeId)
                : new GameCommand.OpenInfoBuy();
    }

    static GameCommand placeHomeFacility(
            CampaignView.Active active, NavigationScreen screen, String facilityType, int placementCell) {
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (!HOME.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(HOME);
        }
        if (screen != NavigationScreen.COLONY_SURFACE) {
            return new GameCommand.OpenColonySurface();
        }
        return new GameCommand.PlaceFacility(
                facilityType,
                HOME,
                placementCell % PLACEMENT_COLUMNS + 1,
                placementCell / PLACEMENT_COLUMNS + 1,
                false);
    }

    static GameCommand startResearch(CampaignView.Active active, NavigationScreen screen, String inventionId) {
        if (knowledge(active, inventionId) == ResearchKnowledge.UNKNOWN
                || inventionId.equals(active.economy().research().activeInventionId())) {
            return null;
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.RESEARCH
                ? new GameCommand.ToggleResearch(inventionId)
                : new GameCommand.OpenResearch();
    }

    static GameCommand createFleetGroup(
            CampaignView.Active active, NavigationScreen screen, String targetKind, String targetName) {
        if (active.economy().fleets().newFleetEditor() instanceof NewFleetEditorView.Open editor) {
            if (!targetKind.equals(editor.kind().key())) {
                return new GameCommand.CycleNewFleetEditorKind();
            }
            if (!targetName.equals(editor.name())) {
                return new GameCommand.SetNewFleetEditorName(targetName);
            }
            return new GameCommand.CommitNewFleetGroup();
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.SHIP_INFO
                ? new GameCommand.OpenNewFleetEditor()
                : new GameCommand.OpenShipInfo();
    }

    static boolean isInTransit(PlayerFleetView fleet) {
        return fleet.status().isTravelling();
    }

    static GameCommand travelToBody(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView fleet, String targetBodyId) {
        if (isInTransit(fleet)) {
            return null;
        }
        if (screen == NavigationScreen.CARGO_MANIFEST) {
            return new GameCommand.OpenFleetControl();
        }
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            if (active.economy().fleets().destinationPicker() instanceof DestinationPickerView.Open picker
                    && !fleet.id().equals(picker.fleetId())) {
                return new GameCommand.CancelDestinationPicker();
            }
            return new GameCommand.OrderFleetMove(fleet.id(), targetBodyId);
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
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

    static GameCommand transferHaulerOre(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView hauler, String ore, boolean toPlanet) {
        GameCommand nav = navigateForDockedCargo(active, screen, hauler);
        if (nav != null) {
            return nav;
        }
        return new GameCommand.TransferCargoOre(
                hauler.id(), OreKind.fromKey(ore).orElseThrow(), toPlanet, false);
    }

    static GameCommand transferHaulerItem(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView hauler, boolean toPlanet) {
        GameCommand nav = navigateForDockedCargo(active, screen, hauler);
        if (nav != null) {
            return nav;
        }
        return new GameCommand.TransferCargoItem(hauler.id(), MINER_DROID_CARGO_SLOT, toPlanet);
    }

    static GameCommand navigateForDockedCargo(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView hauler) {
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (hauler.status() != FleetStatus.DOCKED) {
            if (screen != NavigationScreen.FLEET_CONTROL) {
                return new GameCommand.OpenFleetControl();
            }
            if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
                return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
            }
            if (!hauler.id().equals(active.economy().fleets().selectedMobileFleetId())) {
                return new GameCommand.SelectFleetGroup(hauler.id());
            }
            return new GameCommand.ToggleFleetLaunchOrDock(hauler.id());
        }
        if (screen == NavigationScreen.CARGO_MANIFEST) {
            if (active.economy().fleets().activeListMode() == FleetListMode.MOBILE
                    && hauler.id().equals(active.economy().fleets().selectedMobileFleetId())) {
                return null;
            }
            return new GameCommand.OpenFleetControl();
        }
        if (screen != NavigationScreen.FLEET_CONTROL && screen != NavigationScreen.SHIP_INFO) {
            return new GameCommand.OpenFleetControl();
        }
        if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
            return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
        }
        if (!hauler.id().equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.SelectFleetGroup(hauler.id());
        }
        return new GameCommand.OpenCargoManifest();
    }

    static GameCommand navigateToGroupComposition(CampaignView.Active active, NavigationScreen screen, String fleetId) {
        GameCommand cleared = clearEditorOrPickerOverlays(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.GROUP_COMPOSITION
                && screen != NavigationScreen.FLEET_CONTROL
                && screen != NavigationScreen.SHIP_INFO) {
            return new GameCommand.OpenFleetControl();
        }
        if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
            return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
        }
        if (!fleetId.equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.SelectFleetGroup(fleetId);
        }
        if (screen != NavigationScreen.GROUP_COMPOSITION) {
            return new GameCommand.OpenGroupComposition(false);
        }
        return null;
    }

    static GameCommand waitForHour(CampaignView.Active active, NavigationScreen screen) {
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.COMMAND_ROOM) {
            return new GameCommand.ReturnToCommandRoom();
        }
        if (active.opportunityCounter() < 100 && !active.owedHourPending()) {
            return new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED);
        }
        return new GameCommand.AdvanceOpportunity(Phase.WAITING);
    }

    static GameCommand clearBlockingOverlay(CampaignView.Active active, NavigationScreen screen) {
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open) {
            return new GameCommand.CancelManufacturingOrder();
        }
        return clearEditorOrPickerOverlays(active, screen);
    }

    static GameCommand clearEditorOrPickerOverlays(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            return new GameCommand.CancelDestinationPicker();
        }
        if (screen == NavigationScreen.NEW_FLEET_GROUP
                || active.economy().fleets().newFleetEditor() instanceof NewFleetEditorView.Open) {
            return new GameCommand.CancelNewFleetEditor();
        }
        if (screen == NavigationScreen.COLONISATION) {
            return new GameCommand.CancelColonisation();
        }
        return null;
    }

    static Optional<PlayerFleetView> findFleet(CampaignView.Active active, String name) {
        return active.economy().fleets().playerFleets().stream()
                .filter(fleet -> name.equals(fleet.name()))
                .findFirst();
    }

    static Optional<BodyEconomyView> body(CampaignView.Active active, String bodyId) {
        return active.economy().body(bodyId);
    }

    static int fleetUnitCount(PlayerFleetView fleet, int row, int slotIndex) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .mapToInt(FleetSlotRowView::count)
                .findFirst()
                .orElse(0);
    }

    static int fleetAttachmentCount(PlayerFleetView fleet, int row, int slotIndex, int weaponSlot) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .mapToInt(s ->
                        weaponSlot < s.attachments().size() ? s.attachments().get(weaponSlot) : 0)
                .findFirst()
                .orElse(0);
    }

    static int countFacilities(CampaignView.Active active, String bodyId, String type, boolean finishedOnly) {
        return (int) active.economy().facilities().stream()
                .filter(f -> bodyId.equals(f.bodyId())
                        && type.equals(f.typeId())
                        && (!finishedOnly || f.remainingWork() == 0))
                .count();
    }

    static int countPoweredFinishedFacilities(CampaignView.Active active, String bodyId, String type) {
        return (int) active.economy().facilities().stream()
                .filter(f ->
                        bodyId.equals(f.bodyId()) && type.equals(f.typeId()) && f.remainingWork() == 0 && f.powered())
                .count();
    }

    static boolean hasFacilityQueuedOrBuilt(
            CampaignView.Active active, String bodyId, String type, boolean onlyUnfinished) {
        return active.economy().facilities().stream()
                .anyMatch(f -> bodyId.equals(f.bodyId())
                        && type.equals(f.typeId())
                        && (!onlyUnfinished || f.remainingWork() > 0));
    }

    static boolean hasStarterTask(CampaignView.Active active, String bodyId) {
        return active.economy().starterTasks().stream().anyMatch(t -> bodyId.equals(t.bodyId()));
    }

    static int stock(CampaignView.Active active, String item) {
        return active.economy().homeItemStock().getOrDefault(item, 0);
    }

    static int queue(CampaignView.Active active, String recipeId) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> recipeId.equals(e.recipeId()))
                .mapToInt(ManufacturingEntryView::queue)
                .findFirst()
                .orElse(0);
    }

    static boolean isDeveloperOnCourse(PersonnelView personnel) {
        return personnel.courses().stream().anyMatch(slot -> slot.role() == StaffRole.DEVELOPER);
    }

    static boolean done(CampaignView.Active active, String inventionId) {
        return knowledge(active, inventionId) == ResearchKnowledge.DONE;
    }

    static boolean isResearchable(ResearchKnowledge knowledge) {
        return knowledge == ResearchKnowledge.AVAILABLE || knowledge == ResearchKnowledge.FOR_ANALYSIS;
    }

    static ResearchKnowledge knowledge(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(project -> inventionId.equals(project.inventionId()))
                .findFirst()
                .orElseThrow()
                .knowledge();
    }

    static long totalOreTonnes(CampaignResources ores) {
        return ores.detoxin() + ores.energon() + ores.kremir() + ores.lepitium() + ores.raenium() + ores.texon();
    }

    static Optional<String> unloadableHomeOre(CampaignResources cargo, CampaignResources home) {
        long best = 0L;
        String bestName = null;
        if (cargo.raenium() > best && home.raenium() < 75_000L) {
            best = cargo.raenium();
            bestName = "raenium";
        }
        if (cargo.detoxin() > best && home.detoxin() < 75_000L) {
            best = cargo.detoxin();
            bestName = "detoxin";
        }
        if (cargo.energon() > best && home.energon() < 75_000L) {
            best = cargo.energon();
            bestName = "energon";
        }
        if (cargo.kremir() > best && home.kremir() < 75_000L) {
            best = cargo.kremir();
            bestName = "kremir";
        }
        if (cargo.lepitium() > best && home.lepitium() < 75_000L) {
            best = cargo.lepitium();
            bestName = "lepitium";
        }
        if (cargo.texon() > best && home.texon() < 75_000L) {
            bestName = "texon";
        }
        return Optional.ofNullable(bestName);
    }
}
