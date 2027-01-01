package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignLandmark;
import org.openreunion.headless.CampaignPlaythroughPolicy;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LeagueResolutionLandmark;
import org.openreunion.headless.LeagueResolutionPolicy;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.MorgrulConquestLandmark;
import org.openreunion.headless.MorgrulConquestPolicy;
import org.openreunion.headless.MorgrulDefenceLandmark;
import org.openreunion.headless.MorgrulDefencePolicy;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.model.SatelliteState;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Gate B 4-way parallel multi-act differential persistence verification running uninterrupted reference campaigns and
 * repeatedly destroyed-and-reloaded {@code FileSaveStorage} campaigns side by side for both canonical {@code CLASSIC}
 * ({@link ImprovementSelections#allOff()}) and canonical {@code ENHANCED} ({@link ImprovementSelections#allOn()})
 * across clean-room {@link PlaythroughMediaMode#PROCEDURAL_SYNTHETIC} (CI default), real English Floppy, and real
 * Official English CD editions.
 *
 * <p>Each track advances stage-by-stage across distinct, strictly monotonic campaign hours:
 *
 * <ol>
 *   <li>Act 1: {@link CampaignPlaythroughPolicy} to {@link CampaignLandmark#JAANOSIAN_DISTRESS_ANSWERED}.
 *   <li>Act 2: {@link MorgrulDefencePolicy} to {@link MorgrulDefenceLandmark#WAVE_3_DEFENDED_SPY_UNLOCKED}.
 *   <li>Act 3: {@link MorgrulConquestPolicy} to {@link MorgrulConquestLandmark#MORGRUL_CONQUERED}.
 *   <li>Act 4: {@link LeagueResolutionPolicy} to {@link LeagueResolutionLandmark#LEAGUE_RESOLVED} (followed on
 *       {@code ENHANCED} by waiting for the next midnight-committed {@link SaveKind#AUTOSAVE} rolling slot).
 *   <li>Act 5: {@link LiberationPolicy} to {@link LiberationLandmark#EARTH_FIRST_LOSS_SETTLED}, then matched-entropy
 *       and fresh-entropy continuations through {@link LiberationLandmark#VICTORY_ENDING} and {@code EXITED}.
 * </ol>
 *
 * <p>Contract-permitted differential exclusions not asserted for equality across save/reload boundaries:
 *
 * <ul>
 *   <li>{@code sessionId} and {@code campaignId}: freshly assigned per session/campaign creation lifecycle.
 *   <li>{@code lastCommandElapsedHours}: transient UI delta reset on session restore.
 *   <li>{@code commandRoomHologramCue} and {@code commandRoomHologramVecOrdinal}: non-deterministic presentation cues.
 *   <li>{@code saveRequestStatus}: session-scoped status of the latest manual save request.
 *   <li>{@code legalNextCommands} and {@code mediaState}: session/presentation-scoped metadata rather than saved
 *       campaign state.
 *   <li>transient UI/combat/editor views ({@code colonisationEditor}, {@code mainComputer}, {@code spaceCombat},
 *       {@code groundCombat}): ephemeral overlay/battle projection views not persisted outside settled boundaries.
 *   <li>session-local battle IDs inside tactical battle acknowledgement commands.
 *   <li>per-session {@code gameplayDraws} base counter: resets to {@code 0} on each {@code LoadSave} session restore,
 *       so draw parity is asserted strictly per segment delta ({@code segmentGameplayDraws}).
 *   <li>all-zero baseline-retained {@code OpeningRecords.Deployment} entries (such as a destroyed-system body retained
 *       with {@code droids=0, solar=0, satellite=None, spyShips=0} after a mid-campaign save/reload): semantically
 *       empty and explicitly permitted by Native Save v1 validation.
 * </ul>
 *
 * <p>Contract note on {@link GameCommand.QuickSave}: {@code QuickSave} requires {@link Improvement#AUTOSAVE} to be
 * enabled in the campaign's frozen improvements. Track 2 ({@code CLASSIC}) asserts {@code QuickSave} is rejected with
 * {@link RejectionReason#WRONG_PHASE} at Act 2 before saving via manual slot 2, whereas Track 4 ({@code ENHANCED})
 * saves via {@code QuickSave} to {@link SaveSlot.RollingSlot} ({@link SaveKind#QUICK_SAVE}) at Act 2 and reloads from a
 * midnight-committed {@link SaveKind#AUTOSAVE} rolling slot at Act 4 using the exact pre-hour RNG state captured at
 * {@code snapshot.capturedRevision()} (since rolling autosaves capture {@code ContinuationKind.HOUR_READY} one hour
 * before midnight executes).
 */
class MultiActDifferentialPersistenceTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final NewGameSeed STANDARD_SEED = NewGameSeedLoader.loadStandard(CATALOGUE);
    private static final MediaRecipe REAL_MEDIA_RECIPE = MediaManifestLoader.loadDefault();
    private static final long CLASSIC_SEED = LiberationPlaythroughTest.PRIMARY_SEED;
    private static final long REAL_MEDIA_ENHANCED_SEED = 3014L;
    private static final long PROCEDURAL_QUAL_SEED = 0x5E1F393AL;
    private static final long FRESH_ENTROPY_XOR = 0x5A5A_5A5AL;
    private static final int ACT_STEP_BUDGET = 250_000;
    private static final int VICTORY_STEP_BUDGET = 300_000;
    private static final int QUAL_CAMPAIGN_STEP_BUDGET = 600_000;
    private static final int AUTOSAVE_MAX_STEPS = 25_000;
    private static final int MIDNIGHT_CAPTURE_WINDOW_HOURS = 240;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Procedural-Synthetic Gate B maintains exact 5-act and victory parity across manual, quick-save, rolling-autosave, and opposite-host reloads")
    void proceduralSyntheticFourWayMultiActDifferentialPersistence() {
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("procedural-media"), CATALOGUE);
        runFourWayDifferentialPersistence(
                PlaythroughMediaMode.PROCEDURAL_SYNTHETIC,
                PROCEDURAL_QUAL_SEED,
                PROCEDURAL_QUAL_SEED,
                LiberationPolicyConfig.classicQualification(HeroId.HERO_ONE),
                LiberationPolicyConfig.enhancedQualification(HeroId.HERO_ONE),
                true,
                MediaRoots.syntheticOnly().withProceduralFixture(fixture),
                "gate-b-procedural");
    }

    @Test
    @DisplayName(
            "Real English Floppy Gate B maintains exact 5-act and victory parity across manual, quick-save, rolling-autosave, and opposite-host reloads")
    void floppyFourWayMultiActDifferentialPersistence() {
        Assumptions.assumeTrue(
                MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY),
                "Skipping real-Floppy Gate B because -Dopenreunion.mediaDir is unset or unavailable");
        runFourWayDifferentialPersistence(
                PlaythroughMediaMode.FLOPPY,
                CLASSIC_SEED,
                REAL_MEDIA_ENHANCED_SEED,
                LiberationPolicyConfig.classic(HeroId.HERO_ONE),
                LiberationPolicyConfig.enhanced(HeroId.HERO_ONE),
                false,
                MediaEditionSupport.mediaRoots(),
                "gate-b-floppy");
    }

    @Test
    @DisplayName(
            "Official English CD Gate B maintains exact 5-act and victory parity across manual, quick-save, rolling-autosave, and opposite-host reloads")
    void englishCdFourWayMultiActDifferentialPersistence() {
        Assumptions.assumeTrue(
                MediaEditionSupport.isAvailable(PlaythroughMediaMode.ENGLISH_CD),
                "Skipping Official English CD Gate B because -Dopenreunion.cdMediaDir is unset or unavailable");
        runFourWayDifferentialPersistence(
                PlaythroughMediaMode.ENGLISH_CD,
                CLASSIC_SEED,
                REAL_MEDIA_ENHANCED_SEED,
                LiberationPolicyConfig.classic(HeroId.HERO_ONE),
                LiberationPolicyConfig.enhanced(HeroId.HERO_ONE),
                false,
                MediaEditionSupport.mediaRoots(),
                "gate-b-english-cd");
    }

    private void runFourWayDifferentialPersistence(
            PlaythroughMediaMode mediaMode,
            long classicSeed,
            long enhancedSeed,
            LiberationPolicyConfig classicConfig,
            LiberationPolicyConfig enhancedConfig,
            boolean qualificationCheckpoints,
            MediaRoots mediaRoots,
            String runLabel) {
        var classicRef = new ReferenceCapture();
        var classicReloaded = new ReloadedCapture();
        var enhancedRef = new ReferenceCapture();
        var enhancedReloaded = new ReloadedCapture();

        List<PlaythroughScenario> scenarios = List.of(
                new ReferenceScenario(
                        runLabel + "-classic-reference",
                        "Uninterrupted Classic reference campaign recording 5-act and victory digests",
                        mediaMode,
                        classicSeed,
                        ImprovementSelections.allOff(),
                        classicConfig,
                        false,
                        qualificationCheckpoints,
                        classicRef),
                new ClassicReloadedScenario(
                        runLabel + "-classic-reloaded",
                        mediaMode,
                        classicSeed,
                        classicConfig,
                        qualificationCheckpoints,
                        classicReloaded),
                new ReferenceScenario(
                        runLabel + "-enhanced-reference",
                        "Uninterrupted Enhanced reference campaign recording midnight-aligned 5-act and victory digests",
                        mediaMode,
                        enhancedSeed,
                        ImprovementSelections.allOn(),
                        enhancedConfig,
                        true,
                        qualificationCheckpoints,
                        enhancedRef),
                new EnhancedReloadedScenario(
                        runLabel + "-enhanced-reloaded",
                        mediaMode,
                        enhancedSeed,
                        enhancedConfig,
                        qualificationCheckpoints,
                        enhancedReloaded));

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                STANDARD_SEED,
                tempDir.resolve(runLabel),
                mediaRoots,
                new ConcurrencyLimit.Fixed(4));

        assertThat(report.effectiveWorkerCount()).isEqualTo(4);
        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.results()).hasSize(4).allSatisfy(result -> {
            assertThat(result.adjudication()).isEqualTo(RunAdjudication.VERIFIED_VICTORY);
            assertThat(result.checkpointsVerified()).isEqualTo(6);
        });

        // Strictly monotonic distinct hours across Acts 1-5 and Victory for both profiles.
        assertStrictlyMonotonicHours(
                "CLASSIC reference",
                classicRef.act1,
                classicRef.act2,
                classicRef.act3,
                classicRef.act4,
                classicRef.act5,
                classicRef.victory);
        assertStrictlyMonotonicHours(
                "CLASSIC reloaded",
                classicReloaded.act1,
                classicReloaded.act2,
                classicReloaded.act3,
                classicReloaded.act4,
                classicReloaded.act5,
                classicReloaded.victory);
        assertStrictlyMonotonicHours(
                "ENHANCED reference",
                enhancedRef.act1,
                enhancedRef.act2,
                enhancedRef.act3,
                enhancedRef.act4,
                enhancedRef.act5,
                enhancedRef.victory);
        assertStrictlyMonotonicHours(
                "ENHANCED reloaded",
                enhancedReloaded.act1,
                enhancedReloaded.act2,
                enhancedReloaded.act3,
                enhancedReloaded.act4,
                enhancedReloaded.act5,
                enhancedReloaded.victory);

        // Classic: Track 1 (uninterrupted) vs Track 2 (reloaded at Acts 1-5).
        assertCheckpointParity("CLASSIC Act 1 (Jaanosian distress)", classicRef.act1, classicReloaded.act1);
        assertCheckpointParity("CLASSIC Act 2 (Wave 3 & Spy unlock)", classicRef.act2, classicReloaded.act2);
        assertCheckpointParity("CLASSIC Act 3 (Morgrul conquered)", classicRef.act3, classicReloaded.act3);
        assertCheckpointParity("CLASSIC Act 4 (League resolved)", classicRef.act4, classicReloaded.act4);
        assertCheckpointParity("CLASSIC Act 5 (Earth first-loss)", classicRef.act5, classicReloaded.act5);
        assertCheckpointParity("CLASSIC Victory (EARTH_LIBERATED)", classicRef.victory, classicReloaded.victory);

        // Enhanced: Track 3 (uninterrupted) vs Track 4 (reloaded at Acts 1-5 with QuickSave + Rolling Autosave).
        assertCheckpointParity("ENHANCED Act 1 (Jaanosian distress)", enhancedRef.act1, enhancedReloaded.act1);
        assertCheckpointParity("ENHANCED Act 2 (QuickSave)", enhancedRef.act2, enhancedReloaded.act2);
        assertCheckpointParity("ENHANCED Act 3 (Morgrul conquered)", enhancedRef.act3, enhancedReloaded.act3);

        int enhancedAct4Hour = enhancedReloaded.act4.elapsedHours();
        ActCheckpointDigest enhancedRefAct4 = enhancedRef.act4MidnightCandidates.get(enhancedAct4Hour);
        assertThat(enhancedRefAct4)
                .as(
                        "ENHANCED reference must capture midnight-aligned Act 4 checkpoint at hour %d (captured hours: %s)",
                        enhancedAct4Hour, enhancedRef.act4MidnightCandidates.keySet())
                .isNotNull();
        assertCheckpointParity("ENHANCED Act 4 (Rolling Autosave)", enhancedRefAct4, enhancedReloaded.act4);

        long enhancedRefAct4Draws = enhancedRef.act4MidnightTotalDraws.get(enhancedAct4Hour);
        ActCheckpointDigest enhancedRefAct5Aligned =
                enhancedRef.act5.withSegmentGameplayDraws(enhancedRef.act5TotalDraws - enhancedRefAct4Draws);
        assertCheckpointParity("ENHANCED Act 5 (Earth first-loss)", enhancedRefAct5Aligned, enhancedReloaded.act5);
        assertCheckpointParity("ENHANCED Victory (EARTH_LIBERATED)", enhancedRef.victory, enhancedReloaded.victory);
    }

    private static void assertStrictlyMonotonicHours(
            String label,
            ActCheckpointDigest act1,
            ActCheckpointDigest act2,
            ActCheckpointDigest act3,
            ActCheckpointDigest act4,
            ActCheckpointDigest act5,
            ActCheckpointDigest victory) {
        assertThat(act1.elapsedHours()).as("%s Act 1 < Act 2", label).isLessThan(act2.elapsedHours());
        assertThat(act2.elapsedHours()).as("%s Act 2 < Act 3", label).isLessThan(act3.elapsedHours());
        assertThat(act3.elapsedHours()).as("%s Act 3 < Act 4", label).isLessThan(act4.elapsedHours());
        assertThat(act4.elapsedHours()).as("%s Act 4 < Act 5", label).isLessThan(act5.elapsedHours());
        assertThat(act5.elapsedHours()).as("%s Act 5 < Victory", label).isLessThan(victory.elapsedHours());
    }

    private static void assertCheckpointParity(
            String label, ActCheckpointDigest reference, ActCheckpointDigest reloaded) {
        assertThat(reference).as("%s reference digest must be captured", label).isNotNull();
        assertThat(reloaded).as("%s reloaded digest must be captured", label).isNotNull();
        assertThat(reloaded.activeScreen()).as("%s activeScreen", label).isEqualTo(reference.activeScreen());
        assertThat(reloaded.hero()).as("%s hero", label).isEqualTo(reference.hero());
        assertThat(reloaded.date()).as("%s date", label).isEqualTo(reference.date());
        assertThat(reloaded.opportunityCounter())
                .as("%s opportunityCounter", label)
                .isEqualTo(reference.opportunityCounter());
        assertThat(reloaded.owedHourPending()).as("%s owedHourPending", label).isEqualTo(reference.owedHourPending());
        assertThat(reloaded.pendingNotice()).as("%s pendingNotice", label).isEqualTo(reference.pendingNotice());
        assertThat(reloaded.storyGrade()).as("%s storyGrade", label).isEqualTo(reference.storyGrade());
        assertThat(reloaded.elapsedHours()).as("%s elapsedHours", label).isEqualTo(reference.elapsedHours());
        assertThat(reloaded.resources()).as("%s resources", label).isEqualTo(reference.resources());
        assertThat(reloaded.treasuryCarry()).as("%s treasuryCarry", label).isEqualTo(reference.treasuryCarry());
        assertThat(reloaded.facilityCount()).as("%s facilityCount", label).isEqualTo(reference.facilityCount());
        assertThat(reloaded.facilities()).as("%s facilities", label).isEqualTo(reference.facilities());
        assertThat(reloaded.researchProjects())
                .as("%s researchProjects", label)
                .isEqualTo(reference.researchProjects());
        assertThat(reloaded.deviceRevealed()).as("%s deviceRevealed", label).isEqualTo(reference.deviceRevealed());
        assertThat(reloaded.developerAwayTimer())
                .as("%s developerAwayTimer", label)
                .isEqualTo(reference.developerAwayTimer());
        assertThat(reloaded.developerAvailable())
                .as("%s developerAvailable", label)
                .isEqualTo(reference.developerAvailable());
        assertThat(reloaded.developerHiredWithExperience())
                .as("%s developerHiredWithExperience", label)
                .isEqualTo(reference.developerHiredWithExperience());
        assertThat(reloaded.improvementSelections())
                .as("%s improvementSelections", label)
                .isEqualTo(reference.improvementSelections());
        assertThat(reloaded.knownBodies()).as("%s knownBodies", label).isEqualTo(reference.knownBodies());
        assertThat(reloaded.contactedFactions())
                .as("%s contactedFactions", label)
                .isEqualTo(reference.contactedFactions());
        assertThat(reloaded.bodies()).as("%s bodies", label).isEqualTo(reference.bodies());
        assertThat(reloaded.terminalOutcome()).as("%s terminalOutcome", label).isEqualTo(reference.terminalOutcome());
        assertThat(reloaded.sampledDeadline()).as("%s sampledDeadline", label).isEqualTo(reference.sampledDeadline());
        assertThat(reloaded.randomState()).as("%s randomState", label).isEqualTo(reference.randomState());
        assertThat(reloaded.segmentGameplayDraws())
                .as("%s segmentGameplayDraws", label)
                .isEqualTo(reference.segmentGameplayDraws());
        assertThat(reloaded.universe()).as("%s universe diagnostics", label).isEqualTo(reference.universe());
        assertThat(normaliseStrategicForParity(reloaded.strategic()))
                .as("%s strategic diagnostics", label)
                .isEqualTo(normaliseStrategicForParity(reference.strategic()));
    }

    private static StrategicState normaliseStrategicForParity(StrategicState state) {
        List<OpeningRecords.Deployment> nonEmptyDeployments = state.records().deployments().stream()
                .filter(d -> d.droids() != 0
                        || d.solar() != 0
                        || !(d.satellite() instanceof SatelliteState.None)
                        || d.spyShips() != 0)
                .toList();
        if (nonEmptyDeployments.size() == state.records().deployments().size()) {
            return state;
        }
        OpeningRecords normalisedRecords =
                state.records().toBuilder().deployments(nonEmptyDeployments).build();
        return new StrategicState(state.politics(), state.forces(), normalisedRecords, state.economy());
    }

    private static void assertImmediateReloadParity(String label, ActCheckpointDigest preReload, PlaySession reloaded) {
        ActCheckpointDigest postReload =
                ActCheckpointDigest.capture(reloaded, 0L).withSegmentGameplayDraws(preReload.segmentGameplayDraws());
        assertCheckpointParity(label + " immediate pre- vs post-reload", preReload, postReload);
    }

    private record ActCheckpointDigest(
            NavigationScreen activeScreen,
            HeroId hero,
            GameDate date,
            int opportunityCounter,
            boolean owedHourPending,
            PendingNoticeView pendingNotice,
            int storyGrade,
            int elapsedHours,
            CampaignResources resources,
            long treasuryCarry,
            int facilityCount,
            List<FacilityView> facilities,
            List<ResearchProjectView> researchProjects,
            boolean deviceRevealed,
            int developerAwayTimer,
            boolean developerAvailable,
            boolean developerHiredWithExperience,
            ImprovementSelections improvementSelections,
            List<KnownBodyView> knownBodies,
            List<ContactedFactionView> contactedFactions,
            List<BodyEconomyView> bodies,
            TerminalOutcome terminalOutcome,
            int sampledDeadline,
            long randomState,
            long segmentGameplayDraws,
            UniverseKnowledge universe,
            StrategicState strategic) {

        static ActCheckpointDigest capture(PlaySession session, long drawBase) {
            SessionProjection projection = session.gateway().readProjection();
            CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
            CampaignDiagnostics diag = session.campaignDiagnostics().orElseThrow();
            ResearchView research = active.economy().research();
            return new ActCheckpointDigest(
                    projection.activeScreen(),
                    active.hero(),
                    active.date(),
                    active.opportunityCounter(),
                    active.owedHourPending(),
                    active.pendingNotice(),
                    active.storyGrade(),
                    active.elapsedHours(),
                    active.resources(),
                    active.economy().treasuryCarry(),
                    active.facilityCount(),
                    List.copyOf(active.economy().facilities()),
                    List.copyOf(research.projects()),
                    research.deviceRevealed(),
                    research.developerAwayTimer(),
                    research.developerAvailable(),
                    research.developerHiredWithExperience(),
                    projection.improvementSelections(),
                    List.copyOf(active.knownBodies()),
                    List.copyOf(active.economy().diplomacy().contactedFactions()),
                    List.copyOf(active.economy().bodies()),
                    active.economy().terminalOutcome(),
                    diag.sampledDeadline(),
                    diag.randomState(),
                    diag.gameplayDraws() - drawBase,
                    diag.universe(),
                    diag.strategic());
        }

        ActCheckpointDigest withSegmentGameplayDraws(long newSegmentDraws) {
            return new ActCheckpointDigest(
                    activeScreen,
                    hero,
                    date,
                    opportunityCounter,
                    owedHourPending,
                    pendingNotice,
                    storyGrade,
                    elapsedHours,
                    resources,
                    treasuryCarry,
                    facilityCount,
                    facilities,
                    researchProjects,
                    deviceRevealed,
                    developerAwayTimer,
                    developerAvailable,
                    developerHiredWithExperience,
                    improvementSelections,
                    knownBodies,
                    contactedFactions,
                    bodies,
                    terminalOutcome,
                    sampledDeadline,
                    randomState,
                    newSegmentDraws,
                    universe,
                    strategic);
        }
    }

    private record PreStepState(long randomState, long gameplayDraws) {}

    private static final class ReferenceCapture {
        private volatile ActCheckpointDigest act1;
        private volatile ActCheckpointDigest act2;
        private volatile ActCheckpointDigest act3;
        private volatile ActCheckpointDigest act4;
        private volatile ActCheckpointDigest act5;
        private volatile ActCheckpointDigest victory;
        private volatile long act5TotalDraws;
        private final Map<Integer, ActCheckpointDigest> act4MidnightCandidates = new LinkedHashMap<>();
        private final Map<Integer, Long> act4MidnightTotalDraws = new LinkedHashMap<>();
    }

    private static final class ReloadedCapture {
        private volatile ActCheckpointDigest act1;
        private volatile ActCheckpointDigest act2;
        private volatile ActCheckpointDigest act3;
        private volatile ActCheckpointDigest act4;
        private volatile ActCheckpointDigest act5;
        private volatile ActCheckpointDigest victory;
    }

    private static final class ReferenceScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final String description;
        private final PlaythroughMediaMode mediaMode;
        private final long seed;
        private final ImprovementSelections improvements;
        private final LiberationPolicyConfig policyConfig;
        private final boolean recordMidnightAct4;
        private final boolean qualificationCheckpoints;
        private final ReferenceCapture capture;

        private ReferenceScenario(
                String scenarioId,
                String description,
                PlaythroughMediaMode mediaMode,
                long seed,
                ImprovementSelections improvements,
                LiberationPolicyConfig policyConfig,
                boolean recordMidnightAct4,
                boolean qualificationCheckpoints,
                ReferenceCapture capture) {
            this.scenarioId = scenarioId;
            this.description = description;
            this.mediaMode = mediaMode;
            this.seed = seed;
            this.improvements = improvements;
            this.policyConfig = policyConfig;
            this.recordMidnightAct4 = recordMidnightAct4;
            this.qualificationCheckpoints = qualificationCheckpoints;
            this.capture = capture;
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
            PlaySession session =
                    context.createBoundSession(improvements, REAL_MEDIA_RECIPE, seed, saveStorage, () -> seed);
            int commands = 0;

            var libPolicy = new LiberationPolicy(policyConfig);
            long act3Draws;
            long act4Draws;
            if (qualificationCheckpoints) {
                RunResult r1 = libPolicy.advanceUntil(
                        session,
                        LiberationLandmark.VICTORY_ENDING,
                        proj -> isSettledGradeAtLeast(proj, 2),
                        QUAL_CAMPAIGN_STEP_BUDGET);
                assertThat(r1.stopped()).as(r1.detail()).isTrue();
                commands += r1.commands().size();
                capture.act1 = ActCheckpointDigest.capture(session, 0L);
                long act1Draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();

                RunResult r2 = libPolicy.advanceUntil(
                        session,
                        LiberationLandmark.VICTORY_ENDING,
                        proj -> isSettledGradeAtLeast(proj, 3),
                        QUAL_CAMPAIGN_STEP_BUDGET);
                assertThat(r2.stopped()).as(r2.detail()).isTrue();
                commands += r2.commands().size();
                capture.act2 = ActCheckpointDigest.capture(session, act1Draws);
                long act2Draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();

                RunResult r3 = libPolicy.advanceUntil(
                        session,
                        LiberationLandmark.VICTORY_ENDING,
                        proj -> isSettledGradeAtLeast(proj, 4),
                        QUAL_CAMPAIGN_STEP_BUDGET);
                assertThat(r3.stopped()).as(r3.detail()).isTrue();
                commands += r3.commands().size();
                capture.act3 = ActCheckpointDigest.capture(session, act2Draws);
                act3Draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();

                RunResult r4 = libPolicy.advanceUntil(
                        session,
                        LiberationLandmark.VICTORY_ENDING,
                        proj -> isSettledGradeAtLeast(proj, 5),
                        QUAL_CAMPAIGN_STEP_BUDGET);
                assertThat(r4.stopped()).as(r4.detail()).isTrue();
                commands += r4.commands().size();
                capture.act4 = ActCheckpointDigest.capture(session, act3Draws);
                act4Draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            } else {
                // Act 1: Jaanosian distress answered.
                RunResult r1 = new CampaignPlaythroughPolicy()
                        .advanceTo(session, CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED, ACT_STEP_BUDGET);
                assertThat(r1.stopped()).as(r1.detail()).isTrue();
                commands += r1.commands().size();
                capture.act1 = ActCheckpointDigest.capture(session, 0L);
                long act1Draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();

                // Act 2: Morgrul wave 3 defended & Spy Ship unlocked.
                RunResult r2 = new MorgrulDefencePolicy()
                        .advanceTo(session, MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED, ACT_STEP_BUDGET);
                assertThat(r2.stopped()).as(r2.detail()).isTrue();
                commands += r2.commands().size();
                capture.act2 = ActCheckpointDigest.capture(session, act1Draws);
                long act2Draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();

                // Act 3: Morgrul conquered.
                RunResult r3 = new MorgrulConquestPolicy()
                        .advanceTo(session, MorgrulConquestLandmark.MORGRUL_CONQUERED, ACT_STEP_BUDGET);
                assertThat(r3.stopped()).as(r3.detail()).isTrue();
                commands += r3.commands().size();
                capture.act3 = ActCheckpointDigest.capture(session, act2Draws);
                act3Draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();

                // Act 4: League resolved.
                RunResult r4 = new LeagueResolutionPolicy()
                        .advanceTo(session, LeagueResolutionLandmark.LEAGUE_RESOLVED, ACT_STEP_BUDGET);
                assertThat(r4.stopped()).as(r4.detail()).isTrue();
                commands += r4.commands().size();
                capture.act4 = ActCheckpointDigest.capture(session, act3Draws);
                act4Draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            }

            if (recordMidnightAct4) {
                int startHour = capture.act4.elapsedHours();
                int endHour = startHour + MIDNIGHT_CAPTURE_WINDOW_HOURS;
                while (CampaignPlaythroughStages.activeCampaign(session).elapsedHours() <= endHour) {
                    RunResult single = qualificationCheckpoints
                            ? libPolicy.advanceUntil(session, LiberationLandmark.VICTORY_ENDING, _ -> false, 1)
                            : libPolicy.advanceUntil(
                                    session, LiberationLandmark.EARTH_FIRST_LOSS_SETTLED, _ -> false, 1);
                    commands += single.commands().size();
                    if (single.stopped() || single.commands().isEmpty()) {
                        break;
                    }
                    CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
                    if (active.date().hour() == 0
                            && active.pendingNotice() instanceof PendingNoticeView.None
                            && !capture.act4MidnightCandidates.containsKey(active.elapsedHours())) {
                        long totalDraws =
                                session.campaignDiagnostics().orElseThrow().gameplayDraws();
                        capture.act4MidnightCandidates.put(
                                active.elapsedHours(), ActCheckpointDigest.capture(session, act3Draws));
                        capture.act4MidnightTotalDraws.put(active.elapsedHours(), totalDraws);
                    }
                }
                assertThat(capture.act4MidnightCandidates)
                        .as("Enhanced reference must record midnight-aligned Act 4 candidate checkpoints")
                        .isNotEmpty();
            }

            // Act 5: Earth first-loss settled (non-qual) or Grade 6 settled pre-liberation (qualification mode).
            RunResult r5 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 6),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : libPolicy.advanceTo(session, LiberationLandmark.EARTH_FIRST_LOSS_SETTLED, ACT_STEP_BUDGET);
            assertThat(r5.stopped()).as(r5.detail()).isTrue();
            commands += r5.commands().size();
            capture.act5TotalDraws = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            capture.act5 = ActCheckpointDigest.capture(session, act4Draws);

            // Victory -> EXITED.
            RunResult win = libPolicy.advanceTo(session, LiberationLandmark.VICTORY_ENDING, VICTORY_STEP_BUDGET);
            assertThat(win.stopped()).as(win.detail()).isTrue();
            commands += win.commands().size();
            LiberationPlaythroughTest.assertSettledEarthVictory(session);
            capture.victory = ActCheckpointDigest.capture(session, capture.act5TotalDraws);

            RunResult exit = libPolicy.advanceTo(session, LiberationLandmark.CLEAN_EXIT, 16);
            assertThat(exit.stopped()).as(exit.detail()).isTrue();
            assertThat(exit.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            commands += exit.commands().size();

            return PlaythroughScenarioResult.verifiedVictory(
                    this,
                    commands,
                    6,
                    scenarioId
                            + " verified ("
                            + commands
                            + " cmds; hours="
                            + capture.act1.elapsedHours()
                            + "/"
                            + capture.act2.elapsedHours()
                            + "/"
                            + capture.act3.elapsedHours()
                            + "/"
                            + capture.act4.elapsedHours()
                            + "/"
                            + capture.act5.elapsedHours()
                            + "/"
                            + capture.victory.elapsedHours()
                            + ")");
        }
    }

    private static final class ClassicReloadedScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final PlaythroughMediaMode mediaMode;
        private final long classicSeed;
        private final LiberationPolicyConfig policyConfig;
        private final boolean qualificationCheckpoints;
        private final ReloadedCapture capture;

        private ClassicReloadedScenario(
                String scenarioId,
                PlaythroughMediaMode mediaMode,
                long classicSeed,
                LiberationPolicyConfig policyConfig,
                boolean qualificationCheckpoints,
                ReloadedCapture capture) {
            this.scenarioId = scenarioId;
            this.mediaMode = mediaMode;
            this.classicSeed = classicSeed;
            this.policyConfig = policyConfig;
            this.qualificationCheckpoints = qualificationCheckpoints;
            this.capture = capture;
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return "Classic campaign destroyed and reloaded across Acts 1-5 using FileSaveStorage";
        }

        @Override
        public PlaythroughMediaMode mediaMode() {
            return mediaMode;
        }

        @Override
        public long seed() {
            return classicSeed;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            SaveStorage saveStorage = context.createIsolatedSaveStorage("classic");
            ImprovementSelections classic = ImprovementSelections.allOff();
            PlaySession session =
                    context.createBoundSession(classic, REAL_MEDIA_RECIPE, classicSeed, saveStorage, () -> classicSeed);
            var libPolicy = new LiberationPolicy(policyConfig);
            int commands = 0;

            // Act 1: Jaanosian distress (non-qual) or Grade 2 (qual) -> manual slot 1 -> mid-campaign load over allOn.
            RunResult r1 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 2),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : new CampaignPlaythroughPolicy()
                            .advanceTo(session, CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED, ACT_STEP_BUDGET);
            assertThat(r1.stopped()).as(r1.detail()).isTrue();
            commands += r1.commands().size();
            commands += saveManualSlot(session, 1, "classic-act-1");
            capture.act1 = ActCheckpointDigest.capture(session, 0L);
            session = reloadMidCampaignOverOppositeHost(
                    context,
                    saveStorage,
                    new SaveSlot.ManualSlot(1),
                    classicSeed,
                    capture.act1.randomState(),
                    ImprovementSelections.allOn(),
                    classic);
            assertImmediateReloadParity("CLASSIC Act 1", capture.act1, session);
            commands += 13;

            // Act 2: Wave 3 defended (non-qual) or Grade 3 (qual) -> QuickSave rejected -> manual slot 2 -> reload.
            RunResult r2 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 3),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : new MorgrulDefencePolicy()
                            .advanceTo(session, MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED, ACT_STEP_BUDGET);
            assertThat(r2.stopped()).as(r2.detail()).isTrue();
            commands += r2.commands().size();
            CommandOutcome quickReject = CampaignPlaythroughStages.submitRaw(session, new GameCommand.QuickSave());
            assertThat(quickReject.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(quickReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            commands++;
            commands += saveManualSlot(session, 2, "classic-act-2");
            capture.act2 = ActCheckpointDigest.capture(session, 0L);
            session = reloadFromEntryDisk(
                    context, saveStorage, new SaveSlot.ManualSlot(2), classicSeed, capture.act2.randomState(), classic);
            assertImmediateReloadParity("CLASSIC Act 2", capture.act2, session);
            commands += 2;

            // Act 3: Morgrul conquered (non-qual) or Grade 4 (qual) -> manual slot 3 -> opposite-host reload.
            RunResult r3 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 4),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : new MorgrulConquestPolicy()
                            .advanceTo(session, MorgrulConquestLandmark.MORGRUL_CONQUERED, ACT_STEP_BUDGET);
            assertThat(r3.stopped()).as(r3.detail()).isTrue();
            commands += r3.commands().size();
            commands += saveManualSlot(session, 3, "classic-act-3");
            capture.act3 = ActCheckpointDigest.capture(session, 0L);
            session = reloadMidCampaignOverOppositeHost(
                    context,
                    saveStorage,
                    new SaveSlot.ManualSlot(3),
                    classicSeed,
                    capture.act3.randomState(),
                    ImprovementSelections.allOn(),
                    classic);
            assertImmediateReloadParity("CLASSIC Act 3", capture.act3, session);
            commands += 13;

            // Act 4: League resolved (non-qual) or Grade 5 (qual) -> manual slot 4 -> entry-disk reload.
            RunResult r4 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 5),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : new LeagueResolutionPolicy()
                            .advanceTo(session, LeagueResolutionLandmark.LEAGUE_RESOLVED, ACT_STEP_BUDGET);
            assertThat(r4.stopped()).as(r4.detail()).isTrue();
            commands += r4.commands().size();
            commands += saveManualSlot(session, 4, "classic-act-4");
            capture.act4 = ActCheckpointDigest.capture(session, 0L);
            session = reloadFromEntryDisk(
                    context, saveStorage, new SaveSlot.ManualSlot(4), classicSeed, capture.act4.randomState(), classic);
            assertImmediateReloadParity("CLASSIC Act 4", capture.act4, session);
            commands += 2;

            // Act 5: Earth first-loss (non-qual) or Grade 6 (qual) -> manual slot 5 -> matched + fresh victory.
            RunResult r5 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 6),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : libPolicy.advanceTo(session, LiberationLandmark.EARTH_FIRST_LOSS_SETTLED, ACT_STEP_BUDGET);
            assertThat(r5.stopped()).as(r5.detail()).isTrue();
            commands += r5.commands().size();
            commands += saveManualSlot(session, 5, "classic-act-5");
            capture.act5 = ActCheckpointDigest.capture(session, 0L);
            long seed5 = capture.act5.randomState();
            long divergentSeed = (seed5 ^ FRESH_ENTROPY_XOR) & 0xFFFF_FFFFL;

            PlaySession matchedSession =
                    reloadFromEntryDisk(context, saveStorage, new SaveSlot.ManualSlot(5), classicSeed, seed5, classic);
            assertImmediateReloadParity("CLASSIC Act 5", capture.act5, matchedSession);
            LiberationPolicy matchedPolicy = libPolicy.copy();
            RunResult winMatched =
                    matchedPolicy.advanceTo(matchedSession, LiberationLandmark.VICTORY_ENDING, VICTORY_STEP_BUDGET);
            assertThat(winMatched.stopped()).as(winMatched.detail()).isTrue();
            LiberationPlaythroughTest.assertSettledEarthVictory(matchedSession);
            capture.victory = ActCheckpointDigest.capture(matchedSession, 0L);
            assertThat(matchedSession.gateway().readProjection().improvementSelections())
                    .isEqualTo(classic);
            RunResult matchedExit = matchedPolicy.advanceTo(matchedSession, LiberationLandmark.CLEAN_EXIT, 16);
            assertThat(matchedExit.stopped()).isTrue();
            assertThat(matchedExit.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            commands += winMatched.commands().size() + matchedExit.commands().size() + 2;

            commands += verifyFreshEntropyVictory(
                    context,
                    saveStorage,
                    new SaveSlot.ManualSlot(5),
                    classicSeed,
                    divergentSeed,
                    classic,
                    policyConfig,
                    qualificationCheckpoints);

            return PlaythroughScenarioResult.verifiedVictory(
                    this,
                    commands,
                    6,
                    "Classic reloaded verified ("
                            + commands
                            + " cmds; hours="
                            + capture.act1.elapsedHours()
                            + "/"
                            + capture.act2.elapsedHours()
                            + "/"
                            + capture.act3.elapsedHours()
                            + "/"
                            + capture.act4.elapsedHours()
                            + "/"
                            + capture.act5.elapsedHours()
                            + "/"
                            + capture.victory.elapsedHours()
                            + ")");
        }
    }

    private static final class EnhancedReloadedScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final PlaythroughMediaMode mediaMode;
        private final long enhancedSeed;
        private final LiberationPolicyConfig policyConfig;
        private final boolean qualificationCheckpoints;
        private final ReloadedCapture capture;

        private EnhancedReloadedScenario(
                String scenarioId,
                PlaythroughMediaMode mediaMode,
                long enhancedSeed,
                LiberationPolicyConfig policyConfig,
                boolean qualificationCheckpoints,
                ReloadedCapture capture) {
            this.scenarioId = scenarioId;
            this.mediaMode = mediaMode;
            this.enhancedSeed = enhancedSeed;
            this.policyConfig = policyConfig;
            this.qualificationCheckpoints = qualificationCheckpoints;
            this.capture = capture;
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return "Enhanced campaign destroyed and reloaded across Acts 1-5 with QuickSave and Rolling Autosave";
        }

        @Override
        public PlaythroughMediaMode mediaMode() {
            return mediaMode;
        }

        @Override
        public long seed() {
            return enhancedSeed;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            SaveStorage saveStorage = context.createIsolatedSaveStorage("enhanced");
            ImprovementSelections enhanced = ImprovementSelections.allOn();
            PlaySession session = context.createBoundSession(
                    enhanced, REAL_MEDIA_RECIPE, enhancedSeed, saveStorage, () -> enhancedSeed);
            var libPolicy = new LiberationPolicy(policyConfig);
            int commands = 0;

            // Act 1: Jaanosian distress (non-qual) or Grade 2 (qual) -> manual slot 1 -> mid-campaign reload.
            RunResult r1 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 2),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : new CampaignPlaythroughPolicy()
                            .advanceTo(session, CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED, ACT_STEP_BUDGET);
            assertThat(r1.stopped()).as(r1.detail()).isTrue();
            commands += r1.commands().size();
            commands += saveManualSlot(session, 1, "enhanced-act-1");
            capture.act1 = ActCheckpointDigest.capture(session, 0L);
            session = reloadMidCampaignOverOppositeHost(
                    context,
                    saveStorage,
                    new SaveSlot.ManualSlot(1),
                    enhancedSeed,
                    capture.act1.randomState(),
                    ImprovementSelections.allOff(),
                    enhanced);
            assertImmediateReloadParity("ENHANCED Act 1", capture.act1, session);
            commands += 5;

            // Act 2: Wave 3 defended (non-qual) or Grade 3 (qual) -> QuickSave -> RollingSlot reload.
            RunResult r2 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 3),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : new MorgrulDefencePolicy()
                            .advanceTo(session, MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED, ACT_STEP_BUDGET);
            assertThat(r2.stopped()).as(r2.detail()).isTrue();
            commands += r2.commands().size();
            CommandOutcome quickOut = CampaignPlaythroughStages.apply(session, new GameCommand.QuickSave());
            assertThat(quickOut.status()).isEqualTo(CommandStatus.APPLIED);
            commands++;
            var rollingSlot = new SaveSlot.RollingSlot();
            assertThat(saveStorage.read(rollingSlot, CATALOGUE))
                    .isInstanceOfSatisfying(SaveStorage.LoadResult.Loaded.class, loaded -> {
                        assertThat(loaded.kind()).isEqualTo(SaveKind.QUICK_SAVE);
                    });
            assertThat(session.saveSlotSummaries())
                    .anySatisfy(summary -> assertThat(summary)
                            .isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occupied -> {
                                assertThat(occupied.slot()).isEqualTo(rollingSlot);
                                assertThat(occupied.kind()).isEqualTo(SaveKind.QUICK_SAVE);
                            }));
            capture.act2 = ActCheckpointDigest.capture(session, 0L);
            session = reloadFromEntryDisk(
                    context, saveStorage, rollingSlot, enhancedSeed, capture.act2.randomState(), enhanced);
            assertImmediateReloadParity("ENHANCED Act 2", capture.act2, session);
            commands += 2;

            // Act 3: Morgrul conquered (non-qual) or Grade 4 (qual) -> manual slot 3 -> mid-campaign reload.
            RunResult r3 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 4),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : new MorgrulConquestPolicy()
                            .advanceTo(session, MorgrulConquestLandmark.MORGRUL_CONQUERED, ACT_STEP_BUDGET);
            assertThat(r3.stopped()).as(r3.detail()).isTrue();
            commands += r3.commands().size();
            commands += saveManualSlot(session, 3, "enhanced-act-3");
            capture.act3 = ActCheckpointDigest.capture(session, 0L);
            session = reloadMidCampaignOverOppositeHost(
                    context,
                    saveStorage,
                    new SaveSlot.ManualSlot(3),
                    enhancedSeed,
                    capture.act3.randomState(),
                    ImprovementSelections.allOff(),
                    enhanced);
            assertImmediateReloadParity("ENHANCED Act 3", capture.act3, session);
            commands += 5;

            // Act 4: League resolved (non-qual) or Grade 5 (qual), then wait for midnight rolling AUTOSAVE.
            RunResult r4 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 5),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : new LeagueResolutionPolicy()
                            .advanceTo(session, LeagueResolutionLandmark.LEAGUE_RESOLVED, ACT_STEP_BUDGET);
            assertThat(r4.stopped()).as(r4.detail()).isTrue();
            commands += r4.commands().size();
            long leagueResolvedRevision = session.gateway().readProjection().revision();

            Map<Long, PreStepState> preStepByRevision = new HashMap<>();
            CampaignSnapshot committedAutosave = null;
            for (int step = 0; step < AUTOSAVE_MAX_STEPS; step++) {
                SessionProjection beforeProj = session.gateway().readProjection();
                CampaignDiagnostics beforeDiag = session.campaignDiagnostics().orElseThrow();
                preStepByRevision.put(
                        beforeProj.revision(), new PreStepState(beforeDiag.randomState(), beforeDiag.gameplayDraws()));
                RunResult single = qualificationCheckpoints
                        ? libPolicy.advanceUntil(session, LiberationLandmark.VICTORY_ENDING, _ -> false, 1)
                        : libPolicy.advanceUntil(session, LiberationLandmark.EARTH_FIRST_LOSS_SETTLED, _ -> false, 1);
                commands += single.commands().size();
                assertThat(single.commands()).hasSize(1);
                if (CampaignPlaythroughStages.activeCampaign(session).date().hour() != 0) {
                    continue;
                }
                SaveStorage.LoadResult read = saveStorage.read(rollingSlot, CATALOGUE);
                if (read instanceof SaveStorage.LoadResult.Loaded loaded
                        && loaded.kind() == SaveKind.AUTOSAVE
                        && loaded.snapshot().capturedRevision() >= leagueResolvedRevision) {
                    committedAutosave = loaded.snapshot();
                    break;
                }
            }
            assertThat(committedAutosave)
                    .as("Rolling autosave must commit within %d steps after Act 4 landmark", AUTOSAVE_MAX_STEPS)
                    .isNotNull();
            int postMidnightHour =
                    CampaignPlaythroughStages.activeCampaign(session).elapsedHours();
            assertThat(committedAutosave.elapsedHours())
                    .as("Rolling autosave captures ContinuationKind.HOUR_READY one hour before midnight executes")
                    .isEqualTo(postMidnightHour - 1);
            PreStepState preAutosave = preStepByRevision.get(committedAutosave.capturedRevision());
            assertThat(preAutosave)
                    .as(
                            "Pre-step RNG state must exist for rolling autosave capturedRevision=%d",
                            committedAutosave.capturedRevision())
                    .isNotNull();

            // Settle to the first notice-free boundary at or after the midnight autosave hour.
            RunResult settlePre = libPolicy.advanceUntil(
                    session,
                    qualificationCheckpoints
                            ? LiberationLandmark.VICTORY_ENDING
                            : LiberationLandmark.EARTH_FIRST_LOSS_SETTLED,
                    proj -> isNoticeFreeAtLeastHour(proj, postMidnightHour),
                    2_000);
            assertThat(settlePre.stopped()).as(settlePre.detail()).isTrue();
            commands += settlePre.commands().size();
            ActCheckpointDigest preReloadAct4 = ActCheckpointDigest.capture(session, 0L);

            // Destroy session and reload the rolling autosave with its exact pre-hour RNG state.
            int savedHour = committedAutosave.elapsedHours();
            session = reloadFromEntryDisk(
                    context, saveStorage, rollingSlot, enhancedSeed, preAutosave.randomState(), enhanced);
            assertThat(CampaignPlaythroughStages.activeCampaign(session).elapsedHours())
                    .as("Reloaded rolling autosave must resume at its saved HOUR_READY hour")
                    .isEqualTo(savedHour);
            commands += 2;
            LiberationPolicy postAutosavePolicy = libPolicy.copy();
            int settledHour = preReloadAct4.elapsedHours();
            RunResult settlePost = postAutosavePolicy.advanceUntil(
                    session,
                    qualificationCheckpoints
                            ? LiberationLandmark.VICTORY_ENDING
                            : LiberationLandmark.EARTH_FIRST_LOSS_SETTLED,
                    proj -> isNoticeFreeAtLeastHour(proj, settledHour),
                    2_000);
            assertThat(settlePost.stopped()).as(settlePost.detail()).isTrue();
            commands += settlePost.commands().size();
            long postAutosaveReloadDraws =
                    session.campaignDiagnostics().orElseThrow().gameplayDraws();
            long alignedAct4SegmentDraws = preAutosave.gameplayDraws() + postAutosaveReloadDraws;
            ActCheckpointDigest postReloadAct4 =
                    ActCheckpointDigest.capture(session, 0L).withSegmentGameplayDraws(alignedAct4SegmentDraws);
            assertCheckpointParity(
                    "ENHANCED Act 4 rolling autosave pre- vs post-reload", preReloadAct4, postReloadAct4);
            capture.act4 = postReloadAct4;
            libPolicy = postAutosavePolicy;
            long act5DrawBase = postAutosaveReloadDraws;

            // Act 5: Earth first-loss (non-qual) or Grade 6 (qual) -> manual slot 5 -> matched + fresh victory.
            RunResult r5 = qualificationCheckpoints
                    ? libPolicy.advanceUntil(
                            session,
                            LiberationLandmark.VICTORY_ENDING,
                            proj -> isSettledGradeAtLeast(proj, 6),
                            QUAL_CAMPAIGN_STEP_BUDGET)
                    : libPolicy.advanceTo(session, LiberationLandmark.EARTH_FIRST_LOSS_SETTLED, ACT_STEP_BUDGET);
            assertThat(r5.stopped()).as(r5.detail()).isTrue();
            commands += r5.commands().size();
            commands += saveManualSlot(session, 5, "enhanced-act-5");
            capture.act5 = ActCheckpointDigest.capture(session, act5DrawBase);
            long seed5 = capture.act5.randomState();
            long divergentSeed = (seed5 ^ FRESH_ENTROPY_XOR) & 0xFFFF_FFFFL;

            PlaySession matchedSession = reloadFromEntryDisk(
                    context, saveStorage, new SaveSlot.ManualSlot(5), enhancedSeed, seed5, enhanced);
            assertImmediateReloadParity("ENHANCED Act 5", capture.act5, matchedSession);
            LiberationPolicy matchedPolicy = libPolicy.copy();
            RunResult winMatched =
                    matchedPolicy.advanceTo(matchedSession, LiberationLandmark.VICTORY_ENDING, VICTORY_STEP_BUDGET);
            assertThat(winMatched.stopped()).as(winMatched.detail()).isTrue();
            LiberationPlaythroughTest.assertSettledEarthVictory(matchedSession);
            capture.victory = ActCheckpointDigest.capture(matchedSession, 0L);
            assertThat(matchedSession.gateway().readProjection().improvementSelections())
                    .isEqualTo(enhanced);
            RunResult matchedExit = matchedPolicy.advanceTo(matchedSession, LiberationLandmark.CLEAN_EXIT, 16);
            assertThat(matchedExit.stopped()).isTrue();
            assertThat(matchedExit.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            commands += winMatched.commands().size() + matchedExit.commands().size() + 2;

            commands += verifyFreshEntropyVictory(
                    context,
                    saveStorage,
                    new SaveSlot.ManualSlot(5),
                    enhancedSeed,
                    divergentSeed,
                    enhanced,
                    policyConfig,
                    qualificationCheckpoints);

            return PlaythroughScenarioResult.verifiedVictory(
                    this,
                    commands,
                    6,
                    "Enhanced reloaded verified ("
                            + commands
                            + " cmds; hours="
                            + capture.act1.elapsedHours()
                            + "/"
                            + capture.act2.elapsedHours()
                            + "/"
                            + capture.act3.elapsedHours()
                            + "/"
                            + capture.act4.elapsedHours()
                            + "/"
                            + capture.act5.elapsedHours()
                            + "/"
                            + capture.victory.elapsedHours()
                            + ")");
        }
    }

    private static PlaySession createReloadSession(
            PlaythroughScenarioContext context, long campaignSeed, SaveStorage saveStorage, long matchedSeed) {
        if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
            return context.createSyntheticLoadSession(campaignSeed, saveStorage, () -> matchedSeed);
        }
        return context.createBoundSession(
                ImprovementSelections.allOn(), REAL_MEDIA_RECIPE, campaignSeed, saveStorage, () -> matchedSeed);
    }

    private static PlaySession reloadFromEntryDisk(
            PlaythroughScenarioContext context,
            SaveStorage saveStorage,
            SaveSlot slot,
            long campaignSeed,
            long matchedSeed,
            ImprovementSelections expectedFrozen) {
        PlaySession session = createReloadSession(context, campaignSeed, saveStorage, matchedSeed);
        assertThat(session.gateway().readProjection().improvementSelections())
                .as("Fresh host session defaults to ApplicationPreferences.defaults() (allOn)")
                .isEqualTo(ImprovementSelections.allOn());
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenEntryDisk());
        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(slot));
        assertThat(session.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(session.gateway().readProjection().improvementSelections())
                .as("Loaded save must preserve frozen campaign improvements")
                .isEqualTo(expectedFrozen);
        assertThat(session.campaignDiagnostics().orElseThrow().randomState()).isEqualTo(matchedSeed);
        return session;
    }

    private static PlaySession reloadMidCampaignOverOppositeHost(
            PlaythroughScenarioContext context,
            SaveStorage saveStorage,
            SaveSlot slot,
            long campaignSeed,
            long matchedSeed,
            ImprovementSelections dummyHostImprovements,
            ImprovementSelections expectedFrozen) {
        PlaySession session = createReloadSession(context, campaignSeed, saveStorage, matchedSeed);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewGameSetup());
        for (Improvement improvement : Improvement.values()) {
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.SetImprovement(improvement, dummyHostImprovements.isEnabled(improvement)));
        }
        assertThat(session.gateway().readProjection().improvementSelections()).isEqualTo(dummyHostImprovements);
        CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceFromNewGameSetup());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(slot));
        assertThat(session.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(session.gateway().readProjection().improvementSelections())
                .as("Mid-campaign load must replace opposite host improvements with frozen save improvements")
                .isEqualTo(expectedFrozen);
        assertThat(session.campaignDiagnostics().orElseThrow().randomState()).isEqualTo(matchedSeed);
        return session;
    }

    private static int verifyFreshEntropyVictory(
            PlaythroughScenarioContext context,
            SaveStorage saveStorage,
            SaveSlot slot,
            long campaignSeed,
            long divergentSeed,
            ImprovementSelections expectedFrozen,
            LiberationPolicyConfig policyConfig,
            boolean qualificationCheckpoints) {
        PlaySession freshSession =
                reloadFromEntryDisk(context, saveStorage, slot, campaignSeed, divergentSeed, expectedFrozen);
        if (!qualificationCheckpoints) {
            assertThat(freshSession.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            CampaignView.Active restoredActive = CampaignPlaythroughStages.activeCampaign(freshSession);
            assertThat(bodyView(restoredActive, "sun.p3").ownedByPlayer()).isFalse();
            assertThat(strikeGroundUnits(restoredActive)).isZero();
        } else {
            CampaignView.Active restoredActive = CampaignPlaythroughStages.activeCampaign(freshSession);
            assertThat(restoredActive
                            .economy()
                            .body("sun.p3")
                            .map(BodyEconomyView::ownedByPlayer)
                            .orElse(false))
                    .as("Earth must not be owned before liberation")
                    .isFalse();
        }

        var freshPolicy = new LiberationPolicy(policyConfig);
        RunResult win = freshPolicy.advanceTo(freshSession, LiberationLandmark.VICTORY_ENDING, VICTORY_STEP_BUDGET);
        assertThat(win.stopped()).as(win.detail()).isTrue();
        LiberationPlaythroughTest.assertSettledEarthVictory(freshSession);
        assertThat(freshSession.gateway().readProjection().improvementSelections())
                .isEqualTo(expectedFrozen);

        RunResult exit = freshPolicy.advanceTo(freshSession, LiberationLandmark.CLEAN_EXIT, 16);
        assertThat(exit.stopped()).as(exit.detail()).isTrue();
        assertThat(exit.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
        return win.commands().size() + exit.commands().size() + 2;
    }

    private static int saveManualSlot(PlaySession session, int slot, String requestId) {
        int commands = 0;
        CommandOutcome req = CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(slot, requestId));
        commands++;
        while (req.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred) {
            req = CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            commands++;
        }
        assertThat(req.projection().saveRequestStatus())
                .as("Manual save slot %d (%s) must commit cleanly", slot, requestId)
                .isInstanceOf(SaveRequestStatus.Written.class);
        return commands;
    }

    private static boolean isSettledGradeAtLeast(SessionProjection projection, int minGrade) {
        return projection.activeScreen() == NavigationScreen.COMMAND_ROOM
                && projection.campaign() instanceof CampaignView.Active active
                && active.pendingNotice() instanceof PendingNoticeView.None
                && active.storyGrade() >= minGrade;
    }

    private static boolean isNoticeFreeAtLeastHour(SessionProjection projection, int minHour) {
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        return active.elapsedHours() >= minHour;
    }

    private static BodyEconomyView bodyView(CampaignView.Active active, String bodyId) {
        return active.economy().bodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing body " + bodyId));
    }

    private static int strikeGroundUnits(CampaignView.Active active) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> "Strike".equals(f.name()))
                .mapToInt(MultiActDifferentialPersistenceTest::totalGroundUnitsOnFleet)
                .sum();
    }

    private static int totalGroundUnitsOnFleet(PlayerFleetView fleet) {
        int sum = 0;
        for (FleetSlotRowView slot : fleet.slots()) {
            if (slot.row() == 1) {
                sum += slot.count();
            }
        }
        return sum;
    }
}
