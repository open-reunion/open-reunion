package org.openreunion.headless;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.model.HeroId;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Bounded public-history policy driving an ordinary funded New Game through the first elapsed hour using only redacted
 * {@link SessionProjection} observations and its own public command history.
 */
public final class OpeningCampaignPolicy {

    private OpeningCampaignPolicy() {}

    /** Redacted player-visible observation extracted solely from public session output. */
    public record PublicObservation(
            NavigationScreen activeScreen,
            boolean campaignActive,
            PendingNoticeView pendingNotice,
            int opportunityCounter,
            boolean owedHourPending,
            boolean alienTalkLocked,
            List<Integer> alienTalkQuestions,
            long spaceResultBattleId,
            long spaceResultId,
            long groundResultBattleId,
            long groundResultId) {
        public PublicObservation {
            Objects.requireNonNull(activeScreen, "activeScreen");
            Objects.requireNonNull(pendingNotice, "pendingNotice");
            Objects.requireNonNull(alienTalkQuestions, "alienTalkQuestions");
            if (opportunityCounter < 0) {
                throw new IllegalArgumentException("opportunityCounter cannot be negative: " + opportunityCounter);
            }
            alienTalkQuestions = List.copyOf(alienTalkQuestions);
        }

        /** Preserves 5-argument construction for callers outside Alien Talk or space-result flows. */
        public PublicObservation(
                NavigationScreen activeScreen,
                boolean campaignActive,
                PendingNoticeView pendingNotice,
                int opportunityCounter,
                boolean owedHourPending) {
            this(
                    activeScreen,
                    campaignActive,
                    pendingNotice,
                    opportunityCounter,
                    owedHourPending,
                    false,
                    List.of(),
                    0L,
                    0L,
                    0L,
                    0L);
        }

        /** Preserves 7-argument construction for callers outside combat-result flows. */
        public PublicObservation(
                NavigationScreen activeScreen,
                boolean campaignActive,
                PendingNoticeView pendingNotice,
                int opportunityCounter,
                boolean owedHourPending,
                boolean alienTalkLocked,
                List<Integer> alienTalkQuestions) {
            this(
                    activeScreen,
                    campaignActive,
                    pendingNotice,
                    opportunityCounter,
                    owedHourPending,
                    alienTalkLocked,
                    alienTalkQuestions,
                    0L,
                    0L,
                    0L,
                    0L);
        }

        /** Preserves 9-argument construction for callers outside ground-result flows. */
        public PublicObservation(
                NavigationScreen activeScreen,
                boolean campaignActive,
                PendingNoticeView pendingNotice,
                int opportunityCounter,
                boolean owedHourPending,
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
                    alienTalkLocked,
                    alienTalkQuestions,
                    spaceResultBattleId,
                    spaceResultId,
                    0L,
                    0L);
        }

        /** Builds a public observation from a {@link SessionProjection} without inspecting privileged state. */
        public static PublicObservation fromProjection(SessionProjection projection) {
            Objects.requireNonNull(projection, "projection");
            if (projection.campaign() instanceof CampaignView.Active active) {
                boolean alienTalkLocked = false;
                List<Integer> alienTalkQuestions = List.of();
                if (active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk) {
                    alienTalkLocked = talk.locked();
                    alienTalkQuestions = talk.questions();
                }
                var result = active.economy().spaceCombat().result();
                var groundResult = active.economy().groundCombat().result();
                return new PublicObservation(
                        projection.activeScreen(),
                        true,
                        active.pendingNotice(),
                        active.opportunityCounter(),
                        active.owedHourPending(),
                        alienTalkLocked,
                        alienTalkQuestions,
                        result.active() ? result.battleId() : 0L,
                        result.active() ? result.resultId() : 0L,
                        groundResult.active() ? groundResult.battleId() : 0L,
                        groundResult.active() ? groundResult.resultId() : 0L);
            }
            return new PublicObservation(projection.activeScreen(), false, new PendingNoticeView.None(), 0, false);
        }
    }

    /** Result of running the bounded policy against a {@link PlaySession}. */
    public record PolicyRunResult(
            boolean goalReached,
            String summary,
            int stepsUsed,
            List<String> publicHistory,
            SessionProjection finalProjection) {}

    /** Chooses the next {@link GameCommand} from public observations and public history alone. */
    public static GameCommand decideNext(SessionProjection projection, List<String> publicHistory) {
        return decideNext(PublicObservation.fromProjection(projection), publicHistory);
    }

    /** Chooses the next {@link GameCommand} from redacted public fields and public history alone. */
    public static GameCommand decideNext(PublicObservation observation, List<String> publicHistory) {
        Objects.requireNonNull(observation, "observation");
        Objects.requireNonNull(publicHistory, "publicHistory");

        return switch (observation.activeScreen()) {
            case ENTRY_MENU -> new GameCommand.OpenNewGameSetup();
            case NEW_GAME_SETUP -> new GameCommand.AdvanceFromNewGameSetup();
            case HERO_SELECTION -> new GameCommand.SelectHero(HeroId.HERO_ONE);
            case COMMAND_ROOM -> {
                if (observation.campaignActive()) {
                    if (observation.pendingNotice() instanceof PendingNoticeView.IdeaReady(String noticeId, String _)) {
                        yield new GameCommand.AcknowledgeNotice(noticeId);
                    }
                    if (observation.opportunityCounter() < 100 && !observation.owedHourPending()) {
                        yield new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED);
                    }
                    yield new GameCommand.AdvanceOpportunity(Phase.WAITING);
                }
                yield new GameCommand.RequestExit();
            }
            case CAMPAIGN_DISK,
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
                    MAIN_COMPUTER,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR -> new GameCommand.ReturnToCommandRoom();
            case DESTINATION_PICKER -> new GameCommand.CancelDestinationPicker();
            case NEW_FLEET_GROUP -> new GameCommand.CancelNewFleetEditor();
            case COLONISATION -> new GameCommand.CancelColonisation();
            case ALIEN_SCENE -> new GameCommand.DismissAlienScene();
            case SPACE_COMBAT -> new GameCommand.RetreatFromSpaceCombat();
            case SPACE_COMBAT_RESULT ->
                new GameCommand.EndSpaceBattle(observation.spaceResultBattleId(), observation.spaceResultId());
            case GROUND_ASSIGNMENT -> new GameCommand.StartGroundBattle();
            case GROUND_COMBAT -> new GameCommand.RetreatFromGroundCombat();
            case GROUND_COMBAT_RESULT ->
                new GameCommand.EndGroundBattle(observation.groundResultBattleId(), observation.groundResultId());
            case ALIEN_TALK ->
                observation.alienTalkLocked()
                        ? new GameCommand.AcknowledgeAlienTalkReply()
                        : new GameCommand.AnswerAlienTalk(
                                observation.alienTalkQuestions().isEmpty()
                                        ? 1
                                        : observation.alienTalkQuestions().getFirst());
            case MEDIA_BOOTSTRAP, ENTRY_DISK, DEFEAT_ENDING, VICTORY_ENDING, EXITED -> new GameCommand.RequestExit();
        };
    }

    /** Executes the policy for at most {@code maxSteps} until at least one hour has elapsed in the Command Room. */
    public static PolicyRunResult runToFirstHour(PlaySession session, int maxSteps) {
        Objects.requireNonNull(session, "session");
        if (maxSteps < 1) {
            throw new IllegalArgumentException("maxSteps must be positive: " + maxSteps);
        }
        var history = new ArrayList<String>();
        SessionProjection current = session.gateway().readProjection();
        for (int step = 0; step < maxSteps; step++) {
            if (current.campaign() instanceof CampaignView.Active active
                    && active.elapsedHours() >= 1
                    && active.pendingNotice() instanceof PendingNoticeView.None) {
                return new PolicyRunResult(
                        true, "Reached first settled campaign hour", step, List.copyOf(history), current);
            }
            GameCommand next = decideNext(current, history);
            history.add(next.getClass().getSimpleName());
            CommandOutcome outcome = session.gateway()
                    .submit(CommandEnvelope.atRevision(
                            current.sessionId(), current.revision(), CommandSource.HEADLESS, next));
            current = outcome.projection();
            if (outcome.status() == CommandStatus.SESSION_FAULTED || outcome.status() == CommandStatus.TERMINAL) {
                return new PolicyRunResult(
                        false, "Session stopped: " + outcome.detail(), step + 1, List.copyOf(history), current);
            }
        }
        if (current.campaign() instanceof CampaignView.Active active
                && active.elapsedHours() >= 1
                && active.pendingNotice() instanceof PendingNoticeView.None) {
            return new PolicyRunResult(
                    true, "Reached first settled campaign hour", maxSteps, List.copyOf(history), current);
        }
        return new PolicyRunResult(
                false, "Budget exhausted at screen " + current.activeScreen(), maxSteps, List.copyOf(history), current);
    }
}
