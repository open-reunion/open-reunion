package org.openreunion.spacelocal;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreKind;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;
import org.openreunion.politics.Politics;
import org.openreunion.random.SemanticRandom;
import org.openreunion.spacelocal.LocalJobReturnEvent.GrantedItem;
import org.openreunion.spacelocal.LocalJobReturnEvent.GrantedOre;
import org.openreunion.spacelocal.LocalJobReturnEvent.GrantedReward;
import org.openreunion.spacelocal.PirateDealDefinition.ItemReward;
import org.openreunion.spacelocal.PirateDealDefinition.OreReward;
import org.openreunion.spacelocal.PirateDealDefinition.Reward;
import org.openreunion.stores.Stores;
import org.openreunion.time.GameDate;
import org.openreunion.treasury.Treasury;

/**
 * Authoritative Space Local owner tracking actor availability, the twelve story flags, active job timers, activated
 * Pirate deal windows, and the currently open actor choice or post-answer locked reply.
 */
public final class SpaceLocalState {
    private static final Politics NO_CONTACTS = new Politics(List.of(), List.of());

    private static final int[] SPY_FACTION_FEE_MULTIPLIERS = {1, 1, 5, 3, 2, 1, 10, 8, 7, 5, 1, 15};
    private static final int[] SPY_REPORT_BASE_PRICES = {10_000, 14_000, 20_000, 7_000};
    private static final long[] PIRATE_DEAL_PRICES = {10_000L, 50_000L, 100_000L};

    private static final Map<LocalActor, Map<Integer, List<Integer>>> MENU_DEFS = buildMenuDefs();
    private static final Map<LocalActor, int[]> QUESTION_REPLY_CODES = buildQuestionReplyCodes();
    private static final Map<LocalActor, int[]> REPLY_NEXT_MENU_CODES = buildReplyNextMenuCodes();

    private final EnumMap<LocalActor, Integer> availability;
    private final EnumSet<SpaceLocalFlag> localFlags;
    private final EnumMap<LocalActor, ActiveLocalJob> activeJobs;
    private final List<PirateDealWindow> windowComponentStamps;
    private PendingLocalOffer pendingOffer;

    private SpaceLocalState(
            Map<LocalActor, Integer> availability,
            Set<SpaceLocalFlag> localFlags,
            List<ActiveLocalJob> activeJobs,
            List<PirateDealWindow> windowComponentStamps,
            PendingLocalOffer pendingOffer) {
        Objects.requireNonNull(availability, "availability");
        Objects.requireNonNull(localFlags, "localFlags");
        Objects.requireNonNull(activeJobs, "activeJobs");
        Objects.requireNonNull(windowComponentStamps, "windowComponentStamps");
        this.availability = new EnumMap<>(LocalActor.class);
        for (LocalActor actor : LocalActor.values()) {
            Integer val = availability.get(actor);
            if (val == null || val < 0 || val > 3) {
                throw new IllegalArgumentException("Missing or invalid availability for " + actor);
            }
            this.availability.put(actor, val);
        }
        this.localFlags = EnumSet.noneOf(SpaceLocalFlag.class);
        for (SpaceLocalFlag flag : localFlags) {
            this.localFlags.add(Objects.requireNonNull(flag, "localFlag"));
        }
        this.activeJobs = new EnumMap<>(LocalActor.class);
        for (ActiveLocalJob job : activeJobs) {
            Objects.requireNonNull(job, "job");
            if (this.activeJobs.putIfAbsent(job.actor(), job) != null) {
                throw new IllegalArgumentException("Duplicate active job for " + job.actor());
            }
        }
        if (!windowComponentStamps.isEmpty()
                && windowComponentStamps.size() != PirateDealCatalogue.all().size()) {
            throw new IllegalArgumentException("windowComponentStamps must be empty or contain 10 deal windows, got "
                    + windowComponentStamps.size());
        }
        this.windowComponentStamps = new ArrayList<>(windowComponentStamps);
        if (pendingOffer != null) {
            validatePendingOffer(pendingOffer);
        }
        this.pendingOffer = pendingOffer;
    }

    /** Creates standard initial Space Local state matching a fresh campaign start. */
    public static SpaceLocalState initial() {
        var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
        for (LocalActor actor : LocalActor.values()) {
            avail.put(
                    actor,
                    (actor == LocalActor.SPY_HUNTER || actor == LocalActor.INFORMER || actor == LocalActor.BARTENDER)
                            ? 0
                            : 1);
        }
        return new SpaceLocalState(avail, UnmodifiableEnumSet.empty(SpaceLocalFlag.class), List.of(), List.of(), null);
    }

    /** Restores Space Local state with full detached validation and zero random draws. */
    public static SpaceLocalState restore(
            Map<LocalActor, Integer> availability,
            Set<SpaceLocalFlag> localFlags,
            List<ActiveLocalJob> activeJobs,
            List<PirateDealWindow> windowComponentStamps,
            Optional<PendingLocalOffer> pendingOffer) {
        return new SpaceLocalState(
                availability, localFlags, activeJobs, windowComponentStamps, pendingOffer.orElse(null));
    }

    public int availability(LocalActor actor) {
        return availability.get(Objects.requireNonNull(actor, "actor"));
    }

    public Map<LocalActor, Integer> availabilityMap() {
        return UnmodifiableEnumMap.copyOf(LocalActor.class, availability);
    }

    public void setAvailability(LocalActor actor, int state) {
        Objects.requireNonNull(actor, "actor");
        if (state < 0 || state > 3) {
            throw new IllegalArgumentException("Invalid availability state: " + state);
        }
        availability.put(actor, state);
    }

    public boolean flag(SpaceLocalFlag flag) {
        Objects.requireNonNull(flag, "flag");
        return localFlags.contains(flag);
    }

    public void setFlag(SpaceLocalFlag flag, boolean value) {
        Objects.requireNonNull(flag, "flag");
        if (value) {
            localFlags.add(flag);
        } else {
            localFlags.remove(flag);
        }
    }

    /** Returns an immutable snapshot of all active Space Local progression flags. */
    public Set<SpaceLocalFlag> localFlags() {
        return UnmodifiableEnumSet.copyOf(SpaceLocalFlag.class, localFlags);
    }

    public Optional<ActiveLocalJob> activeJob(LocalActor actor) {
        return Optional.ofNullable(activeJobs.get(Objects.requireNonNull(actor, "actor")));
    }

    public List<ActiveLocalJob> activeJobs() {
        var ordered = new ArrayList<ActiveLocalJob>(activeJobs.size());
        for (LocalActor actor : LocalActor.values()) {
            ActiveLocalJob job = activeJobs.get(actor);
            if (job != null) {
                ordered.add(job);
            }
        }
        return List.copyOf(ordered);
    }

    public List<PirateDealWindow> windowComponentStamps() {
        return List.copyOf(windowComponentStamps);
    }

    public Optional<PendingLocalOffer> pendingOffer() {
        return Optional.ofNullable(pendingOffer);
    }

    /** Returns whether {@code actor} is presently available and not away on a job timer. */
    public boolean isSelectable(LocalActor actor) {
        int state = availability(actor);
        ActiveLocalJob job = activeJobs.get(actor);
        boolean timerZero = job == null || job.timerHours() == 0;
        return (state == 0 || state == 2) && timerZero;
    }

    /**
     * Opens one Space Local dialogue for {@code actor} using live faction {@code politics} to evaluate hostility-gated
     * dialogue menus without drawing random numbers or mutating Treasury.
     */
    public PendingLocalOffer openActor(
            LocalActor actor,
            GameDate currentDate,
            Set<Integer> activeRaces,
            boolean leagueSystemsOpen,
            Politics politics) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(currentDate, "currentDate");
        Objects.requireNonNull(activeRaces, "activeRaces");
        Objects.requireNonNull(politics, "politics");
        if (pendingOffer != null) {
            throw new IllegalStateException("Space Local dialogue is already open for " + pendingOffer.actor());
        }
        if (!isSelectable(actor)) {
            throw new IllegalStateException("Space Local actor is not available: " + actor);
        }

        int activeDeal = findActiveDeal(windowComponentStamps, currentDate);
        int menuIndex = pickInitialMenu(actor, activeRaces, leagueSystemsOpen, politics, activeDeal);
        List<Integer> questions = buildMenuQuestions(actor, menuIndex, activeRaces);
        pendingOffer = new PendingLocalOffer(actor, menuIndex, questions, false, 0, 0, 0, 0, 0L, 0, activeDeal);
        return pendingOffer;
    }

    /** Answers a question before any faction contacts have been established. */
    public SpaceLocalChoiceResult chooseQuestion(
            int questionId, Treasury treasury, GameDate currentDate, SemanticRandom random) {
        return chooseQuestion(questionId, treasury, currentDate, random, NO_CONTACTS);
    }

    /** Applies an admitted choice using current faction relations and locks the reply until acknowledgement. */
    public SpaceLocalChoiceResult chooseQuestion(
            int questionId, Treasury treasury, GameDate currentDate, SemanticRandom random, Politics politics) {
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(treasury, "treasury");
        Objects.requireNonNull(currentDate, "currentDate");
        Objects.requireNonNull(random, "random");
        if (pendingOffer == null || pendingOffer.replied()) {
            throw new IllegalStateException("No unanswered Space Local menu is open");
        }
        if (!pendingOffer.questions().contains(questionId)) {
            throw new IllegalArgumentException(
                    "Question " + questionId + " is not admitted in menu " + pendingOffer.menuIndex());
        }

        LocalActor actor = pendingOffer.actor();
        int[] replyCodesByQuestion = QUESTION_REPLY_CODES.get(actor);
        var answer = new AnswerState(replyCodesByQuestion[questionId - 1], pendingOffer);

        switch (actor) {
            case SPY_HUNTER -> applySpyHunterAnswer(questionId, answer);
            case SPY -> applySpyAnswer(questionId, treasury, random, answer);
            case UNDORLING -> setFlag(SpaceLocalFlag.UNDORLING_PATRON_SPOKEN, true);
            case INFORMER -> applyInformerAnswer(questionId, treasury);
            case ERAN -> applyEranAnswer(questionId, random);
            case BARTENDER -> applyBartenderAnswer(questionId, treasury, politics, answer);
            case BOUNTY_HUNTER -> applyBountyHunterAnswer(questionId, treasury, random);
            case UNCLASSIFIED_CONTACT -> {}
            case PIRATE -> applyPirateAnswer(questionId, treasury, currentDate, random, answer);
            case MKA_CONTACT -> applyMkaContactAnswer(questionId, treasury);
        }

        if (answer.spyPendingQuote != null && questionId != 23) {
            // Preserve the Spy quote cleanly in the active job carrier until accept or leave.
            activeJobs.put(LocalActor.SPY, answer.spyPendingQuote);
        }

        int[] nextMenuByReply = REPLY_NEXT_MENU_CODES.get(actor);
        int nextMenuIndex = (answer.replyLine >= 1 && answer.replyLine <= nextMenuByReply.length)
                ? nextMenuByReply[answer.replyLine - 1]
                : 0;

        pendingOffer = new PendingLocalOffer(
                actor,
                pendingOffer.menuIndex(),
                pendingOffer.questions(),
                true,
                questionId,
                answer.replyLine,
                nextMenuIndex,
                answer.quotedTargetFactionOrdinal,
                answer.offerPrice,
                answer.replyVariant,
                pendingOffer.activeDealIndex());
        return new SpaceLocalChoiceResult(
                actor, questionId, answer.replyLine, nextMenuIndex, true, answer.offerPrice, answer.replyVariant);
    }

    private void applySpyHunterAnswer(int questionId, AnswerState answer) {
        if (questionId == 1) {
            setFlag(SpaceLocalFlag.SPY_HUNTER_INTRODUCED, true);
        } else if (questionId == 2) {
            answer.replyLine = flag(SpaceLocalFlag.SPY_CONTACTED) ? 6 : 4;
        } else if (questionId == 4) {
            setAvailability(LocalActor.SPY, 1);
        }
    }

    private void applySpyAnswer(int questionId, Treasury treasury, SemanticRandom random, AnswerState answer) {
        if (questionId == 8) {
            setFlag(SpaceLocalFlag.SPY_CONTACTED, true);
        } else if (questionId == 5) {
            treasury.adjustSigned(-30_000L);
        } else if (questionId == 6) {
            treasury.adjustSigned(-40_000L);
        } else if (questionId == 7) {
            treasury.adjustSigned(-50_000L);
        } else {
            int selectedTargetFactionOrdinal = switch (questionId) {
                case 10 -> 3;
                case 11 -> 4;
                case 12 -> 5;
                case 13 -> 6;
                case 15 -> 7;
                case 16 -> 8;
                case 17 -> 9;
                case 18 -> 10;
                case 26 -> 12;
                default -> 0;
            };
            if (selectedTargetFactionOrdinal != 0) {
                answer.quotedTargetFactionOrdinal = selectedTargetFactionOrdinal;
            } else if (questionId == 23) {
                if (!(activeJobs.get(LocalActor.SPY) instanceof ActiveLocalJob.SpyAssignment quote)) {
                    throw new IllegalStateException("Accepting a Spy quote requires an active SpyAssignment quote");
                }
                treasury.adjustSigned(-answer.offerPrice);
                int duration = 100 + random.nextWord(100);
                activeJobs.put(LocalActor.SPY, quote.withTimerHours(duration));
            }
        }
        if (answer.replyLine > 9
                && answer.replyLine < 14
                && answer.quotedTargetFactionOrdinal >= 1
                && answer.quotedTargetFactionOrdinal <= SPY_FACTION_FEE_MULTIPLIERS.length) {
            answer.offerPrice = (long) SPY_FACTION_FEE_MULTIPLIERS[answer.quotedTargetFactionOrdinal - 1]
                    * (long) SPY_REPORT_BASE_PRICES[answer.replyLine - 10];
            SpyReportKind reportKind = switch (answer.replyLine) {
                case 10 -> SpyReportKind.POLITICAL;
                case 11 -> SpyReportKind.ARMY;
                case 12 -> SpyReportKind.GARRISON;
                case 13 -> SpyReportKind.WEAPONS;
                default -> throw new IllegalStateException("Unexpected Spy replyLine: " + answer.replyLine);
            };
            answer.spyPendingQuote = new ActiveLocalJob.SpyAssignment(0, answer.quotedTargetFactionOrdinal, reportKind);
            answer.replyVariant = random.nextWord(2);
        }
    }

    private void applyInformerAnswer(int questionId, Treasury treasury) {
        if (questionId == 3) {
            treasury.adjustSigned(-500L);
        } else if (questionId == 5) {
            setFlag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID, true);
            treasury.adjustSigned(-500L);
        }
    }

    private void applyEranAnswer(int questionId, SemanticRandom random) {
        if (questionId == 5) {
            setFlag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED, true);
            activeJobs.put(
                    LocalActor.ERAN,
                    new ActiveLocalJob.EranMission(100 + random.nextWord(100), EranMissionTarget.LISONIAN));
        } else if (questionId == 6) {
            setFlag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED, true);
            activeJobs.put(
                    LocalActor.ERAN,
                    new ActiveLocalJob.EranMission(100 + random.nextWord(100), EranMissionTarget.UNDORLING));
        }
    }

    private void applyBartenderAnswer(int questionId, Treasury treasury, Politics politics, AnswerState answer) {
        if (questionId == 6 || questionId == 15) {
            answer.replyLine = bartenderNews(politics);
        } else if (questionId == 8 || questionId == 10) {
            setFlag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, true);
        } else if (questionId == 11) {
            setFlag(SpaceLocalFlag.BARTENDER_PIRATE_HINT_GIVEN, true);
        } else if (questionId == 13) {
            setFlag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID, true);
            treasury.adjustSigned(-5_000L);
        }
    }

    private void applyBountyHunterAnswer(int questionId, Treasury treasury, SemanticRandom random) {
        setFlag(SpaceLocalFlag.BOUNTY_HUNTER_MET, true);
        if (questionId == 4 || questionId == 6) {
            treasury.adjustSigned(-100_000L);
            activeJobs.put(LocalActor.BOUNTY_HUNTER, new ActiveLocalJob.BountyHunt(100 + random.nextWord(100)));
        } else if (questionId == 5) {
            setFlag(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED, true);
        }
    }

    private void applyPirateAnswer(
            int questionId, Treasury treasury, GameDate currentDate, SemanticRandom random, AnswerState answer) {
        if (questionId == 2) {
            setFlag(SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED, true);
            startDealWindows(currentDate);
        } else if (questionId == 5) {
            int activeDeal = findActiveDeal(windowComponentStamps, currentDate);
            if (activeDeal < 1) {
                throw new IllegalStateException("Pirate half deal requires an active window");
            }
            answer.replyLine = 6;
            activeJobs.put(
                    LocalActor.PIRATE, new ActiveLocalJob.PirateDeal(100 + random.nextWord(100), activeDeal, true));
        } else if (questionId == 6 || questionId == 7 || questionId == 8) {
            int activeDeal = findActiveDeal(windowComponentStamps, currentDate);
            if (activeDeal >= 1) {
                int kind = PirateDealCatalogue.byIndex(activeDeal).requirementKind();
                if (kind < (questionId - 4)) {
                    answer.replyLine = 6;
                    treasury.adjustSigned(-PIRATE_DEAL_PRICES[questionId - 6]);
                    activeJobs.put(
                            LocalActor.PIRATE,
                            new ActiveLocalJob.PirateDeal(100 + random.nextWord(100), activeDeal, false));
                }
            }
        }
    }

    private void applyMkaContactAnswer(int questionId, Treasury treasury) {
        if (questionId == 3) {
            treasury.adjustSigned(-100_000L);
        } else if (questionId == 4) {
            treasury.adjustSigned(-150_000L);
        } else if (questionId == 5) {
            treasury.adjustSigned(-200_000L);
        } else if (questionId == 8) {
            setAvailability(LocalActor.MKA_CONTACT, 1);
        } else if (questionId == 9 || questionId == 10) {
            setFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED, true);
            setAvailability(LocalActor.MKA_CONTACT, 1);
        }
    }

    private static final class AnswerState {
        private int replyLine;
        private int quotedTargetFactionOrdinal;
        private long offerPrice;
        private int replyVariant;
        private ActiveLocalJob.SpyAssignment spyPendingQuote;

        private AnswerState(int replyLine, PendingLocalOffer offer) {
            this.replyLine = replyLine;
            this.quotedTargetFactionOrdinal = offer.quotedTargetFactionOrdinal();
            this.offerPrice = offer.offerPrice();
            this.replyVariant = offer.replyVariant();
        }
    }

    private static int bartenderNews(Politics politics) {
        if (unmet(politics, Factions.JAANOSIAN)) {
            return 7;
        }
        if (unmet(politics, Factions.KALL) || unmet(politics, Factions.PHELONIAN)) {
            return 8;
        }
        return 3;
    }

    private static boolean unmet(Politics politics, FactionId faction) {
        return politics.faction(faction)
                .map(Politics.Faction::relation)
                .orElse(FactionRelation.UNCONTACTED)
                .isUncontacted();
    }

    /** Acknowledges the currently locked Space Local reply, advancing to {@code nextMenuIndex} or closing dialogue. */
    public Optional<PendingLocalOffer> acknowledgeReply() {
        return acknowledgeReply(Set.of());
    }

    /**
     * Acknowledges the currently locked Space Local reply with live active Spy topic race numbers, advancing to
     * {@code nextMenuIndex} or closing dialogue.
     */
    public Optional<PendingLocalOffer> acknowledgeReply(Set<Integer> activeRaces) {
        Objects.requireNonNull(activeRaces, "activeRaces");
        if (pendingOffer == null || !pendingOffer.replied()) {
            throw new IllegalStateException("No locked Space Local reply is awaiting acknowledgement");
        }
        if (pendingOffer.nextMenuIndex() == 0) {
            pendingOffer = null;
            return Optional.empty();
        }
        int nextMenu = pendingOffer.nextMenuIndex();
        LocalActor actor = pendingOffer.actor();
        List<Integer> nextQuestions = buildMenuQuestions(actor, nextMenu, activeRaces);
        pendingOffer = new PendingLocalOffer(
                actor,
                nextMenu,
                nextQuestions,
                false,
                0,
                0,
                0,
                pendingOffer.quotedTargetFactionOrdinal(),
                pendingOffer.offerPrice(),
                0,
                pendingOffer.activeDealIndex());
        return Optional.of(pendingOffer);
    }

    /** Leaves an unanswered Space Local menu cleanly without mutating campaign state. */
    public void exitUnansweredMenu() {
        if (pendingOffer == null || pendingOffer.replied()) {
            throw new IllegalStateException("Cannot exit without an unanswered Space Local menu");
        }
        pendingOffer = null;
    }

    /** Removes a completed job entry after all hourly return modals finish. */
    public void clearActiveJob(LocalActor actor) {
        activeJobs.remove(Objects.requireNonNull(actor, "actor"));
    }

    /**
     * Advances Space Local hourly job timers and emits deal-opening announcements in deterministic actor and deal
     * order.
     */
    public List<LocalJobReturnEvent> advanceHourly(GameDate currentDate, Stores stores, SemanticRandom random) {
        Objects.requireNonNull(currentDate, "currentDate");
        Objects.requireNonNull(stores, "stores");
        Objects.requireNonNull(random, "random");

        var events = new ArrayList<LocalJobReturnEvent>();
        for (LocalActor actor : LocalActor.values()) {
            int state = availability(actor);
            if (state != 0 && state != 2) {
                continue;
            }
            ActiveLocalJob job = activeJobs.get(actor);
            if (job == null || job.timerHours() <= 0) {
                continue;
            }
            int nextTimer = job.timerHours() - 1;
            if (nextTimer > 0) {
                activeJobs.put(actor, job.withTimerHours(nextTimer));
                continue;
            }
            if (job instanceof ActiveLocalJob.SpyAssignment spyJob) {
                activeJobs.put(LocalActor.SPY, spyJob.withTimerHours(0));
                events.add(new LocalJobReturnEvent.SpyReportReady(spyJob.targetFactionOrdinal(), spyJob.reportKind()));
                continue;
            }
            activeJobs.remove(actor);
            switch (job) {
                case ActiveLocalJob.SpyAssignment _ -> {}
                case ActiveLocalJob.EranMission eranJob ->
                    events.add(new LocalJobReturnEvent.EranReturned(eranJob.target()));
                case ActiveLocalJob.BountyHunt _ -> {
                    setAvailability(LocalActor.BOUNTY_HUNTER, 1);
                    events.add(new LocalJobReturnEvent.BountyReturned());
                }
                case ActiveLocalJob.PirateDeal pirateJob -> {
                    boolean half = pirateJob.halfShare();
                    int dealIdx = pirateJob.dealIndex();
                    PirateDealDefinition def = PirateDealCatalogue.byIndex(dealIdx);
                    int draw = random.nextWord(100);
                    if (draw < def.chancePercent()) {
                        int divisor = half ? 2 : 1;
                        var rewards = new ArrayList<GrantedReward>(def.rewards().size());
                        for (Reward r : def.rewards()) {
                            int qty = r.quantity() / divisor;
                            if (qty == 0) {
                                continue;
                            }
                            switch (r) {
                                case OreReward(OreKind ore, int _) -> {
                                    stores.addOreWrapped(stores.homeBody(), ore, qty);
                                    rewards.add(new GrantedOre(ore, qty));
                                }
                                case ItemReward(ItemId item, int _) -> {
                                    stores.addItems(item, qty);
                                    rewards.add(new GrantedItem(item, qty));
                                }
                            }
                        }
                        events.add(new LocalJobReturnEvent.PirateDealSucceeded(dealIdx, half, rewards));
                    } else {
                        events.add(new LocalJobReturnEvent.PirateDealFailed(dealIdx));
                    }
                    if (dealIdx - 1 < windowComponentStamps.size()) {
                        windowComponentStamps.set(
                                dealIdx - 1,
                                windowComponentStamps.get(dealIdx - 1).consumed());
                    }
                }
            }
        }

        for (int k = 1; k <= windowComponentStamps.size(); k++) {
            PirateDealWindow w = windowComponentStamps.get(k - 1);
            if (w.startYear() == currentDate.year()
                    && w.startMonth() == currentDate.month()
                    && w.startDay() == currentDate.day()
                    && w.startHour() == currentDate.hour()) {
                if (random.nextWord(3) < 4) {
                    events.add(new LocalJobReturnEvent.DealOpened(k));
                }
            }
        }
        return List.copyOf(events);
    }

    /** Computes the 32-bit chronological comparison key {@code (((year * 20 + month) * 40 + day) * 30) + hour}. */
    public static int dateToHours(int year, int month, int day, int hour) {
        int v = (year * 20) + month;
        v = (v * 40) + day;
        v = (v * 30) + hour;
        return v;
    }

    /** Finds the last 1-based overlapping deal index whose strict {@code start < now < end} interval holds. */
    public static int findActiveDeal(List<PirateDealWindow> windows, GameDate now) {
        int nowKey = dateToHours(now.year(), now.month(), now.day(), now.hour());
        int found = 0;
        for (int k = 1; k <= windows.size(); k++) {
            PirateDealWindow w = windows.get(k - 1);
            int startKey = dateToHours(w.startYear(), w.startMonth(), w.startDay(), w.startHour());
            int endKey = dateToHours(w.endYear(), w.endMonth(), w.endDay(), w.endHour());
            if (startKey < nowKey && nowKey < endKey) {
                found = k;
            }
        }
        return found;
    }

    private void startDealWindows(GameDate now) {
        windowComponentStamps.clear();
        for (PirateDealDefinition def : PirateDealCatalogue.all()) {
            windowComponentStamps.add(def.activateAt(now));
        }
    }

    private int pickInitialMenu(
            LocalActor actor, Set<Integer> activeRaces, boolean leagueSystemsOpen, Politics politics, int activeDeal) {
        return switch (actor) {
            case SPY_HUNTER -> pickSpyHunterMenu();
            case SPY -> pickSpyMenu(activeRaces);
            case UNDORLING -> flag(SpaceLocalFlag.UNDORLING_PATRON_SPOKEN) ? 2 : 1;
            case INFORMER ->
                (!flag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID) && availability(LocalActor.PIRATE) == 2) ? 3 : 1;
            case ERAN ->
                (flag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID)
                                && !flag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED)
                                && isHostile(politics, Factions.LISONIAN)
                                && isHostile(politics, Factions.UNDORLING))
                        ? 2
                        : 1;
            case BARTENDER -> pickBartenderMenu(leagueSystemsOpen);
            case BOUNTY_HUNTER -> pickBountyHunterMenu();
            case UNCLASSIFIED_CONTACT -> 1;
            case PIRATE -> pickPirateMenu(activeDeal);
            case MKA_CONTACT -> 1;
        };
    }

    private int pickSpyHunterMenu() {
        if (!flag(SpaceLocalFlag.SPY_HUNTER_INTRODUCED)) {
            return 1;
        }
        ActiveLocalJob spyJob = activeJobs.get(LocalActor.SPY);
        boolean spyReady = availability(LocalActor.SPY) == 2 && (spyJob == null || spyJob.timerHours() < 1);
        return spyReady ? 3 : 2;
    }

    private int pickSpyMenu(Set<Integer> activeRaces) {
        if (flag(SpaceLocalFlag.SPY_CONTACTED)) {
            boolean hasAvailableIntelTargets = !activeRaces.isEmpty();
            return hasAvailableIntelTargets ? 3 : 10;
        }
        return flag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN) ? 2 : 1;
    }

    private int pickBartenderMenu(boolean leagueSystemsOpen) {
        int menuIndex = 1;
        if (availability(LocalActor.SPY) == 2 && !flag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN)) {
            menuIndex = 2;
        }
        if (!flag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID) && leagueSystemsOpen) {
            menuIndex = 4;
        }
        if (availability(LocalActor.PIRATE) == 2
                && !flag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID)
                && !flag(SpaceLocalFlag.BARTENDER_PIRATE_HINT_GIVEN)) {
            menuIndex = 3;
        }
        return menuIndex;
    }

    private int pickBountyHunterMenu() {
        if (flag(SpaceLocalFlag.BOUNTY_HUNTER_MET)) {
            if (flag(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED)) {
                return 3;
            }
            return flag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED) ? 2 : 6;
        }
        return 1;
    }

    private int pickPirateMenu(int activeDeal) {
        if (!flag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID)) {
            return 1;
        }
        if (!flag(SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED)) {
            return 2;
        }
        return activeDeal < 1 ? 6 : 3;
    }

    private static boolean isHostile(Politics politics, FactionId faction) {
        return politics.faction(faction)
                .map(Politics.Faction::relation)
                .orElse(FactionRelation.UNCONTACTED)
                .isHostile();
    }

    private List<Integer> buildMenuQuestions(LocalActor actor, int menuIndex, Set<Integer> activeRaces) {
        if (actor == LocalActor.PIRATE && menuIndex == 4) {
            return List.of(4);
        }
        if (actor == LocalActor.SPY && menuIndex == 6) {
            var q = new ArrayList<Integer>();
            if (activeRaces.contains(3)) {
                q.add(10);
            }
            if (activeRaces.contains(4)) {
                q.add(11);
            }
            if (activeRaces.contains(5)) {
                q.add(12);
            }
            if (activeRaces.contains(6)) {
                q.add(13);
            }
            if (activeRaces.contains(7)
                    || activeRaces.contains(8)
                    || activeRaces.contains(9)
                    || activeRaces.contains(10)) {
                q.add(14);
            }
            if (activeRaces.contains(12)) {
                q.add(26);
            }
            return List.copyOf(q);
        }
        if (actor == LocalActor.SPY && menuIndex == 7) {
            var q = new ArrayList<Integer>();
            if (activeRaces.contains(7)) {
                q.add(15);
            }
            if (activeRaces.contains(8)) {
                q.add(16);
            }
            if (activeRaces.contains(9)) {
                q.add(17);
            }
            if (activeRaces.contains(10)) {
                q.add(18);
            }
            return List.copyOf(q);
        }
        List<Integer> menu = MENU_DEFS.getOrDefault(actor, Map.of()).get(menuIndex);
        if (menu == null) {
            throw new IllegalArgumentException("Unsupported menu " + menuIndex + " for " + actor);
        }
        return menu;
    }

    private static void validatePendingOffer(PendingLocalOffer offer) {
        LocalActor actor = offer.actor();
        Map<Integer, List<Integer>> menus = MENU_DEFS.get(actor);
        if (menus == null || !menus.containsKey(offer.menuIndex())) {
            throw new IllegalArgumentException("Unsupported pending offer menu " + offer.menuIndex() + " for " + actor);
        }
        List<Integer> expectedQuestions = menus.get(offer.menuIndex());
        var uniqueQuestions = new LinkedHashSet<Integer>(offer.questions());
        if (uniqueQuestions.size() != offer.questions().size()) {
            throw new IllegalArgumentException("Duplicate pending offer questions for " + actor);
        }
        if (actor == LocalActor.SPY && (offer.menuIndex() == 6 || offer.menuIndex() == 7)) {
            if (offer.questions().isEmpty()
                    || !new HashSet<>(expectedQuestions).containsAll(offer.questions())
                    || !expectedQuestions.stream()
                            .filter(uniqueQuestions::contains)
                            .toList()
                            .equals(offer.questions())) {
                throw new IllegalArgumentException(
                        "Invalid Spy topic subset " + offer.questions() + " for menu " + offer.menuIndex());
            }
        } else if (!offer.questions().equals(expectedQuestions)) {
            throw new IllegalArgumentException(
                    "Invalid questions " + offer.questions() + " for " + actor + " menu " + offer.menuIndex());
        }
        if (!offer.replied()) {
            if (offer.selectedQuestion() != 0 || offer.replyLine() != 0 || offer.nextMenuIndex() != 0) {
                throw new IllegalArgumentException("Unanswered pending offer cannot carry reply state");
            }
            return;
        }
        int selectedQuestion = offer.selectedQuestion();
        if (!uniqueQuestions.contains(selectedQuestion)) {
            throw new IllegalArgumentException(
                    "Selected question " + selectedQuestion + " is not in " + actor + " menu " + offer.menuIndex());
        }
        int[] replyCodesByQuestion = QUESTION_REPLY_CODES.get(actor);
        int[] nextMenuByReply = REPLY_NEXT_MENU_CODES.get(actor);
        if (replyCodesByQuestion == null || selectedQuestion < 1 || selectedQuestion > replyCodesByQuestion.length) {
            throw new IllegalArgumentException("Invalid selected question " + selectedQuestion + " for " + actor);
        }
        int defaultReplyLine = replyCodesByQuestion[selectedQuestion - 1];
        int replyLine = offer.replyLine();
        if (!isAllowedReplyLine(actor, selectedQuestion, replyLine, defaultReplyLine)) {
            throw new IllegalArgumentException(
                    "Invalid replyLine " + replyLine + " for " + actor + " question " + selectedQuestion);
        }
        if (nextMenuByReply == null || replyLine < 1 || replyLine > nextMenuByReply.length) {
            throw new IllegalArgumentException("Invalid replyLine index " + replyLine + " for " + actor);
        }
        int expectedNextMenu = nextMenuByReply[replyLine - 1];
        if (offer.nextMenuIndex() != expectedNextMenu) {
            throw new IllegalArgumentException("Expected nextMenuIndex "
                    + expectedNextMenu
                    + " for "
                    + actor
                    + " reply "
                    + replyLine
                    + ", got "
                    + offer.nextMenuIndex());
        }
        if (expectedNextMenu > 0 && !menus.containsKey(expectedNextMenu)) {
            throw new IllegalArgumentException("Unsupported nextMenuIndex " + expectedNextMenu + " for " + actor);
        }
    }

    private static boolean isAllowedReplyLine(LocalActor actor, int question, int replyLine, int defaultReplyLine) {
        return switch (actor) {
            case SPY_HUNTER -> question == 2 ? (replyLine == 4 || replyLine == 6) : (replyLine == defaultReplyLine);
            case BARTENDER ->
                (question == 6 || question == 15)
                        ? (replyLine == 3 || replyLine == 7 || replyLine == 8)
                        : (replyLine == defaultReplyLine);
            case PIRATE -> {
                if (question == 5) {
                    yield replyLine == 6;
                }
                if (question == 6 || question == 7 || question == 8) {
                    yield replyLine == 6 || replyLine == defaultReplyLine;
                }
                yield replyLine == defaultReplyLine;
            }
            default -> replyLine == defaultReplyLine;
        };
    }

    private static Map<LocalActor, Map<Integer, List<Integer>>> buildMenuDefs() {
        var defs = UnmodifiableEnumMap.<LocalActor, Map<Integer, List<Integer>>>builder(LocalActor.class);
        defs.put(
                LocalActor.SPY_HUNTER,
                Map.of(
                        1, List.of(1),
                        2, List.of(1),
                        3, List.of(2, 3),
                        4, List.of(4, 5)));
        defs.put(
                LocalActor.SPY,
                Map.of(
                        1, List.of(1),
                        2, List.of(2),
                        3, List.of(9),
                        4, List.of(3, 4, 5, 6, 7),
                        5, List.of(8),
                        6, List.of(10, 11, 12, 13, 14, 26),
                        7, List.of(15, 16, 17, 18),
                        8, List.of(19, 20, 21, 22),
                        9, List.of(23, 24),
                        10, List.of(25)));
        defs.put(LocalActor.UNDORLING, Map.of(1, List.of(1), 2, List.of(2, 3, 4)));
        defs.put(LocalActor.INFORMER, Map.of(1, List.of(1), 2, List.of(6, 3), 3, List.of(4, 1), 4, List.of(2, 5)));
        defs.put(LocalActor.ERAN, Map.of(1, List.of(1), 2, List.of(2), 3, List.of(3), 4, List.of(4), 5, List.of(5, 6)));
        defs.put(
                LocalActor.BARTENDER,
                Map.of(
                        1, List.of(1, 2),
                        2, List.of(7, 1, 2),
                        3, List.of(11, 1, 2),
                        4, List.of(12, 1, 2),
                        5, List.of(3, 4),
                        6, List.of(5, 6),
                        7, List.of(8, 9),
                        8, List.of(8, 10),
                        9, List.of(13, 14),
                        10, List.of(5, 15)));
        defs.put(
                LocalActor.BOUNTY_HUNTER,
                Map.of(1, List.of(1), 2, List.of(2), 3, List.of(6), 4, List.of(3), 5, List.of(4, 5), 6, List.of(7)));
        defs.put(LocalActor.UNCLASSIFIED_CONTACT, Map.of(1, List.of()));
        defs.put(
                LocalActor.PIRATE,
                Map.of(
                        1, List.of(1),
                        2, List.of(2),
                        3, List.of(3),
                        4, List.of(4),
                        5, List.of(5, 6, 7, 8),
                        6, List.of(9)));
        defs.put(
                LocalActor.MKA_CONTACT,
                Map.of(1, List.of(1), 2, List.of(2), 3, List.of(3, 4, 5), 4, List.of(6, 7), 5, List.of(8, 9, 10)));
        return defs.build();
    }

    private static Map<LocalActor, int[]> buildQuestionReplyCodes() {
        var m = UnmodifiableEnumMap.<LocalActor, int[]>builder(LocalActor.class);
        m.put(LocalActor.SPY_HUNTER, new int[] {7, 4, 3, 2, 5});
        m.put(
                LocalActor.SPY,
                new int[] {2, 3, 4, 4, 5, 5, 5, 6, 7, 9, 9, 9, 9, 8, 9, 9, 9, 9, 10, 11, 12, 13, 14, 15, 16, 9});
        m.put(LocalActor.UNDORLING, new int[] {2, 3, 4, 5});
        m.put(LocalActor.INFORMER, new int[] {2, 10, 5, 4, 9, 10});
        m.put(LocalActor.ERAN, new int[] {2, 3, 4, 5, 6, 6, 6, 6});
        m.put(LocalActor.BARTENDER, new int[] {2, 17, 4, 16, 16, 7, 9, 10, 11, 12, 13, 14, 15, 16, 7});
        m.put(LocalActor.BOUNTY_HUNTER, new int[] {2, 3, 4, 5, 6, 5, 7});
        m.put(LocalActor.UNCLASSIFIED_CONTACT, new int[0]);
        m.put(LocalActor.PIRATE, new int[] {2, 3, 4, 5, 7, 7, 7, 7, 8});
        m.put(LocalActor.MKA_CONTACT, new int[] {2, 3, 4, 4, 4, 6, 5, 6, 7, 8});
        return m.build();
    }

    private static Map<LocalActor, int[]> buildReplyNextMenuCodes() {
        var m = UnmodifiableEnumMap.<LocalActor, int[]>builder(LocalActor.class);
        m.put(LocalActor.SPY_HUNTER, new int[] {1, 0, 0, 4, 0, 0, 0});
        m.put(LocalActor.SPY, new int[] {1, 0, 4, 0, 5, 0, 6, 7, 8, 9, 9, 9, 9, 0, 0, 0});
        m.put(LocalActor.UNDORLING, new int[] {1, 2, 0, 0, 0, 0});
        m.put(LocalActor.INFORMER, new int[] {1, 0, 2, 4, 0, 0, 0, 0, 0, 0});
        m.put(LocalActor.ERAN, new int[] {1, 0, 3, 4, 5, 0});
        m.put(LocalActor.BARTENDER, new int[] {1, 5, 0, 6, 6, 6, 0, 0, 7, 0, 8, 0, 0, 9, 0, 0, 10, 10, 10});
        m.put(LocalActor.BOUNTY_HUNTER, new int[] {1, 0, 4, 5, 0, 0, 0});
        m.put(LocalActor.UNCLASSIFIED_CONTACT, new int[0]);
        m.put(LocalActor.PIRATE, new int[] {1, 0, 0, 4, 5, 0, 0, 0});
        m.put(LocalActor.MKA_CONTACT, new int[] {1, 2, 3, 4, 5, 0, 0, 0});
        return m.build();
    }
}
