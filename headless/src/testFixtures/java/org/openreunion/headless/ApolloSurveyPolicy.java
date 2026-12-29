package org.openreunion.headless;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Bounded public-history policy driving a New Game through hiring Thomas Dempsey, researching and manufacturing a
 * satellite, deploying it onto Apollo ({@code amnesty.p5.m1}), and advancing until useful survey intelligence and
 * mining readiness are observed.
 *
 * <p>Consumes only redacted {@link SessionProjection} fields and its own public command history.
 */
public final class ApolloSurveyPolicy {
    public static final String HOME_BODY_ID = "amnesty.p5";
    public static final String TARGET_BODY_ID = "amnesty.p5.m1";
    public static final int DEFAULT_TARGET_INFO_LEVEL = 40;
    public static final String DEVELOPER_CANDIDATE_ID = "thomas-dempsey";
    public static final String BUILDER_CANDIDATE_ID = "arwen-nielson";
    public static final String SATELLITE_ID = "satellite";

    private static final long SATELLITE_CREDITS = 780L;
    private static final long SATELLITE_DETOXIN = 37L;
    private static final long SATELLITE_ENERGON = 31L;
    private static final long SATELLITE_KREMIR = 12L;
    private static final long SATELLITE_LEPITIUM = 5L;
    private static final String REJECTED_PLACEMENT_PREFIX = "PlaceFacilityRejected:";

    private ApolloSurveyPolicy() {}

    /** Redacted player-visible observation assembled exclusively from public projection output. */
    public record PublicObservation(
            NavigationScreen activeScreen,
            boolean campaignActive,
            PendingNoticeView pendingNotice,
            int opportunityCounter,
            boolean owedHourPending,
            long credits,
            long detoxin,
            long energon,
            long kremir,
            long lepitium,
            boolean developerAppointed,
            boolean builderAppointed,
            boolean homeDerrickPresent,
            String activeResearchId,
            String satelliteKnowledge,
            int satelliteStock,
            int satelliteQueue,
            boolean manufacturingEditorOpen,
            String manufacturingEditorRecipeId,
            int manufacturingEditorStagedQuantity,
            int manufacturingEditorMaxQuantity,
            boolean spaceLocalReplyPending,
            int apolloSatellites,
            int nextDerrickCol,
            int nextDerrickRow,
            boolean alienTalkLocked,
            List<Integer> alienTalkQuestions,
            long spaceResultBattleId,
            long spaceResultId,
            long groundResultBattleId,
            long groundResultId) {

        public PublicObservation {
            Objects.requireNonNull(activeScreen, "activeScreen");
            Objects.requireNonNull(pendingNotice, "pendingNotice");
            Objects.requireNonNull(activeResearchId, "activeResearchId");
            Objects.requireNonNull(satelliteKnowledge, "satelliteKnowledge");
            Objects.requireNonNull(manufacturingEditorRecipeId, "manufacturingEditorRecipeId");
            Objects.requireNonNull(alienTalkQuestions, "alienTalkQuestions");
            if (opportunityCounter < 0) {
                throw new IllegalArgumentException("opportunityCounter cannot be negative: " + opportunityCounter);
            }
            if (manufacturingEditorMaxQuantity < 0) {
                throw new IllegalArgumentException(
                        "manufacturingEditorMaxQuantity cannot be negative: " + manufacturingEditorMaxQuantity);
            }
            if (nextDerrickCol < 1 || nextDerrickRow < 1) {
                throw new IllegalArgumentException(
                        "Invalid derrick placement candidate: (" + nextDerrickCol + ", " + nextDerrickRow + ")");
            }
            alienTalkQuestions = List.copyOf(alienTalkQuestions);
        }

        /** Preserves 27-argument construction for callers outside Alien Talk flows. */
        public PublicObservation(
                NavigationScreen activeScreen,
                boolean campaignActive,
                PendingNoticeView pendingNotice,
                int opportunityCounter,
                boolean owedHourPending,
                long credits,
                long detoxin,
                long energon,
                long kremir,
                long lepitium,
                boolean developerAppointed,
                boolean builderAppointed,
                boolean homeDerrickPresent,
                String activeResearchId,
                String satelliteKnowledge,
                int satelliteStock,
                int satelliteQueue,
                boolean manufacturingEditorOpen,
                String manufacturingEditorRecipeId,
                int manufacturingEditorStagedQuantity,
                int manufacturingEditorMaxQuantity,
                boolean spaceLocalReplyPending,
                int apolloSatellites,
                int nextDerrickCol,
                int nextDerrickRow) {
            this(
                    activeScreen,
                    campaignActive,
                    pendingNotice,
                    opportunityCounter,
                    owedHourPending,
                    credits,
                    detoxin,
                    energon,
                    kremir,
                    lepitium,
                    developerAppointed,
                    builderAppointed,
                    homeDerrickPresent,
                    activeResearchId,
                    satelliteKnowledge,
                    satelliteStock,
                    satelliteQueue,
                    manufacturingEditorOpen,
                    manufacturingEditorRecipeId,
                    manufacturingEditorStagedQuantity,
                    manufacturingEditorMaxQuantity,
                    spaceLocalReplyPending,
                    apolloSatellites,
                    nextDerrickCol,
                    nextDerrickRow,
                    false,
                    List.of(),
                    0L,
                    0L,
                    0L,
                    0L);
        }

        /** Preserves 29-argument construction for callers outside combat-result flows. */
        public PublicObservation(
                NavigationScreen activeScreen,
                boolean campaignActive,
                PendingNoticeView pendingNotice,
                int opportunityCounter,
                boolean owedHourPending,
                long credits,
                long detoxin,
                long energon,
                long kremir,
                long lepitium,
                boolean developerAppointed,
                boolean builderAppointed,
                boolean homeDerrickPresent,
                String activeResearchId,
                String satelliteKnowledge,
                int satelliteStock,
                int satelliteQueue,
                boolean manufacturingEditorOpen,
                String manufacturingEditorRecipeId,
                int manufacturingEditorStagedQuantity,
                int manufacturingEditorMaxQuantity,
                boolean spaceLocalReplyPending,
                int apolloSatellites,
                int nextDerrickCol,
                int nextDerrickRow,
                boolean alienTalkLocked,
                List<Integer> alienTalkQuestions) {
            this(
                    activeScreen,
                    campaignActive,
                    pendingNotice,
                    opportunityCounter,
                    owedHourPending,
                    credits,
                    detoxin,
                    energon,
                    kremir,
                    lepitium,
                    developerAppointed,
                    builderAppointed,
                    homeDerrickPresent,
                    activeResearchId,
                    satelliteKnowledge,
                    satelliteStock,
                    satelliteQueue,
                    manufacturingEditorOpen,
                    manufacturingEditorRecipeId,
                    manufacturingEditorStagedQuantity,
                    manufacturingEditorMaxQuantity,
                    spaceLocalReplyPending,
                    apolloSatellites,
                    nextDerrickCol,
                    nextDerrickRow,
                    alienTalkLocked,
                    alienTalkQuestions,
                    0L,
                    0L,
                    0L,
                    0L);
        }

        /** Preserves 31-argument construction for callers outside ground-result flows. */
        public PublicObservation(
                NavigationScreen activeScreen,
                boolean campaignActive,
                PendingNoticeView pendingNotice,
                int opportunityCounter,
                boolean owedHourPending,
                long credits,
                long detoxin,
                long energon,
                long kremir,
                long lepitium,
                boolean developerAppointed,
                boolean builderAppointed,
                boolean homeDerrickPresent,
                String activeResearchId,
                String satelliteKnowledge,
                int satelliteStock,
                int satelliteQueue,
                boolean manufacturingEditorOpen,
                String manufacturingEditorRecipeId,
                int manufacturingEditorStagedQuantity,
                int manufacturingEditorMaxQuantity,
                boolean spaceLocalReplyPending,
                int apolloSatellites,
                int nextDerrickCol,
                int nextDerrickRow,
                boolean alienTalkLocked,
                List<Integer> alienTalkQuestions,
                long spaceResultBattleId,
                long spaceResultId) {
            this(
                    activeScreen,
                    campaignActive,
                    pendingNotice,
                    opportunityCounter,
                    owedHourPending,
                    credits,
                    detoxin,
                    energon,
                    kremir,
                    lepitium,
                    developerAppointed,
                    builderAppointed,
                    homeDerrickPresent,
                    activeResearchId,
                    satelliteKnowledge,
                    satelliteStock,
                    satelliteQueue,
                    manufacturingEditorOpen,
                    manufacturingEditorRecipeId,
                    manufacturingEditorStagedQuantity,
                    manufacturingEditorMaxQuantity,
                    spaceLocalReplyPending,
                    apolloSatellites,
                    nextDerrickCol,
                    nextDerrickRow,
                    alienTalkLocked,
                    alienTalkQuestions,
                    spaceResultBattleId,
                    spaceResultId,
                    0L,
                    0L);
        }

        /**
         * Builds a redacted public observation from {@code projection} and public placement-rejection history without
         * inspecting privileged campaign fields.
         */
        public static PublicObservation fromProjection(SessionProjection projection, List<String> publicHistory) {
            Objects.requireNonNull(projection, "projection");
            Objects.requireNonNull(publicHistory, "publicHistory");
            if (!(projection.campaign() instanceof CampaignView.Active active)) {
                return new PublicObservation(
                        projection.activeScreen(),
                        false,
                        new PendingNoticeView.None(),
                        0,
                        false,
                        0L,
                        0L,
                        0L,
                        0L,
                        0L,
                        false,
                        false,
                        false,
                        "",
                        "UNKNOWN",
                        0,
                        0,
                        false,
                        "",
                        0,
                        0,
                        false,
                        0,
                        1,
                        16);
            }

            var economy = active.economy();
            var appointments = economy.personnel().appointments();
            boolean developerAppointed =
                    !appointments.getOrDefault(StaffRole.DEVELOPER, "").isBlank();
            boolean builderAppointed =
                    !appointments.getOrDefault(StaffRole.BUILDER, "").isBlank();

            boolean homeDerrickPresent = false;
            var homeFacilities = new ArrayList<FacilityView>();
            for (FacilityView f : economy.facilities()) {
                if (HOME_BODY_ID.equals(f.bodyId())) {
                    homeFacilities.add(f);
                    if ("derrick".equals(f.typeId())) {
                        homeDerrickPresent = true;
                    }
                }
            }

            ResearchKnowledge satelliteKnowledge = ResearchKnowledge.UNKNOWN;
            for (ResearchProjectView proj : economy.research().projects()) {
                if (SATELLITE_ID.equals(proj.inventionId())) {
                    satelliteKnowledge = proj.knowledge();
                    break;
                }
            }

            int satelliteStock = economy.homeItemStock().getOrDefault(SATELLITE_ID, 0);
            int satelliteQueue = 0;
            for (ManufacturingEntryView entry : economy.manufacturing().entries()) {
                if (SATELLITE_ID.equals(entry.recipeId())) {
                    satelliteQueue = entry.queue();
                    satelliteStock = entry.stock();
                    break;
                }
            }

            boolean editorOpen = false;
            String editorRecipe = "";
            int editorQty = 0;
            int editorMaxQty = 0;
            if (economy.manufacturing().editor() instanceof ActiveManufacturingEditorView.Open open) {
                editorOpen = true;
                editorRecipe = open.recipeId();
                editorQty = open.stagedQuantity();
                editorMaxQty = open.maxQuantity();
            }
            boolean spaceLocalReplyPending =
                    economy.spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer && offer.replied();

            SatelliteState apolloSats =
                    economy.recon().bodySatellites().getOrDefault(TARGET_BODY_ID, SatelliteState.NONE);

            int[] nextCell = selectDerrickCandidate(homeFacilities, publicHistory);
            boolean alienTalkLocked = false;
            List<Integer> alienTalkQuestions = List.of();
            if (economy.diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk) {
                alienTalkLocked = talk.locked();
                alienTalkQuestions = talk.questions();
            }
            var spaceResult = economy.spaceCombat().result();
            var resources = active.resources();
            return new PublicObservation(
                    projection.activeScreen(),
                    true,
                    active.pendingNotice(),
                    active.opportunityCounter(),
                    active.owedHourPending(),
                    resources.credits(),
                    resources.detoxin(),
                    resources.energon(),
                    resources.kremir(),
                    resources.lepitium(),
                    developerAppointed,
                    builderAppointed,
                    homeDerrickPresent,
                    economy.research().activeInventionId(),
                    satelliteKnowledge.name(),
                    satelliteStock,
                    satelliteQueue,
                    editorOpen,
                    editorRecipe,
                    editorQty,
                    editorMaxQty,
                    spaceLocalReplyPending,
                    apolloSats.isActive() ? 1 : 0,
                    nextCell[0],
                    nextCell[1],
                    alienTalkLocked,
                    alienTalkQuestions,
                    spaceResult.active() ? spaceResult.battleId() : 0L,
                    spaceResult.active() ? spaceResult.resultId() : 0L,
                    active.economy().groundCombat().result().active()
                            ? active.economy().groundCombat().result().battleId()
                            : 0L,
                    active.economy().groundCombat().result().active()
                            ? active.economy().groundCombat().result().resultId()
                            : 0L);
        }
    }

    /** Outcome summary for one policy execution run. */
    public record PolicyRunResult(
            boolean goalReached,
            String summary,
            int stepsUsed,
            List<String> publicHistory,
            SessionProjection finalProjection) {}

    /** Chooses the next {@link GameCommand} from redacted observations using {@link #DEFAULT_TARGET_INFO_LEVEL}. */
    public static GameCommand decideNext(PublicObservation observation, List<String> publicHistory) {
        return decideNext(observation, publicHistory, DEFAULT_TARGET_INFO_LEVEL);
    }

    /** Chooses the next {@link GameCommand} from redacted observations for an explicit Apollo info threshold. */
    public static GameCommand decideNext(
            PublicObservation observation, List<String> publicHistory, int targetInfoLevel) {
        Objects.requireNonNull(observation, "observation");
        Objects.requireNonNull(publicHistory, "publicHistory");
        if (targetInfoLevel < 10 || targetInfoLevel > 60) {
            throw new IllegalArgumentException("targetInfoLevel must be in 10..60: " + targetInfoLevel);
        }

        return switch (observation.activeScreen()) {
            case ENTRY_MENU -> new GameCommand.OpenNewGameSetup();
            case NEW_GAME_SETUP -> new GameCommand.AdvanceFromNewGameSetup();
            case HERO_SELECTION -> new GameCommand.SelectHero(HeroId.HERO_ONE);
            case MEDIA_BOOTSTRAP, ENTRY_DISK, DEFEAT_ENDING, VICTORY_ENDING, EXITED -> new GameCommand.RequestExit();
            case DESTINATION_PICKER -> new GameCommand.CancelDestinationPicker();
            case NEW_FLEET_GROUP -> new GameCommand.CancelNewFleetEditor();
            case COLONISATION -> new GameCommand.CancelColonisation();
            case SPACE_COMBAT -> new GameCommand.RetreatFromSpaceCombat();
            case SPACE_COMBAT_RESULT ->
                new GameCommand.EndSpaceBattle(observation.spaceResultBattleId(), observation.spaceResultId());
            case GROUND_ASSIGNMENT -> new GameCommand.StartGroundBattle();
            case GROUND_COMBAT -> new GameCommand.RetreatFromGroundCombat();
            case GROUND_COMBAT_RESULT ->
                new GameCommand.EndGroundBattle(observation.groundResultBattleId(), observation.groundResultId());
            case COMMAND_ROOM,
                    CAMPAIGN_DISK,
                    MAIN_COMPUTER,
                    COLONY_SURFACE,
                    COLONY_INFO,
                    PERSONNEL,
                    SPACE_LOCAL,
                    RESEARCH,
                    INFO_BUY,
                    STAR_MAP,
                    SHIP_INFO,
                    MESSAGES_LOG,
                    FLEET_CONTROL,
                    CARGO_MANIFEST,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR,
                    ALIEN_TALK,
                    ALIEN_SCENE -> decideCampaignNext(observation);
        };
    }

    /**
     * Drives {@code session} for at most {@code maxSteps} until Apollo reaches {@link #DEFAULT_TARGET_INFO_LEVEL} and
     * {@code miningReady} is settled without pending notices.
     */
    public static PolicyRunResult runToUsefulApolloSurvey(PlaySession session, int maxSteps) {
        return runToUsefulApolloSurvey(session, DEFAULT_TARGET_INFO_LEVEL, maxSteps);
    }

    /**
     * Drives {@code session} for at most {@code maxSteps} until Apollo reaches {@code targetInfoLevel} and
     * {@code miningReady} is settled without pending notices.
     */
    public static PolicyRunResult runToUsefulApolloSurvey(PlaySession session, int targetInfoLevel, int maxSteps) {
        Objects.requireNonNull(session, "session");
        if (targetInfoLevel < 10 || targetInfoLevel > 60) {
            throw new IllegalArgumentException("targetInfoLevel must be in 10..60: " + targetInfoLevel);
        }
        if (maxSteps < 1) {
            throw new IllegalArgumentException("maxSteps must be positive: " + maxSteps);
        }

        var history = new ArrayList<String>();
        SessionProjection current = session.gateway().readProjection();
        for (int step = 0; step < maxSteps; step++) {
            if (isGoalReached(current, targetInfoLevel)) {
                return new PolicyRunResult(
                        true, "Reached useful Apollo survey and mining readiness", step, List.copyOf(history), current);
            }
            var observation = PublicObservation.fromProjection(current, history);
            GameCommand next = decideNext(observation, history, targetInfoLevel);
            CommandOutcome outcome = session.gateway()
                    .submit(CommandEnvelope.atRevision(
                            current.sessionId(), current.revision(), CommandSource.HEADLESS, next));
            if (outcome.status() == CommandStatus.REJECTED
                    && next instanceof GameCommand.PlaceFacility pf
                    && isSpatialPlacementRefusal(outcome.detail())) {
                history.add(REJECTED_PLACEMENT_PREFIX + pf.column() + "," + pf.row());
                current = outcome.projection();
                continue;
            }
            history.add(next.getClass().getSimpleName());
            current = outcome.projection();
            if (outcome.status() != CommandStatus.APPLIED) {
                return new PolicyRunResult(
                        false, "Session stopped: " + outcome.detail(), step + 1, List.copyOf(history), current);
            }
        }
        if (isGoalReached(current, targetInfoLevel)) {
            return new PolicyRunResult(
                    true, "Reached useful Apollo survey and mining readiness", maxSteps, List.copyOf(history), current);
        }
        return new PolicyRunResult(
                false, "Budget exhausted at screen " + current.activeScreen(), maxSteps, List.copyOf(history), current);
    }

    /** Returns {@code true} when Apollo has reached {@code targetInfoLevel} and settled without pending notices. */
    public static boolean isGoalReached(SessionProjection projection, int targetInfoLevel) {
        Objects.requireNonNull(projection, "projection");
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        for (KnownBodyView body : active.knownBodies()) {
            if (TARGET_BODY_ID.equals(body.bodyId())) {
                return body.infoLevel() >= targetInfoLevel && body.miningReady();
            }
        }
        return false;
    }

    private static GameCommand decideCampaignNext(PublicObservation obs) {
        if (!obs.campaignActive()) {
            return new GameCommand.RequestExit();
        }
        if (obs.manufacturingEditorOpen()) {
            if (SATELLITE_ID.equals(obs.manufacturingEditorRecipeId())) {
                if (obs.manufacturingEditorStagedQuantity() < 1) {
                    return obs.manufacturingEditorMaxQuantity() < 1
                            ? new GameCommand.CancelManufacturingOrder()
                            : new GameCommand.AdjustManufacturingQuantity(1);
                }
                return new GameCommand.ConfirmManufacturingOrder();
            }
            return new GameCommand.CancelManufacturingOrder();
        }
        if (obs.activeScreen() == NavigationScreen.ALIEN_SCENE) {
            return new GameCommand.DismissAlienScene();
        }
        if (obs.activeScreen() == NavigationScreen.ALIEN_TALK) {
            return obs.alienTalkLocked()
                    ? new GameCommand.AcknowledgeAlienTalkReply()
                    : new GameCommand.AnswerAlienTalk(
                            obs.alienTalkQuestions().isEmpty()
                                    ? 1
                                    : obs.alienTalkQuestions().getFirst());
        }
        if (obs.activeScreen() == NavigationScreen.CAMPAIGN_DISK) {
            return new GameCommand.ReturnToCommandRoom();
        }
        if (obs.activeScreen() == NavigationScreen.SPACE_LOCAL && obs.spaceLocalReplyPending()) {
            return new GameCommand.AcknowledgeLocalReply();
        }
        if (!(obs.pendingNotice() instanceof PendingNoticeView.None)) {
            return acknowledgeNoticeCommand(obs.pendingNotice());
        }
        if (obs.apolloSatellites() > 0) {
            return advanceInCommandRoom(obs);
        }
        if (obs.satelliteStock() > 0) {
            if (obs.activeScreen() != NavigationScreen.STAR_MAP && obs.activeScreen() != NavigationScreen.COLONY_INFO) {
                return new GameCommand.OpenStarMap();
            }
            return new GameCommand.DeployStockSatellite(TARGET_BODY_ID);
        }
        if (obs.satelliteQueue() > 0) {
            return advanceInCommandRoom(obs);
        }
        if (!"DONE".equals(obs.satelliteKnowledge())) {
            if (!obs.developerAppointed()) {
                return obs.activeScreen() == NavigationScreen.PERSONNEL
                        ? new GameCommand.HireCandidate(DEVELOPER_CANDIDATE_ID)
                        : new GameCommand.OpenPersonnel();
            }
            if (!SATELLITE_ID.equals(obs.activeResearchId())) {
                return obs.activeScreen() == NavigationScreen.RESEARCH
                        ? new GameCommand.ToggleResearch(SATELLITE_ID)
                        : new GameCommand.OpenResearch();
            }
            return advanceInCommandRoom(obs);
        }
        if (obs.detoxin() < SATELLITE_DETOXIN && !obs.homeDerrickPresent()) {
            if (!obs.builderAppointed()) {
                return obs.activeScreen() == NavigationScreen.PERSONNEL
                        ? new GameCommand.HireCandidate(BUILDER_CANDIDATE_ID)
                        : new GameCommand.OpenPersonnel();
            }
            return obs.activeScreen() == NavigationScreen.COLONY_SURFACE
                    ? new GameCommand.PlaceFacility(
                            "derrick", HOME_BODY_ID, obs.nextDerrickCol(), obs.nextDerrickRow(), false)
                    : new GameCommand.OpenColonySurface();
        }
        if (obs.credits() < SATELLITE_CREDITS
                || obs.detoxin() < SATELLITE_DETOXIN
                || obs.energon() < SATELLITE_ENERGON
                || obs.kremir() < SATELLITE_KREMIR
                || obs.lepitium() < SATELLITE_LEPITIUM) {
            return advanceInCommandRoom(obs);
        }
        return obs.activeScreen() == NavigationScreen.INFO_BUY
                ? new GameCommand.OpenManufacturingEditor(SATELLITE_ID)
                : new GameCommand.OpenInfoBuy();
    }

    private static GameCommand advanceInCommandRoom(PublicObservation obs) {
        if (obs.activeScreen() != NavigationScreen.COMMAND_ROOM) {
            return new GameCommand.ReturnToCommandRoom();
        }
        if (obs.opportunityCounter() < 100 && !obs.owedHourPending()) {
            return new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED);
        }
        return new GameCommand.AdvanceOpportunity(Phase.WAITING);
    }

    static GameCommand acknowledgeNoticeCommand(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.IdeaReady(String id, String _) -> new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.CourseCompleted(String id, StaffRole _) -> new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.CivilNotice(String id, String _, String _, LocalisedText _, boolean _) ->
                new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String name) ->
                new GameCommand.AcknowledgeDiscoveryNaming(id, name);
            case PendingNoticeView.LocalJobReturned(String id, String _, LocalisedText _) ->
                new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.ResearchCompleted(String id, String _) -> new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.ResearchAdvisory(String id, String _, int _) ->
                new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.MoonExploration(String id, String _, boolean _, String _) ->
                new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.ReconNotice(String id, String _, String _, LocalisedText _, String _) ->
                new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.SatelliteTheft(String id, LocalisedText _) -> new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.FirstContact(
                    String id,
                    String _,
                    LocalisedText _,
                    String _,
                    String _,
                    LocalisedText _) -> new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.StoryMessageLine(String id, int _, String _) ->
                new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.ColonyFounded(String id, String _, String _) ->
                new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.CampaignAlert(String id, String _, String _, String _, LocalisedText _) ->
                new GameCommand.AcknowledgeNotice(id);
            case PendingNoticeView.None _ -> throw new IllegalStateException("No pending notice to acknowledge");
        };
    }

    private static int[] selectDerrickCandidate(List<FacilityView> homeFacilities, List<String> publicHistory) {
        Set<String> rejected = new HashSet<>();
        for (String entry : publicHistory) {
            if (entry.startsWith(REJECTED_PLACEMENT_PREFIX)) {
                rejected.add(entry.substring(REJECTED_PLACEMENT_PREFIX.length()));
            }
        }
        int[] rowOrder = buildRowScanOrder();
        for (int row : rowOrder) {
            for (int col = 1; col <= 58; col++) {
                if (rejected.contains(col + "," + row)) {
                    continue;
                }
                if (!overlapsConservativeFootprints(col, row, 3, 2, homeFacilities)) {
                    return new int[] {col, row};
                }
            }
        }
        return new int[] {1, 16};
    }

    private static int[] buildRowScanOrder() {
        int[] rows = new int[35];
        int idx = 0;
        for (int r = 16; r <= 35; r++) {
            rows[idx++] = r;
        }
        for (int r = 1; r <= 15; r++) {
            rows[idx++] = r;
        }
        return rows;
    }

    private static boolean overlapsConservativeFootprints(
            int col, int row, int width, int height, List<FacilityView> homeFacilities) {
        int right = col + width;
        int bottom = row + height;
        for (FacilityView existing : homeFacilities) {
            int ex0 = existing.column();
            int ey0 = existing.row();
            int ex1 = ex0 + 6;
            int ey1 = ey0 + 4;
            if (col < ex1 && right > ex0 && row < ey1 && bottom > ey0) {
                return true;
            }
        }
        return false;
    }

    static boolean isSpatialPlacementRefusal(String detail) {
        if (detail == null) {
            return false;
        }
        String upper = detail.toUpperCase(Locale.ROOT);
        return upper.contains("TERRAIN_BLOCKED") || upper.contains("SITE_OCCUPIED");
    }
}
