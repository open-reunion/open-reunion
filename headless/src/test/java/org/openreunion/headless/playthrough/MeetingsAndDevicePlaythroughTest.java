package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;

/**
 * Tier 0 headless playthrough covering Jaanosian diplomacy meetings (Talk 2 loan and return cue, Talk 3 hyperspace
 * analysis offer and unconditional credit debit, Jade fall to AlienScene 1 dismissal, device reveal gating, Star Map
 * Phoenix system switch, in-interaction Disk save/reload across choice-ready and locked-reply boundaries, and rolling
 * autosave write deduplication on storage failure).
 */
class MeetingsAndDevicePlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName(
            "Diplomacy playthrough reloads the loan reply, defers a direct save until JSONL acknowledgement, rejects a stale acknowledgement, and continues through device reveal")
    void diplomacyMeetingsDeviceRevealStarMapSwitchAndDiskReload() throws IOException {
        var storage = new InMemorySaveStorage();

        // Configure Communicator DONE, Phoenix visible (=0), and hyperspace work tuned for bounded test advance.
        NewGameSeed seed = seedForDiplomacyPlaythrough();
        PlaySession session =
                PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 505L, storage);

        CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
        CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
        assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.SwitchStarMapSystem("phoenix"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());

        // Arm story clocks so Meeting 1 triggers deterministically cleanly on the next settled hour tick.
        CampaignSnapshot armedSnap = injectDiplomacyClocks(session, storage);
        PlaySession diplomacySession = loadSnapshotSession(seed, armedSnap, 4, storage);

        // Advance until Meeting 1 transitions directly into ALIEN_TALK (Talk 2, Menu 1).
        CampaignPlaythroughStages.advanceHoursUntil(
                diplomacySession,
                10,
                _ -> diplomacySession.gateway().readProjection().activeScreen() == NavigationScreen.ALIEN_TALK,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());
        assertThat(diplomacySession.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);

        // In-interaction Disk save on Talk 2 choice-ready Menu 1.
        CampaignPlaythroughStages.apply(diplomacySession, new GameCommand.OpenCampaignDisk());
        assertThat(diplomacySession.gateway().readProjection().activeScreen())
                .isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        CampaignPlaythroughStages.apply(diplomacySession, new GameCommand.RequestSave(1, "talk2-choice-ready"));
        CampaignSnapshot talk2ChoiceSnap = NativeSaveCodec.decode(
                        storage.rawBytes(new SaveSlot.ManualSlot(1)).orElseThrow(), CATALOGUE)
                .snapshot();
        assertThat(talk2ChoiceSnap.activeScreen()).isEqualTo("ALIEN_TALK");
        assertThat(talk2ChoiceSnap.strategic().economy().interaction())
                .isEqualTo(new SettledInteraction.AlienTalk(2, 1, false, 0, 0, 0));

        // Answer Talk 2 Q1 -> locked reply -> save/reload via Entry Disk at locked-reply boundary -> ACK to Menu 2.
        assertThat(diplomacySession.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
        CampaignPlaythroughStages.apply(diplomacySession, new GameCommand.AnswerAlienTalk(1));
        var talk2Locked = (ActiveInteractionView.AlienTalk) CampaignPlaythroughStages.activeCampaign(diplomacySession)
                .economy()
                .diplomacy()
                .interaction();
        assertThat(talk2Locked.locked()).isTrue();
        assertThat(talk2Locked.replyLine()).isEqualTo(2);

        CampaignPlaythroughStages.apply(diplomacySession, new GameCommand.OpenCampaignDisk());
        CampaignPlaythroughStages.apply(diplomacySession, new GameCommand.RequestSave(2, "talk2-locked"));
        CampaignSnapshot talk2LockedSnap = NativeSaveCodec.decode(
                        storage.rawBytes(new SaveSlot.ManualSlot(2)).orElseThrow(), CATALOGUE)
                .snapshot();
        assertThat(talk2LockedSnap.strategic().economy().interaction())
                .isEqualTo(new SettledInteraction.AlienTalk(2, 1, true, 1, 2, 2));

        PlaySession resumedTalk2 = resumeLoanReplyThroughJsonl(seed, storage);
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AnswerAlienTalk(3));
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AcknowledgeAlienTalkReply());
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AnswerAlienTalk(4));
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AcknowledgeAlienTalkReply());

        assertThat(resumedTalk2.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        CampaignView.Active afterLoan = CampaignPlaythroughStages.activeCampaign(resumedTalk2);
        assertThat(afterLoan.economy().personnel().scientistLoanTimer()).isPositive();
        assertThat(afterLoan.economy().research().developerAvailable()).isFalse();

        // Advance until developer returns (line 8 ACK grants trade-ship & Command Room hologram cue).
        var returnNotices = new ArrayList<PendingNoticeView>();
        CampaignPlaythroughStages.advanceHoursUntil(
                resumedTalk2,
                100,
                a -> a.economy().personnel().scientistLoanTimer() == 0
                        && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                returnNotices);
        assertThat(returnNotices)
                .anySatisfy(n -> assertThat(n)
                        .isInstanceOfSatisfying(
                                PendingNoticeView.StoryMessageLine.class,
                                s -> assertThat(s.lineNumber()).isEqualTo(8)));
        CampaignView.Active afterReturn = CampaignPlaythroughStages.activeCampaign(resumedTalk2);
        assertThat(CampaignPlaythroughStages.findResearch(afterReturn, "trade-ship")
                        .knowledge())
                .isEqualTo(ResearchKnowledge.DONE);
        assertThat(afterReturn.economy().research().commandRoomHologramCue()).isPositive();
        assertThat(afterReturn.economy().research().commandRoomHologramVecOrdinal())
                .isEqualTo(9);

        // Advance to Meeting 2 (line 9 -> Talk 3) -> accept hyperspace analysis (-16,000 debit) -> Fall Scene 1 ->
        // Reveal.
        var talk3Notices = new ArrayList<PendingNoticeView>();
        CampaignPlaythroughStages.advanceHoursUntil(
                resumedTalk2,
                160,
                a -> a.pendingNotice() instanceof PendingNoticeView.StoryMessageLine s && s.lineNumber() == 9,
                (n, _) -> n instanceof PendingNoticeView.StoryMessageLine s && s.lineNumber() == 9
                        ? Decision.STOP_AT_NOTICE
                        : Decision.ACKNOWLEDGE,
                talk3Notices);
        var line9 = (PendingNoticeView.StoryMessageLine)
                CampaignPlaythroughStages.activeCampaign(resumedTalk2).pendingNotice();
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AcknowledgeNotice(line9.noticeId()));
        assertThat(resumedTalk2.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);

        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AnswerAlienTalk(1));
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AcknowledgeAlienTalkReply());
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AnswerAlienTalk(2));
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AcknowledgeAlienTalkReply());
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AnswerAlienTalk(5));
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AcknowledgeAlienTalkReply());
        long creditsBeforeQ6 = CampaignPlaythroughStages.activeCampaign(resumedTalk2)
                .resources()
                .credits();
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AnswerAlienTalk(6));
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AcknowledgeAlienTalkReply());

        CampaignView.Active afterTalk3 = CampaignPlaythroughStages.activeCampaign(resumedTalk2);
        assertThat(afterTalk3.resources().credits()).isEqualTo(creditsBeforeQ6 - 16_000L);
        assertThat(CampaignPlaythroughStages.findResearch(afterTalk3, "hyperspace-drive")
                        .knowledge())
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(afterTalk3.economy().research().deviceRevealed()).isFalse();

        // Trying to research hyperspace-drive before device reveal fails.
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.OpenResearch());
        assertThat(CampaignPlaythroughStages.submitRaw(resumedTalk2, new GameCommand.ToggleResearch("hyperspace-drive"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.ReturnToCommandRoom());

        // Advance to Jade Fall (line 11 ACK -> ALIEN_SCENE 1 -> DismissAlienScene) and Device Reveal (line 30 ACK).
        var fallNotices = new ArrayList<PendingNoticeView>();
        CampaignPlaythroughStages.advanceHoursUntil(
                resumedTalk2,
                180,
                a -> a.pendingNotice() instanceof PendingNoticeView.StoryMessageLine s && s.lineNumber() == 11,
                (n, _) -> n instanceof PendingNoticeView.StoryMessageLine s && s.lineNumber() == 11
                        ? Decision.STOP_AT_NOTICE
                        : Decision.ACKNOWLEDGE,
                fallNotices);
        var line11 = (PendingNoticeView.StoryMessageLine)
                CampaignPlaythroughStages.activeCampaign(resumedTalk2).pendingNotice();
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.AcknowledgeNotice(line11.noticeId()));
        assertThat(resumedTalk2.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(CampaignPlaythroughStages.activeCampaign(resumedTalk2)
                        .economy()
                        .diplomacy()
                        .activeAlienScene())
                .isEqualTo(1);
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.DismissAlienScene());
        assertThat(resumedTalk2.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

        var revealNotices = new ArrayList<PendingNoticeView>();
        CampaignPlaythroughStages.advanceHoursUntil(
                resumedTalk2,
                400,
                a -> a.economy().research().deviceRevealed() && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                revealNotices);
        assertThat(revealNotices)
                .anySatisfy(n -> assertThat(n)
                        .isInstanceOfSatisfying(
                                PendingNoticeView.StoryMessageLine.class,
                                s -> assertThat(s.lineNumber()).isEqualTo(30)));

        // Research hyperspace-drive to DONE -> verify Star Map system switch to phoenix succeeds!
        CampaignPlaythroughStages.startResearch(resumedTalk2, "hyperspace-drive");
        CampaignPlaythroughStages.advanceHoursUntil(
                resumedTalk2,
                250,
                a -> CampaignPlaythroughStages.findResearch(a, "hyperspace-drive")
                                        .knowledge()
                                == ResearchKnowledge.DONE
                        && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());

        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.OpenStarMap());
        CampaignPlaythroughStages.apply(resumedTalk2, new GameCommand.SwitchStarMapSystem("phoenix"));
        assertThat(CampaignPlaythroughStages.activeCampaign(resumedTalk2)
                        .economy()
                        .starMap()
                        .selectedSystemId())
                .isEqualTo("phoenix");

        // Verify rolling autosave write dedup when rolling storage write fails.
        int[] rollingWriteAttempts = {0};
        SaveStorage failingRollingStorage = new SaveStorage() {
            @Override
            public List<SaveSlotSummary> listSummaries(DefinitionCatalogue catalogue) {
                return storage.listSummaries(catalogue);
            }

            @Override
            public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
                return storage.read(slot, catalogue);
            }

            @Override
            public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
                if (slot instanceof SaveSlot.RollingSlot) {
                    rollingWriteAttempts[0]++;
                    return new WriteResult.Failed("Simulated I/O error");
                }
                return storage.write(slot, kind, snapshot);
            }
        };
        CampaignSnapshot autosaveSnap = withAutosaveEnabled(resumedTalk2, storage);
        PlaySession autosaveFailSession = loadSnapshotSession(seed, autosaveSnap, 5, failingRollingStorage);
        // Step across 7 midnights so midnight autosave attempts 1 rolling write (fails), then open Colony Surface
        // twice -> still 1 attempt per captured candidate.
        CampaignPlaythroughStages.advanceHoursUntil(
                autosaveFailSession,
                200,
                a -> a.elapsedHours() >= 1 && rollingWriteAttempts[0] >= 1,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());
        assertThat(rollingWriteAttempts[0]).isEqualTo(1);
        CampaignPlaythroughStages.apply(autosaveFailSession, new GameCommand.OpenColonySurface());
        CampaignPlaythroughStages.apply(autosaveFailSession, new GameCommand.ReturnToCommandRoom());
        CampaignPlaythroughStages.apply(autosaveFailSession, new GameCommand.OpenColonySurface());
        assertThat(rollingWriteAttempts[0]).isEqualTo(1);
    }

    private static PlaySession resumeLoanReplyThroughJsonl(NewGameSeed seed, SaveStorage storage) throws IOException {
        var deferredSlot = new SaveSlot.ManualSlot(6);
        var deferredWrites = new ArrayList<CampaignSnapshot>();
        var countedStorage = new SaveStorage() {
            @Override
            public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
                return storage.read(slot, catalogue);
            }

            @Override
            public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
                if (deferredSlot.equals(slot)) {
                    deferredWrites.add(snapshot);
                }
                return storage.write(slot, kind, snapshot);
            }
        };
        PlaySession session = PlaySession.forRandomTesting(CATALOGUE, seed, 505L, countedStorage, () -> 707L);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenEntryDisk());
        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);

        ParsedJsonObject requested =
                CampaignPlaythroughStages.runJsonl(session, """
                {"command":"requestSave","slot":6,"requestId":"after-loan-reply"}
                """).getFirst();
        assertThat(requested.requireString("status")).isEqualTo("APPLIED");
        ParsedJsonObject deferred = requested.requireObject("saveRequestStatus");
        assertThat(deferred.requireString("status")).isEqualTo("DEFERRED");
        assertThat(deferred.requireString("requestId")).isEqualTo("after-loan-reply");
        assertThat(deferred.requireInt("slotIndex")).isEqualTo(6);
        assertThat(deferredWrites).isEmpty();

        long firstReplyRevision = requested.requireLong("revision");
        List<ParsedJsonObject> responses =
                CampaignPlaythroughStages.runJsonl(session, """
                {"command":"acknowledgeAlienTalkReply","expectedRevision":%d}
                {"command":"answerAlienTalk","questionId":2}
                {"command":"acknowledgeAlienTalkReply","expectedRevision":%d}
                {"command":"acknowledgeAlienTalkReply"}
                """.formatted(firstReplyRevision, firstReplyRevision));
        assertThat(responses).hasSize(4);
        ParsedJsonObject openedMenu = responses.getFirst();
        assertThat(openedMenu.requireString("status")).isEqualTo("APPLIED");
        assertThat(openedMenu.requireString("activeScreen")).isEqualTo("ALIEN_TALK");
        assertThat(alienTalkJson(openedMenu).toCanonicalString())
                .isEqualTo(
                        "{\"kind\":\"alien-talk\",\"locked\":false,\"menuNumber\":2,\"nextMenuNumber\":0,\"questions\":[2],\"replyLine\":0,\"talkId\":2}");
        ParsedJsonObject written = openedMenu.requireObject("saveRequestStatus");
        assertThat(written.requireString("status")).isEqualTo("WRITTEN");
        assertThat(written.requireString("requestId")).isEqualTo("after-loan-reply");
        assertThat(written.requireLong("revision")).isEqualTo(openedMenu.requireLong("revision"));
        assertThat(deferredWrites).hasSize(1);
        assertThat(storage.read(deferredSlot, CATALOGUE))
                .isInstanceOfSatisfying(SaveStorage.LoadResult.Loaded.class, saved -> {
                    assertThat(saved.snapshot()).isEqualTo(deferredWrites.getFirst());
                    assertThat(saved.snapshot().capturedRevision()).isEqualTo(openedMenu.requireLong("revision"));
                    assertThat(saved.snapshot().strategic().economy().interaction())
                            .isEqualTo(new SettledInteraction.AlienTalk(2, 2, false, 0, 0, 0));
                });

        ParsedJsonObject locked = responses.get(1);
        assertThat(locked.requireString("status")).isEqualTo("APPLIED");
        assertThat(alienTalkJson(locked).toCanonicalString())
                .isEqualTo(
                        "{\"kind\":\"alien-talk\",\"locked\":true,\"menuNumber\":2,\"nextMenuNumber\":3,\"questions\":[2],\"replyLine\":3,\"talkId\":2}");
        ParsedJsonObject stale = responses.get(2);
        assertThat(stale.requireString("status")).isEqualTo("REJECTED");
        assertThat(stale.requireString("reason")).isEqualTo("STALE_REVISION");
        assertThat(stale.requireLong("revision")).isEqualTo(locked.requireLong("revision"));
        assertThat(alienTalkJson(stale).toCanonicalString())
                .isEqualTo(alienTalkJson(locked).toCanonicalString());
        assertThat(responses.getLast().requireString("status")).isEqualTo("APPLIED");
        assertThat(alienTalkJson(responses.getLast()).toCanonicalString())
                .isEqualTo(
                        "{\"kind\":\"alien-talk\",\"locked\":false,\"menuNumber\":3,\"nextMenuNumber\":0,\"questions\":[3],\"replyLine\":0,\"talkId\":2}");
        return session;
    }

    private static ParsedJsonObject alienTalkJson(ParsedJsonObject response) {
        return response.requireObject("campaign").requireObject("economy").requireObject("interaction");
    }

    private static PlaySession loadSnapshotSession(
            NewGameSeed seed, CampaignSnapshot snapshot, int slotIndex, SaveStorage storage) {
        assertThat(storage.write(new SaveSlot.ManualSlot(slotIndex), SaveKind.MANUAL, snapshot))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        PlaySession session = PlaySession.forRandomTesting(CATALOGUE, seed, 505L, storage, () -> 707L);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenEntryDisk());
        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(slotIndex)));
        return session;
    }

    private static CampaignSnapshot injectDiplomacyClocks(PlaySession session, InMemorySaveStorage storage) {
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
        CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "diplomacy-seed"));
        String json = storage.rawJson(new SaveSlot.ManualSlot(1)).orElseThrow();
        String mutated = json.replaceFirst(
                "\"currentSkills\":\\{[^}]+\\}",
                "\"currentSkills\":{\"artificialIntelligence\":5,\"electronics\":5,\"mathematics\":5,\"physics\":5}");
        assertThat(mutated).isNotEqualTo(json);
        var envelope = StrictJson.parseObject(mutated, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS);
        String rehashed =
                mutated.replace(envelope.requireString("sha256"), envelope.canonicalSha256Excluding("sha256"));
        var base = NativeSaveCodec.decode(rehashed.getBytes(StandardCharsets.UTF_8), CATALOGUE)
                .snapshot();
        var eco = base.strategic().economy();
        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        expMap.putAll(eco.personnel().currentExperience());
        expMap.put(StaffRole.DEVELOPER, 10);
        var updatedPersonnel = new RetainedEconomyState.PersonnelSnapshot(
                eco.personnel().appointments(),
                expMap,
                eco.personnel().currentSkills(),
                eco.personnel().courses(),
                eco.personnel().activeQuote(),
                eco.personnel().scientistLoanTimer());
        var updatedEco = eco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(eco.treasuryCarry())
                .remoteOres(eco.remoteOres())
                .storageAlertState(eco.storageAlertState())
                .colonyDetails(eco.colonyDetails())
                .personnel(updatedPersonnel)
                .spaceLocal(eco.spaceLocal())
                .selectedBody(eco.selectedBody())
                .activeResearchId(eco.activeResearchId())
                .satelliteTheftDone(eco.satelliteTheftDone())
                .satelliteTheftTimer(eco.satelliteTheftTimer())
                .reconDetails(eco.reconDetails())
                .messages(eco.messages())
                .activeFleetListMode(eco.activeFleetListMode())
                .selectedMobileFleetId(eco.selectedMobileFleetId())
                .selectedPlanetForceId(eco.selectedPlanetForceId())
                .storyClocks(StoryClockState.builder()
                        .jaanosianMeeting1Timer(1)
                        .jaanosianMeeting2Timer(110)
                        .jaanosianSosTimer(900)
                        .jaanosianFallTimer(140)
                        .deviceRevealTimer(160)
                        .build())
                .interaction(eco.interaction())
                .selectedStarMapSystemId(eco.selectedStarMapSystemId())
                .build();
        return new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                base.improvements(),
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                99,
                base.continuation(),
                base.admittedPhase(),
                Context.RUNNING,
                "COMMAND_ROOM",
                250_000L,
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces(),
                        base.strategic().records(),
                        updatedEco));
    }

    private static CampaignSnapshot withAutosaveEnabled(PlaySession session, InMemorySaveStorage storage) {
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
        CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(3, "autosave-dedup-base"));
        var base = NativeSaveCodec.decode(
                        storage.rawBytes(new SaveSlot.ManualSlot(3)).orElseThrow(), CATALOGUE)
                .snapshot();
        return new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                base.improvements().with(Improvement.AUTOSAVE, true),
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                new GameDate(
                        base.date().year(), base.date().month(), base.date().day(), 23),
                base.opportunityCounter(),
                base.continuation(),
                base.admittedPhase(),
                Context.RUNNING,
                "COMMAND_ROOM",
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                base.strategic());
    }

    private static NewGameSeed seedForDiplomacyPlaythrough() throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String patched = raw.replace("\"amnesty.p7\": \"discoverable-observatory\",", "\"amnesty.p7\": \"explored\",")
                .replace("\"phoenix\": \"hidden\",", "\"phoenix\": \"discovered\",")
                .replace("\"developer\": 0,", "\"developer\": 10,")
                .replace(
                        "\"id\": \"communicator\",\n          \"knowledge\": \"unknown\"",
                        "\"id\": \"communicator\",\n          \"knowledge\": \"done\"")
                .replace("\"hyperspace-drive\": 10000,", "\"hyperspace-drive\": 100,")
                .replace(
                        "\"id\": \"jaanosian\",\n          \"currentHome\": \"amnesty.p7\",\n          \"alive\": true,\n          \"relation\": \"uncontacted\",",
                        "\"id\": \"jaanosian\",\n          \"currentHome\": \"amnesty.p7\",\n          \"alive\": true,\n          \"relation\": \"neutral\",");
        assertThat(patched).isNotEqualTo(raw);
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }
}
