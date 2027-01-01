package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.LiberationPolicyConfig.EnhancedExerciseEvidence;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Gate A verification of the canonical {@code CLASSIC} ({@link ImprovementSelections#allOff()}), {@code ENHANCED}
 * ({@link ImprovementSelections#allOn()}), and Hero Two / direct-war / Energy Shield trajectory-diversity profiles
 * across synthetic and real original Floppy / Official English CD editions.
 *
 * <p>Seed {@value #PRIMARY_SEED} drives {@code CLASSIC} and Floppy runs. Synthetic {@code ENHANCED} runs use seed
 * {@value #ENHANCED_SEED} and Official English CD {@code ENHANCED} uses seed {@value #ENGLISH_CD_ENHANCED_SEED} because
 * enabling {@code STATION_EXPANSION} enables hourly mining on unfounded outposts, shifting the gameplay RNG cadence,
 * while real CD terrain layouts shift early facility placement relative to synthetic worlds.
 *
 * <p>All eight {@link Improvement} toggles are accounted for across the verification matrix:
 *
 * <ul>
 *   <li>{@code AUTOSAVE}: verified end-to-end here via {@link SaveSlot.RollingSlot} presence ({@code ENHANCED}) vs
 *       absence ({@code CLASSIC}).
 *   <li>{@code UNIVERSITY_COURSES}: verified end-to-end here via peak concurrent active courses {@code >= 2} under
 *       {@code ENHANCED}.
 *   <li>{@code STATION_EXPANSION}: verified end-to-end here via {@code >= 2} miner stations deployed on one non-founded
 *       outpost body under {@code ENHANCED}.
 *   <li>{@code TRADE_ROUTES}: verified end-to-end here via live automated ore load and unload at Home under
 *       {@code ENHANCED}.
 *   <li>{@code STORAGE_ALERTS}: verified in {@link #storageAlertsFollowCanonicalProfiles()} ({@code ENHANCED} emits
 *       {@code STORAGE_FULL}; {@code CLASSIC} suppresses it with identical gameplay RNG draws).
 *   <li>{@code EXTENDED_BUILDINGS}, {@code REPEAT_PLACEMENT}, and {@code KEYBOARD_INPUT}: verified in
 *       {@code org.openreunion.session.ProfileBehaviouralMatrixTest},
 *       {@code org.openreunion.io.save.NativeSaveCapacityQualificationTest}, and the desktop UI suites.
 * </ul>
 */
class CanonicalProfilesPlaythroughTest {

    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final MediaRecipe COMPLETE_RECIPE = MediaManifestLoader.loadDefault();
    private static final long PRIMARY_SEED = LiberationPlaythroughTest.PRIMARY_SEED;
    private static final long ENHANCED_SEED = 3013L;
    private static final long ENGLISH_CD_ENHANCED_SEED = 3014L;
    private static final String HOME = "amnesty.p5";
    private static final String ENERGY_SHIELD = "energy-shield";
    private static final List<String> ALL_LEAGUE_PRINCIPALS = List.of("orionis.p3", "lyrae.p5", "lyrae.p7", "lyrae.p3");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Canonical CLASSIC, ENHANCED, Hero Two, direct-war Energy Shield, and dual-edition Gate A campaigns reach settled Earth victory and clean exit with active improvement evidence")
    void canonicalProfilesAndTrajectoryDiversityGateA() {
        assertThat(ApplicationPreferences.defaults().defaultImprovements())
                .as("Application defaults must enable all eight Improvements by default")
                .isEqualTo(ImprovementSelections.allOn());

        List<PlaythroughScenario> scenarios = List.of(
                new CanonicalScenario(
                        "gate-a-classic-hero1",
                        "Canonical CLASSIC allOff Hero One campaign to Earth liberation",
                        PlaythroughMediaMode.SYNTHETIC,
                        PRIMARY_SEED,
                        ImprovementSelections.allOff(),
                        LiberationPolicyConfig.classic(HeroId.HERO_ONE),
                        false,
                        false,
                        false,
                        false),
                new CanonicalScenario(
                        "gate-a-enhanced-hero1",
                        "Canonical ENHANCED allOn Hero One campaign with active improvement exercise",
                        PlaythroughMediaMode.SYNTHETIC,
                        ENHANCED_SEED,
                        ImprovementSelections.allOn(),
                        LiberationPolicyConfig.enhanced(HeroId.HERO_ONE),
                        true,
                        true,
                        false,
                        false),
                new CanonicalScenario(
                        "gate-a-classic-hero2",
                        "Trajectory diversity CLASSIC allOff Hero Two campaign to Earth liberation",
                        PlaythroughMediaMode.SYNTHETIC,
                        PRIMARY_SEED,
                        ImprovementSelections.allOff(),
                        LiberationPolicyConfig.classic(HeroId.HERO_TWO),
                        false,
                        false,
                        false,
                        false),
                new CanonicalScenario(
                        "gate-a-enhanced-direct-war-shield-hero2",
                        "Trajectory diversity ENHANCED allOn Hero Two direct-war Energy Shield campaign",
                        PlaythroughMediaMode.SYNTHETIC,
                        ENHANCED_SEED,
                        ImprovementSelections.allOn(),
                        LiberationPolicyConfig.directWarWithShield(HeroId.HERO_TWO, false),
                        true,
                        false,
                        true,
                        true),
                new CanonicalScenario(
                        "gate-a-floppy-classic",
                        "Original Floppy CLASSIC allOff Hero One campaign to Earth liberation",
                        PlaythroughMediaMode.FLOPPY,
                        PRIMARY_SEED,
                        ImprovementSelections.allOff(),
                        LiberationPolicyConfig.classic(HeroId.HERO_ONE),
                        false,
                        false,
                        false,
                        false),
                new CanonicalScenario(
                        "gate-a-english-cd-enhanced",
                        "Official English CD ENHANCED allOn Hero One campaign with active improvement exercise",
                        PlaythroughMediaMode.ENGLISH_CD,
                        ENGLISH_CD_ENHANCED_SEED,
                        ImprovementSelections.allOn(),
                        LiberationPolicyConfig.enhanced(HeroId.HERO_ONE),
                        true,
                        true,
                        false,
                        false));

        int workers = Math.min(6, Runtime.getRuntime().availableProcessors());
        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("canonical-profiles-gate-a"),
                MediaEditionSupport.mediaRoots(),
                new ConcurrencyLimit.Fixed(workers));

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.results()).hasSize(scenarios.size()).allSatisfy(result -> {
            if (result.mediaMode() == PlaythroughMediaMode.SYNTHETIC) {
                assertThat(result.adjudication()).isEqualTo(RunAdjudication.VERIFIED_VICTORY);
                assertThat(result.stepsExecuted()).isPositive();
            } else if (MediaEditionSupport.isAvailable(result.mediaMode())) {
                assertThat(result.adjudication()).isEqualTo(RunAdjudication.VERIFIED_VICTORY);
                assertThat(result.stepsExecuted()).isPositive();
            } else {
                assertThat(result.outcome())
                        .as(
                                "Real-media scenario %s must skip cleanly when media directory is unset",
                                result.scenarioId())
                        .isEqualTo(ExecutionOutcome.SKIPPED);
            }
        });
    }

    @Test
    @DisplayName(
            "STORAGE_ALERTS emits STORAGE_FULL under ENHANCED allOn and suppresses it under CLASSIC allOff with identical gameplay RNG draws")
    void storageAlertsFollowCanonicalProfiles() throws IOException {
        String raw;
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String stocked =
                raw.replace("\"energon\": 0", "\"energon\": 100000").replace("\"kremir\": 0", "\"kremir\": 100000");
        var seed = NewGameSeedLoader.decode(stocked.getBytes(StandardCharsets.UTF_8), CATALOGUE);

        long classicDraws = runStorageAlertProbe(seed, ImprovementSelections.allOff(), false);
        long enhancedDraws = runStorageAlertProbe(seed, ImprovementSelections.allOn(), true);
        assertThat(enhancedDraws)
                .as("STORAGE_ALERTS toggle must not diverge gameplay RNG draws")
                .isEqualTo(classicDraws);
    }

    private static long runStorageAlertProbe(
            NewGameSeed seed, ImprovementSelections improvements, boolean expectAlert) {
        var storage = new InMemorySaveStorage();
        PlaySession session = PlaySession.forSyntheticTesting(CATALOGUE, seed, improvements, 12345L, storage);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewGameSetup());
        CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceFromNewGameSetup());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        advanceHours(session, 2);

        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.economy().body(HOME).orElseThrow().storageFullOres()).isNotEmpty();
        var alerts = active.economy().messages().stream()
                .filter(m -> "STORAGE_FULL".equals(m.kind()))
                .toList();
        if (expectAlert) {
            assertThat(alerts).singleElement().satisfies(msg -> {
                assertThat(msg.bodyId()).isEqualTo(HOME);
                assertThat(msg.detail())
                        .isEqualTo(LocalisedText.of(TextKey.NOTICE_STORAGE_FULL, Map.of("body", "New Earth")));
            });
        } else {
            assertThat(alerts).isEmpty();
        }
        return session.campaignDiagnostics().orElseThrow().gameplayDraws();
    }

    private static void advanceHours(PlaySession session, int hours) {
        for (int h = 0; h < hours; h++) {
            CampaignPlaythroughStages.apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            drainNotices(session);
        }
    }

    private static void drainNotices(PlaySession session) {
        for (int i = 0; i < 64; i++) {
            CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
            PendingNoticeView pn = active.pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                return;
            }
            String noticeId = switch (pn) {
                case PendingNoticeView.IdeaReady n -> n.noticeId();
                case PendingNoticeView.CourseCompleted n -> n.noticeId();
                case PendingNoticeView.CivilNotice n -> n.noticeId();
                case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
                case PendingNoticeView.LocalJobReturned n -> n.noticeId();
                case PendingNoticeView.ResearchCompleted n -> n.noticeId();
                case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
                case PendingNoticeView.MoonExploration n -> n.noticeId();
                case PendingNoticeView.ReconNotice n -> n.noticeId();
                case PendingNoticeView.SatelliteTheft n -> n.noticeId();
                case PendingNoticeView.FirstContact n -> n.noticeId();
                case PendingNoticeView.StoryMessageLine n -> n.noticeId();
                case PendingNoticeView.ColonyFounded n -> n.noticeId();
                case PendingNoticeView.CampaignAlert n -> n.noticeId();
                case PendingNoticeView.None _ -> "";
            };
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(noticeId));
        }
        throw new AssertionError("Exceeded notice drain limit");
    }

    private static final class CanonicalScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final String description;
        private final PlaythroughMediaMode mediaMode;
        private final long seed;
        private final ImprovementSelections improvements;
        private final LiberationPolicyConfig policyConfig;
        private final boolean expectRollingAutosave;
        private final boolean expectEnhancedExercise;
        private final boolean expectDirectWar;
        private final boolean expectEnergyShield;

        private CanonicalScenario(
                String scenarioId,
                String description,
                PlaythroughMediaMode mediaMode,
                long seed,
                ImprovementSelections improvements,
                LiberationPolicyConfig policyConfig,
                boolean expectRollingAutosave,
                boolean expectEnhancedExercise,
                boolean expectDirectWar,
                boolean expectEnergyShield) {
            this.scenarioId = scenarioId;
            this.description = description;
            this.mediaMode = mediaMode;
            this.seed = seed;
            this.improvements = improvements;
            this.policyConfig = policyConfig;
            this.expectRollingAutosave = expectRollingAutosave;
            this.expectEnhancedExercise = expectEnhancedExercise;
            this.expectDirectWar = expectDirectWar;
            this.expectEnergyShield = expectEnergyShield;
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public PlaythroughMediaMode mediaMode() {
            return mediaMode;
        }

        @Override
        public long seed() {
            return seed;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            var saveStorage = new InMemorySaveStorage();
            PlaySession session = createSession(context, improvements, seed, saveStorage, seed + 17L);
            var policy = new LiberationPolicy(policyConfig);
            int commands = 0;

            // Advance just to campaign activation to assert initial hero selection and frozen improvements.
            RunResult started = policy.advanceUntil(
                    session,
                    LiberationLandmark.VICTORY_ENDING,
                    proj -> proj.campaign() instanceof CampaignView.Active,
                    16);
            assertThat(started.stopped()).as(started.detail()).isTrue();
            commands += started.commands().size();
            SessionProjection startProj = started.projection();
            CampaignView.Active startActive = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(startActive.hero()).isEqualTo(policyConfig.hero());
            assertThat(startProj.improvementSelections()).isEqualTo(improvements);

            RunResult victory = policy.advanceUntil(
                    session,
                    LiberationLandmark.VICTORY_ENDING,
                    proj -> proj.activeScreen() == NavigationScreen.DEFEAT_ENDING,
                    600_000);
            assertThat(victory.stopped()).as(victory.detail()).isTrue();
            commands += victory.commands().size();

            LiberationPlaythroughTest.assertSettledEarthVictory(session);
            CampaignView.Active endActive = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(endActive.hero()).isEqualTo(policyConfig.hero());

            SaveStorage.LoadResult rolling = saveStorage.read(new SaveSlot.RollingSlot(), context.catalogue());
            if (expectRollingAutosave) {
                assertThat(rolling)
                        .as("ENHANCED profile must write SaveSlot.RollingSlot via AUTOSAVE")
                        .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
            } else {
                assertThat(saveStorage.listSummaries(context.catalogue()))
                        .as("CLASSIC profile must not write SaveSlot.RollingSlot when AUTOSAVE is off")
                        .contains(new SaveSlotSummary.Empty(new SaveSlot.RollingSlot()));
            }

            if (expectDirectWar) {
                assertThat(endActive.economy().spaceLocal().hasFlag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED))
                        .as("Direct-war route must skip the Eran Undorling alliance")
                        .isFalse();
                for (String principalId : ALL_LEAGUE_PRINCIPALS) {
                    assertThat(LiberationPlaythroughTest.bodyView(endActive, principalId)
                                    .ownedByPlayer())
                            .as("Direct-war route must conquer League principal %s", principalId)
                            .isTrue();
                }
            }

            if (expectEnergyShield) {
                long poweredShields = endActive.economy().facilities().stream()
                        .filter(f -> HOME.equals(f.bodyId())
                                && ENERGY_SHIELD.equals(f.typeId())
                                && f.remainingWork() == 0
                                && f.powered())
                        .count();
                assertThat(poweredShields)
                        .as("Home must have at least one finished powered Energy Shield")
                        .isPositive();
            }

            EnhancedExerciseEvidence evidence = policy.enhancedEvidence();
            if (expectEnhancedExercise) {
                assertThat(evidence.autosaveEnabled()).isTrue();
                assertThat(evidence.maxConcurrentUniversityCourses())
                        .as("ENHANCED exercise must observe >= 2 concurrent university courses: %s", evidence)
                        .isGreaterThanOrEqualTo(2);
                assertThat(evidence.maxMinerStationsOnOutpost())
                        .as("ENHANCED exercise must deploy >= 2 miner stations on one outpost body: %s", evidence)
                        .isGreaterThanOrEqualTo(2);
                assertThat(evidence.stationExpansionBodyId())
                        .as("ENHANCED exercise must record the expanded outpost body ID: %s", evidence)
                        .isNotBlank();
                assertThat(evidence.automatedTradeRouteTransferred())
                        .as("ENHANCED exercise must complete a live automated trade route transfer: %s", evidence)
                        .isTrue();
            }

            // Terminal command refusal assertions on VICTORY_ENDING.
            CommandOutcome saveReject = CampaignPlaythroughStages.submitRaw(
                    session, new GameCommand.RequestSave(1, "gate-a-terminal-save"));
            assertThat(saveReject.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(saveReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            CommandOutcome roomReject =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.ReturnToCommandRoom());
            assertThat(roomReject.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(roomReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            CommandOutcome advanceReject =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            assertThat(advanceReject.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(advanceReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            commands += 3;

            RunResult cleanExit = policy.advanceTo(session, LiberationLandmark.CLEAN_EXIT, 16);
            assertThat(cleanExit.stopped()).as(cleanExit.detail()).isTrue();
            assertThat(cleanExit.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            commands += cleanExit.commands().size();

            int checkpoints =
                    3 + (expectEnhancedExercise ? 3 : 0) + (expectDirectWar ? 1 : 0) + (expectEnergyShield ? 1 : 0);
            String summary = mediaMode
                    + " "
                    + policyConfig.policyId()
                    + " ("
                    + commands
                    + " cmds, hero="
                    + endActive.hero()
                    + ", evidence="
                    + evidence
                    + ")";
            System.getLogger(CanonicalProfilesPlaythroughTest.class.getName())
                    .log(System.Logger.Level.INFO, "Gate A verified {0}: {1}", scenarioId, summary);
            return PlaythroughScenarioResult.verifiedVictory(this, commands, checkpoints, summary);
        }
    }

    private static PlaySession createSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage,
            long loadEntropy) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return context.createMediaSessionForRoot(
                    root, improvements, COMPLETE_RECIPE, campaignSeed, saveStorage, () -> loadEntropy);
        }
        return context.createSyntheticSession(improvements, campaignSeed, saveStorage);
    }
}
