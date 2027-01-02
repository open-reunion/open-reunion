package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.RigelToEarthLandmark;
import org.openreunion.headless.RigelToEarthPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView.AlienTalk;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Headless natural playthroughs and native save/load differentials continuing the Hero One campaign from settled League
 * resolution through Rigel exploration, Rigel 1 wreck discovery, Mental Radar research and Rigel 2 discovery, Syonian
 * Talk 10, Sol revelation and exploration, separate Earthling contact and war, late warships/weapons, and Ground
 * Assault readiness across synthetic and dual-edition media roots. Shared-checkpoint bounded controls, branch
 * comparisons, and determinism checks live in {@link RigelToEarthControlsPlaythroughTest}.
 */
class RigelToEarthPlaythroughTest {
    static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();
    static final long CAMPAIGN_SEED = 808L;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Continuing Hero One campaign explores Rigel, triggers guarded Rigel 1 wreck and Scene 6, researches Mental Radar to discover Rigel 2, completes Syonian Talk 10 with Sol/Shield/Bounty Hunter, scouts Sol and Earth with recon cap, refits Cruiser/Plasma Gun/Missile Launcher, contacts Earthlings, stages Earth assault readiness, and passes choice-ready, locked-reply, and post-contact save differentials across synthetic and dual editions")
    void naturalRigelToEarthPlaythroughWithReloadDifferentials() {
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
                tempDir.resolve("rigel-to-earth"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.results()).hasSize(scenarios.size());
    }

    @Test
    @DisplayName(
            "RigelToEarthPolicy and RigelToEarthLandmark import only public session command/projection and headless APIs with zero internal workflow, politics, forces, or spacelocal leaks")
    void rigelToEarthPolicyUsesOnlyPublicObservations() throws IOException {
        for (String fileName : List.of("RigelToEarthPolicy.java", "RigelToEarthLandmark.java")) {
            Path path = Path.of("src/testFixtures/java/org/openreunion/headless", fileName);
            assertThat(path).isRegularFile();
            List<String> imports = Files.readAllLines(path).stream()
                    .map(String::trim)
                    .filter(line -> line.startsWith("import "))
                    .toList();
            for (String imp : imports) {
                String target = imp.substring("import ".length())
                        .replace("static ", "")
                        .replace(";", "")
                        .trim();
                assertThat(target)
                        .as("Unexpected internal import %s in %s", target, fileName)
                        .satisfiesAnyOf(
                                t -> assertThat(t).startsWith("java."),
                                t -> assertThat(t).startsWith("org.openreunion.headless."),
                                t -> assertThat(t).startsWith("org.openreunion.model."),
                                t -> assertThat(t).isEqualTo("org.openreunion.session.PlaySession"),
                                t -> assertThat(t).startsWith("org.openreunion.session.command."),
                                t -> assertThat(t).startsWith("org.openreunion.session.projection."),
                                t -> assertThat(t).startsWith("org.openreunion.time."));
            }
        }
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "rigel-to-earth-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "Natural Stage 6 Rigel exploration, Rigel 1 wreck and Scene 6, Mental Radar and Rigel 2 D4 "
                        + "discovery, Syonian Talk 10, Sol exploration, late Cruiser/Plasma Gun/Missile Launcher "
                        + "refit, separate Earthling contact, and Earth assault readiness with reload differentials ("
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
                        3,
                        mode
                                + " campaign ("
                                + commands
                                + " cmds) completed Rigel-to-Earth progression and reload differentials");
            }

            private static int runNaturalJourney(PlaythroughScenarioContext context) throws Exception {
                ImprovementSelections improvements = ImprovementSelections.allOff()
                        .with(Improvement.AUTOSAVE, true)
                        .with(Improvement.TRADE_ROUTES, true);
                var saveStorage = new InMemorySaveStorage();
                PlaySession session = createSession(context, improvements, CAMPAIGN_SEED, saveStorage, CAMPAIGN_SEED);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);

                var policy = new RigelToEarthPolicy();
                int commands = 0;

                // 1. Settled Stage 6 (LEAGUE_RESOLVED).
                RunResult league = policy.advanceTo(session, RigelToEarthLandmark.LEAGUE_RESOLVED, 650_000);
                assertThat(league.stopped()).as(league.detail()).isTrue();
                commands += league.commands().size();
                CampaignView.Active atLeague = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(atLeague.storyGrade()).isEqualTo(6);
                assertThat(atLeague.economy().starMap().systemKnowledge())
                        .containsEntry("rigel", SystemKnowledge.DISCOVERED);
                assertThat(researchProject(atLeague, "cruiser").knowledge()).isEqualTo(ResearchKnowledge.DONE);
                assertThat(itemStock(atLeague, "cruiser")).isZero();
                assertThat(findContact(atLeague, "undorling").relation()).isEqualTo(FactionRelation.ALLIED);

                // 2. Rigel exploration (RIGEL_EXPLORED).
                RunResult rigelExplored = policy.advanceTo(session, RigelToEarthLandmark.RIGEL_EXPLORED, 150_000);
                assertThat(rigelExplored.stopped()).as(rigelExplored.detail()).isTrue();
                commands += rigelExplored.commands().size();
                CampaignView.Active atRigel = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(atRigel.economy().starMap().systemKnowledge())
                        .containsEntry("rigel", SystemKnowledge.EXPLORED);
                assertThat(findKnownBody(atRigel, "rigel.p1").visited()).isTrue();
                assertThat(atRigel.knownBodies()).noneMatch(b -> "rigel.p2".equals(b.bodyId()));
                assertThat(universePlanetKnowledge(session, "rigel.p2"))
                        .isEqualTo(PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);
                assertThat(researchProject(atRigel, "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
                assertThat(researchProject(atRigel, "missile-launcher").knowledge())
                        .isEqualTo(ResearchKnowledge.UNKNOWN);
                assertThat(researchProject(atRigel, "mental-radar").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);

                // 3. Guarded Rigel 1 wreck: pause on StoryMessageLine(31) before ACK, verify Scene 6 on ACK.
                RunResult atLine31 = policy.advanceUntil(
                        session,
                        RigelToEarthLandmark.WRECK_TRIGGERED,
                        p -> p.campaign() instanceof CampaignView.Active a
                                && a.pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                && sm.lineNumber() == 31,
                        150_000);
                assertThat(atLine31.stopped()).as(atLine31.detail()).isTrue();
                commands += atLine31.commands().size();
                CampaignView.Active preLine31 = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(preLine31.pendingNotice())
                        .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, sm -> {
                            assertThat(sm.lineNumber()).isEqualTo(31);
                            assertThat(sm.subjectId()).isEqualTo("plasma-gun");
                        });
                assertThat(findFleetByName(preLine31, "Strike").status()).isEqualTo(FleetStatus.DOCKED);
                assertThat(findFleetByName(preLine31, "Strike").targetBodyId()).isEqualTo("rigel.p1");
                assertThat(researchProject(preLine31, "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
                assertThat(researchProject(preLine31, "missile-launcher").knowledge())
                        .isEqualTo(ResearchKnowledge.UNKNOWN);
                assertThat(researchProject(preLine31, "mental-radar").knowledge())
                        .isEqualTo(ResearchKnowledge.UNKNOWN);
                long drawsBeforeLine31Ack =
                        session.campaignDiagnostics().orElseThrow().gameplayDraws();

                CampaignPlaythroughStages.acknowledgeNotice(
                        session, preLine31.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                commands++;
                assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
                CampaignView.Active postLine31Ack = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(postLine31Ack.economy().diplomacy().activeAlienScene())
                        .isEqualTo(6);
                assertThat(researchProject(postLine31Ack, "plasma-gun").knowledge())
                        .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
                assertThat(researchProject(postLine31Ack, "missile-launcher").knowledge())
                        .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
                assertThat(researchProject(postLine31Ack, "mental-radar").knowledge())
                        .isEqualTo(ResearchKnowledge.UNKNOWN);
                assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                        .isEqualTo(drawsBeforeLine31Ack + 1L);

                RunResult wreckDone = policy.advanceTo(session, RigelToEarthLandmark.WRECK_TRIGGERED, 100);
                assertThat(wreckDone.stopped()).as(wreckDone.detail()).isTrue();
                commands += wreckDone.commands().size();
                assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

                // 4. Radar-50 blocking line 33 -> IdeaReady -> Mental Radar completion (zero direct Rigel 2 reveal).
                RunResult atLine33 = policy.advanceUntil(
                        session,
                        RigelToEarthLandmark.RADAR_RESEARCHED,
                        p -> p.campaign() instanceof CampaignView.Active a
                                && a.pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                && sm.lineNumber() == 33,
                        150_000);
                assertThat(atLine33.stopped()).as(atLine33.detail()).isTrue();
                commands += atLine33.commands().size();
                CampaignView.Active preLine33 = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(preLine33.pendingNotice())
                        .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, sm -> {
                            assertThat(sm.lineNumber()).isEqualTo(33);
                            assertThat(sm.subjectId()).isEqualTo("mental-radar");
                        });
                assertThat(researchProject(preLine33, "mental-radar").knowledge())
                        .isEqualTo(ResearchKnowledge.UNKNOWN);
                CampaignPlaythroughStages.acknowledgeNotice(
                        session, preLine33.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                commands++;
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .messages())
                        .anyMatch(m -> "MESSAGE_LINE".equals(m.kind())
                                && "mental-radar".equals(m.subjectId())
                                && m.messageLine() == 33);

                RunResult atIdeaReady = policy.advanceUntil(
                        session,
                        RigelToEarthLandmark.RADAR_RESEARCHED,
                        p -> p.campaign() instanceof CampaignView.Active a
                                && a.pendingNotice() instanceof PendingNoticeView.IdeaReady ir
                                && "mental-radar".equals(ir.inventionId()),
                        150_000);
                assertThat(atIdeaReady.stopped()).as(atIdeaReady.detail()).isTrue();
                commands += atIdeaReady.commands().size();
                CampaignView.Active preIdeaAck = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(researchProject(preIdeaAck, "mental-radar").knowledge())
                        .isEqualTo(ResearchKnowledge.UNKNOWN);
                CampaignPlaythroughStages.acknowledgeNotice(
                        session, preIdeaAck.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                commands++;
                assertThat(researchProject(CampaignPlaythroughStages.activeCampaign(session), "mental-radar")
                                .knowledge())
                        .isEqualTo(ResearchKnowledge.AVAILABLE);

                RunResult radarDone = policy.advanceTo(session, RigelToEarthLandmark.RADAR_RESEARCHED, 150_000);
                assertThat(radarDone.stopped()).as(radarDone.detail()).isTrue();
                commands += radarDone.commands().size();
                CampaignView.Active atRadar = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(researchProject(atRadar, "mental-radar").knowledge()).isEqualTo(ResearchKnowledge.DONE);
                assertThat(researchProject(atRadar, "mental-radar").remainingWork())
                        .isZero();
                assertThat(atRadar.economy().manufacturing().entries())
                        .noneMatch(e -> "mental-radar".equals(e.recipeId()));
                assertThat(atRadar.knownBodies()).noneMatch(b -> "rigel.p2".equals(b.bodyId()));
                assertThat(universePlanetKnowledge(session, "rigel.p2"))
                        .isEqualTo(PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);

                // 5. D4 independent discovery of Rigel 2 -> Syonian FirstContact -> line 29 -> Talk 10 Menu 1.
                RunResult atRigel2Discovery = policy.advanceUntil(
                        session,
                        RigelToEarthLandmark.SYONIAN_TALK_READY,
                        p -> p.campaign() instanceof CampaignView.Active a
                                && a.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt dp
                                && "rigel.p2".equals(dp.bodyId()),
                        250_000);
                assertThat(atRigel2Discovery.stopped())
                        .as(atRigel2Discovery.detail())
                        .isTrue();
                commands += atRigel2Discovery.commands().size();
                CampaignView.Active atDiscovery = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(atDiscovery.pendingNotice())
                        .isInstanceOfSatisfying(PendingNoticeView.DiscoveryPrompt.class, dp -> {
                            assertThat(dp.bodyId()).isEqualTo("rigel.p2");
                            assertThat(dp.route()).isEqualTo(DiscoveryRoute.MENTAL_RADAR);
                        });
                CampaignPlaythroughStages.apply(
                        session,
                        new GameCommand.AcknowledgeDiscoveryNaming(
                                noticeIdOf(atDiscovery.pendingNotice()), "Syon Prime"));
                commands++;
                assertThat(findKnownBody(CampaignPlaythroughStages.activeCampaign(session), "rigel.p2")
                                .displayName())
                        .isEqualTo("Syon Prime");

                RunResult atSyonianContact = policy.advanceUntil(
                        session,
                        RigelToEarthLandmark.SYONIAN_TALK_READY,
                        p -> p.campaign() instanceof CampaignView.Active a
                                && a.pendingNotice() instanceof PendingNoticeView.FirstContact fc
                                && "syonian".equals(fc.factionId()),
                        100_000);
                assertThat(atSyonianContact.stopped())
                        .as(atSyonianContact.detail())
                        .isTrue();
                commands += atSyonianContact.commands().size();
                CampaignView.Active preSyonianAck = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(preSyonianAck.economy().diplomacy().contactedFactions())
                        .noneMatch(f -> "syonian".equals(f.factionId()));
                assertThat(preSyonianAck.economy().starMap().systemKnowledge())
                        .containsEntry("sun", SystemKnowledge.HIDDEN);

                CampaignPlaythroughStages.acknowledgeNotice(
                        session, preSyonianAck.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                commands++;
                CampaignView.Active atLine29 = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(findContact(atLine29, "syonian").relation()).isEqualTo(FactionRelation.ALLIED);
                assertThat(session.gateway().readProjection().activeScreen()).isNotEqualTo(NavigationScreen.ALIEN_TALK);
                assertThat(atLine29.pendingNotice())
                        .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, sm -> {
                            assertThat(sm.lineNumber()).isEqualTo(29);
                            assertThat(sm.subjectId()).isEqualTo("syonian");
                        });
                assertThat(atLine29.economy().starMap().systemKnowledge()).containsEntry("sun", SystemKnowledge.HIDDEN);

                CampaignPlaythroughStages.acknowledgeNotice(
                        session, atLine29.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                commands++;
                RunResult talkReady = policy.advanceTo(session, RigelToEarthLandmark.SYONIAN_TALK_READY, 32);
                assertThat(talkReady.stopped()).as(talkReady.detail()).isTrue();
                commands += talkReady.commands().size();

                // 6. SaveCheckpoints at SYONIAN_TALK_READY (choice-ready Menu 1 AND locked q6 reply) -> SOL_REVEALED.
                SaveCheckpoint.on(session, saveStorage, context, "talk10-menu1-choice")
                        .slot(1)
                        .inInteraction()
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.economy().diplomacy().interaction())
                                    .isEqualTo(new AlienTalk(10, 1, List.of(1), false, 0, 0));
                            assertThat(active.economy().starMap().systemKnowledge())
                                    .containsEntry("sun", SystemKnowledge.HIDDEN);
                            assertThat(researchProject(active, "energy-shield").knowledge())
                                    .isEqualTo(ResearchKnowledge.UNKNOWN);
                            assertThat(active.economy()
                                            .spaceLocal()
                                            .availability()
                                            .get(LocalActor.BOUNTY_HUNTER))
                                    .isEqualTo(1);
                            assertThat(active.storyGrade()).isEqualTo(6);
                        })
                        .matchedContinuation((live, matched) -> {
                            long liveDrawsStart =
                                    live.campaignDiagnostics().orElseThrow().gameplayDraws();
                            long matchedDrawsStart =
                                    matched.campaignDiagnostics().orElseThrow().gameplayDraws();
                            for (int menu = 1; menu <= 5; menu++) {
                                CampaignPlaythroughStages.apply(live, new GameCommand.AnswerAlienTalk(menu));
                                CampaignPlaythroughStages.apply(matched, new GameCommand.AnswerAlienTalk(menu));
                                for (PlaySession branch : List.of(live, matched)) {
                                    CampaignView.Active a = CampaignPlaythroughStages.activeCampaign(branch);
                                    assertThat(a.economy().diplomacy().interaction())
                                            .isEqualTo(
                                                    new AlienTalk(10, menu, List.of(menu), true, menu + 1, menu + 1));
                                    assertThat(a.economy().starMap().systemKnowledge())
                                            .containsEntry("sun", SystemKnowledge.HIDDEN);
                                    assertThat(researchProject(a, "energy-shield")
                                                    .knowledge())
                                            .isEqualTo(ResearchKnowledge.UNKNOWN);
                                    assertThat(a.economy()
                                                    .spaceLocal()
                                                    .availability()
                                                    .get(LocalActor.BOUNTY_HUNTER))
                                            .isEqualTo(1);
                                    assertThat(a.storyGrade()).isEqualTo(6);
                                }
                                CampaignPlaythroughStages.apply(live, new GameCommand.AcknowledgeAlienTalkReply());
                                CampaignPlaythroughStages.apply(matched, new GameCommand.AcknowledgeAlienTalkReply());
                                assertThat(CampaignPlaythroughStages.activeCampaign(live)
                                                .economy()
                                                .diplomacy()
                                                .interaction())
                                        .isEqualTo(new AlienTalk(10, menu + 1, List.of(menu + 1), false, 0, 0));
                            }
                            long drawsBeforeQ6Live =
                                    live.campaignDiagnostics().orElseThrow().gameplayDraws();
                            long drawsBeforeQ6Matched =
                                    matched.campaignDiagnostics().orElseThrow().gameplayDraws();
                            CampaignPlaythroughStages.apply(live, new GameCommand.AnswerAlienTalk(6));
                            CampaignPlaythroughStages.apply(matched, new GameCommand.AnswerAlienTalk(6));
                            assertThat(live.campaignDiagnostics().orElseThrow().gameplayDraws())
                                    .isEqualTo(drawsBeforeQ6Live);
                            assertThat(matched.campaignDiagnostics()
                                            .orElseThrow()
                                            .gameplayDraws())
                                    .isEqualTo(drawsBeforeQ6Matched);
                            assertTalk10Q6LockedEffects(live);
                            assertTalk10Q6LockedEffects(matched);
                            assertMatchedStateParity(live, matched, liveDrawsStart, matchedDrawsStart);
                        })
                        .freshEntropy(divergent -> {
                            for (int q = 1; q <= 5; q++) {
                                CampaignPlaythroughStages.apply(divergent, new GameCommand.AnswerAlienTalk(q));
                                CampaignPlaythroughStages.apply(divergent, new GameCommand.AcknowledgeAlienTalkReply());
                            }
                            CampaignPlaythroughStages.apply(divergent, new GameCommand.AnswerAlienTalk(6));
                            assertTalk10Q6LockedEffects(divergent);
                            CampaignPlaythroughStages.apply(divergent, new GameCommand.AcknowledgeAlienTalkReply());
                            assertSolRevealed(divergent);
                        })
                        .verify();
                commands += 11;

                SaveCheckpoint.on(session, saveStorage, context, "talk10-q6-locked")
                        .slot(2)
                        .inInteraction()
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.economy().diplomacy().interaction())
                                    .isEqualTo(new AlienTalk(10, 6, List.of(6), true, 7, 0));
                            assertThat(active.economy().starMap().systemKnowledge())
                                    .containsEntry("sun", SystemKnowledge.DISCOVERED);
                            assertThat(researchProject(active, "energy-shield").knowledge())
                                    .isEqualTo(ResearchKnowledge.DONE);
                            assertThat(active.economy()
                                            .spaceLocal()
                                            .availability()
                                            .get(LocalActor.BOUNTY_HUNTER))
                                    .isEqualTo(2);
                        })
                        .matchedContinuation((live, matched) -> {
                            long liveDrawsStart =
                                    live.campaignDiagnostics().orElseThrow().gameplayDraws();
                            long matchedDrawsStart =
                                    matched.campaignDiagnostics().orElseThrow().gameplayDraws();
                            CampaignPlaythroughStages.apply(live, new GameCommand.AcknowledgeAlienTalkReply());
                            CampaignPlaythroughStages.apply(matched, new GameCommand.AcknowledgeAlienTalkReply());
                            assertSolRevealed(live);
                            assertSolRevealed(matched);
                            CommandOutcome staleAck = CampaignPlaythroughStages.submitRaw(
                                    matched, new GameCommand.AcknowledgeAlienTalkReply());
                            assertThat(staleAck.status()).isEqualTo(CommandStatus.REJECTED);
                            assertThat(staleAck.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
                            assertMatchedStateParity(live, matched, liveDrawsStart, matchedDrawsStart);
                        })
                        .freshEntropy(divergent -> {
                            CampaignPlaythroughStages.apply(divergent, new GameCommand.AcknowledgeAlienTalkReply());
                            assertSolRevealed(divergent);
                            CommandOutcome staleAck = CampaignPlaythroughStages.submitRaw(
                                    divergent, new GameCommand.AcknowledgeAlienTalkReply());
                            assertThat(staleAck.status()).isEqualTo(CommandStatus.REJECTED);
                            assertThat(staleAck.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
                        })
                        .verify();
                commands += 1;

                RunResult solRevealed = policy.advanceTo(session, RigelToEarthLandmark.SOL_REVEALED, 32);
                assertThat(solRevealed.stopped()).as(solRevealed.detail()).isTrue();
                commands += solRevealed.commands().size();
                assertSolRevealed(session);

                // 7. Sol exploration without Earthling contact (SOL_EXPLORED).
                RunResult solExplored = policy.advanceTo(session, RigelToEarthLandmark.SOL_EXPLORED, 200_000);
                assertThat(solExplored.stopped()).as(solExplored.detail()).isTrue();
                commands += solExplored.commands().size();
                CampaignView.Active atSol = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(atSol.economy().starMap().systemKnowledge()).containsEntry("sun", SystemKnowledge.EXPLORED);
                for (int p = 1; p <= 8; p++) {
                    String planetId = "sun.p" + p;
                    assertThat(atSol.knownBodies()).anyMatch(b -> planetId.equals(b.bodyId()));
                }
                assertThat(atSol.economy().diplomacy().contactedFactions())
                        .noneMatch(f -> "earthling".equals(f.factionId()));
                assertThat(atSol.economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                        .isEqualTo(1);

                // 8. Spy Satellite recon cap, paid late kit refit, and separate Earthling contact (EARTH_CONTACTED).
                RunResult atEarthContactNotice = policy.advanceUntil(
                        session,
                        RigelToEarthLandmark.EARTH_CONTACTED,
                        p -> p.campaign() instanceof CampaignView.Active a
                                && a.pendingNotice() instanceof PendingNoticeView.FirstContact fc
                                && "earthling".equals(fc.factionId()),
                        300_000);
                assertThat(atEarthContactNotice.stopped())
                        .as(atEarthContactNotice.detail())
                        .isTrue();
                commands += atEarthContactNotice.commands().size();
                CampaignView.Active preEarthAck = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(preEarthAck.economy().recon().bodySatellites()).containsEntry("sun.p3", SatelliteState.SPY);
                assertThat(knownBodyInfo(preEarthAck, "sun.p3")).isBetween(31, 36);
                assertThat(preEarthAck.economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                        .isEqualTo(2);
                assertThat(preEarthAck.economy().diplomacy().contactedFactions())
                        .noneMatch(f -> "earthling".equals(f.factionId()));
                assertThat(findContact(preEarthAck, "syonian").relation()).isEqualTo(FactionRelation.ALLIED);

                CampaignPlaythroughStages.acknowledgeNotice(
                        session, preEarthAck.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                commands++;
                CampaignView.Active atLine38 = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(findContact(atLine38, "earthling").relation()).isEqualTo(FactionRelation.HOSTILE);
                assertThat(findContact(atLine38, "syonian").relation()).isEqualTo(FactionRelation.ALLIED);
                assertThat(atLine38.pendingNotice())
                        .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, sm -> {
                            assertThat(sm.lineNumber()).isEqualTo(38);
                            assertThat(sm.subjectId()).isEqualTo("earthling");
                        });
                assertThat(session.campaignDiagnostics()
                                .orElseThrow()
                                .strategic()
                                .forces()
                                .pendingLaunch())
                        .isEqualTo(new PendingForeignLaunch.None());

                CampaignPlaythroughStages.acknowledgeNotice(
                        session, atLine38.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                commands++;
                RunResult earthContacted = policy.advanceTo(session, RigelToEarthLandmark.EARTH_CONTACTED, 64);
                assertThat(earthContacted.stopped()).as(earthContacted.detail()).isTrue();
                commands += earthContacted.commands().size();

                // 9. SaveCheckpoint at EARTH_CONTACTED -> EARTH_ASSAULT_READY -> CLEAN_EXIT.
                int[] postContactCommands = new int[1];
                RigelToEarthPolicy preContactPolicy = policy.copy();
                SaveCheckpoint.on(session, saveStorage, context, "earth-contacted")
                        .slot(3)
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(findContact(active, "earthling").relation())
                                    .isEqualTo(FactionRelation.HOSTILE);
                            assertThat(active.economy()
                                            .spaceLocal()
                                            .availability()
                                            .get(LocalActor.MKA_CONTACT))
                                    .isEqualTo(2);
                            assertThat(knownBodyInfo(active, "sun.p3")).isBetween(31, 39);
                            assertLateKitReadyOnStrike(active);
                            assertThat(active.economy().facilities())
                                    .noneMatch(f -> "energy-shield".equals(f.typeId()));
                        })
                        .matchedContinuation((live, matched) -> {
                            long liveDrawsStart =
                                    live.campaignDiagnostics().orElseThrow().gameplayDraws();
                            long matchedDrawsStart =
                                    matched.campaignDiagnostics().orElseThrow().gameplayDraws();
                            RigelToEarthPolicy matchedPolicy = preContactPolicy.copy();
                            RunResult liveReady =
                                    policy.advanceTo(live, RigelToEarthLandmark.EARTH_ASSAULT_READY, 200_000);
                            RunResult matchedReady =
                                    matchedPolicy.advanceTo(matched, RigelToEarthLandmark.EARTH_ASSAULT_READY, 200_000);
                            assertThat(liveReady.stopped())
                                    .as(liveReady.detail())
                                    .isTrue();
                            assertThat(matchedReady.stopped())
                                    .as(matchedReady.detail())
                                    .isTrue();
                            assertEarthAssaultReady(live);
                            assertEarthAssaultReady(matched);
                            assertMatchedStateParity(live, matched, liveDrawsStart, matchedDrawsStart);
                            postContactCommands[0] += liveReady.commands().size();
                        })
                        .freshEntropy(divergent -> {
                            RunResult freshReady = preContactPolicy
                                    .copy()
                                    .advanceTo(divergent, RigelToEarthLandmark.EARTH_ASSAULT_READY, 200_000);
                            assertThat(freshReady.stopped())
                                    .as(freshReady.detail())
                                    .isTrue();
                            assertEarthAssaultReady(divergent);
                        })
                        .verify();
                commands += postContactCommands[0];
                assertEarthAssaultReady(session);

                RunResult exited = policy.advanceTo(session, RigelToEarthLandmark.CLEAN_EXIT, 32);
                commands += exited.commands().size();
                assertThat(exited.stopped()).as(exited.detail()).isTrue();
                assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
                return commands;
            }
        };
    }

    private static void assertTalk10Q6LockedEffects(PlaySession session) {
        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.economy().diplomacy().interaction()).isEqualTo(new AlienTalk(10, 6, List.of(6), true, 7, 0));
        assertThat(active.economy().starMap().systemKnowledge()).containsEntry("sun", SystemKnowledge.DISCOVERED);
        assertThat(active.knownBodies()).noneMatch(b -> b.bodyId().startsWith("sun."));
        assertThat(researchProject(active, "energy-shield").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active.economy().manufacturing().entries()).noneMatch(e -> "energy-shield".equals(e.recipeId()));
        assertThat(active.economy().facilities()).noneMatch(f -> "energy-shield".equals(f.typeId()));
        assertThat(active.economy().spaceLocal().availability().get(LocalActor.BOUNTY_HUNTER))
                .isEqualTo(2);
        assertThat(active.storyGrade()).isEqualTo(6);
        assertThat(active.economy().diplomacy().contactedFactions()).noneMatch(f -> "earthling".equals(f.factionId()));
    }

    private static void assertSolRevealed(PlaySession session) {
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active.economy().starMap().systemKnowledge()).containsEntry("sun", SystemKnowledge.DISCOVERED);
        assertThat(active.knownBodies()).noneMatch(b -> b.bodyId().startsWith("sun."));
        assertThat(researchProject(active, "energy-shield").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active.economy().facilities()).noneMatch(f -> "energy-shield".equals(f.typeId()));
        assertThat(active.economy().spaceLocal().availability().get(LocalActor.BOUNTY_HUNTER))
                .isEqualTo(2);
        assertThat(active.storyGrade()).isEqualTo(6);
    }

    static void assertLateKitReadyOnStrike(CampaignView.Active active) {
        assertThat(researchProject(active, "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(researchProject(active, "missile-launcher").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(researchProject(active, "cruiser").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        PlayerFleetView strike = findFleetByName(active, "Strike");
        assertThat(fleetUnitCount(strike, 0, 3)).isGreaterThanOrEqualTo(1);
        assertThat(fleetAttachmentCount(strike, 0, 3, 3)).isGreaterThanOrEqualTo(3);
        assertThat(fleetAttachmentCount(strike, 0, 3, 2)).isGreaterThanOrEqualTo(6);
        assertThat(fleetUnitCount(strike, 1, 3)).isGreaterThanOrEqualTo(1);
        assertThat(fleetAttachmentCount(strike, 1, 3, 2)).isGreaterThanOrEqualTo(5);
    }

    private static void assertEarthAssaultReady(PlaySession session) {
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(knownBodyInfo(active, "sun.p3")).isGreaterThanOrEqualTo(40);
        ContactedFactionView earthling = findContact(active, "earthling");
        assertThat(earthling.alive()).isTrue();
        assertThat(earthling.relation()).isEqualTo(FactionRelation.HOSTILE);
        assertThat(bodyView(active, "sun.p3").ownedByPlayer()).isFalse();
        assertLateKitReadyOnStrike(active);
        PlayerFleetView strike = findFleetByName(active, "Strike");
        assertThat(strike.status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(strike.targetBodyId()).isEqualTo("sun.p3");
    }

    static void assertMatchedStateParity(
            PlaySession live, PlaySession matched, long liveDrawsStart, long matchedDrawsStart) {
        CampaignView.Active liveActive = CampaignPlaythroughStages.activeCampaign(live);
        CampaignView.Active matchedActive = CampaignPlaythroughStages.activeCampaign(matched);
        assertThat(matched.gateway().readProjection().activeScreen())
                .isEqualTo(live.gateway().readProjection().activeScreen());
        assertThat(matchedActive.elapsedHours()).isEqualTo(liveActive.elapsedHours());
        assertThat(matchedActive.date()).isEqualTo(liveActive.date());
        assertThat(matchedActive.storyGrade()).isEqualTo(liveActive.storyGrade());
        assertThat(matchedActive.resources()).isEqualTo(liveActive.resources());
        assertThat(matchedActive.economy().homeItemStock())
                .isEqualTo(liveActive.economy().homeItemStock());
        assertThat(matchedActive.economy().bodies())
                .isEqualTo(liveActive.economy().bodies());
        assertThat(matchedActive.economy().facilities())
                .isEqualTo(liveActive.economy().facilities());
        assertThat(matchedActive.economy().research().projects())
                .isEqualTo(liveActive.economy().research().projects());
        assertThat(matchedActive.economy().manufacturing().entries())
                .isEqualTo(liveActive.economy().manufacturing().entries());
        assertThat(matchedActive.economy().fleets().playerFleets())
                .isEqualTo(liveActive.economy().fleets().playerFleets());
        assertThat(matchedActive.economy().diplomacy().contactedFactions())
                .isEqualTo(liveActive.economy().diplomacy().contactedFactions());
        assertThat(matchedActive.economy().starMap().systemKnowledge())
                .isEqualTo(liveActive.economy().starMap().systemKnowledge());
        assertThat(matchedActive.knownBodies()).isEqualTo(liveActive.knownBodies());
        assertThat(matchedActive.economy().spaceLocal())
                .isEqualTo(liveActive.economy().spaceLocal());

        CampaignDiagnostics liveDiag = live.campaignDiagnostics().orElseThrow();
        CampaignDiagnostics matchedDiag = matched.campaignDiagnostics().orElseThrow();
        assertThat(matchedDiag.randomState()).isEqualTo(liveDiag.randomState());
        assertThat(matchedDiag.gameplayDraws() - matchedDrawsStart)
                .isEqualTo(liveDiag.gameplayDraws() - liveDrawsStart);
        assertThat(matchedDiag.universe()).isEqualTo(liveDiag.universe());
        assertThat(matchedDiag.strategic().politics())
                .isEqualTo(liveDiag.strategic().politics());
        assertThat(matchedDiag.strategic().forces().garrisons())
                .isEqualTo(liveDiag.strategic().forces().garrisons());
        assertThat(matchedDiag.strategic().forces().foreignForces())
                .isEqualTo(liveDiag.strategic().forces().foreignForces());
        assertThat(matchedDiag.strategic().forces().pendingLaunch())
                .isEqualTo(liveDiag.strategic().forces().pendingLaunch());
    }

    static PlanetKnowledge universePlanetKnowledge(PlaySession session, String planetTaggedKey) {
        return session.campaignDiagnostics().orElseThrow().universe().planets().entrySet().stream()
                .filter(e -> planetTaggedKey.equals(e.getKey().taggedKey()))
                .findFirst()
                .map(Map.Entry::getValue)
                .orElseThrow(() -> new AssertionError("Missing planet knowledge for " + planetTaggedKey));
    }

    static PlayerFleetView findFleetByName(CampaignView.Active active, String name) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> name.equals(f.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing fleet: " + name));
    }

    private static int fleetUnitCount(PlayerFleetView fleet, int row, int slotIndex) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .mapToInt(s -> s.count())
                .findFirst()
                .orElse(0);
    }

    private static int fleetAttachmentCount(PlayerFleetView fleet, int row, int slotIndex, int weaponSlot) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .mapToInt(s ->
                        weaponSlot < s.attachments().size() ? s.attachments().get(weaponSlot) : 0)
                .findFirst()
                .orElse(0);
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

    private static int itemStock(CampaignView.Active active, String recipeId) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> recipeId.equals(e.recipeId()))
                .findFirst()
                .map(e -> e.stock())
                .orElse(0);
    }

    private static KnownBodyView findKnownBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing known body: " + bodyId));
    }

    static int knownBodyInfo(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .mapToInt(KnownBodyView::infoLevel)
                .findFirst()
                .orElse(0);
    }

    static BodyEconomyView bodyView(CampaignView.Active active, String bodyId) {
        return active.economy().bodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing body: " + bodyId));
    }

    private static String noticeIdOf(PendingNoticeView pn) {
        return switch (pn) {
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
