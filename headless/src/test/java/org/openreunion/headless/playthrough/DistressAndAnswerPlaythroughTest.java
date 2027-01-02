package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.Context;

/**
 * Tier 0 headless walkthroughs covering the Jaanosian distress message, pre-talk rolling autosave capture, Talk 4
 * acceptance vs refusal branches, in-interaction Disk persistence across choice-ready and locked-reply boundaries, and
 * no-Communicator line-6 suppression parity across synthetic, Floppy, and Official English CD editions.
 */
class DistressAndAnswerPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final long SEED_ACCEPT = 961L;
    private static final long SEED_REFUSE = 962L;
    private static final long SEED_NO_COMM = 963L;
    private static final long LOAD_ENTROPY = 561L;
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Distress with Communicator captures pre-talk autosave, grants Hunter/Laser Cannon/Army in Talk 4 q5, round-trips in-interaction Disk saves, and matches Floppy & English CD")
    void distressAcceptBranchTalk4AndAutosaveParity() throws IOException {
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        distressScenario(PlaythroughMediaMode.SYNTHETIC, BranchKind.ACCEPT_HELP),
                        distressScenario(PlaythroughMediaMode.DUAL_EDITION, BranchKind.ACCEPT_HELP)),
                CATALOGUE,
                seedForDistress(true),
                tempDir.resolve("distress-accept"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    @Test
    @DisplayName(
            "Distress refusal q6 exits Talk 4 without grants, and distress without Communicator emits line 6 without Talk 4 across editions")
    void distressRefusalAndMissingCommunicatorParity() throws IOException {
        var refuseReport = PlaythroughSuiteRunner.run(
                List.of(
                        distressScenario(PlaythroughMediaMode.SYNTHETIC, BranchKind.REFUSE_HELP),
                        distressScenario(PlaythroughMediaMode.DUAL_EDITION, BranchKind.REFUSE_HELP)),
                CATALOGUE,
                seedForDistress(true),
                tempDir.resolve("distress-refuse"),
                MediaEditionSupport.mediaRoots());
        assertThat(refuseReport.allPassed())
                .as(refuseReport.toMarkdownSummary())
                .isTrue();

        var noCommReport = PlaythroughSuiteRunner.run(
                List.of(
                        distressScenario(PlaythroughMediaMode.SYNTHETIC, BranchKind.NO_COMMUNICATOR),
                        distressScenario(PlaythroughMediaMode.DUAL_EDITION, BranchKind.NO_COMMUNICATOR)),
                CATALOGUE,
                seedForDistress(false),
                tempDir.resolve("distress-no-comm"),
                MediaEditionSupport.mediaRoots());
        assertThat(noCommReport.allPassed())
                .as(noCommReport.toMarkdownSummary())
                .isTrue();

        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(refuseReport.passedCount()).isEqualTo(expectedPasses);
        assertThat(noCommReport.passedCount()).isEqualTo(expectedPasses);
    }

    private enum BranchKind {
        ACCEPT_HELP(SEED_ACCEPT),
        REFUSE_HELP(SEED_REFUSE),
        NO_COMMUNICATOR(SEED_NO_COMM);

        private final long campaignSeed;

        BranchKind(long campaignSeed) {
            this.campaignSeed = campaignSeed;
        }
    }

    private static PlaythroughScenario distressScenario(PlaythroughMediaMode mode, BranchKind branch) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return branch.name().toLowerCase(Locale.ROOT) + "-"
                        + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "Distress and Talk 4 (" + branch + ") with dual-edition parity";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return branch.campaignSeed;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    var floppy = new Journey(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY), branch);
                    var cd = new Journey(
                            edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD), branch);
                    floppy.run();
                    cd.run();
                    assertThat(cd.observations)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus)")
                            .isEqualTo(floppy.observations);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppy.steps + cd.steps,
                            4,
                            "Floppy and Official English CD matched distress & Talk 4 observations for " + branch);
                }
                var single = new Journey(context, branch);
                single.run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this, single.steps, 2, "Distress and Talk 4 (" + branch + ") settled cleanly");
            }
        };
    }

    private static PlaythroughScenarioContext edition(
            PlaythroughScenarioContext context, Path root, PlaythroughMediaMode mode) {
        Path work = context.createIsolatedDir(mode.name());
        return new PlaythroughScenarioContext(
                context.catalogue(),
                context.seed(),
                work,
                work.resolve("saves"),
                new MediaBinding.AdmittedDirectory(root, mode));
    }

    private static final class Journey {
        private final PlaythroughScenarioContext context;
        private final BranchKind branch;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;
        private PlaySession session;
        private final List<SessionProjection> observations = new ArrayList<>();
        private int steps;

        Journey(PlaythroughScenarioContext context, BranchKind branch) {
            this.context = context;
            this.branch = branch;
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
            this.session = createSession(context, improvements, branch.campaignSeed, storage);
        }

        void run() {
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            steps += 3;

            // Inject SOS clocks after meeting 1/2 are marked complete so SOS fires in 2 hours.
            session = loadArmedDistressSession();

            int expectedLine = branch == BranchKind.NO_COMMUNICATOR ? 6 : 10;
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    10,
                    a -> a.pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                            && line.lineNumber() == expectedLine,
                    (n, _) -> n instanceof PendingNoticeView.StoryMessageLine line && line.lineNumber() == expectedLine
                            ? Decision.STOP_AT_NOTICE
                            : Decision.ACKNOWLEDGE,
                    new ArrayList<>());

            CampaignView.Active atNotice = active();
            var lineNotice = (PendingNoticeView.StoryMessageLine) atNotice.pendingNotice();
            assertThat(lineNotice.lineNumber()).isEqualTo(expectedLine);
            assertThat(lineNotice.subjectId()).isEqualTo("jaanosian");
            assertThat(CampaignPlaythroughStages.findResearch(atNotice, "hunter")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(CampaignPlaythroughStages.findResearch(atNotice, "laser-cannon")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(atNotice.economy().fleets().groupKindPermissions()).containsExactly(false, false, false, false);
            observations.add(projection());

            apply(new GameCommand.AcknowledgeNotice(lineNotice.noticeId()));

            if (branch == BranchKind.NO_COMMUNICATOR) {
                assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
                assertThat(active().economy().diplomacy().interaction()).isInstanceOf(ActiveInteractionView.None.class);
                assertThat(CampaignPlaythroughStages.findResearch(active(), "hunter")
                                .knowledge())
                        .isEqualTo(ResearchKnowledge.UNKNOWN);
                observations.add(projection());
                return;
            }

            // Pre-talk rolling autosave captured on SLOT 0 before Talk 4 begins.
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 1, List.of(1), false, 0, 0));

            SaveStorage.LoadResult rollingLoad = storage.read(new SaveSlot.RollingSlot(), context.catalogue());
            assertThat(rollingLoad).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
            CampaignSnapshot rollingSnap = ((SaveStorage.LoadResult.Loaded) rollingLoad).snapshot();
            assertThat(rollingSnap.activeScreen()).isEqualTo("COMMAND_ROOM");
            assertThat(rollingSnap.continuation()).isEqualTo(ContinuationKind.HOUR_READY);
            assertThat(rollingSnap.strategic().economy().storyClocks().jaanosianSosDone())
                    .isFalse();
            assertThat(rollingSnap.strategic().economy().storyClocks().jaanosianSosTimer())
                    .isEqualTo(1);

            if (branch == BranchKind.ACCEPT_HELP) {
                verifyAcceptHelpWithInInteractionDiskSaves();
            } else {
                verifyRefusalBranch();
            }
        }

        private void verifyAcceptHelpWithInInteractionDiskSaves() {
            // Checkpoint choice-ready Talk 4 Menu 1.
            SaveCheckpoint.on(session, storage, context, "talk4-menu1-choice")
                    .slot(3)
                    .inInteraction()
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.economy().diplomacy().interaction())
                                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 1, List.of(1), false, 0, 0));
                        assertThat(CampaignPlaythroughStages.findResearch(a, "hunter")
                                        .knowledge())
                                .isEqualTo(ResearchKnowledge.UNKNOWN);
                    })
                    .matchedContinuation((reference, restored) -> {
                        CampaignPlaythroughStages.apply(reference, new GameCommand.AnswerAlienTalk(1));
                        CampaignPlaythroughStages.apply(restored, new GameCommand.AnswerAlienTalk(1));
                        assertThat(CampaignPlaythroughStages.activeCampaign(restored)
                                        .economy()
                                        .diplomacy()
                                        .interaction())
                                .isEqualTo(CampaignPlaythroughStages.activeCampaign(reference)
                                        .economy()
                                        .diplomacy()
                                        .interaction());
                    })
                    .verify();

            apply(new GameCommand.AcknowledgeAlienTalkReply());
            apply(new GameCommand.AnswerAlienTalk(3));
            apply(new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), false, 0, 0));

            // Answer q5 -> grants Hunter, Laser Cannon, and Army BEFORE acknowledging reply!
            apply(new GameCommand.AnswerAlienTalk(5));
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), true, 6, 0));
            assertThat(CampaignPlaythroughStages.findResearch(active(), "hunter")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.DONE);
            assertThat(CampaignPlaythroughStages.findResearch(active(), "laser-cannon")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().fleets().groupKindPermissions()).containsExactly(true, false, false, false);
            observations.add(projection());

            // Checkpoint locked-reply Talk 4 terminal boundary, then resume and exit cleanly to COMMAND_ROOM.
            SaveCheckpoint.on(session, storage, context, "talk4-menu4-locked-reply")
                    .slot(4)
                    .inInteraction()
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.economy().diplomacy().interaction())
                                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), true, 6, 0));
                        assertThat(a.economy().fleets().groupKindPermissions())
                                .containsExactly(true, false, false, false);
                    })
                    .matchedContinuation((reference, restored) -> {
                        CampaignPlaythroughStages.apply(reference, new GameCommand.AcknowledgeAlienTalkReply());
                        CampaignPlaythroughStages.apply(restored, new GameCommand.AcknowledgeAlienTalkReply());
                        assertThat(reference.gateway().readProjection().activeScreen())
                                .isEqualTo(NavigationScreen.COMMAND_ROOM);
                        assertThat(restored.gateway().readProjection().activeScreen())
                                .isEqualTo(NavigationScreen.COMMAND_ROOM);
                    })
                    .verify();

            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active().economy().diplomacy().interaction()).isInstanceOf(ActiveInteractionView.None.class);
            assertThat(CampaignPlaythroughStages.findResearch(active(), "hunter")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.DONE);
            assertThat(CampaignPlaythroughStages.findResearch(active(), "laser-cannon")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().fleets().groupKindPermissions()).containsExactly(true, false, false, false);
            observations.add(projection());
        }

        private void verifyRefusalBranch() {
            apply(new GameCommand.AnswerAlienTalk(1));
            apply(new GameCommand.AcknowledgeAlienTalkReply());
            apply(new GameCommand.AnswerAlienTalk(2));
            apply(new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 3, List.of(4, 5, 6), false, 0, 0));
            apply(new GameCommand.AnswerAlienTalk(6));
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 3, List.of(4, 5, 6), true, 7, 0));
            assertThat(CampaignPlaythroughStages.findResearch(active(), "hunter")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(CampaignPlaythroughStages.findResearch(active(), "laser-cannon")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active().economy().fleets().groupKindPermissions()).containsExactly(false, false, false, false);

            apply(new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(CampaignPlaythroughStages.findResearch(active(), "hunter")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active().economy().fleets().groupKindPermissions()).containsExactly(false, false, false, false);
            observations.add(projection());
        }

        private PlaySession loadArmedDistressSession() {
            apply(new GameCommand.OpenCampaignDisk());
            apply(new GameCommand.RequestSave(1, "distress-base"));
            CampaignSnapshot base = NativeSaveCodec.decode(
                            storage.rawBytes(new SaveSlot.ManualSlot(1)).orElseThrow(), context.catalogue())
                    .snapshot();
            RetainedEconomyState eco = base.strategic().economy();
            RetainedEconomyState updatedEco = new RetainedEconomyState(
                    eco.treasuryCarry(),
                    eco.remoteOres(),
                    eco.storageAlertState(),
                    eco.colonyDetails(),
                    eco.personnel(),
                    eco.spaceLocal(),
                    eco.lastDiscoveryDate(),
                    eco.selectedBody(),
                    eco.activeResearchId(),
                    eco.satelliteTheftDone(),
                    eco.satelliteTheftTimer(),
                    eco.reconDetails(),
                    eco.messages(),
                    eco.activeFleetListMode(),
                    eco.selectedMobileFleetId(),
                    eco.selectedPlanetForceId(),
                    StoryClockState.builder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Done(true)
                            .jaanosianSosTimer(2)
                            .jaanosianFallTimer(80)
                            .build(),
                    eco.interaction(),
                    eco.selectedStarMapSystemId(),
                    eco.starterTasks());
            CampaignSnapshot armed = new CampaignSnapshot(
                    base.campaignId(),
                    base.capturedRevision(),
                    base.heroId(),
                    improvements,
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
                    new StrategicState(
                            base.strategic().politics(),
                            base.strategic().forces(),
                            base.strategic().records(),
                            updatedEco));
            assertThat(storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, armed))
                    .isInstanceOf(SaveStorage.WriteResult.Written.class);
            PlaySession loaded = createSession(context, improvements, branch.campaignSeed, storage);
            CampaignPlaythroughStages.apply(loaded, new GameCommand.OpenEntryDisk());
            CampaignPlaythroughStages.apply(loaded, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
            return loaded;
        }

        private void apply(GameCommand command) {
            CampaignPlaythroughStages.apply(session, command);
            steps++;
        }

        private CampaignView.Active active() {
            return CampaignPlaythroughStages.activeCampaign(session);
        }

        private SessionProjection projection() {
            return session.gateway().readProjection();
        }
    }

    private static PlaySession createSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage storage) {
        if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
            return PlaySession.forSyntheticTesting(
                    context.catalogue(), context.seed(), improvements, campaignSeed, storage);
        }
        return context.createMediaSession(improvements, RECIPE, campaignSeed, storage, () -> LOAD_ENTROPY);
    }

    private static NewGameSeed seedForDistress(boolean communicatorDone) throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String commKnowledge = communicatorDone ? "done" : "developing";
        String patched = replaceRequired(
                raw, "\"amnesty\\.p7\": \"discoverable-observatory\",", "\"amnesty.p7\": \"explored\",");
        patched = replaceRequired(
                patched, "(\"id\": \"communicator\",\\s*\"knowledge\": \")unknown\"", "$1" + commKnowledge + "\"");
        patched = replaceRequired(
                patched,
                "(\"id\": \"jaanosian\",\\s*\"currentHome\": \"amnesty\\.p7\",\\s*\"alive\": true,\\s*\"relation\":)\\s*\"uncontacted\",",
                "$1 \"neutral\",");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        if (Objects.equals(input, out)) {
            throw new IllegalStateException("Expected regex to match seed JSON: " + regex);
        }
        return out;
    }
}
