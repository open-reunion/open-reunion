package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.graphics.GL20;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Tier 1 desktop UI verification for offensive Mirach 3 assault gating on zoomed Star Map, release-before-press safety,
 * Descriptor 29 -> 30 SPLOST rendering, render-cadence invariance, [65] STAR_MAP return with idle frame reuse, paid
 * replacement refit across Info-Buy/Group Composition/Destination Picker, and retry victory SPVICT -> [65] into
 * offensive GROUND_ASSIGNMENT across Floppy and Official English CD.
 */
class OffensiveSpaceRetryDesktopUiTest {
    private static final String HOME = "amnesty.p5";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String MIRACH_3_M1 = "mirach.p3.m1";
    private static final String MIRACH_3_M2 = "mirach.p3.m2";
    private static final String PHOENIX_3 = "phoenix.p3";
    private static final long TEST_SEED = 9_411L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Zoomed Star Map [71] gates offensive assault, enforces release-before-press, renders SPLOST with 60 Hz idle reuse, preserves Mirach 3 zoom on [65], supports tactical [62] retreat, and reloads STAR_MAP via Disk across Floppy and CD")
    void zoomedStarMapAssaultGatesReleaseGatingOffensiveLossAndPostEndIdleReuse(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);

        var uiPrefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-config/preferences.json"));
        uiPrefStore.save(prefs);
        var uiStorage = new FileSaveStorage(tempDir.resolve("ui-saves"));
        PlaySession uiSession = createSession(catalogue, prefs, uiStorage, TEST_SEED);
        var app = newEntryApp(uiSession, prefs, uiPrefStore);

        var refStorage = new FileSaveStorage(tempDir.resolve("ref-saves"));
        PlaySession refSession = createSession(catalogue, prefs, refStorage, TEST_SEED);
        try {
            enterCommandRoom(app, uiSession);
            enterCommandRoomDirect(refSession);
            AdmittedMediaSet admitted = uiSession.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // 1. Info 39 -> zoomed Star Map hides [71], raw InitiateGroundAssault rejects ASSAULT_NOT_AUTHORISED.
            armMirachOffensiveProbeSave(uiSession, uiStorage, catalogue, 39, 1, FactionRelation.HOSTILE, true);
            openZoomedMirach3AndSelectFleet(app, uiSession, "Strike");
            assertThat(toolbarContains(activeToolbar(app), ToolbarCommand.GROUND_WAR))
                    .isFalse();
            assertThat(dispatchRaw(uiSession, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                            .reason())
                    .isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

            // 2. Allied relation (6) -> hides [71], raw rejects ASSAULT_NOT_AUTHORISED.
            armMirachOffensiveProbeSave(uiSession, uiStorage, catalogue, 45, 2, FactionRelation.ALLIED, true);
            openZoomedMirach3AndSelectFleet(app, uiSession, "Strike");
            assertThat(toolbarContains(activeToolbar(app), ToolbarCommand.GROUND_WAR))
                    .isFalse();
            assertThat(dispatchRaw(uiSession, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                            .reason())
                    .isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

            // 3. Trade fleet selected -> hides [71], raw rejects ASSAULT_NOT_AUTHORISED.
            armMirachOffensiveProbeSave(uiSession, uiStorage, catalogue, 45, 2, FactionRelation.HOSTILE, true);
            openZoomedMirach3AndSelectFleet(app, uiSession, "Hauler");
            assertThat(toolbarContains(activeToolbar(app), ToolbarCommand.GROUND_WAR))
                    .isFalse();
            assertThat(dispatchRaw(uiSession, new GameCommand.InitiateGroundAssault("2", MIRACH_3))
                            .reason())
                    .isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

            // 4. Fighter grade 1 with Army Strike selected -> shows [71], click emits hiba + combat:ground modal.
            armMirachOffensiveProbeSave(uiSession, uiStorage, catalogue, 45, 1, FactionRelation.HOSTILE, true);
            openZoomedMirach3AndSelectFleet(app, uiSession, "Strike");
            assertThat(toolbarContains(activeToolbar(app), ToolbarCommand.GROUND_WAR))
                    .isTrue();
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.GROUND_WAR);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().key()).isEqualTo("combat:ground");
            assertThat(String.join(" ", app.uiState().localModal().lines()))
                    .contains("Ground assault is unavailable at this location.");
            clickScene(app, 160, 120);
            assertThat(app.uiState().localModal()).isNull();

            // 5. Qualified assault (Info 45, hostile Morgrul, grade 2, Strike) in UI vs headless reference.
            armMirachOffensiveProbeSave(uiSession, uiStorage, catalogue, 45, 2, FactionRelation.HOSTILE, true);
            copySlot1AndLoadReference(uiStorage, refStorage, refSession, catalogue);
            dispatchApplied(refSession, new GameCommand.OpenStarMap());
            dispatchApplied(refSession, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
            for (int step = 0;
                    step < 2_500 && refSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    step++) {
                dispatchApplied(refSession, new GameCommand.StepSpaceCombat(1));
            }
            assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            SpaceCombatResultView refResult =
                    active(refSession).economy().spaceCombat().result();

            openZoomedMirach3AndSelectFleet(app, uiSession, "Strike");
            int groundSlot = toolbarSlotForCommand(app, ToolbarCommand.GROUND_WAR);
            assertThat(groundSlot).isPositive();
            int groundBtnX = ((groundSlot - 1) * 48) + 20;

            // Release-before-press gating: dragging LEFT_BUTTON_BIT from background onto [71] without release must not
            // launch.
            hoverScene(app, 0, 199);
            var bgVp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(0.5, 199.5);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, bgVp.x(), bgVp.y(), 1280, 800);
            var vpGround = new SceneViewport(320, 200, 1280, 800).sceneToViewport(groundBtnX + 0.5, 16.5);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vpGround.x(), vpGround.y(), 1280, 800);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            app.processPointerObservation(0, vpGround.x(), vpGround.y(), 1280, 800);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, groundBtnX, 16);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attack");
            assertThat(DesktopInputRouter.isClockLiveScreen(uiSession.projection(), app.uiState()))
                    .isFalse();

            // Render cadence invariance: interleave extra CPU frame renders during space combat ticks.
            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
                if ((tick % 5) == 0 && uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
                    app.renderCpuFrameForTesting();
                }
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            assertThat(DesktopInputRouter.isClockLiveScreen(uiSession.projection(), app.uiState()))
                    .isFalse();

            SpaceCombatResultView uiResult =
                    active(uiSession).economy().spaceCombat().result();
            assertThat(uiResult.active()).isTrue();
            assertThat(uiResult.playerWon()).isFalse();
            assertThat(uiResult.retreated()).isFalse();
            assertThat(uiResult.groundHandoff()).isFalse();
            assertThat(uiResult).isEqualTo(refResult);

            // Verify Descriptor 30 WAR/SPLOST.PIC composition & exact casualty rows at x = 0x57.
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture splost = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.SPLOST);
            assertPictureRegionMatches(canvas, splost, 0, 0, 60, 35, 0, 49, 0x40);
            for (int c = 1; c <= 4; c++) {
                String pText = String.format(
                        Locale.ROOT, "%4d", uiResult.playerLosses().get(c - 1));
                String hText = String.format(
                        Locale.ROOT, "%4d", uiResult.hostileLosses().get(c - 1));
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x4F, 4, pText, 0xF9);
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x86, 4, hText, 0xF9);
            }
            assertThat(app.presenter().postBlitBatchCalls()).isZero();

            // 6. Verify real 60 Hz (FIXED_STEP_SECONDS >= 1 tick) idle frame reuse on static SPACE_COMBAT_RESULT.
            hoverScene(app, 0, 199);
            verifyIdleFrameReuseOnDraw(app);

            // 7. Click END BATTLE [65] -> plays endbattl, routes to STAR_MAP focused & zoomed on mirach.p3 with
            // fleet selection reset to 0, orbital tabs retaining Morgrul Force 1 without recalled Strike/Kall,
            // and combat buttons hidden.
            app.uiState().survey().setStarMapSelectedFleetIdx(1);
            dispatchApplied(refSession, new GameCommand.EndSpaceBattle(refResult.battleId(), refResult.resultId()));
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.END_BATTLE);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(active(uiSession).economy().starMap().selectedSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(MIRACH_3);
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isZero();
            assertThat(DesktopInputRouter.isClockLiveScreen(uiSession.projection(), app.uiState()))
                    .isTrue();
            List<StarMapOrbitalTabs.ZoomedFleetTab> postLossTabs =
                    StarMapOrbitalTabs.zoomedOrbitalTabs(catalogue, active(uiSession), MIRACH_3);
            assertThat(postLossTabs)
                    .anyMatch(t -> t.foreignFleet() != null
                            && "morgrul".equals(t.foreignFleet().factionId())
                            && t.foreignFleet().forceNumber() == 1)
                    .noneMatch(t -> t.playerFleet() != null
                            && "Strike".equals(t.playerFleet().name()))
                    .noneMatch(t -> t.foreignFleet() != null
                            && "kall".equals(t.foreignFleet().factionId()));
            assertThat(toolbarContains(activeToolbar(app), ToolbarCommand.GROUND_WAR))
                    .isFalse();
            assertThat(toolbarContains(activeToolbar(app), ToolbarCommand.ATTACK))
                    .isFalse();
            assertThat(active(uiSession).economy().diplomacy().visibleForeignFleets())
                    .noneMatch(f -> "kall".equals(f.factionId()) && MIRACH_3.equals(f.bodyId()))
                    .anyMatch(
                            f -> "kall".equals(f.factionId()) && f.forceNumber() == 1 && PHOENIX_3.equals(f.bodyId()));
            assertThat(uiSession
                            .campaignDiagnostics()
                            .orElseThrow()
                            .strategic()
                            .forces()
                            .foreignForces())
                    .anySatisfy(e -> {
                        assertThat(e.id().ownerScope()).isEqualTo("kall");
                        assertThat(e.id().sequence()).isEqualTo(2L);
                        assertThat(e.value().activity()).isEqualTo(ForeignForceActivity.IN_TRANSIT);
                        assertThat(e.value().location().map(loc -> loc.taggedKey()))
                                .contains(PHOENIX_3);
                    });
            assertThat(active(uiSession).economy().fleets().playerFleets())
                    .isEqualTo(active(refSession).economy().fleets().playerFleets());

            // 8. Zoom out via [33], quick-save STAR_MAP via F11, verify Escape <-> F3 round-trip, and reload STAR_MAP
            // save via Campaign Disk UI.
            clickToolbarCommand(app, ToolbarCommand.ZOOM_OUT);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEmpty();
            Path autosavePath = tempDir.resolve("ui-saves/autosave.json");
            Files.deleteIfExists(autosavePath);
            app.processKeyDown(Input.Keys.F11, false);
            assertThat(Files.exists(autosavePath)).isTrue();

            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            app.processKeyDown(Input.Keys.F3, false);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEmpty();

            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            clickToolbarCommandAnyPage(app, ToolbarCommand.DISK_OPERATIONS);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 60, 170); // Row 13 (autosave.json)
            assertThat(app.uiState().diskSelectedSlot()).isEqualTo(13);
            clickToolbarCommand(app, ToolbarCommand.LOAD);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(active(uiSession).economy().starMap().selectedSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEmpty();

            // 9. Offensive [71] tactical RETREAT [62] -> retreat SFX, SPLOST, [65] -> zoomed mirach.p3 + recall.
            armMirachOffensiveProbeSave(uiSession, uiStorage, catalogue, 45, 2, FactionRelation.HOSTILE, true);
            openZoomedMirach3AndSelectFleet(app, uiSession, "Strike");
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.GROUND_WAR);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attack");
            for (int tick = 0; tick < 5; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);

            hoverScene(app, 0, 199);
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.RETREAT);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("retreat");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            SpaceCombatResultView retreatResult =
                    active(uiSession).economy().spaceCombat().result();
            assertThat(retreatResult.retreated()).isTrue();
            assertThat(retreatResult.playerWon()).isFalse();
            assertThat(retreatResult.groundHandoff()).isFalse();
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, splost, 0, 0, 60, 35, 0, 49, 0x40);

            app.uiState().survey().setStarMapSelectedFleetIdx(1);
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.END_BATTLE);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(MIRACH_3);
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isZero();
            assertThat(findFleet(active(uiSession), "1").status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
            assertThat(findFleet(active(uiSession), "1").targetBodyId()).isEqualTo(HOME);
            assertThat(app.presenter().postBlitBatchCalls()).isZero();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Paid replacement refit via Info-Buy, Group Composition, and Destination Picker retries Mirach 3, renders SPVICT, and [65] hands off into GROUND_ASSIGNMENT across Floppy and CD")
    void paidReplacementRefitRetrySpaceVictoryAndGroundAssignmentHandoffAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);

        var uiPrefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-config/preferences.json"));
        uiPrefStore.save(prefs);
        var uiStorage = new FileSaveStorage(tempDir.resolve("ui-saves"));
        PlaySession uiSession = createSession(catalogue, prefs, uiStorage, TEST_SEED + 17L);
        var app = newEntryApp(uiSession, prefs, uiPrefStore);

        var refStorage = new FileSaveStorage(tempDir.resolve("ref-saves"));
        PlaySession refSession = createSession(catalogue, prefs, refStorage, TEST_SEED + 17L);
        try {
            enterCommandRoom(app, uiSession);
            enterCommandRoomDirect(refSession);
            AdmittedMediaSet admitted = uiSession.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // Compute exact Energon limit for 1-short clamping test (2 Starfighters allowed, 3rd blocked by Energon).
            RecipeCost sfRecipe = recipeCost(catalogue, "starfighter");
            RecipeCost destRecipe = recipeCost(catalogue, "destroyer");
            int starfighterShortTestEnergon = (sfRecipe.ores()[1] * 2) + 100;

            // 1. Standalone 1-short Energon Buy-Item clamp control (2 Starfighters allowed, 3rd blocked by Energon).
            armPostLossHomeRefitSave(uiSession, uiStorage, catalogue, starfighterShortTestEnergon);
            dispatchApplied(uiSession, new GameCommand.OpenInfoBuy());
            selectInfoBuyRecipe(app, uiSession, "starfighter");
            hoverScene(app, 0, 199);
            clickScene(app, 100, 16); // Slot 3: BUY ITEM
            clickScene(app, 55, 16); // +1 -> 1
            clickScene(app, 55, 16); // +1 -> 2
            clickScene(app, 55, 16); // +1 -> clamped to 2 with short Energon only
            var shortOpen = (ActiveManufacturingEditorView.Open)
                    active(uiSession).economy().manufacturing().editor();
            assertThat(shortOpen.stagedQuantity()).isEqualTo(2);
            assertThat(shortOpen.shortOresOnLastAdjust()).isEqualTo(Set.of(OreKind.ENERGON));

            long creditsBeforeBuy = active(uiSession).resources().credits();
            CampaignResources resBeforeSfBuy = active(uiSession).resources();
            clickScene(app, 200, 16); // Slot 5: OK,BUY (buys 2 Starfighters)
            assertThat(active(uiSession).resources().credits()).isEqualTo(creditsBeforeBuy - (2L * sfRecipe.price()));
            assertSixOreDebit(resBeforeSfBuy, active(uiSession).resources(), sfRecipe.ores(), 2);

            // 2. Continuous post-loss paid replacement refit with ample home ores (no mid-sequence patch reloads).
            armPostLossHomeRefitSave(uiSession, uiStorage, catalogue, 150_000);
            dispatchApplied(uiSession, new GameCommand.OpenInfoBuy());
            selectInfoBuyRecipe(app, uiSession, "destroyer");
            hoverScene(app, 0, 199);
            clickScene(app, 100, 16); // BUY ITEM
            clickScene(app, 55, 16); // +1 -> 1
            clickScene(app, 55, 16); // +1 -> clamped at 1 (single space station)
            var destOpen = (ActiveManufacturingEditorView.Open)
                    active(uiSession).economy().manufacturing().editor();
            assertThat(destOpen.stagedQuantity()).isOne();

            long creditsBeforeDest = active(uiSession).resources().credits();
            CampaignResources resBeforeDest = active(uiSession).resources();
            clickScene(app, 200, 16); // OK,BUY
            assertThat(active(uiSession).resources().credits()).isEqualTo(creditsBeforeDest - destRecipe.price());
            assertSixOreDebit(resBeforeDest, active(uiSession).resources(), destRecipe.ores(), 1);

            selectInfoBuyRecipe(app, uiSession, "starfighter");
            clickScene(app, 100, 16); // BUY ITEM
            for (int k = 0; k < 8; k++) {
                clickScene(app, 55, 16); // +1 -> 8
            }
            clickScene(app, 200, 16); // OK,BUY

            // Advance hours until both manufacturing queues complete into home item stock.
            int destStockBefore = active(uiSession).economy().homeItemStock().getOrDefault("destroyer", 0);
            int sfStockBefore = active(uiSession).economy().homeItemStock().getOrDefault("starfighter", 0);
            advanceHoursUntil(
                    uiSession,
                    30,
                    () -> active(uiSession).economy().homeItemStock().getOrDefault("destroyer", 0)
                                    >= destStockBefore + 1
                            && active(uiSession).economy().homeItemStock().getOrDefault("starfighter", 0)
                                    >= sfStockBefore + 8);
            assertThat(active(uiSession).economy().homeItemStock().getOrDefault("destroyer", 0))
                    .isEqualTo(destStockBefore + 1);
            assertThat(active(uiSession).economy().homeItemStock().getOrDefault("starfighter", 0))
                    .isEqualTo(sfStockBefore + 8);

            // 2. Fit paid replacements & weapons into docked Strike via GROUP_COMPOSITION UI clicks.
            dispatchApplied(uiSession, new GameCommand.OpenShipInfo());
            dispatchApplied(uiSession, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            dispatchApplied(uiSession, new GameCommand.SelectFleetGroup("1"));
            dispatchApplied(uiSession, new GameCommand.OpenGroupComposition(false));
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);

            int strikeDestBefore =
                    findSlot(findFleet(active(uiSession), "1"), 0, 2).count();
            int strikeSfBefore =
                    findSlot(findFleet(active(uiSession), "1"), 0, 1).count();
            // Ship slot id 10 = s=2 (Destroyer), id 9 = s=1 (Starfighter).
            clickHotspotById(app, uiSession, NavigationScreen.GROUP_COMPOSITION, 10, false);
            for (int k = 0; k < 8; k++) {
                clickHotspotById(app, uiSession, NavigationScreen.GROUP_COMPOSITION, 9, false);
            }
            PlayerFleetView fittedStrike = findFleet(active(uiSession), "1");
            assertThat(findSlot(fittedStrike, 0, 2).count()).isEqualTo(strikeDestBefore + 1);
            assertThat(findSlot(fittedStrike, 0, 1).count()).isEqualTo(strikeSfBefore + 8);

            // Fit weapons onto Destroyer (s=2: id = 13 + 2*5 + w -> 24 Twin, 25 Miss, 26 Plasm) and Starfighter (s=1).
            clickHotspotById(app, uiSession, NavigationScreen.GROUP_COMPOSITION, 24, false);
            clickHotspotById(app, uiSession, NavigationScreen.GROUP_COMPOSITION, 25, false);
            clickHotspotById(app, uiSession, NavigationScreen.GROUP_COMPOSITION, 26, false);
            clickHotspotById(app, uiSession, NavigationScreen.GROUP_COMPOSITION, 19, false); // s=1, w=1 Twin
            clickHotspotById(app, uiSession, NavigationScreen.GROUP_COMPOSITION, 20, false); // s=1, w=2 Miss

            // 3. Open FLEET_CONTROL -> Launch -> Move -> DESTINATION_PICKER -> MIRACH -> Mirach 3 -> dispatch.
            dispatchApplied(uiSession, new GameCommand.OpenFleetControl());
            clickScene(app, 35, 175); // Launch
            assertThat(findFleet(active(uiSession), "1").status()).isEqualTo(FleetStatus.ORBITING);
            for (int f = 0; f < 130 && app.uiState().fleet().isLaunchDockAnimating(); f++) {
                app.stepAnimationFrameForTesting();
            }

            clickScene(app, 160, 168); // Move -> DESTINATION_PICKER
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            if (!app.uiState().survey().starMapZoomedBodyId().isEmpty()) {
                clickToolbarCommand(app, ToolbarCommand.ZOOM_OUT);
            }
            app.audioController().clearSfxHistoryForTesting();
            clickHotspotByCaption(app, uiSession, NavigationScreen.DESTINATION_PICKER, "MIRACH");
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
            clickHotspotByCaption(app, uiSession, NavigationScreen.DESTINATION_PICKER, "Mirach 3");
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(MIRACH_3);
            clickScene(app, 160, 120); // Confirm centred target Mirach 3
            assertThat(app.audioController().sfxHistoryForTesting()).contains("moveship");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            advanceHoursUntil(
                    uiSession,
                    120,
                    () -> findFleet(active(uiSession), "1").status() == FleetStatus.ORBITING
                            && MIRACH_3.equals(findFleet(active(uiSession), "1").targetBodyId()));

            // 4. Snapshot pre-retry state into parallel headless reference session for exact Battle 2 + END parity.
            dispatchApplied(uiSession, new GameCommand.OpenCampaignDisk());
            dispatchApplied(uiSession, new GameCommand.RequestSave(1, "pre-retry-ref"));
            dispatchApplied(uiSession, new GameCommand.OpenCampaignDisk());
            dispatchApplied(uiSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
            copySlot1AndLoadReference(uiStorage, refStorage, refSession, catalogue);
            dispatchApplied(refSession, new GameCommand.OpenStarMap());
            dispatchApplied(refSession, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
            for (int step = 0;
                    step < 2_500 && refSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    step++) {
                dispatchApplied(refSession, new GameCommand.StepSpaceCombat(1));
            }
            assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            SpaceCombatResultView refRetryResult =
                    active(refSession).economy().spaceCombat().result();
            assertThat(refRetryResult.playerWon()).isTrue();
            assertThat(refRetryResult.groundHandoff()).isTrue();
            dispatchApplied(
                    refSession, new GameCommand.EndSpaceBattle(refRetryResult.battleId(), refRetryResult.resultId()));
            assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

            // Launch retry Space Combat on desktop via zoomed Star Map [71].
            openZoomedMirach3AndSelectFleet(app, uiSession, "Strike");
            assertThat(active(uiSession).economy().diplomacy().visibleForeignFleets())
                    .noneMatch(
                            f -> "kall".equals(f.factionId()) && f.forceNumber() == 2 && MIRACH_3.equals(f.bodyId()));
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.GROUND_WAR);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attack");

            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            SpaceCombatResultView retryResult =
                    active(uiSession).economy().spaceCombat().result();
            assertThat(retryResult.playerWon()).isTrue();
            assertThat(retryResult.groundHandoff()).isTrue();
            assertThat(retryResult).isEqualTo(refRetryResult);

            // Verify Descriptor 30 WAR/SPVICT.PIC and casualty table.
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture spvict = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.SPVICT);
            assertPictureRegionMatches(canvas, spvict, 0, 0, 60, 35, 0, 49, 0x40);
            for (int c = 1; c <= 4; c++) {
                String pText = String.format(
                        Locale.ROOT, "%4d", retryResult.playerLosses().get(c - 1));
                String hText = String.format(
                        Locale.ROOT, "%4d", retryResult.hostileLosses().get(c - 1));
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x4F, 4, pText, 0xF9);
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x86, 4, hText, 0xF9);
            }
            assertThat(app.presenter().postBlitBatchCalls()).isZero();

            // 5. Click END BATTLE [65] -> endbattl SFX -> GROUND_ASSIGNMENT (Morgrul F1 landed onto Moon 1, CANCEL
            // ATTACK
            // [42] available, clock paused, parity with headless).
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.END_BATTLE);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(DesktopInputRouter.isClockLiveScreen(uiSession.projection(), app.uiState()))
                    .isFalse();

            PendingGroundAssignmentView assign =
                    active(uiSession).economy().groundCombat().pendingAssignment();
            assertThat(assign.active()).isTrue();
            assertThat(assign.playerAttack()).isTrue();
            assertThat(assign.battleBodyId()).isEqualTo(MIRACH_3);
            assertThat(assign)
                    .isEqualTo(active(refSession).economy().groundCombat().pendingAssignment());
            assertThat(active(uiSession).economy().diplomacy().visibleForeignFleets())
                    .noneMatch(f -> "morgrul".equals(f.factionId()) && f.forceNumber() == 1);
            assertThat(active(uiSession).economy().body(MIRACH_3).orElseThrow().ownedByPlayer())
                    .isFalse();
            assertThat(toolbarContains(activeToolbar(app), ToolbarCommand.OK_ATTACK))
                    .isTrue();
            assertThat(toolbarContains(activeToolbar(app), ToolbarCommand.CANCEL_ATTACK))
                    .isTrue();
            assertThat(app.presenter().postBlitBatchCalls()).isZero();

            // Verify real 60 Hz idle frame reuse on static GROUND_ASSIGNMENT screen.
            hoverScene(app, 0, 199);
            verifyIdleFrameReuseOnDraw(app);
        } finally {
            app.dispose();
        }
    }

    private static void verifyIdleFrameReuseOnDraw(DesktopApplication app) {
        var state = new StubGdxState();
        Graphics prevGraphics = com.badlogic.gdx.Gdx.graphics;
        Input prevInput = com.badlogic.gdx.Gdx.input;
        Application prevApp = com.badlogic.gdx.Gdx.app;
        GL20 prevGl = com.badlogic.gdx.Gdx.gl;
        try {
            com.badlogic.gdx.Gdx.graphics = createGraphicsStub(state);
            com.badlogic.gdx.Gdx.input = createInputStub(state);
            com.badlogic.gdx.Gdx.app = createAppStub();
            com.badlogic.gdx.Gdx.gl = null;
            app.resize(1280, 800);

            var parked = new SceneViewport(320, 200, 1280, 800).sceneToViewport(0.5, 199.5);
            state.cursorX = parked.x();
            state.cursorY = parked.y();
            state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
            app.draw();
            long presentsAfterFirstDraw = app.presenter().fullPresents();
            long cachedAfterFirstDraw = app.presenter().cachedPresents();

            app.draw();
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAfterFirstDraw);
            assertThat(app.presenter().cachedPresents()).isEqualTo(cachedAfterFirstDraw + 2L);
        } finally {
            com.badlogic.gdx.Gdx.graphics = prevGraphics;
            com.badlogic.gdx.Gdx.input = prevInput;
            com.badlogic.gdx.Gdx.app = prevApp;
            com.badlogic.gdx.Gdx.gl = prevGl;
        }
    }

    private static void openZoomedMirach3AndSelectFleet(DesktopApplication app, PlaySession session, String fleetName) {
        dispatchApplied(session, new GameCommand.OpenStarMap());
        hoverScene(app, 0, 199);
        if (!app.uiState().survey().starMapZoomedBodyId().isEmpty()) {
            clickToolbarCommand(app, ToolbarCommand.ZOOM_OUT);
        }
        if (!"mirach".equals(app.uiState().survey().starMapSystemId())) {
            clickHotspotByCaption(app, session, NavigationScreen.STAR_MAP, "MIRACH");
        }
        assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
        clickHotspotByCaption(app, session, NavigationScreen.STAR_MAP, "Mirach 3");
        assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(MIRACH_3);
        clickHotspotByCaption(app, session, NavigationScreen.STAR_MAP, fleetName);
        app.renderCpuFrameForTesting();
    }

    private static void selectInfoBuyRecipe(DesktopApplication app, PlaySession session, String recipeId) {
        var unlocked = SurveyUiState.unlockedEntries(active(session).economy());
        int targetIdx = -1;
        for (int i = 0; i < unlocked.size(); i++) {
            if (recipeId.equals(unlocked.get(i).recipeId())) {
                targetIdx = i;
                break;
            }
        }
        assertThat(targetIdx)
                .as("Expected unlocked Info-Buy recipe: %s", recipeId)
                .isGreaterThanOrEqualTo(0);
        for (int step = 0; step < 30; step++) {
            int idx = app.uiState().survey().infoBuySelectedIndex();
            if (idx == targetIdx) {
                return;
            }
            clickToolbarCommand(app, targetIdx < idx ? ToolbarCommand.PROJECT_UP : ToolbarCommand.PROJECT_DOWN);
        }
        throw new AssertionError("Failed to select Info-Buy recipe: " + recipeId);
    }

    private static List<ScreenHotspot> resolveScreenHotspots(
            DesktopApplication app, PlaySession session, NavigationScreen screen) {
        if (screen == NavigationScreen.STAR_MAP) {
            return SurveyDesktopInput.resolveScreenHotspots(
                    session.catalogue(), active(session), screen, app.uiState());
        }
        return FleetDesktopInput.resolveScreenHotspots(session.catalogue(), active(session), screen, app.uiState());
    }

    private static void clickHotspotById(
            DesktopApplication app, PlaySession session, NavigationScreen screen, int logicalId, boolean rightClick) {
        List<ScreenHotspot> hotspots = resolveScreenHotspots(app, session, screen);
        for (ScreenHotspot hs : hotspots) {
            if (hs.logicalId() == logicalId) {
                int cx = hs.bounds().x() + (hs.bounds().width() / 2);
                int cy = hs.bounds().y() + (hs.bounds().height() / 2);
                if (rightClick) {
                    rightClickScene(app, cx, cy);
                } else {
                    clickScene(app, cx, cy);
                }
                return;
            }
        }
        throw new AssertionError("Missing hotspot id " + logicalId + " on " + screen);
    }

    private static void clickHotspotByCaption(
            DesktopApplication app, PlaySession session, NavigationScreen screen, String caption) {
        List<ScreenHotspot> hotspots = resolveScreenHotspots(app, session, screen);
        for (ScreenHotspot hs : hotspots) {
            if (caption.equals(hs.caption())) {
                int cx = hs.bounds().x() + (hs.bounds().width() / 2);
                int cy = hs.bounds().y() + (hs.bounds().height() / 2);
                clickScene(app, cx, cy);
                return;
            }
        }
        throw new AssertionError("Missing hotspot caption '" + caption + "' on " + screen);
    }

    private static void copySlot1AndLoadReference(
            SaveStorage srcStorage, SaveStorage dstStorage, PlaySession refSession, DefinitionCatalogue catalogue) {
        var loadSrc = srcStorage.read(new SaveSlot.ManualSlot(1), catalogue);
        assertThat(loadSrc).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        CampaignSnapshot snap = ((SaveStorage.LoadResult.Loaded) loadSrc).snapshot();
        dstStorage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, snap);
        if (refSession.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            dispatchApplied(refSession, new GameCommand.OpenCampaignDisk());
        }
        dispatchApplied(refSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
    }

    private static void armMirachOffensiveProbeSave(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            int mirach3InfoLevel,
            int fighterGrade,
            FactionRelation morgrulRelation,
            boolean kallAtMirach3) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "mirach-probe", fx -> {
            fx.credits(400_000L);
            patchStage4Story(fx);
            patchMirachUniverse(fx, mirach3InfoLevel);
            patchMirachDiplomacy(fx, morgrulRelation, FactionRelation.ALLIED, kallAtMirach3);

            patchMirachGarrisons(fx, 10, 10, 3, 61, 40, 10, 8, 0, 20, 5);

            fx.clearPlayerFleets();
            putCustomMilitaryFleet(
                    fx, "1", FleetKind.ARMY, "Strike", FleetStatus.ORBITING, MIRACH_3, 6, 8, 1, 20, 12, false);
            putCustomMilitaryFleet(
                    fx, "2", FleetKind.TRADE, "Hauler", FleetStatus.ORBITING, MIRACH_3, 0, 0, 0, 0, 0, true);
            fx.unlockAllFleetAccess(2L, "1")
                    .appointRole(
                            StaffRole.FIGHTER,
                            fighterGrade >= 2 ? "kyle-douglas" : "michael-james",
                            fighterGrade >= 2 ? 25 : 10)
                    .appointRole(StaffRole.PILOT, "julie-anne-roxford", 20);
        });
    }

    private static void armPostLossHomeRefitSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue, int exactEnergon) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "post-loss-refit", fx -> {
            fx.credits(900_000L);
            patchStage4Story(fx);
            patchMirachUniverse(fx, 45);
            patchMirachDiplomacy(fx, FactionRelation.HOSTILE, FactionRelation.ALLIED, false);

            fx.stockHomeItems(Map.of(
                            "space-station", 1,
                            "twin-laser-gun", 40,
                            "missile", 60,
                            "plasma-gun", 15))
                    .setManufacturingRate(100)
                    .clearManufacturingQueue()
                    .homeOres(new OreAmounts(150_000, exactEnergon, 150_000, 150_000, 150_000, 150_000))
                    .markInventionsDone(List.of(
                            "space-station",
                            "destroyer",
                            "starfighter",
                            "hunter",
                            "trooper",
                            "battle-tank",
                            "laser-cannon",
                            "twin-laser-gun",
                            "missile",
                            "plasma-gun",
                            "hyperspace-drive"));

            // Post-loss retained reduced opponents on Mirach 3, Moon 1, and Morgrul Force 1 at Moon 1.
            patchMirachGarrisons(fx, 3, 2, 1, 61, 40, 3, 2, 0, 20, 5);
            fx.upsertForeignForce(
                    "1",
                    "morgrul",
                    MIRACH_3_M1,
                    ForeignForceMission.ASSAULT,
                    ForeignForceActivity.STATIONED,
                    Map.of(
                            UnitClass.HUNTER, 2,
                            UnitClass.STARFIGHTER, 2,
                            UnitClass.DESTROYER, 0,
                            UnitClass.TROOPER, 10,
                            UnitClass.BATTLE_TANK, 2));

            fx.clearPlayerFleets();
            putCustomMilitaryFleet(
                    fx, "1", FleetKind.ARMY, "Strike", FleetStatus.DOCKED, HOME, 12, 12, 5, 20, 12, false);
            fx.unlockAllFleetAccess(1L, "1")
                    .appointRole(StaffRole.FIGHTER, "kyle-douglas", 25)
                    .appointRole(StaffRole.PILOT, "julie-anne-roxford", 25)
                    .appointRole(StaffRole.BUILDER, "elanor-brady", 20);
        });
    }

    private static void patchStage4Story(CampaignSnapshotFixture fx) {
        fx.storyGrade(4)
                .editStoryClocks(sc -> sc.toBuilder()
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack1Done(true)
                        .morgrulAttack2Done(true)
                        .morgrulAttack3Done(true)
                        .morgrulAttack3Won(true)
                        .firstJumpSeen(true)
                        .build());
    }

    private static void patchMirachUniverse(CampaignSnapshotFixture fx, int mirach3InfoLevel) {
        fx.markInventionsDone(List.of("hyperspace-drive"))
                .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                .setSystemKnowledge("phoenix", SystemKnowledge.EXPLORED)
                .setSystemKnowledge("mirach", SystemKnowledge.EXPLORED)
                .setPlanetKnowledge(MIRACH_3, PlanetKnowledge.EXPLORED)
                .setPlanetKnowledge(PHOENIX_3, PlanetKnowledge.EXPLORED)
                .markBodyKnown(MIRACH_3, mirach3InfoLevel)
                .markBodyKnown(MIRACH_3_M1, 45)
                .markBodyKnown(MIRACH_3_M2, 45)
                .markBodyKnown(PHOENIX_3, 45)
                .setBodyKnowledge(MIRACH_3, true, mirach3InfoLevel, false)
                .setBodyKnowledge(MIRACH_3_M1, true, 45, false)
                .setBodyKnowledge(MIRACH_3_M2, true, 45, false)
                .setBodyKnowledge(PHOENIX_3, true, 45, false);
        if (mirach3InfoLevel >= 40) {
            fx.setSpyShips(MIRACH_3, 1);
        }
    }

    private static void patchMirachDiplomacy(
            CampaignSnapshotFixture fx,
            FactionRelation morgrulRelation,
            FactionRelation kallRelation,
            boolean kallAtMirach3) {
        fx.setFactionRelation("morgrul", MIRACH_3_M1, true, morgrulRelation)
                .setFactionRelation("kall", PHOENIX_3, true, kallRelation)
                .upsertForeignForce(
                        "1",
                        "morgrul",
                        MIRACH_3_M1,
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        Map.of(
                                UnitClass.HUNTER, 14,
                                UnitClass.STARFIGHTER, 5,
                                UnitClass.DESTROYER, 2,
                                UnitClass.TROOPER, 10,
                                UnitClass.BATTLE_TANK, 2))
                .upsertForeignForce(
                        "2",
                        "kall",
                        kallAtMirach3 ? MIRACH_3 : PHOENIX_3,
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        Map.of(
                                UnitClass.HUNTER, 15,
                                UnitClass.STARFIGHTER, 10,
                                UnitClass.TROOPER, 10,
                                UnitClass.BATTLE_TANK, 35));
    }

    private static void patchMirachGarrisons(
            CampaignSnapshotFixture fx,
            int p3H,
            int p3Sf,
            int p3D,
            int p3Tr,
            int p3Tk,
            int m1H,
            int m1Sf,
            int m1D,
            int m1Tr,
            int m1Tk) {
        fx.upsertGarrison(
                        MIRACH_3,
                        Map.of(
                                UnitClass.HUNTER, p3H,
                                UnitClass.STARFIGHTER, p3Sf,
                                UnitClass.DESTROYER, p3D,
                                UnitClass.TROOPER, p3Tr,
                                UnitClass.BATTLE_TANK, p3Tk))
                .upsertGarrison(
                        MIRACH_3_M1,
                        Map.of(
                                UnitClass.HUNTER, m1H,
                                UnitClass.STARFIGHTER, m1Sf,
                                UnitClass.DESTROYER, m1D,
                                UnitClass.TROOPER, m1Tr,
                                UnitClass.BATTLE_TANK, m1Tk));
    }

    private static void putCustomMilitaryFleet(
            CampaignSnapshotFixture fx,
            String id,
            FleetKind kind,
            String name,
            FleetStatus status,
            String bodyId,
            int hunters,
            int starfighters,
            int destroyers,
            int troopers,
            int tanks,
            boolean tradeSloop) {
        if (tradeSloop) {
            fx.upsertFleet(id, name, kind, status, bodyId, 0, 0, 0, Map.of(UnitClass.HUNTER, 1));
            return;
        }
        fx.upsertFleet(
                        id,
                        name,
                        kind,
                        status,
                        bodyId,
                        0,
                        0,
                        0,
                        Map.of(
                                UnitClass.HUNTER, hunters,
                                UnitClass.STARFIGHTER, starfighters,
                                UnitClass.DESTROYER, destroyers,
                                UnitClass.TROOPER, troopers,
                                UnitClass.BATTLE_TANK, tanks))
                .upsertFleetSlotAttachments(id, UnitClass.HUNTER, hunters * 2, hunters, 0, 0)
                .upsertFleetSlotAttachments(id, UnitClass.STARFIGHTER, 0, starfighters * 2, starfighters, 0)
                .upsertFleetSlotAttachments(id, UnitClass.DESTROYER, 0, destroyers * 2, destroyers * 4, destroyers)
                .upsertFleetSlotAttachments(id, UnitClass.TROOPER, troopers, 0, 0, 0)
                .upsertFleetSlotAttachments(id, UnitClass.BATTLE_TANK, tanks * 3, 0, 0, 0);
    }

    private record RecipeCost(int price, int[] ores) {}

    private static RecipeCost recipeCost(DefinitionCatalogue catalogue, String recipeId) {
        for (var recipe : catalogue.recipes()) {
            if (recipeId.equals(recipe.id().value())) {
                var ores = recipe.ores();
                return new RecipeCost(recipe.price(), new int[] {
                    ores.detoxin(), ores.energon(), ores.kremir(), ores.lepitium(), ores.raenium(), ores.texon()
                });
            }
        }
        throw new AssertionError("Missing manufacturing recipe: " + recipeId);
    }

    private static void assertSixOreDebit(CampaignResources before, CampaignResources after, int[] unitOres, int qty) {
        assertThat(after.detoxin()).isEqualTo(before.detoxin() - (unitOres[0] * qty));
        assertThat(after.energon()).isEqualTo(before.energon() - (unitOres[1] * qty));
        assertThat(after.kremir()).isEqualTo(before.kremir() - (unitOres[2] * qty));
        assertThat(after.lepitium()).isEqualTo(before.lepitium() - (unitOres[3] * qty));
        assertThat(after.raenium()).isEqualTo(before.raenium() - (unitOres[4] * qty));
        assertThat(after.texon()).isEqualTo(before.texon() - (unitOres[5] * qty));
    }

    private static void advanceHoursUntil(
            PlaySession session, int maxHours, java.util.function.BooleanSupplier condition) {
        for (int h = 0; h < maxHours; h++) {
            if (condition.getAsBoolean()) {
                return;
            }
            dispatchApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
                CampaignView.Active cur = active(session);
                PendingNoticeView notice = cur.pendingNotice();
                if (!(notice instanceof PendingNoticeView.None)) {
                    dispatchApplied(session, new GameCommand.AcknowledgeNotice(noticeId(notice)));
                    continue;
                }
                if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    dispatchApplied(session, new GameCommand.DismissAlienScene());
                    continue;
                }
                if (cur.owedHourPending() || cur.opportunityCounter() >= 100) {
                    dispatchApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    continue;
                }
                dispatchApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                if (!active(session).owedHourPending() && active(session).opportunityCounter() == 0) {
                    break;
                }
            }
        }
        assertThat(condition.getAsBoolean())
                .as("Condition not satisfied within %d hours", maxHours)
                .isTrue();
    }

    private static ApplicationPreferences desktopPrefs(Path mediaDir) {
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        return ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
    }

    private static PlaySession createSession(
            DefinitionCatalogue catalogue, ApplicationPreferences prefs, SaveStorage storage, long seed)
            throws IOException {
        return PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                seed,
                storage,
                () -> seed);
    }

    private static DesktopApplication newEntryApp(
            PlaySession session, ApplicationPreferences prefs, PreferencesPersistence prefStore) {
        var fakeAudio = new FakeAudioDevice();
        return DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeAudio)
                .build();
    }

    private static void enterCommandRoom(DesktopApplication app, PlaySession session) {
        enterCommandRoomDirect(session);
        app.renderCpuFrameForTesting();
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static void enterCommandRoomDirect(PlaySession session) {
        dispatchApplied(session, new GameCommand.OpenNewGameSetup());
        dispatchApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatchApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
    }

    private static ToolbarSlots activeToolbar(DesktopApplication app) {
        return DesktopToolbarResolver.activeToolbar(
                app.session().catalogue(), app.session().gateway().readProjection(), app.uiState());
    }

    private static boolean toolbarContains(ToolbarSlots toolbar, ToolbarCommand command) {
        return toolbar.contains(command);
    }

    private static int toolbarSlotForCommand(DesktopApplication app, ToolbarCommand command) {
        ToolbarSlots tb = activeToolbar(app);
        for (int i = 0; i < ToolbarSlots.SLOTS_PER_PAGE; i++) {
            if (tb.commandAt(i).filter(cmd -> cmd == command).isPresent()) {
                return i + 1;
            }
        }
        return -1;
    }

    private static void clickToolbarCommand(DesktopApplication app, ToolbarCommand command) {
        int slot = toolbarSlotForCommand(app, command);
        assertThat(slot).as("Expected command %s on page 1 toolbar", command).isPositive();
        clickScene(app, ((slot - 1) * 48) + 20, 16);
    }

    private static void clickToolbarCommandAnyPage(DesktopApplication app, ToolbarCommand command) {
        ToolbarSlots tb = activeToolbar(app);
        int idx = tb.indexOf(command)
                .orElseThrow(() -> new AssertionError("Missing toolbar command " + command + " on any page"));
        int targetPage = idx / ToolbarSlots.SLOTS_PER_PAGE;
        if (app.uiState().toolbarPage() != targetPage) {
            clickScene(app, 304, 16);
        }
        clickScene(app, ((idx % ToolbarSlots.SLOTS_PER_PAGE) * 48) + 20, 16);
    }

    private static PlayerFleetView findFleet(CampaignView.Active active, String id) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> f.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static FleetSlotRowView findSlot(PlayerFleetView fleet, int row, int slotIndex) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .findFirst()
                .orElseThrow();
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CommandOutcome dispatchApplied(PlaySession session, GameCommand cmd) {
        CommandOutcome out = dispatchRaw(session, cmd);
        assertThat(out.status()).as("Command %s: %s", cmd, out.detail()).isEqualTo(CommandStatus.APPLIED);
        return out;
    }

    private static CommandOutcome dispatchRaw(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static String noticeId(PendingNoticeView notice) {
        return switch (notice) {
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
            case PendingNoticeView.None() -> "";
        };
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void rightClickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void hoverScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void assertPictureRegionMatches(
            IndexedCanvas actual,
            IndexedPicture pic,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY,
            int paletteOffset) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int expected = (pic.indexAt(srcX + dx, srcY + dy) + paletteOffset) & 0xFF;
                assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                        .as("Picture mismatch at (%d,%d)", dstX + dx, dstY + dy)
                        .isEqualTo(expected);
            }
        }
    }

    private static void assertTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
        int glyphPixels = 0;
        for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT; dy++) {
            for (int dx = 0; dx < widthChars * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    assertThat(actual.pixelAt(x + dx, y + dy))
                            .as("Pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
                    glyphPixels++;
                }
            }
        }
        assertThat(glyphPixels)
                .as("Expected non-empty glyph pixels for '%s'", text)
                .isPositive();
    }

    private static final class StubGdxState {
        double cursorX;
        double cursorY;
        float rawDeltaSeconds;
    }

    private static Graphics createGraphicsStub(StubGdxState state) {
        var monitor = new Graphics.Monitor(0, 0, "Wayland-Test") {};
        return (Graphics) Proxy.newProxyInstance(
                OffensiveSpaceRetryDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Graphics.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getWidth" -> 1280;
                    case "getHeight" -> 800;
                    case "getBackBufferWidth" -> 1280;
                    case "getBackBufferHeight" -> 800;
                    case "getRawDeltaTime", "getDeltaTime" -> state.rawDeltaSeconds;
                    case "getMonitors" -> new Graphics.Monitor[] {monitor};
                    case "getDisplayMode" -> new Graphics.DisplayMode(1920, 1080, 60, 32) {};
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Input createInputStub(StubGdxState state) {
        return (Input) Proxy.newProxyInstance(
                OffensiveSpaceRetryDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Input.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getX" -> (int) Math.round(state.cursorX);
                    case "getY" -> (int) Math.round(state.cursorY);
                    case "isButtonPressed", "isKeyPressed", "isKeyJustPressed" -> false;
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Application createAppStub() {
        return (Application) Proxy.newProxyInstance(
                OffensiveSpaceRetryDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Application.class},
                (_, method, _) -> defaultPrimitiveValue(method.getReturnType()));
    }

    private static Object defaultPrimitiveValue(Class<?> returnType) {
        if (!returnType.isPrimitive() || returnType == void.class) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        if (returnType == double.class) {
            return 0.0d;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == char.class) {
            return '\0';
        }
        return null;
    }

    private static final class FakeAudioDevice implements AudioDevice {
        @Override
        public boolean isMono() {
            return false;
        }

        @Override
        public void writeSamples(short[] samples, int offset, int numSamples) {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void writeSamples(float[] samples, int offset, int numSamples) {}

        @Override
        public int getLatency() {
            return 1024;
        }

        @Override
        public void dispose() {}

        @Override
        public void setVolume(float volume) {}

        @Override
        public void pause() {}

        @Override
        public void resume() {}
    }
}
