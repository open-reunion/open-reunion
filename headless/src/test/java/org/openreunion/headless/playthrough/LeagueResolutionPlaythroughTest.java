package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LeagueResolutionLandmark;
import org.openreunion.headless.LeagueResolutionPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Headless natural playthroughs and native save/load differentials verifying full League conquest, line 32 and Scene 5
 * settlement, Rigel discovery, and Cruiser unlock across synthetic and dual-edition media roots. Shared-checkpoint
 * determinism, direct-war, alternate conquest order, and hostile survivor controls live in
 * {@link LeagueResolutionControlsPlaythroughTest}.
 */
class LeagueResolutionPlaythroughTest {
    static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();
    static final long CAMPAIGN_SEED = 808L;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Continuing Hero One campaign defeats League principals (Druedians, Hirachi, Lisonians) with living allied Undorlings, settles Stage 6 via line 32 and Scene 5 before Rigel exploration, and survives pre/post-assault reload differentials across synthetic and dual editions")
    void naturalLeagueResolutionPlaythroughWithReloadDifferentials() {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(naturalScenario(PlaythroughMediaMode.SYNTHETIC));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY)) {
            scenarios.add(naturalScenario(PlaythroughMediaMode.FLOPPY));
        }
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.ENGLISH_CD)) {
            scenarios.add(naturalScenario(PlaythroughMediaMode.ENGLISH_CD));
        }
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("league-resolution"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.results()).hasSize(scenarios.size());
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "league-resolution-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "Natural Druedian/Hirachi/Lisonian conquest with living allied Undorlings, line 32, Scene 5, "
                        + "Stage 6 settlement before Rigel exploration, and pre/post-assault differentials ("
                        + mode
                        + ")";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return CAMPAIGN_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                Objects.requireNonNull(context, "context");
                int commands = runNaturalJourney(context);
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        commands,
                        2,
                        mode
                                + " campaign ("
                                + commands
                                + " cmds) completed League resolution and Stage 6 reload differentials");
            }

            private static int runNaturalJourney(PlaythroughScenarioContext context) throws Exception {
                ImprovementSelections improvements = ImprovementSelections.allOff()
                        .with(Improvement.AUTOSAVE, true)
                        .with(Improvement.TRADE_ROUTES, true);
                var saveStorage = new InMemorySaveStorage();
                PlaySession session = createSession(context, improvements, CAMPAIGN_SEED, saveStorage, CAMPAIGN_SEED);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);

                var policy = new LeagueResolutionPolicy();
                int commands = 0;

                // 1. Advance naturally until Hirachi falls (Druedians & Hirachi dead, Undorlings alive/allied,
                // Lisonians
                // still alive and holding lyrae.p7) and position Strike pre-assault with lyrae.p7 info >= 40.
                RunResult preAssault = policy.advanceUntil(
                        session,
                        LeagueResolutionLandmark.LEAGUE_RESOLVED,
                        proj -> isPreFinalLeagueAssaultSavePoint(proj),
                        550_000);
                assertThat(preAssault.stopped()).as(preAssault.detail()).isTrue();
                commands += preAssault.commands().size();

                int[] liveAssaultCommands = new int[1];
                LeagueResolutionPolicy preAssaultPolicyCopy = policy.copy();
                SaveCheckpoint.on(session, saveStorage, context, "pre-final-league-assault")
                        .slot(3)
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.storyGrade()).isEqualTo(5);
                            assertThat(active.economy().starMap().systemKnowledge())
                                    .containsEntry("rigel", SystemKnowledge.HIDDEN);
                            assertThat(researchProject(active, "cruiser").knowledge())
                                    .isEqualTo(ResearchKnowledge.UNKNOWN);
                            assertFactionEliminatedInView(active, "druedian");
                            assertFactionEliminatedInView(active, "hirachi");
                            assertThat(bodyView(active, "orionis.p3").ownedByPlayer())
                                    .isTrue();
                            assertThat(bodyView(active, "lyrae.p5").ownedByPlayer())
                                    .isTrue();
                            assertThat(findContact(active, "lisonian").alive()).isTrue();
                            ContactedFactionView undorling = findContact(active, "undorling");
                            assertThat(undorling.alive()).isTrue();
                            assertThat(undorling.relation()).isEqualTo(FactionRelation.ALLIED);
                        })
                        .matchedContinuation((live, matched) -> {
                            LeagueResolutionPolicy matchedPolicy = preAssaultPolicyCopy.copy();
                            RunResult liveRes =
                                    policy.advanceTo(live, LeagueResolutionLandmark.LEAGUE_RESOLVED, 150_000);
                            RunResult matchedRes =
                                    matchedPolicy.advanceTo(matched, LeagueResolutionLandmark.LEAGUE_RESOLVED, 150_000);
                            assertThat(liveRes.stopped()).as(liveRes.detail()).isTrue();
                            assertThat(matchedRes.stopped())
                                    .as(matchedRes.detail())
                                    .isTrue();
                            assertSettledStage6(live);
                            assertSettledStage6(matched);
                            assertMatchedStateParity(live, matched);
                            liveAssaultCommands[0] += liveRes.commands().size();
                        })
                        .freshEntropy(divergent -> {
                            LeagueResolutionPolicy freshPolicy = preAssaultPolicyCopy.copy();
                            RunResult freshRes =
                                    freshPolicy.advanceTo(divergent, LeagueResolutionLandmark.LEAGUE_RESOLVED, 150_000);
                            assertThat(freshRes.stopped()).as(freshRes.detail()).isTrue();
                            assertSettledStage6(divergent);
                        })
                        .verify();
                commands += liveAssaultCommands[0];
                assertSettledStage6(session);

                // Verify old-state preservation across FACTION_ELIMINATED -> line 32 -> Scene 5 -> Stage 6 by
                // executing a manual save check and boundary pause on a fresh reload of pre-assault slot 3.
                verifyBoundaryOrderingFromPreAssaultSlot(context, saveStorage);

                SaveCheckpoint.on(session, saveStorage, context, "post-league-resolution-stage6")
                        .slot(4)
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.storyGrade()).isEqualTo(6);
                            assertThat(active.economy().starMap().systemKnowledge())
                                    .containsEntry("rigel", SystemKnowledge.DISCOVERED);
                            assertThat(researchProject(active, "cruiser").knowledge())
                                    .isEqualTo(ResearchKnowledge.DONE);
                            assertThat(itemStock(active, "cruiser")).isZero();
                        })
                        .matchedContinuation((live, matched) -> {
                            int targetHours = CampaignPlaythroughStages.activeCampaign(live)
                                            .elapsedHours()
                                    + 6;
                            advanceBoth(live, matched, targetHours);
                            assertSettledStage6(live);
                            assertSettledStage6(matched);
                            assertMatchedStateParity(live, matched);
                            assertThat(CampaignPlaythroughStages.activeCampaign(matched).economy().messages().stream()
                                            .filter(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 32)
                                            .count())
                                    .isEqualTo(1);
                        })
                        .freshEntropy(divergent -> {
                            int targetHours = CampaignPlaythroughStages.activeCampaign(divergent)
                                            .elapsedHours()
                                    + 4;
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    divergent,
                                    32,
                                    a -> a.elapsedHours() >= targetHours
                                            && a.pendingNotice() instanceof PendingNoticeView.None,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    new ArrayList<>());
                            assertSettledStage6(divergent);
                        })
                        .verify();

                RunResult exited = policy.advanceTo(session, LeagueResolutionLandmark.CLEAN_EXIT, 32);
                commands += exited.commands().size();
                assertThat(exited.stopped()).as(exited.detail()).isTrue();
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
                return commands;
            }
        };
    }

    private static boolean isPreFinalLeagueAssaultSavePoint(SessionProjection proj) {
        if (proj.activeScreen() != NavigationScreen.COMMAND_ROOM
                || !(proj.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        boolean orionis3Owned =
                active.economy().bodies().stream().anyMatch(b -> "orionis.p3".equals(b.bodyId()) && b.ownedByPlayer());
        boolean lyrae5Owned =
                active.economy().bodies().stream().anyMatch(b -> "lyrae.p5".equals(b.bodyId()) && b.ownedByPlayer());
        boolean druedianDead = orionis3Owned
                && active.economy().diplomacy().contactedFactions().stream()
                        .noneMatch(f -> "druedian".equals(f.factionId()));
        boolean hirachiDead = lyrae5Owned
                && active.economy().diplomacy().contactedFactions().stream()
                        .noneMatch(f -> "hirachi".equals(f.factionId()));
        boolean lisonianAlive = active.economy().diplomacy().contactedFactions().stream()
                .anyMatch(f -> "lisonian".equals(f.factionId()) && f.alive());
        boolean lyrae7InfoReady =
                active.knownBodies().stream().anyMatch(b -> "lyrae.p7".equals(b.bodyId()) && b.infoLevel() >= 40);
        boolean strikeReadyOrbitingLyrae7 = active.economy().fleets().playerFleets().stream()
                .anyMatch(f -> "Strike".equals(f.name())
                        && f.status() == FleetStatus.ORBITING
                        && "lyrae.p7".equals(f.targetBodyId()));
        return druedianDead && hirachiDead && lisonianAlive && lyrae7InfoReady && strikeReadyOrbitingLyrae7;
    }

    private static void verifyBoundaryOrderingFromPreAssaultSlot(
            PlaythroughScenarioContext context, SaveStorage saveStorage) {
        var checkContext = new PlaythroughScenarioContext(
                context.catalogue(),
                context.seed(),
                context.createIsolatedDir("boundary-check"),
                context.saveDir().resolve("boundary-check"),
                context.mediaBinding());
        PlaySession session = createSession(
                checkContext,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true).with(Improvement.TRADE_ROUTES, true),
                CAMPAIGN_SEED,
                saveStorage,
                CAMPAIGN_SEED);
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenEntryDisk()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.LoadSave(new SaveSlot.ManualSlot(3))))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        var boundaryPolicy = new LeagueResolutionPolicy();
        RunResult toElim = boundaryPolicy.advanceUntil(
                session,
                LeagueResolutionLandmark.LEAGUE_RESOLVED,
                p -> p.campaign() instanceof CampaignView.Active a
                        && a.pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                        && "FACTION_ELIMINATED".equals(alert.kind()),
                150_000);
        assertThat(toElim.stopped()).as(toElim.detail()).isTrue();
        CampaignView.Active atElim = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(atElim.pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED");
            assertThat(alert.factionId()).isEqualTo("lisonian");
            assertThat(alert.targetId()).isEqualTo("lyrae.p7");
        });
        assertPreResolutionBoundaryState(atElim);

        CampaignPlaythroughStages.acknowledgeNotice(session, atElim.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
        CampaignView.Active atLine32 = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(atLine32.pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(32);
            assertThat(l.subjectId()).isEqualTo("lisonian");
        });
        assertThat(atLine32.economy().messages())
                .anyMatch(m -> "FACTION_ELIMINATED".equals(m.kind())
                        && "lisonian".equals(m.subjectId())
                        && "lyrae.p7".equals(m.bodyId()))
                .noneMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 32);
        assertPreResolutionBoundaryState(atLine32);

        CampaignPlaythroughStages.acknowledgeNotice(session, atLine32.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .diplomacy()
                        .activeAlienScene())
                .isEqualTo(5);

        CommandOutcome scene5Out = session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.DismissAlienScene()));
        assertThat(scene5Out.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertSettledStage6(session);
    }

    private static void assertPreResolutionBoundaryState(CampaignView.Active active) {
        assertThat(active.storyGrade()).isEqualTo(5);
        assertThat(active.economy().starMap().systemKnowledge()).containsEntry("rigel", SystemKnowledge.HIDDEN);
        assertThat(researchProject(active, "cruiser").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(bodyView(active, "lyrae.p7").ownedByPlayer()).isFalse();
        assertThat(findContact(active, "lisonian").alive()).isTrue();
    }

    private static void assertMatchedStateParity(PlaySession live, PlaySession matched) {
        CampaignView.Active liveActive = CampaignPlaythroughStages.activeCampaign(live);
        CampaignView.Active matchedActive = CampaignPlaythroughStages.activeCampaign(matched);
        assertThat(matchedActive.elapsedHours()).isEqualTo(liveActive.elapsedHours());
        assertThat(matchedActive.resources().credits())
                .isEqualTo(liveActive.resources().credits());
        assertThat(matchedActive.economy().bodies())
                .isEqualTo(liveActive.economy().bodies());
        assertThat(matchedActive.economy().fleets().playerFleets())
                .isEqualTo(liveActive.economy().fleets().playerFleets());
        assertThat(matchedActive.economy().diplomacy().contactedFactions())
                .isEqualTo(liveActive.economy().diplomacy().contactedFactions());
        assertThat(matched.campaignDiagnostics().orElseThrow().randomState())
                .isEqualTo(live.campaignDiagnostics().orElseThrow().randomState());
    }

    private static void assertSettledStage6(PlaySession session) {
        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.storyGrade()).isEqualTo(6);
        assertThat(active.economy().starMap().systemKnowledge()).containsEntry("rigel", SystemKnowledge.DISCOVERED);
        assertThat(active.economy().starMap().knownSystemIds()).contains("rigel");
        assertThat(active.knownBodies()).noneMatch(b -> b.bodyId().startsWith("rigel."));
        ResearchProjectView cruiser = researchProject(active, "cruiser");
        assertThat(cruiser.knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(cruiser.remainingWork()).isZero();
        assertThat(itemStock(active, "cruiser")).isZero();
        for (String dead : List.of("druedian", "hirachi", "lisonian")) {
            assertFactionEliminatedInView(active, dead);
        }
        ContactedFactionView undorling = findContact(active, "undorling");
        assertThat(undorling.alive()).isTrue();
        assertThat(undorling.relation()).isEqualTo(FactionRelation.ALLIED);
        assertThat(bodyView(active, "lyrae.p3").ownedByPlayer()).isFalse();
        assertThat(bodyView(active, "lyrae.p7").ownedByPlayer()).isTrue();
    }

    static void assertFactionEliminatedInView(CampaignView.Active active, String factionId) {
        assertThat(active.economy().diplomacy().contactedFactions())
                .as("Eliminated faction %s should no longer appear in active contacts", factionId)
                .noneMatch(f -> factionId.equals(f.factionId()));
    }

    private static void advanceBoth(PlaySession live, PlaySession matched, int targetHours) {
        CampaignPlaythroughStages.advanceHoursUntil(
                live,
                64,
                a -> a.elapsedHours() >= targetHours && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());
        CampaignPlaythroughStages.advanceHoursUntil(
                matched,
                64,
                a -> a.elapsedHours() >= targetHours && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());
    }

    static ContactedFactionView findContact(CampaignView.Active active, String factionId) {
        return active.economy().diplomacy().contactedFactions().stream()
                .filter(f -> factionId.equals(f.factionId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Faction not contacted: " + factionId));
    }

    static ResearchProjectView researchProject(CampaignView.Active active, String id) {
        return active.economy().research().projects().stream()
                .filter(p -> id.equals(p.inventionId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing project: " + id));
    }

    static int itemStock(CampaignView.Active active, String recipeId) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> recipeId.equals(e.recipeId()))
                .findFirst()
                .map(e -> e.stock())
                .orElse(0);
    }

    static BodyEconomyView bodyView(CampaignView.Active active, String bodyId) {
        return active.economy().bodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing body: " + bodyId));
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
}
