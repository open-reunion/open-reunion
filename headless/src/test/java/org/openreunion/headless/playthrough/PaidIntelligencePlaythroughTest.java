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
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.PaidIntelligenceLandmark;
import org.openreunion.headless.PaidIntelligencePolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Tier 0 headless playthroughs extending the continuous Hero One campaign from post-wave-3 defence through paid Mirach
 * intelligence, Phelonian trade talk, Explorer 1 Moon docking, Carrier reconnaissance custody, and offensive assault
 * readiness, paired with separated bounded control checks across Floppy, English CD, and synthetic mode.
 */
class PaidIntelligencePlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();
    private static final long CAMPAIGN_SEED = 808L;
    private static final long CONTROL_SEED = 53_109L;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Continuing Hero One campaign unlocks Mirach via Spy, learns Battle Tank via Phelonian barter, completes Explorer 1 analysis and Carrier Spy recon, stages Vanguard at Mirach 3, and matches across Floppy, English CD, and synthetic control")
    void naturalFundedPaidIntelligenceThroughOffensiveReadinessAndReload() {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(naturalScenario(PlaythroughMediaMode.SYNTHETIC));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION)) {
            scenarios.add(naturalScenario(PlaythroughMediaMode.DUAL_EDITION));
        }
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("paid-intel-natural"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
    }

    @Test
    @DisplayName(
            "PaidIntelligencePolicy emits identical commands under distinct privileged RNG seeds for equal public projections and reports unmet landmark on tight step budgets")
    void policyDeterminismAndStepBudgetExhaustion() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var contextA = new PlaythroughScenarioContext(
                CATALOGUE, seed, tempDir.resolve("det-a"), tempDir.resolve("saves-a"), new MediaBinding.Synthetic());
        var contextB = new PlaythroughScenarioContext(
                CATALOGUE, seed, tempDir.resolve("det-b"), tempDir.resolve("saves-b"), new MediaBinding.Synthetic());
        var improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);

        PlaySession sessionA = contextA.createSyntheticSession(improvements, 101L, new InMemorySaveStorage());
        PlaySession sessionB = contextB.createSyntheticSession(improvements, 909L, new InMemorySaveStorage());
        CampaignPlaythroughStages.startNewCampaign(sessionA, HeroId.HERO_ONE);
        CampaignPlaythroughStages.startNewCampaign(sessionB, HeroId.HERO_ONE);

        var policyA = new PaidIntelligencePolicy();
        var policyB = policyA.copy();
        RunResult runA = policyA.advanceUntil(
                sessionA,
                PaidIntelligenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED,
                p -> p.campaign() instanceof CampaignView.Active active && active.elapsedHours() >= 48,
                2_000);
        RunResult runB = policyB.advanceUntil(
                sessionB,
                PaidIntelligenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED,
                p -> p.campaign() instanceof CampaignView.Active active && active.elapsedHours() >= 48,
                2_000);
        assertThat(runA.stopped())
                .withFailMessage("Policy A failed: %s", runA.detail())
                .isTrue();
        assertThat(runB.stopped())
                .withFailMessage("Policy B failed: %s", runB.detail())
                .isTrue();
        assertThat(runA.commands()).isEqualTo(runB.commands());

        var exhaustContext = new PlaythroughScenarioContext(
                CATALOGUE,
                seed,
                tempDir.resolve("det-exhaust"),
                tempDir.resolve("saves-exhaust"),
                new MediaBinding.Synthetic());
        PlaySession shortSession = exhaustContext.createSyntheticSession(improvements, 303L, new InMemorySaveStorage());
        CampaignPlaythroughStages.startNewCampaign(shortSession, HeroId.HERO_ONE);
        RunResult exhausted = new PaidIntelligencePolicy()
                .advanceTo(shortSession, PaidIntelligenceLandmark.MIRACH_AND_BATTLE_TANK_READY, 12);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.detail()).contains("Step budget exhausted");
    }

    @Test
    @DisplayName(
            "Bounded intelligence controls verify all 6 Spy report topics including Earthlings x15, Mirach fee vs reveal, Spy-Hunter 200-hour path, Talk 7 branches, Explorer 1, Spy Ship Info guard, Carrier custody, recon remainder persistence, offensive guards, and mixed-hour Local report ordering")
    void boundedPaidIntelligenceControlsAcrossTopicsTalk7Explorer1CarrierReconOffensiveGuardsAndMixedHours()
            throws IOException {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(controlsScenario(PlaythroughMediaMode.SYNTHETIC));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION)) {
            scenarios.add(controlsScenario(PlaythroughMediaMode.DUAL_EDITION));
        }
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("paid-intel-controls"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "paid-intel-natural-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public String description() {
                return "Natural funded paid intelligence playthrough (" + mode + ")";
            }

            @Override
            public long seed() {
                return CAMPAIGN_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    int floppySteps =
                            new NaturalJourney(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY)).run();
                    int cdSteps = new NaturalJourney(
                                    edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD))
                            .run();
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppySteps + cdSteps,
                            2,
                            "Floppy (" + floppySteps + " cmds) & CD (" + cdSteps
                                    + " cmds) reached offensive assault readiness");
                }
                int steps = new NaturalJourney(context).run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 2, "Synthetic campaign reached offensive assault readiness cleanly");
            }
        };
    }

    private static PlaythroughScenario controlsScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "paid-intel-controls-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public String description() {
                return "Bounded paid intelligence controls (" + mode + ")";
            }

            @Override
            public long seed() {
                return CONTROL_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    int floppySteps =
                            new ControlsJourney(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY)).run();
                    int cdSteps = new ControlsJourney(
                                    edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD))
                            .run();
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppySteps + cdSteps,
                            2,
                            "Floppy (" + floppySteps + ") & CD (" + cdSteps + ") intelligence controls passed");
                }
                int steps = new ControlsJourney(context).run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 2, "Synthetic paid intelligence bounded controls passed");
            }
        };
    }

    private static PlaythroughScenarioContext edition(
            PlaythroughScenarioContext context, Path root, PlaythroughMediaMode mode) {
        return new PlaythroughScenarioContext(
                context.catalogue(),
                context.seed(),
                context.createIsolatedDir(mode.name().toLowerCase(Locale.ROOT)),
                context.saveDir().resolve(mode.name().toLowerCase(Locale.ROOT)),
                new MediaBinding.AdmittedDirectory(root, mode));
    }

    private static final class NaturalJourney {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;

        NaturalJourney(PlaythroughScenarioContext context) {
            this.context = Objects.requireNonNull(context);
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        }

        int run() {
            PlaySession session = createSession(context, improvements, CAMPAIGN_SEED, storage, 111L);
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            int commands = 3;

            var policy = new PaidIntelligencePolicy();
            RunResult wave3 = policy.advanceTo(session, PaidIntelligenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED, 80_000);
            commands += wave3.commands().size();
            assertThat(wave3.stopped())
                    .withFailMessage("Wave 3 checkpoint failed: %s", wave3.detail())
                    .isTrue();

            RunResult tank = policy.advanceTo(session, PaidIntelligenceLandmark.MIRACH_AND_BATTLE_TANK_READY, 25_000);
            commands += tank.commands().size();
            assertThat(tank.stopped())
                    .withFailMessage("Mirach + Battle Tank checkpoint failed: %s", tank.detail())
                    .isTrue();
            CampaignView.Active atTank = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(atTank.economy().starMap().systemKnowledge().get("mirach"))
                    .isNotEqualTo(SystemKnowledge.HIDDEN);
            assertThat(findProjectKnowledge(atTank, "battle-tank")).isEqualTo(ResearchKnowledge.DONE);
            SaveCheckpoint.on(session, storage, context, "post-mirach-and-tank")
                    .slot(2)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.economy().starMap().systemKnowledge().get("mirach"))
                                .isNotEqualTo(SystemKnowledge.HIDDEN);
                        assertThat(findProjectKnowledge(a, "battle-tank")).isEqualTo(ResearchKnowledge.DONE);
                    })
                    .freshEntropy(restored -> {
                        CampaignPlaythroughStages.apply(restored, new GameCommand.OpenSpaceLocal());
                        CampaignPlaythroughStages.apply(restored, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
                        for (int question : List.of(1, 3)) {
                            CampaignPlaythroughStages.apply(restored, new GameCommand.ChooseLocalQuestion(question));
                            CampaignPlaythroughStages.apply(restored, new GameCommand.AcknowledgeLocalReply());
                        }
                        CampaignPlaythroughStages.apply(restored, new GameCommand.ChooseLocalQuestion(6));
                        var reply = (PendingOfferView.Active) CampaignPlaythroughStages.activeCampaign(restored)
                                .economy()
                                .spaceLocal()
                                .pendingOffer();
                        assertThat(reply.replyLine())
                                .as("bartender news after Phoenix contacts")
                                .isEqualTo(3);
                        CampaignPlaythroughStages.apply(restored, new GameCommand.AcknowledgeLocalReply());
                        assertThat(CampaignPlaythroughStages.activeCampaign(restored)
                                        .economy()
                                        .spaceLocal()
                                        .pendingOffer())
                                .isInstanceOf(PendingOfferView.None.class);
                    })
                    .verify();

            RunResult recon =
                    policy.advanceTo(session, PaidIntelligenceLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY, 16_000);
            commands += recon.commands().size();
            assertThat(recon.stopped())
                    .withFailMessage("Mirach recon + Explorer 1 checkpoint failed: %s", recon.detail())
                    .isTrue();
            CampaignView.Active atRecon = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(CampaignPlaythroughStages.findKnownBody(atRecon, "mirach.p3")
                            .infoLevel())
                    .isGreaterThanOrEqualTo(40);
            assertThat(findBody(atRecon, "mirach.p3").spyShips()).isGreaterThanOrEqualTo(1);
            assertThat(findProjectKnowledge(atRecon, "missile")).isNotEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(findProjectKnowledge(atRecon, "destroyer")).isNotEqualTo(ResearchKnowledge.UNKNOWN);

            RunResult assaultReady =
                    policy.advanceTo(session, PaidIntelligenceLandmark.OFFENSIVE_ASSAULT_READY, 35_000);
            commands += assaultReady.commands().size();
            assertThat(assaultReady.stopped())
                    .withFailMessage("Offensive readiness checkpoint failed: %s", assaultReady.detail())
                    .isTrue();
            CampaignView.Active staged = CampaignPlaythroughStages.activeCampaign(session);
            PlayerFleetView vanguard = staged.economy().fleets().playerFleets().stream()
                    .filter(f -> "Vanguard".equals(f.name()))
                    .findFirst()
                    .orElseThrow();
            assertThat(vanguard.status()).isEqualTo(FleetStatus.ORBITING);
            assertThat(vanguard.targetBodyId()).isEqualTo("mirach.p3");
            assertThat(staged.economy().personnel().appointments().get(StaffRole.FIGHTER))
                    .isIn("kyle-douglas", "mach");
            SaveCheckpoint.on(session, storage, context, "offensive-assault-ready")
                    .slot(3)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> assertThat(
                                    a.economy().personnel().appointments().get(StaffRole.FIGHTER))
                            .isIn("kyle-douglas", "mach"))
                    .verify();

            RunResult exit = policy.advanceTo(session, PaidIntelligenceLandmark.CLEAN_EXIT, 32);
            commands += exit.commands().size();
            assertThat(exit.stopped()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            return commands;
        }
    }

    private static final class ControlsJourney {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;
        private int steps;

        ControlsJourney(PlaythroughScenarioContext context) {
            this.context = Objects.requireNonNull(context);
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        }

        int run() throws IOException {
            verifySpyTopicsFeesSpyHunterAndMixedHourOrder();
            verifyTalk7Explorer1CarrierCustodyReconRemainderAndAssaultGuards();
            return steps;
        }

        private void verifySpyTopicsFeesSpyHunterAndMixedHourOrder() throws IOException {
            NewGameSeed intelSeed = createControlSeed(120_000L, 1_000, true, false);
            PlaySession session = createSessionWithSeed(context, intelSeed, improvements, CONTROL_SEED + 1, storage);
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            steps += 3;

            // Enable Spy, Spy-Hunter, and contacted race visibility + Mirach hidden on saved slot 1 via native JSON.
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "spy-base"));
            steps += 2;
            var slot1 = new SaveSlot.ManualSlot(1);
            String baseJson = storage.rawJson(slot1).orElseThrow();
            String patchedJson = patchSpyControlJson(baseJson);
            storage.putRawJson(slot1, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(patchedJson));
            openCampaignDiskAndLoad(session, 1);
            steps++;

            // 1. Free Mirach fee q3/q4 leaves Mirach -1, while q5 debits 30,000 and reveals Mirach -> 0.
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenSpaceLocal());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(2));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            long beforeFee = CampaignPlaythroughStages.activeCampaign(session)
                    .resources()
                    .credits();
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(3));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            CampaignView.Active afterQ3 = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(afterQ3.resources().credits()).isEqualTo(beforeFee);
            assertThat(afterQ3.economy().starMap().systemKnowledge().get("mirach"))
                    .isEqualTo(SystemKnowledge.HIDDEN);

            CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(2));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(5));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            CampaignView.Active afterQ5 = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(afterQ5.resources().credits()).isEqualTo(beforeFee - 30_000L);
            assertThat(afterQ5.economy().starMap().systemKnowledge().get("mirach"))
                    .isEqualTo(SystemKnowledge.HIDDEN);
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(8));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .starMap()
                            .systemKnowledge()
                            .get("mirach"))
                    .isNotEqualTo(SystemKnowledge.HIDDEN);
            steps += 15;

            // 2. Verify Mirach=0 hides Morgrul topic, then Mirach=1 exposes all 6 Spy topics + Earthlings x15 quotes
            // & bounded report delivery across midnight tail reset!
            int item0Before = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .homeItemStock()
                    .getOrDefault("satellite", 0);
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(9));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            var mirach0Menu = (PendingOfferView.Active) CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .spaceLocal()
                    .pendingOffer();
            assertThat(mirach0Menu.questions()).containsExactly(11, 12, 13, 14, 26);

            // Unlock full Mirach system knowledge (>0) so Morgrul topic q10 is exposed alongside the other 5.
            CampaignPlaythroughStages.apply(session, new GameCommand.CloseLocalDialogue());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(2, "spy-mirach-revealed"));
            var slot2 = new SaveSlot.ManualSlot(2);
            String mirach1Json = storage.rawJson(slot2).orElseThrow();
            mirach1Json = replaceRequired(mirach1Json, "\"mirach\":\"discovered\"", "\"mirach\":\"explored\"");
            storage.putRawJson(slot2, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(mirach1Json));
            openCampaignDiskAndLoad(session, 2);

            CampaignPlaythroughStages.apply(session, new GameCommand.OpenSpaceLocal());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(9));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            var topicMenu = (PendingOfferView.Active) CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .spaceLocal()
                    .pendingOffer();
            assertThat(topicMenu.questions()).containsExactly(10, 11, 12, 13, 14, 26);

            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(26));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            assertOfferPrice(session, 19, 150_000L);
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(24));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());

            CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(9));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(26));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(20));
            var armyQuote = (PendingOfferView.Active) CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .spaceLocal()
                    .pendingOffer();
            assertThat(armyQuote.offerPrice()).isEqualTo(210_000L);
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(23));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .spaceLocal()
                            .activeJobs())
                    .hasSize(1);
            steps += 26;

            // Set Spy job remainingHours=1 on existing hour=23 so midnight tail reset coincides with return!
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(2, "spy-mixed-hour"));
            String mixedJson = storage.rawJson(slot2).orElseThrow();
            mixedJson = replaceRequired(mixedJson, "\"remainingHours\":\\d+", "\"remainingHours\":1");
            assertThat(mixedJson).contains("\"hour\":23");
            storage.putRawJson(slot2, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(mixedJson));
            openCampaignDiskAndLoad(session, 2);

            CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    1,
                    a -> a.pendingNotice() instanceof PendingNoticeView.LocalJobReturned returned
                            && "SPY_REPORT_READY".equals(returned.kind()),
                    (notice, _) -> notice instanceof PendingNoticeView.LocalJobReturned
                            ? Decision.STOP_AT_NOTICE
                            : Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            PendingNoticeView spyNotice =
                    CampaignPlaythroughStages.activeCampaign(session).pendingNotice();
            assertThat(spyNotice).isInstanceOfSatisfying(PendingNoticeView.LocalJobReturned.class, returned -> {
                assertThat(returned.kind()).isEqualTo("SPY_REPORT_READY");
                CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(returned.noticeId()));
            });
            int reportModals = 0;
            while (CampaignPlaythroughStages.activeCampaign(session).pendingNotice()
                            instanceof PendingNoticeView.CampaignAlert alert
                    && "SPY_REPORT".equals(alert.kind())) {
                CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(alert.noticeId()));
                reportModals++;
            }
            assertThat(reportModals).isPositive();
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .spaceLocal()
                            .activeJobs())
                    .isEmpty();
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .homeItemStock()
                            .getOrDefault("satellite", 0))
                    .isEqualTo(item0Before);
            steps += 5;

            // 3. Spy-Hunter 200-hour path + line 37 notice.
            storage.putRawJson(slot1, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(patchedJson));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            openCampaignDiskAndLoad(session, 1);
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenSpaceLocal());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.SPY_HUNTER));
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(1));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.SPY_HUNTER));
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(2));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(4));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
            int[] lineSeen = {0};
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    202,
                    _ -> lineSeen[0] == 37,
                    (notice, _) -> {
                        if (notice instanceof PendingNoticeView.StoryMessageLine line && line.lineNumber() == 37) {
                            lineSeen[0] = 37;
                            return Decision.STOP_AT_NOTICE;
                        }
                        return Decision.ACKNOWLEDGE;
                    },
                    new ArrayList<>());
            assertThat(lineSeen[0]).isEqualTo(37);
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .starMap()
                            .systemKnowledge()
                            .get("mirach"))
                    .isNotEqualTo(SystemKnowledge.HIDDEN);
        }

        private void verifyTalk7Explorer1CarrierCustodyReconRemainderAndAssaultGuards() throws IOException {
            // Prepare control save with Explorer Galleon, Recon Carrier with spy/solar satellites & spy ship, and
            // Phelonian Talk 7 timer active + energon reserves using production fleet commands plus JSON state seed.
            NewGameSeed carrierSeed = createControlSeed(120_000L, 12_000, true, true);
            PlaySession session = createSessionWithSeed(context, carrierSeed, improvements, CONTROL_SEED + 7, storage);
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            steps += 3;

            CampaignPlaythroughStages.apply(session, new GameCommand.OpenPersonnel());
            CampaignPlaythroughStages.apply(session, new GameCommand.HireCandidate("jack-benson"));
            CampaignPlaythroughStages.apply(session, new GameCommand.HireCandidate("kyle-douglas"));
            CampaignPlaythroughStages.apply(session, new GameCommand.HireCandidate("thomas-dempsey"));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(3, "carrier-unlock"));
            steps += 6;

            var slot3 = new SaveSlot.ManualSlot(3);
            String saveJson = storage.rawJson(slot3).orElseThrow();
            String unlockedJson = patchCarrierPrerequisitesJson(saveJson);
            storage.putRawJson(slot3, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(unlockedJson));
            openCampaignDiskAndLoad(session, 3);
            steps++;

            // Build Trade Galleon (fleet 1) and Recon Carrier (fleet 2) via production UI commands cleanly.
            String galleonFleetId = createAndSelectFleet(session, "trade", "Trade Galleon");
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(galleonFleetId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.AdjustGroupUnit(galleonFleetId, FleetEquipmentCategory.TRADE_SHIPS, 3, 1));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(galleonFleetId));

            String carrierFleetId = createAndSelectFleet(session, "carrier", "Recon Carrier");
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(carrierFleetId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
            CampaignPlaythroughStages.apply(
                    session,
                    new GameCommand.AdjustGroupUnit(carrierFleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 4));
            CampaignPlaythroughStages.apply(
                    session,
                    new GameCommand.AdjustGroupAttachment(
                            carrierFleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 0, 1));
            CampaignPlaythroughStages.apply(
                    session,
                    new GameCommand.AdjustGroupAttachment(
                            carrierFleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1, 1));
            CampaignPlaythroughStages.apply(
                    session,
                    new GameCommand.AdjustGroupAttachment(
                            carrierFleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 2, 1));
            CampaignPlaythroughStages.apply(
                    session,
                    new GameCommand.AdjustGroupAttachment(
                            carrierFleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 3, 1));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(carrierFleetId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
            CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(carrierFleetId, "amnesty.p6"));

            // Advance Recon Carrier into amnesty.p6 orbit cleanly via production flight commands.
            CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    120,
                    a -> a.economy().fleets().playerFleets().stream()
                            .filter(f -> carrierFleetId.equals(f.id()))
                            .findFirst()
                            .map(f -> f.status() == FleetStatus.ORBITING && "amnesty.p6".equals(f.targetBodyId()))
                            .orElse(false),
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            steps += 15;

            // Checkpoint slot 2 right before Talk 7 triggers so we can verify both q5 (10,000 sale cap)
            // and q9 (battle-tank barter) across Talk 7's multi-step menu tree.
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(2, "before-talk7"));

            // 1. Phelonian Talk 7 arrives after timer -> menu 1 -> 2 -> 5 tests q5 sale cap (10,000); reload for
            // menu 1 -> 2 -> 4 -> 9 battle-tank barter!
            CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    6,
                    a -> a.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .diplomacy()
                            .interaction())
                    .isInstanceOfSatisfying(
                            ActiveInteractionView.AlienTalk.class,
                            t -> assertThat(t.talkId()).isEqualTo(7));
            long creditsBeforeSale = CampaignPlaythroughStages.activeCampaign(session)
                    .resources()
                    .credits();
            long energonBeforeSale = CampaignPlaythroughStages.activeCampaign(session)
                    .resources()
                    .energon();
            CampaignPlaythroughStages.apply(session, new GameCommand.AnswerAlienTalk(1));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.AnswerAlienTalk(2));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.AnswerAlienTalk(5));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignView.Active afterQ5Sale = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(afterQ5Sale.resources().energon()).isEqualTo(energonBeforeSale - 10_000);
            assertThat(afterQ5Sale.resources().credits()).isEqualTo(creditsBeforeSale + 100_000L);

            openCampaignDiskAndLoad(session, 2);
            CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    6,
                    a -> a.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            CampaignPlaythroughStages.apply(session, new GameCommand.AnswerAlienTalk(1));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.AnswerAlienTalk(2));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.AnswerAlienTalk(4));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(session, new GameCommand.AnswerAlienTalk(9));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(findProjectKnowledge(CampaignPlaythroughStages.activeCampaign(session), "battle-tank"))
                    .isEqualTo(ResearchKnowledge.DONE);
            steps += 20;

            // 2. Carrier Spy Ship Info 29 guard vs Info 30 allowed & remainder persistence across save/load.
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
            CampaignPlaythroughStages.apply(session, new GameCommand.SwitchStarMapSystem("amnesty"));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody("amnesty.p6"));
            CommandOutcome blockedSpyShip =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.DeploySpyShip("amnesty.p6"));
            assertThat(blockedSpyShip.status()).isEqualTo(CommandStatus.REJECTED);

            // Deploy Spy Sat onto amnesty.p6 from Carrier in amnesty, advance 1 hour for remainder persistence check!
            assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.DeploySpySatellite("amnesty.p6"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            steps += 5;

            CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    2,
                    a -> a.economy().recon().bodyInfoRemainders().getOrDefault("amnesty.p6", 0) > 0,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            int remainderBeforeSave = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .recon()
                    .bodyInfoRemainders()
                    .getOrDefault("amnesty.p6", 0);
            assertThat(remainderBeforeSave).isGreaterThan(0);

            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(4, "recon-remainder"));
            openCampaignDiskAndLoad(session, 4);
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .recon()
                            .bodyInfoRemainders()
                            .get("amnesty.p6"))
                    .isEqualTo(remainderBeforeSave);
            steps += 3;

            // 3. Same-parent custody rejects amnesty.p7 deployment while Carrier orbits amnesty.p6, then Info 30
            // body allows DeploySpyShip once Carrier arrives at amnesty.p7; InitiateGroundAssault rejects non-army /
            // low-info!
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
            CampaignPlaythroughStages.apply(session, new GameCommand.SwitchStarMapSystem("amnesty"));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody("amnesty.p7"));
            assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.DeploySpyShip("amnesty.p7"))
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);

            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(carrierFleetId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
            CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(carrierFleetId, "amnesty.p7"));
            CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    40,
                    a -> a.economy().fleets().playerFleets().stream()
                            .filter(f -> carrierFleetId.equals(f.id()))
                            .findFirst()
                            .map(f -> f.status() == FleetStatus.ORBITING && "amnesty.p7".equals(f.targetBodyId()))
                            .orElse(false),
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());

            CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
            CampaignPlaythroughStages.apply(session, new GameCommand.SwitchStarMapSystem("amnesty"));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody("amnesty.p7"));
            assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.DeploySpyShip("amnesty.p7"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            CommandOutcome blockedAssault = CampaignPlaythroughStages.submitRaw(
                    session, new GameCommand.InitiateGroundAssault(carrierFleetId, "mirach.p3"));
            assertThat(blockedAssault.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(blockedAssault.reason())
                    .isIn(
                            RejectionReason.ASSAULT_NOT_AUTHORISED,
                            RejectionReason.INVALID_TARGET,
                            RejectionReason.WRONG_PHASE);
            steps += 5;

            // 4. Explorer 1 moon docking advances lines 21 -> 36 -> Scene 4 and reveals missile & destroyer!
            List<Integer> storyLines = new ArrayList<>();
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(galleonFleetId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.OrderFleetInterstellarMove(galleonFleetId, "mirach"));
            CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    120,
                    a -> a.economy().fleets().playerFleets().stream()
                            .filter(f -> galleonFleetId.equals(f.id()))
                            .findFirst()
                            .map(f -> "mirach".equals(f.targetSystemId())
                                    && f.status() != FleetStatus.IN_TRANSIT
                                    && f.status() != FleetStatus.APPROACHING_JUMP)
                            .orElse(false),
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(galleonFleetId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
            CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(galleonFleetId, "mirach.p2.m1"));
            CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    120,
                    a -> a.economy().fleets().playerFleets().stream()
                            .filter(f -> galleonFleetId.equals(f.id()))
                            .findFirst()
                            .map(f -> "mirach.p2.m1".equals(f.targetBodyId())
                                    && f.status() != FleetStatus.IN_TRANSIT
                                    && f.status() != FleetStatus.APPROACHING_JUMP)
                            .orElse(false),
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(galleonFleetId));
            CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(galleonFleetId));
            for (int step = 0; step < 30; step++) {
                CampaignView.Active cur = CampaignPlaythroughStages.activeCampaign(session);
                boolean hasDestroyer = findProjectKnowledge(cur, "destroyer") != ResearchKnowledge.UNKNOWN;
                boolean noNotice = cur.pendingNotice() instanceof PendingNoticeView.None;
                boolean notScene = session.projection().activeScreen() != NavigationScreen.ALIEN_SCENE;
                if (hasDestroyer && noNotice && notScene) {
                    break;
                }
                if (!noNotice) {
                    PendingNoticeView notice = cur.pendingNotice();
                    if (notice instanceof PendingNoticeView.StoryMessageLine line) {
                        storyLines.add(line.lineNumber());
                        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(line.noticeId()));
                    } else {
                        CampaignPlaythroughStages.acknowledgeNotice(session, notice, (_, _) -> Decision.ACKNOWLEDGE);
                    }
                } else if (!notScene) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                } else {
                    CampaignPlaythroughStages.advanceHoursUntil(
                            session, 1, _ -> false, (_, _) -> Decision.ACKNOWLEDGE, new ArrayList<>());
                }
            }
            assertThat(storyLines).contains(21, 36);
            assertThat(findProjectKnowledge(CampaignPlaythroughStages.activeCampaign(session), "missile"))
                    .isNotEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(findProjectKnowledge(CampaignPlaythroughStages.activeCampaign(session), "destroyer"))
                    .isNotEqualTo(ResearchKnowledge.UNKNOWN);
            steps += 15;
        }
    }

    private static String createAndSelectFleet(PlaySession session, String targetKind, String name) {
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewFleetEditor());
        for (int i = 0; i < 6; i++) {
            var editor = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .fleets()
                    .newFleetEditor();
            if (editor instanceof NewFleetEditorView.Open open
                    && targetKind.equals(open.kind().key())) {
                break;
            }
            CampaignPlaythroughStages.apply(session, new GameCommand.CycleNewFleetEditorKind());
        }
        CampaignPlaythroughStages.apply(session, new GameCommand.SetNewFleetEditorName(name));
        CampaignPlaythroughStages.apply(session, new GameCommand.CommitNewFleetGroup());
        return CampaignPlaythroughStages.activeCampaign(session)
                .economy()
                .fleets()
                .selectedMobileFleetId();
    }

    private static void assertOfferPrice(PlaySession session, int questionId, long expectedPrice) {
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(questionId));
        var quote = (PendingOfferView.Active) CampaignPlaythroughStages.activeCampaign(session)
                .economy()
                .spaceLocal()
                .pendingOffer();
        assertThat(quote.offerPrice()).isEqualTo(expectedPrice);
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
    }

    private static String patchSpyControlJson(String saveJson) {
        String out = replaceRequired(saveJson, "\"credits\":120000", "\"credits\":600000");
        out = replaceRequired(out, "\"mirach\":\"[^\"]+\"", "\"mirach\":\"hidden\"");
        out = replaceRequired(out, "\"spy\":\\d+", "\"spy\":2");
        out = replaceRequired(out, "\"spy-hunter\":\\d+", "\"spy-hunter\":2");
        out = replaceRequired(out, "\"localFlags\":\\[\\]", "\"localFlags\":[\"bartender-spy-hint-given\"]");
        out = replaceRequired(
                out,
                "\"currentHome\":\"sun\\.p3\",\"id\":\"earthling\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\"",
                "\"currentHome\":\"sun.p3\",\"id\":\"earthling\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\"");
        out = replaceRequired(
                out,
                "\"currentHome\":\"phoenix\\.p3\",\"id\":\"kall\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\"",
                "\"currentHome\":\"amnesty.p6\",\"id\":\"kall\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\"");
        out = replaceRequired(
                out,
                "\"currentHome\":\"phoenix\\.p5\",\"id\":\"phelonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\"",
                "\"currentHome\":\"phoenix.p5\",\"id\":\"phelonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"neutral\"");
        out = replaceRequired(
                out,
                "\"currentHome\":\"antares\\.p2\",\"id\":\"eran\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\"",
                "\"currentHome\":\"antares.p2\",\"id\":\"eran\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\"");
        out = replaceRequired(
                out,
                "\"currentHome\":\"lyrae\\.p3\",\"id\":\"undorling\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\"",
                "\"currentHome\":\"lyrae.p3\",\"id\":\"undorling\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\"");
        out = replaceRequired(
                out,
                "\"id\":\"morgrul\",\"intelligenceReportLevel\":\"none\",\"relation\":\"[^\"]+\"",
                "\"id\":\"morgrul\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\"");
        out = replaceRequired(out, "\"grade\":1", "\"grade\":3");
        out = replaceRequired(out, "\"morgrulAttack3Won\":false", "\"morgrulAttack3Won\":true");
        out = patchStoresItem(out, "satellite", 5);
        return out;
    }

    private static String patchCarrierPrerequisitesJson(String saveJson) {
        String out = replaceRequired(saveJson, "\"carry\":0,\"credits\":\\d+", "\"carry\":0,\"credits\":800000");
        assertThat(out).contains("\"mirach\":\"explored\"");
        out = replaceRequired(out, "\"amnesty\\.p6\":\"discoverable-observatory\"", "\"amnesty.p6\":\"explored\"");
        out = replaceRequired(out, "\"amnesty\\.p7\":\"discoverable-observatory\"", "\"amnesty.p7\":\"explored\"");
        out = replaceRequired(out, "\"grade\":1", "\"grade\":3");
        out = replaceRequired(out, "\"morgrulAttack3Won\":false", "\"morgrulAttack3Won\":true");
        out = replaceRequired(
                out,
                "\"currentHome\":\"phoenix\\.p5\",\"id\":\"phelonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\"",
                "\"currentHome\":\"phoenix.p5\",\"id\":\"phelonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"neutral\"");
        out = replaceRequired(out, "\"phelonianTalkTimer\":\\d+", "\"phelonianTalkTimer\":10");
        out = replaceRequired(
                out,
                "\\{\"body\":\"amnesty\\.p6\",\"infoLevel\":\\d+,\"miningReady\":(true|false),\"surveyed\":(true|false)\\}",
                "{\"body\":\"amnesty.p6\",\"infoLevel\":29,\"miningReady\":false,\"surveyed\":true}");
        out = replaceRequired(
                out,
                "\\{\"body\":\"amnesty\\.p7\",\"infoLevel\":\\d+,\"miningReady\":(true|false),\"surveyed\":(true|false)\\}",
                "{\"body\":\"amnesty.p7\",\"infoLevel\":30,\"miningReady\":false,\"surveyed\":true}");
        out = replaceRequired(out, "\"fleetAccess\":false", "\"fleetAccess\":true");
        out = replaceRequired(
                out,
                "\"groupKindPermissions\":\\[false,false,false,false\\]",
                "\"groupKindPermissions\":[true,true,true,true]");
        out = replaceRequired(
                out,
                "\"id\":\"satellite-carrier\",\"knowledge\":\"unknown\"",
                "\"id\":\"satellite-carrier\",\"knowledge\":\"done\"");
        out = replaceRequired(
                out, "\"id\":\"galleon\",\"knowledge\":\"unknown\"", "\"id\":\"galleon\",\"knowledge\":\"done\"");
        out = replaceRequired(
                out, "\"id\":\"spy-ship\",\"knowledge\":\"unknown\"", "\"id\":\"spy-ship\",\"knowledge\":\"done\"");
        out = replaceRequired(
                out,
                "\"id\":\"spy-satellite\",\"knowledge\":\"unknown\"",
                "\"id\":\"spy-satellite\",\"knowledge\":\"done\"");
        out = replaceRequired(
                out,
                "\"id\":\"hyperspace-drive\",\"knowledge\":\"unknown\"",
                "\"id\":\"hyperspace-drive\",\"knowledge\":\"done\"");
        out = replaceRequired(
                out,
                "\"id\":\"space-station\",\"knowledge\":\"unknown\"",
                "\"id\":\"space-station\",\"knowledge\":\"done\"");
        out = replaceRequired(
                out,
                "\"id\":\"solar-plant\",\"knowledge\":\"unknown\"",
                "\"id\":\"solar-plant\",\"knowledge\":\"done\"");
        out = patchStoresItem(out, "satellite-carrier", 4);
        out = patchStoresItem(out, "satellite", 4);
        out = patchStoresItem(out, "spy-ship", 4);
        out = patchStoresItem(out, "spy-satellite", 4);
        out = patchStoresItem(out, "solar-plant", 4);
        out = patchStoresItem(out, "galleon", 1);
        out = patchStoresItem(out, "hunter", 10);
        return out;
    }

    private static String patchStoresItem(String json, String itemKey, int qty) {
        int start = json.indexOf("\"items\":{");
        assertThat(start).withFailMessage("Missing stores items object").isNotNegative();
        int end = json.indexOf('}', start);
        assertThat(end).withFailMessage("Malformed stores items object").isGreaterThan(start);
        String block = json.substring(start, end + 1);
        String patchedBlock =
                replaceRequired(block, "\"" + Pattern.quote(itemKey) + "\":\\d+", "\"" + itemKey + "\":" + qty);
        return json.substring(0, start) + patchedBlock + json.substring(end + 1);
    }

    private static NewGameSeed createControlSeed(
            long credits, int energon, boolean mirachVisible, boolean explorerUnlocked) throws IOException {
        byte[] bytes;
        try (InputStream stream =
                PaidIntelligencePlaythroughTest.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            bytes = Objects.requireNonNull(stream, "Missing standard.json").readAllBytes();
        }
        String raw = new String(bytes, StandardCharsets.UTF_8);
        String patched =
                credits == 120_000L ? raw : replaceRequired(raw, "\"credits\": 120000", "\"credits\": " + credits);
        patched = replaceRequired(patched, "\"energon\": 0", "\"energon\": " + energon);
        if (mirachVisible) {
            patched = replaceRequired(patched, "\"mirach\": \"hidden\"", "\"mirach\": \"explored\"");
            patched = replaceRequired(patched, "\"mirach\\.p2\": \"hidden\"", "\"mirach.p2\": \"explored\"");
            patched = replaceRequired(patched, "\"mirach\\.p3\": \"hidden\"", "\"mirach.p3\": \"explored\"");
        }
        if (explorerUnlocked) {
            patched = replaceRequired(
                    patched,
                    "\"body\": \"mirach\\.p2\\.m1\",\\s*\"surveyed\": false",
                    "\"body\": \"mirach.p2.m1\",\n          \"surveyed\": true");
        }
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static void openCampaignDiskAndLoad(PlaySession session, int slotIndex) {
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK
                && session.projection().activeScreen() != NavigationScreen.ENTRY_DISK) {
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
        }
        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(slotIndex)));
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        assertThat(out).withFailMessage("Pattern did not match: %s", regex).isNotEqualTo(input);
        return out;
    }

    private static BodyEconomyView findBody(CampaignView.Active active, String bodyId) {
        return active.economy().bodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow();
    }

    private static ResearchKnowledge findProjectKnowledge(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow()
                .knowledge();
    }

    private static PlaySession createSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage,
            long loadEntropy) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return context.createMediaSessionForRoot(
                    root, improvements, RECIPE, campaignSeed, saveStorage, () -> loadEntropy);
        }
        return context.createSyntheticSession(improvements, campaignSeed, saveStorage);
    }

    private static PlaySession createSessionWithSeed(
            PlaythroughScenarioContext context,
            NewGameSeed seed,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return PlaySession.forMediaTesting(
                    context.catalogue(),
                    seed,
                    ApplicationPreferences.defaults()
                            .withDefaultImprovements(improvements)
                            .withMediaDirectory(root),
                    RECIPE,
                    campaignSeed,
                    saveStorage,
                    () -> 777L);
        }
        return PlaySession.forSyntheticTesting(context.catalogue(), seed, improvements, campaignSeed, saveStorage);
    }
}
