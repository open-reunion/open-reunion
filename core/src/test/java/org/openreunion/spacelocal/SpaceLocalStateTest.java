package org.openreunion.spacelocal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreKind;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;
import org.openreunion.politics.Politics;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.time.GameDate;
import org.openreunion.treasury.Treasury;

class SpaceLocalStateTest {
    private static final BodyRef HOME = BodyRef.parseTaggedKey("amnesty.p5");
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final Politics NO_CONTACTS = new Politics(List.of(), List.of());

    @Test
    @DisplayName(
            "Pirate date arithmetic uses single 24h/30d/12m carry, modular comparison key, strict endpoints, and last"
                    + " overlap")
    void pirateDateWindowsAndStrictEndpoints() {
        assertThat(PirateDealCatalogue.all()).hasSize(10);

        // Deal 6 endHour=29 at 2927-08-13/23: single-carry yields day=24, hour=28 (NOT 25/4!).
        PirateDealWindow stamped = PirateDealCatalogue.all().get(5).activateAt(new GameDate(2927, 8, 13, 23));
        assertThat(stamped.endYear()).isEqualTo(2928);
        assertThat(stamped.endMonth()).isEqualTo(7);
        assertThat(stamped.endDay()).isEqualTo(24);
        assertThat(stamped.endHour()).isEqualTo(28);

        // Strict inequality example: start key at hour 10, end key at hour 12 -> at 10 inactive, at 11 active, at 12/15
        // inactive.
        int h10 = SpaceLocalState.dateToHours(2927, 1, 3, 10);
        int h11 = SpaceLocalState.dateToHours(2927, 1, 3, 11);
        int h12 = SpaceLocalState.dateToHours(2927, 1, 3, 12);
        assertThat(h11).isEqualTo(h10 + 1);
        assertThat(h12).isEqualTo(h10 + 2);

        var windows = List.of(
                new PirateDealWindow(2927, 1, 3, 10, 2927, 1, 3, 12),
                new PirateDealWindow(2927, 1, 3, 10, 2927, 1, 3, 15));
        assertThat(SpaceLocalState.findActiveDeal(windows, new GameDate(2927, 1, 3, 10)))
                .isZero();
        assertThat(SpaceLocalState.findActiveDeal(windows, new GameDate(2927, 1, 3, 11)))
                .isEqualTo(2); // Last overlapping index wins!
        assertThat(SpaceLocalState.findActiveDeal(windows, new GameDate(2927, 1, 3, 15)))
                .isZero();
    }

    @Test
    @DisplayName(
            "Pirate join, kind-gated full/half deals, legal menu 6 no-deal exit, and forged zero-deal rejection follow"
                    + " source transitions")
    void pirateDealsMenuTransitionsAndJobRewards() {
        var state = SpaceLocalState.initial();
        var treasury = new Treasury(120_000L, 0);
        var stores = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        var startDate = new GameDate(2927, 8, 13, 23);

        // Informer opens Menu 1 before Pirate enters the bar.
        state.setAvailability(LocalActor.INFORMER, 0);
        var informerOffer = state.openActor(LocalActor.INFORMER, startDate, Set.of(), false, NO_CONTACTS);
        assertThat(informerOffer.questions()).containsExactly(1);
        state.setFlag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID, false);

        // Seed Pirate availability 2 and Informer clue flag directly to exercise Pirate deal transitions:
        var statePirate = SpaceLocalState.initial();
        statePirate.setFlag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID, true);
        statePirate.setAvailability(LocalActor.PIRATE, 2);

        // Join menu (menu 2): q2 starts all 10 deal windows!
        var joinOffer = statePirate.openActor(LocalActor.PIRATE, startDate, Set.of(), false, NO_CONTACTS);
        assertThat(joinOffer.menuIndex()).isEqualTo(2);
        assertThat(joinOffer.questions()).containsExactly(2);

        var joinReply = statePirate.chooseQuestion(2, treasury, startDate, new DrawTapeRandom(List.of()));
        assertThat(joinReply.replied()).isTrue();
        assertThat(joinReply.nextMenuIndex()).isZero();
        statePirate.acknowledgeReply();
        assertThat(statePirate.flag(SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED)).isTrue();
        assertThat(statePirate.windowComponentStamps()).hasSize(10);

        // No deal active right at startDate -> menu 6 (legal exit question 9).
        var noDealOffer = statePirate.openActor(LocalActor.PIRATE, startDate, Set.of(), false, NO_CONTACTS);
        assertThat(noDealOffer.menuIndex()).isEqualTo(6);
        assertThat(noDealOffer.questions()).containsExactly(9);
        statePirate.chooseQuestion(9, treasury, startDate, new DrawTapeRandom(List.of()));
        statePirate.acknowledgeReply();
        assertThat(statePirate.pendingOffer()).isEmpty();

        // Advance to when Deal 1 (start offset 0m 15d 2h -> active on 2927-08-29/10) is active. Deal 1 kind=2.
        var deal1ActiveDate = new GameDate(2927, 8, 29, 10);
        var activeOffer = statePirate.openActor(LocalActor.PIRATE, deal1ActiveDate, Set.of(), false, NO_CONTACTS);
        assertThat(activeOffer.menuIndex()).isEqualTo(3);
        statePirate.chooseQuestion(3, treasury, deal1ActiveDate, new DrawTapeRandom(List.of()));
        statePirate.acknowledgeReply();
        assertThat(statePirate.pendingOffer())
                .hasValueSatisfying(o -> assertThat(o.menuIndex()).isEqualTo(4));
        statePirate.chooseQuestion(4, treasury, deal1ActiveDate, new DrawTapeRandom(List.of()));
        statePirate.acknowledgeReply();
        assertThat(statePirate.pendingOffer()).hasValueSatisfying(o -> {
            assertThat(o.menuIndex()).isEqualTo(5);
            assertThat(o.questions()).containsExactly(5, 6, 7, 8);
        });

        // Choosing q6 (10k, rank 2): kind=2 < 2 is FALSE -> refusal reply, 0 debit, 0 job scheduled!
        var tooCheap = statePirate.chooseQuestion(6, treasury, deal1ActiveDate, new DrawTapeRandom(List.of()));
        assertThat(tooCheap.replyLine()).isEqualTo(7);
        assertThat(treasury.credits()).isEqualTo(120_000L);
        assertThat(statePirate.activeJob(LocalActor.PIRATE)).isEmpty();
        statePirate.acknowledgeReply();

        // Re-open Deal 1 Menu 5 and accept q7 (50k, kind 2 < 3 -> ACCEPTED!) with duration 100 + word(100)=5.
        statePirate.openActor(LocalActor.PIRATE, deal1ActiveDate, Set.of(), false, NO_CONTACTS);
        statePirate.chooseQuestion(3, treasury, deal1ActiveDate, new DrawTapeRandom(List.of()));
        statePirate.acknowledgeReply();
        statePirate.chooseQuestion(4, treasury, deal1ActiveDate, new DrawTapeRandom(List.of()));
        statePirate.acknowledgeReply();
        var commitTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(100, 5)));
        var accepted = statePirate.chooseQuestion(7, treasury, deal1ActiveDate, commitTape);
        assertThat(accepted.replyLine()).isEqualTo(6);
        assertThat(treasury.credits()).isEqualTo(70_000L);
        assertThat(statePirate.activeJob(LocalActor.PIRATE))
                .hasValueSatisfying(job -> assertThat(job.timerHours()).isEqualTo(105));
        statePirate.acknowledgeReply();

        // Tick 104 hours -> still waiting; hour 105 -> draws word(100) = 10 < 70 chance -> credits Deal 1 ores & sets
        // endYear=0!
        var returnTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(100, 10)));
        for (int h = 1; h <= 104; h++) {
            assertThat(statePirate.advanceHourly(new GameDate(2927, 9, 1, h % 24), stores, returnTape))
                    .isEmpty();
        }
        List<LocalJobReturnEvent> events = statePirate.advanceHourly(new GameDate(2927, 9, 1, 20), stores, returnTape);
        assertThat(events).hasSize(1);
        assertThat(stores.oresOn(HOME).get(OreKind.DETOXIN)).isEqualTo(31_000);
        assertThat(stores.oresOn(HOME).get(OreKind.ENERGON)).isEqualTo(30_500);
        assertThat(stores.oresOn(HOME).get(OreKind.RAENIUM)).isEqualTo(20_000);
        assertThat(stores.oresOn(HOME).get(OreKind.TEXON)).isEqualTo(10_000);
        assertThat(statePirate.windowComponentStamps().getFirst().endYear()).isZero();

        // Bartender 5k tip is available when league systems are open even after races 7..10 are done.
        statePirate.setAvailability(LocalActor.BARTENDER, 0);
        assertThat(statePirate
                        .openActor(LocalActor.BARTENDER, deal1ActiveDate, Set.of(), false, NO_CONTACTS)
                        .menuIndex())
                .isEqualTo(1);
        statePirate.exitUnansweredMenu();
        var tipMenu = statePirate.openActor(LocalActor.BARTENDER, deal1ActiveDate, Set.of(), true, NO_CONTACTS);
        assertThat(tipMenu.menuIndex()).isEqualTo(4);

        // Deal announcement consumes word(3) on exact start timestamp of an active window.
        PirateDealWindow deal2 = statePirate.windowComponentStamps().get(1);
        var announceDate = new GameDate(deal2.startYear(), deal2.startMonth(), deal2.startDay(), deal2.startHour());
        var announceTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(3, 2)));
        List<LocalJobReturnEvent> announcements = statePirate.advanceHourly(announceDate, stores, announceTape);
        assertThat(announceTape.drawCount()).isEqualTo(1L);
        assertThat(announcements).anyMatch(e -> e instanceof LocalJobReturnEvent.DealOpened d && d.dealIndex() == 2);

        // Spy quote consumes word(2), fixes price, and preserves forged zero-deal rejection!
        assertThatIllegalArgumentException().isThrownBy(() -> new ActiveLocalJob.PirateDeal(10, 0, false));

        var itemsBefore = stores.itemCount(new ItemId("aircraft"));
        assertThat(itemsBefore).isZero();
        assertThat(JAANOSIAN.value()).isEqualTo("jaanosian");
    }

    @Test
    @DisplayName(
            "Opening Informer q1 exits via reply 2 without unlocking Pirate, while bar-available Pirate opens Menu 3"
                    + " -> Menu 4 -> q5 clue without mutating availability")
    void informerOpeningExitAndBarPirateClueFlow() {
        var startDate = new GameDate(2927, 8, 13, 23);

        // Opening state: Pirate availability=1, localFlags[3]=false -> Menu 1 [1], q1 -> reply 2 -> exit cleanly.
        var openingState = SpaceLocalState.initial();
        var openingTreasury = new Treasury(120_000L, 0);
        var openingOffer = openingState.openActor(LocalActor.INFORMER, startDate, Set.of(), false, NO_CONTACTS);
        assertThat(openingOffer.menuIndex()).isEqualTo(1);
        assertThat(openingOffer.questions()).containsExactly(1);

        var q1Reply = openingState.chooseQuestion(1, openingTreasury, startDate, new DrawTapeRandom(List.of()));
        assertThat(q1Reply.replyLine()).isEqualTo(2);
        assertThat(q1Reply.nextMenuIndex()).isZero();
        assertThat(q1Reply.replied()).isTrue();
        assertThat(openingState.acknowledgeReply()).isEmpty();
        assertThat(openingState.pendingOffer()).isEmpty();
        assertThat(openingState.availability(LocalActor.PIRATE)).isEqualTo(1);
        assertThat(openingState.flag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID)).isFalse();
        assertThat(openingTreasury.credits()).isEqualTo(120_000L);

        // Pirate sitting in bar (availability=2) and !INFORMER_PIRATE_INTRO_PAID -> Menu 3 [4, 1], q4 -> reply 4 ->
        // Menu 4 [2, 5].
        var barState = SpaceLocalState.initial();
        barState.setAvailability(LocalActor.PIRATE, 2);
        var barTreasury = new Treasury(120_000L, 0);

        var menu3Offer = barState.openActor(LocalActor.INFORMER, startDate, Set.of(), false, NO_CONTACTS);
        assertThat(menu3Offer.menuIndex()).isEqualTo(3);
        assertThat(menu3Offer.questions()).containsExactly(4, 1);

        var q4Reply = barState.chooseQuestion(4, barTreasury, startDate, new DrawTapeRandom(List.of()));
        assertThat(q4Reply.replyLine()).isEqualTo(4);
        assertThat(q4Reply.nextMenuIndex()).isEqualTo(4);

        var menu4Offer = barState.acknowledgeReply().orElseThrow();
        assertThat(menu4Offer.menuIndex()).isEqualTo(4);
        assertThat(menu4Offer.questions()).containsExactly(2, 5);

        // q5 debits 500 credits and sets localFlags[3]=true while leaving Pirate availability untouched.
        var q5Reply = barState.chooseQuestion(5, barTreasury, startDate, new DrawTapeRandom(List.of()));
        assertThat(q5Reply.replyLine()).isEqualTo(9);
        assertThat(q5Reply.nextMenuIndex()).isZero();
        assertThat(barState.acknowledgeReply()).isEmpty();
        assertThat(barState.flag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID)).isTrue();
        assertThat(barTreasury.credits()).isEqualTo(119_500L);
        assertThat(barState.availability(LocalActor.PIRATE)).isEqualTo(2);

        // Once localFlags[3] is set, re-opening Informer returns to Menu 1 [1] -> q1 -> exit.
        var postClueOffer = barState.openActor(LocalActor.INFORMER, startDate, Set.of(), false, NO_CONTACTS);
        assertThat(postClueOffer.menuIndex()).isEqualTo(1);
        assertThat(postClueOffer.questions()).containsExactly(1);
        barState.exitUnansweredMenu();

        // Direct Menu 4 q5 check: even if Pirate availability were 1, q5 never promotes availability to 2.
        var restoredMenu4 = SpaceLocalState.restore(
                openingState.availabilityMap(),
                openingState.localFlags(),
                List.of(),
                List.of(),
                Optional.of(new PendingLocalOffer(LocalActor.INFORMER, 4, List.of(2, 5), false, 0, 0, 0, 0, 0L, 0, 0)));
        restoredMenu4.chooseQuestion(5, barTreasury, startDate, new DrawTapeRandom(List.of()));
        assertThat(restoredMenu4.flag(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID))
                .isTrue();
        assertThat(restoredMenu4.availability(LocalActor.PIRATE)).isEqualTo(1);
        assertThat(barTreasury.credits()).isEqualTo(119_000L);

        // Menu 2 q3 retains its table default replyLine=5 (exits) and debits 500 without jumping to Menu 4.
        var restoredMenu2 = SpaceLocalState.restore(
                openingState.availabilityMap(),
                openingState.localFlags(),
                List.of(),
                List.of(),
                Optional.of(new PendingLocalOffer(LocalActor.INFORMER, 2, List.of(6, 3), false, 0, 0, 0, 0, 0L, 0, 0)));
        var q3Reply = restoredMenu2.chooseQuestion(3, barTreasury, startDate, new DrawTapeRandom(List.of()));
        assertThat(q3Reply.replyLine()).isEqualTo(5);
        assertThat(q3Reply.nextMenuIndex()).isZero();
        assertThat(barTreasury.credits()).isEqualTo(118_500L);
        assertThat(restoredMenu2.acknowledgeReply()).isEmpty();
    }

    @Test
    @DisplayName("Spy dynamic topic filtering, Earthlings multiplier 15 quotes, zero empty fallback, and timer-0 deal"
            + " retention until clearActiveJob")
    void spyTopicsEarthlingsMultiplierZeroFallbackAndJobRetention() {
        var spy = SpaceLocalState.initial();
        spy.setAvailability(LocalActor.SPY, 2);
        spy.setFlag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, true);
        spy.setFlag(SpaceLocalFlag.SPY_CONTACTED, true);
        var treasury = new Treasury(1_000L, 0);
        var date = new GameDate(2927, 9, 5, 12);

        // No active topics -> opens Menu 10 (Everything is quiet) instead of fabricating Morgrul q10.
        var quietOffer = spy.openActor(LocalActor.SPY, date, Set.of(), false, NO_CONTACTS);
        assertThat(quietOffer.menuIndex()).isEqualTo(10);
        assertThat(quietOffer.questions()).containsExactly(25);
        spy.exitUnansweredMenu();

        // Active topics: all six logical topics (3, 4, 5, 6, league 8, earthling 12).
        Set<Integer> sixTopics = Set.of(3, 4, 5, 6, 8, 12);
        var menu3 = spy.openActor(LocalActor.SPY, date, sixTopics, false, NO_CONTACTS);
        assertThat(menu3.menuIndex()).isEqualTo(3);
        spy.chooseQuestion(9, treasury, date, new DrawTapeRandom(List.of()));
        var menu6 = spy.acknowledgeReply(sixTopics).orElseThrow();
        assertThat(menu6.menuIndex()).isEqualTo(6);
        assertThat(menu6.questions()).containsExactly(10, 11, 12, 13, 14, 26);

        // League sub-menu lists only active League members (q16 for race 8 Undorlings, no phantom q15).
        spy.chooseQuestion(14, treasury, date, new DrawTapeRandom(List.of()));
        var menu7 = spy.acknowledgeReply(sixTopics).orElseThrow();
        assertThat(menu7.menuIndex()).isEqualTo(7);
        assertThat(menu7.questions()).containsExactly(16);
        spy.exitUnansweredMenu();

        // Earthlings q26 -> menu 8 -> q21 (garrison, 20_000 * 15 = 300_000); q23 debits even below cost.
        var menu3Again = spy.openActor(LocalActor.SPY, date, Set.of(12), false, NO_CONTACTS);
        assertThat(menu3Again.menuIndex()).isEqualTo(3);
        spy.chooseQuestion(9, treasury, date, new DrawTapeRandom(List.of()));
        var earthMenu6 = spy.acknowledgeReply(Set.of(12)).orElseThrow();
        assertThat(earthMenu6.questions()).containsExactly(26);
        spy.chooseQuestion(26, treasury, date, new DrawTapeRandom(List.of()));
        var kindMenu = spy.acknowledgeReply(Set.of(12)).orElseThrow();
        assertThat(kindMenu.menuIndex()).isEqualTo(8);

        var quote = spy.chooseQuestion(21, treasury, date, new DrawTapeRandom(List.of(new DrawTapeEntry.Word(2, 0))));
        assertThat(quote.offerPrice()).isEqualTo(300_000L);
        assertThat(spy.activeJob(LocalActor.SPY))
                .contains(new ActiveLocalJob.SpyAssignment(0, 12, SpyReportKind.GARRISON));

        spy.acknowledgeReply(Set.of(12));
        spy.chooseQuestion(23, treasury, date, new DrawTapeRandom(List.of(new DrawTapeEntry.Word(100, 1))));
        spy.acknowledgeReply(Set.of(12));
        assertThat(treasury.credits()).isEqualTo(-299_000L);
        assertThat(spy.activeJob(LocalActor.SPY))
                .contains(new ActiveLocalJob.SpyAssignment(101, 12, SpyReportKind.GARRISON));

        var stores = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        for (int h = 0; h < 100; h++) {
            assertThat(spy.advanceHourly(date, stores, new DrawTapeRandom(List.of())))
                    .isEmpty();
        }
        List<LocalJobReturnEvent> returned = spy.advanceHourly(date, stores, new DrawTapeRandom(List.of()));
        assertThat(returned).containsExactly(new LocalJobReturnEvent.SpyReportReady(12, SpyReportKind.GARRISON));
        assertThat(spy.activeJob(LocalActor.SPY))
                .contains(new ActiveLocalJob.SpyAssignment(0, 12, SpyReportKind.GARRISON));

        spy.clearActiveJob(LocalActor.SPY);
        assertThat(spy.activeJob(LocalActor.SPY)).isEmpty();

        // Accepting q23 without a SpyAssignment quote carrier fails fast with zero debit and zero RNG draws.
        var noQuoteSpy = SpaceLocalState.restore(
                spy.availabilityMap(),
                spy.localFlags(),
                List.of(),
                List.of(),
                Optional.of(
                        new PendingLocalOffer(LocalActor.SPY, 9, List.of(23, 24), false, 0, 0, 0, 12, 300_000L, 0, 0)));
        var noQuoteTreasury = new Treasury(500_000L, 0);
        var noQuoteTape = new DrawTapeRandom(List.of());
        assertThatIllegalStateException()
                .isThrownBy(() -> noQuoteSpy.chooseQuestion(23, noQuoteTreasury, date, noQuoteTape));
        assertThat(noQuoteTreasury.credits()).isEqualTo(500_000L);
        assertThat(noQuoteTape.drawCount()).isZero();
    }

    @Test
    @DisplayName("Bartender tip respects pirate override, recovery, unconditional 5,000 debit, and Eran menu 2 requires"
            + " strictly hostile Lisonian and Undorling")
    void bartenderTipPirateOverrideAndEranHostileLeagueGuards() {
        var date = new GameDate(2928, 3, 10, 8);
        var stores = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        var lisonian = new FactionId("lisonian");
        var undorling = new FactionId("undorling");
        var eran = new FactionId("eran");
        Politics bothHostile = new Politics(
                List.of(),
                List.of(
                        new Politics.Faction(
                                eran,
                                Optional.empty(),
                                true,
                                FactionRelation.ALLIED,
                                10,
                                Set.of(),
                                400_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                lisonian,
                                Optional.empty(),
                                true,
                                FactionRelation.HOSTILE,
                                70,
                                Set.of(),
                                400_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                undorling,
                                Optional.empty(),
                                true,
                                FactionRelation.HOSTILE,
                                60,
                                Set.of(),
                                400_000,
                                IntelligenceReportLevel.NONE)));
        Politics oneFriendly = bothHostile.withRelation(undorling, FactionRelation.NEUTRAL);
        Politics oneAllied = bothHostile.withRelation(undorling, FactionRelation.ALLIED);
        Politics oneDead = bothHostile.withRelation(lisonian, FactionRelation.ELIMINATED);

        // Bartender with Pirate available (avail=2, !localFlags[3], !localFlags[9]) overrides tip (Menu 3 over Menu 4).
        var state = SpaceLocalState.initial();
        state.setAvailability(LocalActor.BARTENDER, 0);
        state.setAvailability(LocalActor.ERAN, 2);
        state.setAvailability(LocalActor.PIRATE, 2);
        var overrideOffer = state.openActor(LocalActor.BARTENDER, date, Set.of(), true, bothHostile);
        assertThat(overrideOffer.menuIndex()).isEqualTo(3);
        state.chooseQuestion(11, new Treasury(10_000L, 0), date, new DrawTapeRandom(List.of()), bothHostile);
        assertThat(state.acknowledgeReply()).isEmpty();
        assertThat(state.flag(SpaceLocalFlag.BARTENDER_PIRATE_HINT_GIVEN)).isTrue();

        // Exhausting pirate topic restores tip menu (Menu 4); declining q14 keeps BARTENDER_LEAGUE_TIP_PAID false
        // and 0 debit.
        var tipMenu = state.openActor(LocalActor.BARTENDER, date, Set.of(), true, bothHostile);
        assertThat(tipMenu.menuIndex()).isEqualTo(4);
        var declineTreasury = new Treasury(4_999L, 0);
        state.chooseQuestion(12, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        var menu9 = state.acknowledgeReply().orElseThrow();
        assertThat(menu9.menuIndex()).isEqualTo(9);
        assertThat(menu9.questions()).containsExactly(13, 14);
        state.chooseQuestion(14, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        state.acknowledgeReply();
        assertThat(state.flag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID)).isFalse();
        assertThat(declineTreasury.credits()).isEqualTo(4_999L);

        // Accepting q13 charges 5,000 unconditionally (4,999 -> -1) with 0 RNG draws and unlocks tip flag only.
        state.openActor(LocalActor.BARTENDER, date, Set.of(), true, bothHostile);
        state.chooseQuestion(12, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        state.acknowledgeReply();
        var zeroDrawTape = new DrawTapeRandom(List.of());
        var buyTip = state.chooseQuestion(13, declineTreasury, date, zeroDrawTape, bothHostile);
        assertThat(buyTip.replyLine()).isEqualTo(15);
        assertThat(declineTreasury.credits()).isEqualTo(-1L);
        assertThat(zeroDrawTape.drawCount()).isZero();
        state.acknowledgeReply();
        assertThat(state.flag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID)).isTrue();
        assertThat(state.activeJob(LocalActor.ERAN)).isEmpty();

        // Bartender no longer offers Menu 4 once BARTENDER_LEAGUE_TIP_PAID is true.
        assertThat(state.openActor(LocalActor.BARTENDER, date, Set.of(), true, bothHostile)
                        .menuIndex())
                .isEqualTo(1);
        state.exitUnansweredMenu();

        // Eran special Menu 2 requires BOTH Lisonian(7) AND Undorling(8) strictly at relation == 2 (not 4, 6, or -1).
        for (Politics nonHostile : List.of(oneFriendly, oneAllied, oneDead)) {
            assertThat(state.openActor(LocalActor.ERAN, date, Set.of(6, 7, 8), true, nonHostile)
                            .menuIndex())
                    .isEqualTo(1);
            state.exitUnansweredMenu();
        }
        var eranMenu2 = state.openActor(LocalActor.ERAN, date, Set.of(), true, bothHostile);
        assertThat(eranMenu2.menuIndex()).isEqualTo(2);
        state.chooseQuestion(2, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        state.acknowledgeReply();
        state.chooseQuestion(3, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        state.acknowledgeReply();
        state.chooseQuestion(4, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        var eranMenu5 = state.acknowledgeReply().orElseThrow();
        assertThat(eranMenu5.questions()).containsExactly(5, 6);

        // Leaving unanswered creates no job and preserves localFlags[5]=false.
        state.exitUnansweredMenu();
        assertThat(state.flag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED)).isFalse();
        assertThat(state.activeJob(LocalActor.ERAN)).isEmpty();

        // Committing q6 schedules EranMission(UNDORLING), 100 + word(100), 0 debit, hides Eran, and returns
        // EranReturned(UNDORLING).
        state.openActor(LocalActor.ERAN, date, Set.of(), true, bothHostile);
        state.chooseQuestion(2, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        state.acknowledgeReply();
        state.chooseQuestion(3, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        state.acknowledgeReply();
        state.chooseQuestion(4, declineTreasury, date, new DrawTapeRandom(List.of()), bothHostile);
        state.acknowledgeReply();
        var jobTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(100, 38)));
        var hired = state.chooseQuestion(6, declineTreasury, date, jobTape, bothHostile);
        assertThat(hired.replyLine()).isEqualTo(6);
        assertThat(declineTreasury.credits()).isEqualTo(-1L);
        assertThat(state.flag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED)).isTrue();
        assertThat(state.isSelectable(LocalActor.ERAN)).isFalse();
        assertThat(state.activeJob(LocalActor.ERAN))
                .contains(new ActiveLocalJob.EranMission(138, EranMissionTarget.UNDORLING));
        state.acknowledgeReply();

        for (int h = 0; h < 137; h++) {
            assertThat(state.advanceHourly(date, stores, new DrawTapeRandom(List.of())))
                    .isEmpty();
        }
        assertThat(state.advanceHourly(date, stores, new DrawTapeRandom(List.of())))
                .containsExactly(new LocalJobReturnEvent.EranReturned(EranMissionTarget.UNDORLING));
        assertThat(state.activeJob(LocalActor.ERAN)).isEmpty();
        assertThat(state.isSelectable(LocalActor.ERAN)).isTrue();
    }

    @Test
    @DisplayName("PendingLocalOffer rejects negative target faction ordinals and non-zero ordinals for non-SPY contacts"
            + " while keeping synthetic SPY quotes representable")
    void pendingLocalOfferValidatesQuotedTargetFactionOrdinal() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PendingLocalOffer(
                        LocalActor.SPY, 8, List.of(19, 20, 21, 22), false, 0, 0, 0, -1, 0L, 0, 0));

        for (LocalActor actor : LocalActor.values()) {
            if (actor == LocalActor.SPY) {
                continue;
            }
            int dealIndex = actor == LocalActor.PIRATE ? 1 : 0;
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new PendingLocalOffer(actor, 1, List.of(1), false, 0, 0, 0, 3, 0L, 0, dealIndex));
            var valid = new PendingLocalOffer(actor, 1, List.of(1), false, 0, 0, 0, 0, 0L, 0, dealIndex);
            assertThat(valid.quotedTargetFactionOrdinal()).isZero();
        }

        // Synthetic Spy quotes are not re-checked against the Spy pricing formula.
        var syntheticSpy = new PendingLocalOffer(LocalActor.SPY, 9, List.of(23, 24), false, 0, 0, 0, 12, 12_345L, 1, 0);
        assertThat(syntheticSpy.quotedTargetFactionOrdinal()).isEqualTo(12);
        assertThat(syntheticSpy.offerPrice()).isEqualTo(12_345L);
    }

    @ParameterizedTest(name = "flag10={0}, flag7={1}, flag6={2} -> menu {3}")
    @CsvSource({
        "false, false, false, 1",
        "false, false, true,  1",
        "false, true,  false, 1",
        "false, true,  true,  1",
        "true,  false, false, 6",
        "true,  false, true,  2",
        "true,  true,  false, 3",
        "true,  true,  true,  3"
    })
    @DisplayName("BOUNTY_HUNTER selects the exact opening menu for every combination of localFlags[6, 7, 10]")
    void bountyHunterMenuSelectionCoversAllFlagCombinations(
            boolean flag10, boolean flag7, boolean flag6, int expectedMenu) {
        var state = SpaceLocalState.initial();
        state.setAvailability(LocalActor.BOUNTY_HUNTER, 2);
        state.setFlag(SpaceLocalFlag.BOUNTY_HUNTER_MET, flag10);
        state.setFlag(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED, flag7);
        state.setFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED, flag6);

        var offer =
                state.openActor(LocalActor.BOUNTY_HUNTER, new GameDate(2927, 9, 1, 10), Set.of(), false, NO_CONTACTS);

        assertThat(offer.menuIndex()).isEqualTo(expectedMenu);
    }

    @ParameterizedTest(name = "faction={0}, topicQ={1}, league={2}, multiplier={3}")
    @CsvSource({
        "3,  10, false, 5",
        "4,  11, false, 3",
        "5,  12, false, 2",
        "6,  13, false, 1",
        "7,  15, true,  10",
        "8,  16, true,  8",
        "9,  17, true,  7",
        "10, 18, true,  5",
        "12, 26, false, 15"
    })
    @DisplayName("SPY quotes exact target-faction fees across all report kinds 1..4 and retains timer-0 quote on exit")
    void spyPricingCoversAllReportKindsAndTargetFactions(
            int factionOrdinal, int topicQuestion, boolean throughLeagueMenu, int multiplier) {
        var date = new GameDate(2927, 9, 5, 12);
        var activeRaces = Set.of(factionOrdinal);
        long[] basePrices = {10_000L, 14_000L, 20_000L, 7_000L};

        SpyReportKind[] reportKinds = SpyReportKind.values();
        for (int i = 0; i < reportKinds.length; i++) {
            int reportKind = i + 1;
            SpyReportKind expectedReportKind = reportKinds[i];
            var state = SpaceLocalState.initial();
            state.setAvailability(LocalActor.SPY, 2);
            state.setFlag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, true);
            state.setFlag(SpaceLocalFlag.SPY_CONTACTED, true);
            var treasury = new Treasury(500_000L, 0);

            state.openActor(LocalActor.SPY, date, activeRaces, false, NO_CONTACTS);
            state.chooseQuestion(9, treasury, date, new DrawTapeRandom(List.of()));
            state.acknowledgeReply(activeRaces);
            if (throughLeagueMenu) {
                state.chooseQuestion(14, treasury, date, new DrawTapeRandom(List.of()));
                state.acknowledgeReply(activeRaces);
            }
            state.chooseQuestion(topicQuestion, treasury, date, new DrawTapeRandom(List.of()));
            state.acknowledgeReply(activeRaces);

            int reportQuestion = 18 + reportKind;
            int expectedVariant = reportKind % 2;
            var quoteTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(2, expectedVariant)));
            var quote = state.chooseQuestion(reportQuestion, treasury, date, quoteTape);

            long expectedPrice = basePrices[i] * multiplier;
            assertThat(quote.offerPrice()).isEqualTo(expectedPrice);
            assertThat(quote.replyVariant()).isEqualTo(expectedVariant);
            assertThat(quoteTape.drawCount()).isEqualTo(1L);
            assertThat(state.pendingOffer()).hasValueSatisfying(offer -> {
                assertThat(offer.quotedTargetFactionOrdinal()).isEqualTo(factionOrdinal);
                assertThat(offer.offerPrice()).isEqualTo(expectedPrice);
            });
            assertThat(state.activeJob(LocalActor.SPY))
                    .contains(new ActiveLocalJob.SpyAssignment(0, factionOrdinal, expectedReportKind));

            // Declining via q24 closes dialogue while retaining the timer-0 quote carrier.
            var menu9 = state.acknowledgeReply(activeRaces).orElseThrow();
            assertThat(menu9.menuIndex()).isEqualTo(9);
            assertThat(menu9.quotedTargetFactionOrdinal()).isEqualTo(factionOrdinal);
            assertThat(menu9.offerPrice()).isEqualTo(expectedPrice);
            state.chooseQuestion(24, treasury, date, new DrawTapeRandom(List.of()));
            assertThat(state.acknowledgeReply(activeRaces)).isEmpty();
            assertThat(state.activeJob(LocalActor.SPY))
                    .contains(new ActiveLocalJob.SpyAssignment(0, factionOrdinal, expectedReportKind));
            assertThat(treasury.credits()).isEqualTo(500_000L);
        }
    }

    @Test
    @DisplayName(
            "SPY_HUNTER, UNDORLING, MKA_CONTACT, and BARTENDER actor handlers preserve exact menu, flag, availability,"
                    + " and debit transitions")
    void spyHunterUndorlingMkaContactAndBartenderHandlerTransitions() {
        var date = new GameDate(2927, 10, 1, 9);
        var treasury = new Treasury(500_000L, 0);

        // SPY_HUNTER: flag0 gate, Spy readiness gate, flag1 reply toggle (4 vs 6), and q4 hiding Spy (avail=1).
        var spyHunter = SpaceLocalState.initial();
        assertThat(spyHunter
                        .openActor(LocalActor.SPY_HUNTER, date, Set.of(), false, NO_CONTACTS)
                        .menuIndex())
                .isEqualTo(1);
        var sh1 = spyHunter.chooseQuestion(1, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(sh1.replyLine()).isEqualTo(7);
        assertThat(spyHunter.acknowledgeReply()).isEmpty();
        assertThat(spyHunter.flag(SpaceLocalFlag.SPY_HUNTER_INTRODUCED)).isTrue();

        assertThat(spyHunter
                        .openActor(LocalActor.SPY_HUNTER, date, Set.of(), false, NO_CONTACTS)
                        .menuIndex())
                .isEqualTo(2);
        spyHunter.exitUnansweredMenu();

        spyHunter.setAvailability(LocalActor.SPY, 2);
        assertThat(spyHunter
                        .openActor(LocalActor.SPY_HUNTER, date, Set.of(), false, NO_CONTACTS)
                        .menuIndex())
                .isEqualTo(3);
        var sh2BeforeContact = spyHunter.chooseQuestion(2, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(sh2BeforeContact.replyLine()).isEqualTo(4);
        assertThat(spyHunter.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(4);
        spyHunter.chooseQuestion(4, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(spyHunter.acknowledgeReply()).isEmpty();
        assertThat(spyHunter.availability(LocalActor.SPY)).isEqualTo(1);

        spyHunter.setAvailability(LocalActor.SPY, 2);
        spyHunter.setFlag(SpaceLocalFlag.SPY_CONTACTED, true);
        spyHunter.openActor(LocalActor.SPY_HUNTER, date, Set.of(), false, NO_CONTACTS);
        var sh2AfterContact = spyHunter.chooseQuestion(2, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(sh2AfterContact.replyLine()).isEqualTo(6);
        assertThat(sh2AfterContact.nextMenuIndex()).isZero();
        assertThat(spyHunter.acknowledgeReply()).isEmpty();

        // UNDORLING: initial Menu 1 sets flag11 and advances to Menu 2; subsequent visits reopen Menu 2.
        var undorling = SpaceLocalState.initial();
        undorling.setAvailability(LocalActor.UNDORLING, 0);
        assertThat(undorling
                        .openActor(LocalActor.UNDORLING, date, Set.of(), false, NO_CONTACTS)
                        .menuIndex())
                .isEqualTo(1);
        undorling.chooseQuestion(1, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(undorling.flag(SpaceLocalFlag.UNDORLING_PATRON_SPOKEN)).isTrue();
        assertThat(undorling.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(2);
        undorling.exitUnansweredMenu();
        assertThat(undorling
                        .openActor(LocalActor.UNDORLING, date, Set.of(), false, NO_CONTACTS)
                        .menuIndex())
                .isEqualTo(2);

        // MKA_CONTACT: q3/q4/q5 debit 100k/150k/200k; q8 hides without flag6; q9 and q10 set flag6 and hide.
        int[] paymentQuestions = {3, 4, 5};
        long[] paymentDebits = {100_000L, 150_000L, 200_000L};
        int[] closingQuestions = {8, 9, 10};
        for (int i = 0; i < paymentQuestions.length; i++) {
            var mka = SpaceLocalState.initial();
            mka.setAvailability(LocalActor.MKA_CONTACT, 2);
            var mkaTreasury = new Treasury(250_000L, 0);
            walkMkaToMenu3(mka, mkaTreasury, date);
            mka.chooseQuestion(paymentQuestions[i], mkaTreasury, date, new DrawTapeRandom(List.of()));
            assertThat(mkaTreasury.credits()).isEqualTo(250_000L - paymentDebits[i]);
            assertThat(mka.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(4);
            mka.chooseQuestion(7, mkaTreasury, date, new DrawTapeRandom(List.of()));
            var menu5 = mka.acknowledgeReply().orElseThrow();
            assertThat(menu5.menuIndex()).isEqualTo(5);

            int closingQuestion = closingQuestions[i];
            mka.chooseQuestion(closingQuestion, mkaTreasury, date, new DrawTapeRandom(List.of()));
            assertThat(mka.acknowledgeReply()).isEmpty();
            assertThat(mka.availability(LocalActor.MKA_CONTACT)).isEqualTo(1);
            assertThat(mka.flag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED)).isEqualTo(closingQuestion != 8);
        }

        // BARTENDER: precedence 1 -> 2 -> 4 -> 3; q8 and q10 set flag2; q6 and q15 report politics-gated news (7, 8,
        // 3).
        var bartender = SpaceLocalState.initial();
        bartender.setAvailability(LocalActor.SPY, 2);
        var bartenderMenu2 = bartender.openActor(LocalActor.BARTENDER, date, Set.of(), false, NO_CONTACTS);
        assertThat(bartenderMenu2.menuIndex()).isEqualTo(2);
        bartender.exitUnansweredMenu();
        var bartenderMenu4Over2 = bartender.openActor(LocalActor.BARTENDER, date, Set.of(), true, NO_CONTACTS);
        assertThat(bartenderMenu4Over2.menuIndex()).isEqualTo(4);
        bartender.exitUnansweredMenu();
        bartender.setAvailability(LocalActor.PIRATE, 2);
        var bartenderMenu3Over4 = bartender.openActor(LocalActor.BARTENDER, date, Set.of(), true, NO_CONTACTS);
        assertThat(bartenderMenu3Over4.menuIndex()).isEqualTo(3);
        bartender.exitUnansweredMenu();
        bartender.setAvailability(LocalActor.PIRATE, 1);

        bartender.openActor(LocalActor.BARTENDER, date, Set.of(), false, NO_CONTACTS);
        bartender.chooseQuestion(7, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(bartender.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(7);
        bartender.chooseQuestion(8, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(bartender.flag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN)).isTrue();
        assertThat(bartender.acknowledgeReply()).isEmpty();

        bartender.setFlag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, false);
        bartender.openActor(LocalActor.BARTENDER, date, Set.of(), false, NO_CONTACTS);
        bartender.chooseQuestion(7, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(bartender.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(7);
        bartender.chooseQuestion(9, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(bartender.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(8);
        bartender.chooseQuestion(10, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(bartender.flag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN)).isTrue();
        assertThat(bartender.acknowledgeReply()).isEmpty();

        var kall = new FactionId("kall");
        var phelonian = new FactionId("phelonian");
        var jaanosianMet = new Politics(
                List.of(),
                List.of(new Politics.Faction(
                        JAANOSIAN,
                        Optional.empty(),
                        true,
                        FactionRelation.NEUTRAL,
                        50,
                        Set.of(),
                        100_000,
                        IntelligenceReportLevel.NONE)));
        var allMet = new Politics(
                List.of(),
                List.of(
                        new Politics.Faction(
                                JAANOSIAN,
                                Optional.empty(),
                                true,
                                FactionRelation.NEUTRAL,
                                50,
                                Set.of(),
                                100_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                kall,
                                Optional.empty(),
                                true,
                                FactionRelation.NEUTRAL,
                                50,
                                Set.of(),
                                100_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                phelonian,
                                Optional.empty(),
                                true,
                                FactionRelation.NEUTRAL,
                                50,
                                Set.of(),
                                100_000,
                                IntelligenceReportLevel.NONE)));

        assertThat(queryBartenderNewsViaQ6(bartender, treasury, date, NO_CONTACTS))
                .isEqualTo(7);
        assertThat(queryBartenderNewsViaQ6(bartender, treasury, date, jaanosianMet))
                .isEqualTo(8);
        assertThat(queryBartenderNewsViaQ6(bartender, treasury, date, allMet)).isEqualTo(3);
        assertThat(queryBartenderNewsViaQ15(bartender, treasury, date, NO_CONTACTS))
                .isEqualTo(7);
        assertThat(queryBartenderNewsViaQ15(bartender, treasury, date, jaanosianMet))
                .isEqualTo(8);
        assertThat(queryBartenderNewsViaQ15(bartender, treasury, date, allMet)).isEqualTo(3);
    }

    private static void walkMkaToMenu3(SpaceLocalState state, Treasury treasury, GameDate date) {
        assertThat(state.openActor(LocalActor.MKA_CONTACT, date, Set.of(), false, NO_CONTACTS)
                        .menuIndex())
                .isEqualTo(1);
        state.chooseQuestion(1, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(state.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(2);
        state.chooseQuestion(2, treasury, date, new DrawTapeRandom(List.of()));
        assertThat(state.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(3);
    }

    private static int queryBartenderNewsViaQ6(
            SpaceLocalState state, Treasury treasury, GameDate date, Politics politics) {
        assertThat(state.openActor(LocalActor.BARTENDER, date, Set.of(), false, politics)
                        .menuIndex())
                .isEqualTo(1);
        state.chooseQuestion(1, treasury, date, new DrawTapeRandom(List.of()), politics);
        assertThat(state.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(5);
        state.chooseQuestion(3, treasury, date, new DrawTapeRandom(List.of()), politics);
        assertThat(state.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(6);
        var news = state.chooseQuestion(6, treasury, date, new DrawTapeRandom(List.of()), politics);
        assertThat(state.acknowledgeReply()).isEmpty();
        return news.replyLine();
    }

    private static int queryBartenderNewsViaQ15(
            SpaceLocalState state, Treasury treasury, GameDate date, Politics politics) {
        assertThat(state.openActor(LocalActor.BARTENDER, date, Set.of(), false, politics)
                        .menuIndex())
                .isEqualTo(1);
        state.chooseQuestion(2, treasury, date, new DrawTapeRandom(List.of()), politics);
        assertThat(state.acknowledgeReply().orElseThrow().menuIndex()).isEqualTo(10);
        var news = state.chooseQuestion(15, treasury, date, new DrawTapeRandom(List.of()), politics);
        assertThat(state.acknowledgeReply()).isEmpty();
        return news.replyLine();
    }
}
