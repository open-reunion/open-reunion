package org.openreunion.desktop;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.diagnostics.BuildVersion;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedIcon;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.time.GameDate;
import org.openreunion.ui.screen.entry.EntryMenuAction;
import org.openreunion.ui.screen.entry.EntryMenuHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Pure {@code 320x200} indexed compositor for all Original gameplay screens, Entry Menu, Hero Selection, shared
 * {@code 320x49} top chrome, modal overlay dispatch, and hardware-aligned cursors.
 */
final class DesktopScreenCompositor {
    static final int ENTRY_VERSION_X = 3;
    static final int ENTRY_VERSION_Y = 193;
    static final int ENTRY_VERSION_GLYPH_HEIGHT = 5;
    static final int ENTRY_VERSION_MAX_RIGHT_X = 224;
    private static final int ENTRY_VERSION_MIN_PALETTE_SLOT = 0x21;
    private static final int ENTRY_VERSION_FALLBACK_WHITE_SLOT = 0x21;

    private record MicroGlyph(int width, int[] rows) {}

    private DesktopScreenCompositor() {}

    /**
     * Composites the active {@code 320x200} Original screen into {@code presenter}.
     *
     * @throws MediaVerificationException if any required admitted media member fails live runtime verification
     */
    static String renderOriginalFrame(
            OriginalCanvasPresenter presenter,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            SessionProjection projection,
            DesktopUiState ui,
            List<SaveSlotSummary> saveSlotSummaries,
            SaveSlotLabelStore labelStore) {
        Objects.requireNonNull(presenter, "presenter");
        Objects.requireNonNull(repo, "repo");
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(projection, "projection");
        Objects.requireNonNull(ui, "ui");
        Objects.requireNonNull(saveSlotSummaries, "saveSlotSummaries");
        Objects.requireNonNull(labelStore, "labelStore");

        IndexedCanvas canvas = presenter.canvas();
        VgaDac dac = presenter.dac();
        NavigationScreen screen = projection.activeScreen();

        if (screen == NavigationScreen.ENTRY_MENU) {
            renderEntryMenu(repo, mediaSet, canvas, dac, ui);
            finalizeFullScreenFrame(canvas, dac, repo, mediaSet, ui);
            return appendSceneFadeKey("ENTRY_MENU:" + ui.pointerSceneX() + "," + ui.pointerSceneY(), ui);
        }
        if (screen == NavigationScreen.HERO_SELECTION) {
            HeroId splash = ui.heroConfirmationSplash();
            if (splash != null) {
                renderHeroConfirmationSplash(repo, mediaSet, canvas, dac, ui.heroConfirmation());
                return heroSplashCacheKey(ui.heroConfirmation());
            }
            renderHeroSelection(repo, mediaSet, canvas, dac, ui);
            finalizeFullScreenFrame(canvas, dac, repo, mediaSet, ui);
            return appendSceneFadeKey("HERO_SELECTION:" + ui.pointerSceneX() + "," + ui.pointerSceneY(), ui);
        }
        if (screen == NavigationScreen.COMMAND_ROOM && ui.heroConfirmationSplash() != null) {
            renderHeroConfirmationSplash(repo, mediaSet, canvas, dac, ui.heroConfirmation());
            return heroSplashCacheKey(ui.heroConfirmation());
        }
        if (screen == NavigationScreen.ALIEN_SCENE) {
            dac.clearAlertFlash();
            SpaceLocalAndDiplomacyRenderer.renderAlienScene(canvas, dac, repo, mediaSet, projection.campaign(), ui);
            finalizeFullScreenFrame(canvas, dac, repo, mediaSet, ui);
            return appendSceneFadeKey("ALIEN_SCENE:" + projection.revision() + ":" + ui.alienSceneFrame(), ui);
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            dac.clearAlertFlash();
            GroundBattleScreensRenderer.renderDefeatEnding(canvas, dac, repo, mediaSet, projection.campaign(), ui);
            finalizeFullScreenFrame(canvas, dac, repo, mediaSet, ui);
            return appendSceneFadeKey(
                    "DEFEAT_ENDING:" + projection.revision() + ":" + ui.defeatEndingSlide() + ":"
                            + ui.defeatAnimFrame(),
                    ui);
        }
        if (screen == NavigationScreen.VICTORY_ENDING) {
            dac.clearAlertFlash();
            if (ui.victoryEndingPresentation().rendersToIndexedCanvas()) {
                ui.victoryEndingPresentation().renderToIndexedCanvas(canvas, dac, repo, mediaSet, ui);
            }
            return "VICTORY_ENDING:"
                    + projection.revision()
                    + ":"
                    + ui.victoryStage().name()
                    + ":"
                    + ui.victoryStageTick();
        }
        if (screen == NavigationScreen.ALIEN_TALK && ui.isPrisonerIntroActive()) {
            dac.clearAlertFlash();
            SpaceLocalAndDiplomacyRenderer.renderPrisonerIntroScene10(canvas, dac, repo, mediaSet, ui);
            finalizeFullScreenFrame(canvas, dac, repo, mediaSet, ui);
            return appendSceneFadeKey(
                    "ALIEN_TALK_SCENE10:" + projection.revision() + ":" + ui.prisonerIntroFrame(), ui);
        }

        // All in-game and disk screens share the canonical 320x49 top chrome.
        IndexedPicture iconMain = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.ICON_MAIN);
        IndexedPicture textPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.TEXT);
        List<IndexedIcon> icons = repo.readToolbarIcons(mediaSet);
        CharsetGlyphSheet charset = repo.readCharsetSheet(mediaSet);

        dac.initialiseSharedChrome(iconMain, textPic);

        if (screen == NavigationScreen.ENTRY_DISK) {
            TextCatalogue textCatalogue = ui.textCatalogue();
            renderSharedTopChrome(
                    canvas,
                    dac,
                    iconMain,
                    textPic,
                    icons,
                    charset,
                    DesktopToolbarResolver.activeToolbar(catalogue, projection, ui),
                    ui,
                    Header.preview(saveSlotSummaries, ui.diskSelectedSlot(), textCatalogue),
                    projection);
            DiskOperationsRenderer.renderDiskScreen(
                    canvas,
                    dac,
                    repo,
                    mediaSet,
                    charset,
                    projection,
                    ui,
                    saveSlotSummaries,
                    labelStore,
                    false,
                    autosaveLabels(textCatalogue));
            finalizeSharedChromeFrame(canvas, dac, iconMain, repo, mediaSet, catalogue, charset, projection, ui, false);
            return appendSceneFadeKey("ENTRY_DISK:" + projection.revision(), ui);
        }

        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            canvas.clear(0x40);
            finalizeSharedChromeFrame(canvas, dac, iconMain, repo, mediaSet, catalogue, charset, projection, ui, false);
            return appendSceneFadeKey("INACTIVE", ui);
        }

        ToolbarSlots toolbarCmds = DesktopToolbarResolver.activeToolbar(catalogue, projection, ui);
        long headerCredits = active.resources().credits();
        if (screen == NavigationScreen.INFO_BUY
                && active.economy().manufacturing().editor()
                        instanceof ManufacturingView.ActiveManufacturingEditorView.Open open) {
            headerCredits += open.netCreditDelta();
        }
        boolean preview = screen == NavigationScreen.CAMPAIGN_DISK
                && !ui.survey().isCreditsSubscreenActive()
                && ui.inlineEditorKind() != DesktopUiState.InlineEditorKind.DISK_SAVE_NAME;
        TextCatalogue textCatalogue = ui.textCatalogue();
        Header header = preview
                ? Header.preview(saveSlotSummaries, ui.diskSelectedSlot(), textCatalogue)
                : Header.values(headerCredits, active.date(), ui.isCreditsFlashActive());
        renderSharedTopChrome(canvas, dac, iconMain, textPic, icons, charset, toolbarCmds, ui, header, projection);

        switch (screen) {
            case COMMAND_ROOM ->
                CommandRoomAndPersonnelRenderer.renderCommandRoom(canvas, dac, repo, mediaSet, active, ui);
            case PERSONNEL -> {
                if (ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE) {
                    CommandRoomAndPersonnelRenderer.renderAdvisorDialogue(
                            canvas, dac, repo, mediaSet, charset, active, ui);
                } else {
                    CommandRoomAndPersonnelRenderer.renderCommandersHiring(
                            canvas, dac, repo, mediaSet, charset, active, ui);
                }
            }
            case COLONY_SURFACE -> {
                if (ui.isSurfaceShowingMine()) {
                    ColonySurfaceRenderer.renderMineControl(canvas, dac, repo, mediaSet, catalogue, charset, active);
                } else {
                    ColonySurfaceRenderer.renderColonySurface(
                            canvas, dac, repo, mediaSet, catalogue, charset, active, ui);
                }
            }
            case COLONY_INFO ->
                PlanetInfoAndColonisationRenderer.renderPlanetInfo(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, ui);
            case RESEARCH ->
                ResearchAndManufacturingRenderer.renderResearch(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, ui);
            case INFO_BUY ->
                ResearchAndManufacturingRenderer.renderInfoBuy(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, ui);
            case STAR_MAP ->
                StarMapMessagesAndCreditsRenderer.renderStarMap(canvas, dac, repo, mediaSet, catalogue, active, ui);
            case SHIP_INFO ->
                FleetDesktopRenderer.renderShipInfo(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, textCatalogue);
            case FLEET_CONTROL ->
                FleetDesktopRenderer.renderFleetControl(canvas, dac, repo, mediaSet, catalogue, active, ui);
            case CARGO_MANIFEST ->
                FleetDesktopRenderer.renderCargoManifest(canvas, dac, repo, mediaSet, charset, active, ui);
            case DESTINATION_PICKER ->
                FleetDesktopRenderer.renderDestinationPicker(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, ui);
            case NEW_FLEET_GROUP ->
                FleetDesktopRenderer.renderNewFleetGroup(canvas, dac, repo, mediaSet, charset, active, ui);
            case GROUP_COMPOSITION ->
                FleetDesktopRenderer.renderGroupComposition(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, ui);
            case TRADE_ROUTE_INSPECTOR ->
                TradeRouteInspectorRenderer.render(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, textCatalogue);
            case MESSAGES_LOG ->
                StarMapMessagesAndCreditsRenderer.renderMessagesLog(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, ui);
            case SPACE_LOCAL ->
                SpaceLocalAndDiplomacyRenderer.renderSpaceLocal(canvas, dac, repo, mediaSet, charset, active, ui);
            case ALIEN_TALK ->
                SpaceLocalAndDiplomacyRenderer.renderAlienTalk(canvas, dac, repo, mediaSet, charset, active, ui);
            case COLONISATION ->
                PlanetInfoAndColonisationRenderer.renderColonisation(
                        canvas, dac, repo, mediaSet, catalogue, charset, active, textCatalogue);
            case MAIN_COMPUTER ->
                MainComputerRenderer.renderMainComputer(canvas, dac, repo, mediaSet, charset, active, ui);
            case SPACE_COMBAT -> SpaceCombatRadarRenderer.renderSpaceCombat(canvas, dac, repo, mediaSet, active, ui);
            case SPACE_COMBAT_RESULT ->
                SpaceCombatRadarRenderer.renderSpaceCombatResult(canvas, dac, repo, mediaSet, charset, active);
            case GROUND_ASSIGNMENT ->
                GroundBattleScreensRenderer.renderGroundAssignment(
                        canvas, dac, repo, mediaSet, charset, active, ui.textCatalogue());
            case GROUND_COMBAT -> {
                if (ui.groundCombatPresentation().rendersToIndexedCanvas()) {
                    ui.groundCombatPresentation()
                            .renderToIndexedCanvas(
                                    canvas,
                                    dac,
                                    repo,
                                    mediaSet,
                                    charset,
                                    active.economy().groundCombat().pendingEncounter());
                }
            }
            case GROUND_COMBAT_RESULT ->
                GroundBattleScreensRenderer.renderGroundCombatResult(canvas, dac, repo, mediaSet, charset, active, ui);
            case CAMPAIGN_DISK -> {
                if (ui.survey().isCreditsSubscreenActive()) {
                    StarMapMessagesAndCreditsRenderer.renderCredits(canvas, dac, charset, ui);
                } else {
                    DiskOperationsRenderer.renderDiskScreen(
                            canvas,
                            dac,
                            repo,
                            mediaSet,
                            charset,
                            projection,
                            ui,
                            saveSlotSummaries,
                            labelStore,
                            true,
                            autosaveLabels(textCatalogue));
                }
            }
            default -> {}
        }

        if (ui.survey().isSatelliteAnimActive()) {
            StarMapMessagesAndCreditsRenderer.renderSatelliteLaunchOverlay(
                    canvas,
                    dac,
                    repo,
                    mediaSet,
                    ui.survey().satelliteAnimKind(),
                    ui.survey().satelliteAnimStep());
        }

        boolean heroFadeIn =
                screen == NavigationScreen.COMMAND_ROOM && ui.heroConfirmation().isCommandRoomFadeInActive();
        finalizeSharedChromeFrame(
                canvas, dac, iconMain, repo, mediaSet, catalogue, charset, projection, ui, heroFadeIn);
        if (heroFadeIn) {
            int step = ui.heroConfirmation().commandRoomFadeInTick();
            dac.scaleFullScreenBrightness(step, HeroConfirmationSequence.COMMAND_ROOM_FADE_IN_TICKS);
            return screen.name() + ":" + projection.revision() + ":" + ui.animTick() + ":FADE_IN:" + step;
        }
        return appendSceneFadeKey(screen.name() + ":" + projection.revision() + ":" + ui.animTick(), ui);
    }

    private static DiskOperationsRenderer.AutosaveLabels autosaveLabels(TextCatalogue textCatalogue) {
        return new DiskOperationsRenderer.AutosaveLabels(
                textCatalogue.get(TextKey.DISK_AUTOSAVE_CORRUPT),
                (year, month, day) -> textCatalogue.format(
                        TextKey.DISK_AUTOSAVE_SLOT, Map.of("year", year, "month", month, "day", day)));
    }

    private static String heroSplashCacheKey(HeroConfirmationSequence sequence) {
        var state = sequence.visualState();
        return "HERO_SPLASH:" + state.hero().name() + ":" + state.phase().name() + ":" + state.tick();
    }

    /** Renders the hero confirmation splash ({@code GRAFIKA/HERO1.PIC} or {@code HERO2.PIC}). */
    static void renderHeroConfirmationSplash(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, IndexedCanvas canvas, VgaDac dac, HeroId hero) {
        UiScreenPictureAsset splashAsset =
                hero == HeroId.HERO_TWO ? UiScreenPictureAsset.HERO2 : UiScreenPictureAsset.HERO1;
        IndexedPicture splash = repo.readIndexedPicture(mediaSet, splashAsset);
        canvas.clear(0);
        dac.clearAlertFlash();
        dac.loadFullScreenPalette(splash);
        canvas.blitOpaque(splash, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0);
    }

    /** Renders either the fast static hero splash or the current phase of the classic white-flash hero reveal. */
    static void renderHeroConfirmationSplash(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            IndexedCanvas canvas,
            VgaDac dac,
            HeroConfirmationSequence sequence) {
        HeroId hero = sequence.activeSplashHero();
        if (hero == null) {
            return;
        }
        switch (sequence.phase()) {
            case STATIC_SPLASH, PORTRAIT_HOLD -> renderHeroConfirmationSplash(repo, mediaSet, canvas, dac, hero);
            case FADE_TO_WHITE -> {
                IndexedPicture choise = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.CHOISE);
                canvas.clear(0);
                dac.clearAlertFlash();
                dac.loadFullScreenPalette(choise);
                byte[] base = dac.snapshotSixBit();
                dac.whitenRange(base, 1, 255, sequence.fadeToWhiteWhiteness());
                canvas.blitOpaque(choise, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0);
            }
            case WHITE_HOLD -> {
                renderHeroConfirmationSplash(repo, mediaSet, canvas, dac, hero);
                byte[] base = dac.snapshotSixBit();
                dac.whitenRange(base, 1, 255, 1.0);
            }
            case FADE_FROM_WHITE -> {
                renderHeroConfirmationSplash(repo, mediaSet, canvas, dac, hero);
                byte[] base = dac.snapshotSixBit();
                dac.whitenRange(base, 1, 255, 1.0 - sequence.phaseProgress());
            }
            case FADE_TO_BLACK -> {
                renderHeroConfirmationSplash(repo, mediaSet, canvas, dac, hero);
                byte[] base = dac.snapshotSixBit();
                dac.scaleRangeBrightness(base, 0, 255, 1.0 - sequence.phaseProgress());
            }
            case NONE, COMMAND_ROOM_FADE_IN -> {}
        }
    }

    private static void renderEntryMenu(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, IndexedCanvas canvas, VgaDac dac, DesktopUiState ui) {
        IndexedPicture optionsPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.OPTIONS);
        canvas.clear(0);
        dac.clearAlertFlash();
        dac.loadFullScreenPalette(optionsPic);
        canvas.blitOpaque(optionsPic, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0);
        boolean replayHighlighted = (ui.isPointerInScene() || ui.isKeyboardFocusVisible())
                && EntryMenuHotspots.resolve(ui.pointerSceneX(), ui.pointerSceneY())
                        .filter(action -> action == EntryMenuAction.REPLAY_INTRO)
                        .isPresent();
        renderReplayIntroCornerButton(canvas, replayHighlighted, ui.textCatalogue());
        renderEntryVersionLabel(canvas, dac, BuildVersion.displayLabel());
    }

    static void renderEntryVersionLabel(IndexedCanvas canvas, VgaDac dac, String versionLabel) {
        if (versionLabel == null || versionLabel.isBlank()) {
            return;
        }
        int whiteSlot = brightestWhiteEntrySlot(dac);
        String upper = versionLabel.toUpperCase(Locale.ROOT);
        int cursorX = ENTRY_VERSION_X;
        for (int i = 0; i < upper.length(); i++) {
            char ch = upper.charAt(i);
            if (ch == ' ') {
                cursorX += 3;
                if (cursorX >= ENTRY_VERSION_MAX_RIGHT_X) {
                    break;
                }
                continue;
            }
            MicroGlyph glyph = microVersionGlyph(ch);
            if (cursorX + glyph.width() > ENTRY_VERSION_MAX_RIGHT_X) {
                break;
            }
            int[] rows = glyph.rows();
            for (int r = 0; r < rows.length; r++) {
                int bits = rows[r];
                for (int c = 0; c < glyph.width(); c++) {
                    if ((bits & (1 << (glyph.width() - 1 - c))) != 0) {
                        canvas.setPixel(cursorX + c, ENTRY_VERSION_Y + r, whiteSlot);
                    }
                }
            }
            cursorX += glyph.width() + 1;
        }
    }

    private static MicroGlyph microVersionGlyph(char ch) {
        return switch (ch) {
            case '0' -> new MicroGlyph(3, new int[] {0b111, 0b101, 0b101, 0b101, 0b111});
            case '1' -> new MicroGlyph(3, new int[] {0b010, 0b110, 0b010, 0b010, 0b111});
            case '2' -> new MicroGlyph(3, new int[] {0b111, 0b001, 0b111, 0b100, 0b111});
            case '3' -> new MicroGlyph(3, new int[] {0b111, 0b001, 0b011, 0b001, 0b111});
            case '4' -> new MicroGlyph(3, new int[] {0b101, 0b101, 0b111, 0b001, 0b001});
            case '5' -> new MicroGlyph(3, new int[] {0b111, 0b100, 0b111, 0b001, 0b111});
            case '6' -> new MicroGlyph(3, new int[] {0b111, 0b100, 0b111, 0b101, 0b111});
            case '7' -> new MicroGlyph(3, new int[] {0b111, 0b001, 0b010, 0b010, 0b010});
            case '8' -> new MicroGlyph(3, new int[] {0b111, 0b101, 0b111, 0b101, 0b111});
            case '9' -> new MicroGlyph(3, new int[] {0b111, 0b101, 0b111, 0b001, 0b111});
            case 'A' -> new MicroGlyph(3, new int[] {0b010, 0b101, 0b111, 0b101, 0b101});
            case 'B' -> new MicroGlyph(3, new int[] {0b110, 0b101, 0b110, 0b101, 0b110});
            case 'C' -> new MicroGlyph(3, new int[] {0b111, 0b100, 0b100, 0b100, 0b111});
            case 'D' -> new MicroGlyph(3, new int[] {0b110, 0b101, 0b101, 0b101, 0b110});
            case 'E' -> new MicroGlyph(3, new int[] {0b111, 0b100, 0b110, 0b100, 0b111});
            case 'F' -> new MicroGlyph(3, new int[] {0b111, 0b100, 0b110, 0b100, 0b100});
            case 'G' -> new MicroGlyph(3, new int[] {0b111, 0b100, 0b101, 0b101, 0b111});
            case 'H' -> new MicroGlyph(3, new int[] {0b101, 0b101, 0b111, 0b101, 0b101});
            case 'I' -> new MicroGlyph(3, new int[] {0b111, 0b010, 0b010, 0b010, 0b111});
            case 'J' -> new MicroGlyph(3, new int[] {0b001, 0b001, 0b001, 0b101, 0b010});
            case 'K' -> new MicroGlyph(3, new int[] {0b101, 0b101, 0b110, 0b101, 0b101});
            case 'L' -> new MicroGlyph(3, new int[] {0b100, 0b100, 0b100, 0b100, 0b111});
            case 'M' -> new MicroGlyph(5, new int[] {0b10001, 0b11011, 0b10101, 0b10001, 0b10001});
            case 'N' -> new MicroGlyph(4, new int[] {0b1001, 0b1101, 0b1011, 0b1001, 0b1001});
            case 'O' -> new MicroGlyph(3, new int[] {0b111, 0b101, 0b101, 0b101, 0b111});
            case 'P' -> new MicroGlyph(3, new int[] {0b111, 0b101, 0b111, 0b100, 0b100});
            case 'Q' -> new MicroGlyph(3, new int[] {0b111, 0b101, 0b101, 0b110, 0b001});
            case 'R' -> new MicroGlyph(3, new int[] {0b110, 0b101, 0b110, 0b101, 0b101});
            case 'S' -> new MicroGlyph(3, new int[] {0b011, 0b100, 0b010, 0b001, 0b110});
            case 'T' -> new MicroGlyph(3, new int[] {0b111, 0b010, 0b010, 0b010, 0b010});
            case 'U' -> new MicroGlyph(3, new int[] {0b101, 0b101, 0b101, 0b101, 0b111});
            case 'V' -> new MicroGlyph(3, new int[] {0b101, 0b101, 0b101, 0b101, 0b010});
            case 'W' -> new MicroGlyph(5, new int[] {0b10001, 0b10001, 0b10101, 0b11011, 0b10001});
            case 'X' -> new MicroGlyph(3, new int[] {0b101, 0b101, 0b010, 0b101, 0b101});
            case 'Y' -> new MicroGlyph(3, new int[] {0b101, 0b101, 0b010, 0b010, 0b010});
            case 'Z' -> new MicroGlyph(3, new int[] {0b111, 0b001, 0b010, 0b100, 0b111});
            case '.' -> new MicroGlyph(1, new int[] {0b0, 0b0, 0b0, 0b0, 0b1});
            case '-' -> new MicroGlyph(3, new int[] {0b000, 0b000, 0b111, 0b000, 0b000});
            case '+' -> new MicroGlyph(3, new int[] {0b000, 0b010, 0b111, 0b010, 0b000});
            case '/' -> new MicroGlyph(3, new int[] {0b001, 0b001, 0b010, 0b100, 0b100});
            case '_' -> new MicroGlyph(3, new int[] {0b000, 0b000, 0b000, 0b000, 0b111});
            case ':' -> new MicroGlyph(1, new int[] {0b0, 0b1, 0b0, 0b1, 0b0});
            default -> new MicroGlyph(3, new int[ENTRY_VERSION_GLYPH_HEIGHT]);
        };
    }

    static int brightestWhiteEntrySlot(VgaDac dac) {
        int bestSlot = ENTRY_VERSION_FALLBACK_WHITE_SLOT;
        int bestMin = 0;
        int bestSpread = Integer.MAX_VALUE;
        int bestSum = -1;
        for (int slot = ENTRY_VERSION_MIN_PALETTE_SLOT; slot < VgaDac.ENTRY_COUNT; slot++) {
            int r = dac.sixBitChannel(slot, 0);
            int g = dac.sixBitChannel(slot, 1);
            int b = dac.sixBitChannel(slot, 2);
            int minChannel = Math.min(r, Math.min(g, b));
            int maxChannel = Math.max(r, Math.max(g, b));
            int spread = maxChannel - minChannel;
            int sum = r + g + b;
            if (minChannel > bestMin
                    || (minChannel == bestMin && spread < bestSpread)
                    || (minChannel == bestMin && spread == bestSpread && sum > bestSum)) {
                bestSlot = slot;
                bestMin = minChannel;
                bestSpread = spread;
                bestSum = sum;
            }
        }
        return bestMin == 0 ? ENTRY_VERSION_FALLBACK_WHITE_SLOT : bestSlot;
    }

    private static void renderReplayIntroCornerButton(
            IndexedCanvas canvas, boolean highlighted, TextCatalogue textCatalogue) {
        // Use OPTIONS.PIC's own metallic greyscale ramp (0x21..0x3E) so DAC palette slots remain unmodified.
        int topLeftFrame = highlighted ? 0x30 : 0x3A;
        int bottomRightFrame = highlighted ? 0x35 : 0x3D;
        int boxMinX = 236;
        int boxMaxX = 311;
        int boxMinY = 182;
        int boxMaxY = 193;
        for (int x = boxMinX; x <= boxMaxX; x++) {
            canvas.setPixel(x, boxMinY, topLeftFrame);
            canvas.setPixel(x, boxMaxY, bottomRightFrame);
        }
        for (int y = boxMinY + 1; y < boxMaxY; y++) {
            canvas.setPixel(boxMinX, y, topLeftFrame);
            canvas.setPixel(boxMaxX, y, bottomRightFrame);
        }

        int[] rowColours = highlighted
                ? new int[] {0x25, 0x28, 0x2B, 0x2E, 0x31, 0x34}
                : new int[] {0x2F, 0x31, 0x34, 0x35, 0x38, 0x3A};
        String label = textCatalogue.get(TextKey.HOTSPOT_REPLAY_INTRO);
        int cursorX = 240;
        int originY = 185;
        for (int i = 0; i < label.length(); i++) {
            char ch = label.charAt(i);
            if (ch == ' ') {
                cursorX += 4;
                continue;
            }
            int[] rows = metallicCornerGlyphRows(ch);
            for (int r = 0; r < rows.length; r++) {
                int bits = rows[r];
                int colour = rowColours[r];
                for (int c = 0; c < 5; c++) {
                    if ((bits & (1 << (4 - c))) != 0) {
                        canvas.setPixel(cursorX + c, originY + r, colour);
                    }
                }
            }
            cursorX += 6;
        }
    }

    private static int[] metallicCornerGlyphRows(char ch) {
        return switch (ch) {
            case 'R' -> new int[] {0b11110, 0b10001, 0b11110, 0b10100, 0b10010, 0b10001};
            case 'E' -> new int[] {0b11111, 0b10000, 0b11110, 0b10000, 0b10000, 0b11111};
            case 'P' -> new int[] {0b11110, 0b10001, 0b11110, 0b10000, 0b10000, 0b10000};
            case 'L' -> new int[] {0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b11111};
            case 'A' -> new int[] {0b01110, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001};
            case 'Y' -> new int[] {0b10001, 0b10001, 0b01010, 0b00100, 0b00100, 0b00100};
            case 'I' -> new int[] {0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b11111};
            case 'N' -> new int[] {0b10001, 0b11001, 0b10101, 0b10011, 0b10001, 0b10001};
            case 'T' -> new int[] {0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100};
            case 'O' -> new int[] {0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110};
            default -> new int[6];
        };
    }

    private static void renderHeroSelection(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, IndexedCanvas canvas, VgaDac dac, DesktopUiState ui) {
        IndexedPicture choisePic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.CHOISE);
        canvas.clear(0);
        dac.clearAlertFlash();
        dac.loadFullScreenPalette(choisePic);
        canvas.blitOpaque(choisePic, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0);
    }

    private static void renderSharedTopChrome(
            IndexedCanvas canvas,
            VgaDac dac,
            IndexedPicture iconMain,
            IndexedPicture textPic,
            List<IndexedIcon> icons,
            CharsetGlyphSheet charset,
            ToolbarSlots toolbarCommands,
            DesktopUiState ui,
            Header header,
            SessionProjection projection) {
        boolean tradeRoutes = projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES);
        ToolbarTransitionState toolbarTransition = ui.toolbarTransition();
        if (toolbarTransition.isInterlaceActive()) {
            var fromSpec = toolbarTransition.fromSpec();
            var toSpec = toolbarTransition.toSpec();
            if (tradeRoutes || fromSpec.tradeRoutesEnabled() || toSpec.tradeRoutesEnabled()) {
                dac.loadGreenAccentRamp();
            }
            renderToolbarSpec(canvas, iconMain, icons, charset, fromSpec, ui.textCatalogue());
            byte[] fromRows =
                    canvas.snapshotRegion(0, 0, ToolbarTransitionState.BAR_WIDTH, ToolbarTransitionState.BAR_HEIGHT);
            renderToolbarSpec(canvas, iconMain, icons, charset, toSpec, ui.textCatalogue());
            byte[] toRows =
                    canvas.snapshotRegion(0, 0, ToolbarTransitionState.BAR_WIDTH, ToolbarTransitionState.BAR_HEIGHT);
            for (int row = 0; row < ToolbarTransitionState.BAR_HEIGHT; row++) {
                switch (toolbarTransition.rowSourceFor(row)) {
                    case FROM -> canvas.restoreRow(fromRows, row, row);
                    case TO -> canvas.restoreRow(toRows, row, row);
                    case FILL_0X40 ->
                        canvas.drawHorizontalLine(
                                0,
                                ToolbarTransitionState.BAR_WIDTH - 1,
                                row,
                                ToolbarTransitionState.INTERLACE_FILL_COLOUR);
                }
            }
            toolbarTransition.markRendered();
        } else if (toolbarTransition.isScrollActive()) {
            var page1Spec = toolbarTransition.fromSpec();
            var page2Spec = toolbarTransition.toSpec();
            if (tradeRoutes || page1Spec.tradeRoutesEnabled()) {
                dac.loadGreenAccentRamp();
            }
            renderToolbarSpec(canvas, iconMain, icons, charset, page1Spec, ui.textCatalogue());
            byte[] page1Rows =
                    canvas.snapshotRegion(0, 0, ToolbarTransitionState.BAR_WIDTH, ToolbarTransitionState.BAR_HEIGHT);
            renderToolbarSpec(canvas, iconMain, icons, charset, page2Spec, ui.textCatalogue());
            byte[] page2Rows =
                    canvas.snapshotRegion(0, 0, ToolbarTransitionState.BAR_WIDTH, ToolbarTransitionState.BAR_HEIGHT);
            int topRow = toolbarTransition.scrollTopRow();
            for (int dstRow = 0; dstRow < ToolbarTransitionState.BAR_HEIGHT; dstRow++) {
                int stripRow = topRow + dstRow;
                if (stripRow < ToolbarTransitionState.BAR_HEIGHT) {
                    canvas.restoreRow(page1Rows, stripRow, dstRow);
                } else if (stripRow == ToolbarTransitionState.BAR_HEIGHT) {
                    canvas.drawHorizontalLine(
                            0, ToolbarTransitionState.BAR_WIDTH - 1, dstRow, ToolbarTransitionState.SCROLL_SEAM_COLOUR);
                } else {
                    canvas.restoreRow(page2Rows, stripRow - (ToolbarTransitionState.BAR_HEIGHT + 1), dstRow);
                }
            }
            toolbarTransition.markRendered();
        } else {
            if (tradeRoutes) {
                dac.loadGreenAccentRamp();
            }
            int effectivePage = toolbarCommands.hasPageTwo() ? ui.toolbarPage() : 0;
            renderToolbarSpec(
                    canvas,
                    iconMain,
                    icons,
                    charset,
                    new ToolbarTransitionState.ToolbarSpec(toolbarCommands, effectivePage, tradeRoutes),
                    ui.textCatalogue());
        }
        canvas.blitOpaque(textPic, 0, 0, 320, 17, 0, 32, 0x24);

        String hoverText = resolveHeaderLeftText(ui, projection);
        if (!hoverText.isEmpty()) {
            int charsToDraw = Math.min(18, hoverText.length());
            CharsetBlitter.drawText6x8(canvas, charset, 16, 37, charsToDraw, hoverText, 0x34);
        }

        CharsetBlitter.drawText6x8(canvas, charset, 144, 37, 10, header.credits(), header.creditsColour());
        CharsetBlitter.drawText6x8(canvas, charset, 224, 37, 13, header.date(), header.dateColour());
    }

    private static void renderToolbarSpec(
            IndexedCanvas canvas,
            IndexedPicture iconMain,
            List<IndexedIcon> icons,
            CharsetGlyphSheet charset,
            ToolbarTransitionState.ToolbarSpec spec,
            TextCatalogue textCatalogue) {
        ToolbarSlots toolbarCommands = spec.slots();
        boolean tradeRoutes = spec.tradeRoutesEnabled();
        boolean hasPageTwo = toolbarCommands.hasPageTwo();
        int effectivePage = hasPageTwo ? spec.effectivePage() : 0;
        int pageOffset = effectivePage * ToolbarSlots.SLOTS_PER_PAGE;
        for (int c = 0; c < ToolbarSlots.SLOTS_PER_PAGE; c++) {
            canvas.blitOpaque(iconMain, 0, 0, 48, 32, c * 48, 0, 2);
            var commandOpt = toolbarCommands.commandAt(pageOffset + c);
            if (commandOpt.isPresent()) {
                ToolbarCommand command = commandOpt.get();
                if (command.isAvailable(tradeRoutes)) {
                    OptionalInt iconIdxOpt = command.iconIndex();
                    if (iconIdxOpt.isPresent()) {
                        int iconIdx = iconIdxOpt.getAsInt();
                        if (iconIdx < icons.size()) {
                            canvas.blitToolbarIcon(icons.get(iconIdx), c);
                        }
                    } else {
                        drawSynthesisedToolbarBadge(canvas, charset, c, command, textCatalogue);
                    }
                }
            }
        }
        int arrowSrcX;
        if (!hasPageTwo) {
            arrowSrcX = 112;
        } else if (effectivePage == 0) {
            arrowSrcX = 80;
        } else {
            arrowSrcX = 48;
        }
        canvas.blitOpaque(iconMain, arrowSrcX, 0, 32, 32, 288, 0, 2);
    }

    private static void drawSynthesisedToolbarBadge(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int slotCol,
            ToolbarCommand command,
            TextCatalogue textCatalogue) {
        int dstX = (slotCol * 48) + 4;
        int dstY = 4;
        canvas.fillRect(dstX, dstY, IndexedIcon.WIDTH, IndexedIcon.HEIGHT, 0x01);
        canvas.fillRect(dstX + 1, dstY + 1, IndexedIcon.WIDTH - 2, IndexedIcon.HEIGHT - 2, 0x00);
        switch (command) {
            case ROUTE_ADD ->
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        dstX + 10,
                        dstY + 8,
                        3,
                        textCatalogue.get(TextKey.CHROME_ROUTE_ICON_ADD),
                        0x38);
            case ROUTE_DELETE ->
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        dstX + 10,
                        dstY + 8,
                        3,
                        textCatalogue.get(TextKey.CHROME_ROUTE_ICON_DEL),
                        0xFC);
            case ROUTE_UNDO ->
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        dstX + 7,
                        dstY + 8,
                        4,
                        textCatalogue.get(TextKey.CHROME_ROUTE_ICON_UNDO),
                        0xF9);
            default -> {}
        }
    }

    private record Header(String credits, String date, int creditsColour, int dateColour) {
        static Header values(long credits, GameDate date, boolean flash) {
            String stamp = date.year() + "-" + date.month() + "-" + date.day() + "-" + date.hour();
            return new Header(Long.toString(credits), stamp, flash ? 0xFC : 0x34, 0x34);
        }

        static Header preview(List<SaveSlotSummary> summaries, int selected, TextCatalogue textCatalogue) {
            Header blank = new Header("", "", 0x34, 0x34);
            for (var summary : summaries) {
                int row = switch (summary.slot()) {
                    case SaveSlot.ManualSlot(int index) -> index;
                    case SaveSlot.RollingSlot _ -> SaveSlot.ManualSlot.MAX_SLOT + 1;
                };
                if (row == selected) {
                    return switch (summary) {
                        case SaveSlotSummary.Occupied save -> values(save.credits(), save.date(), false);
                        case SaveSlotSummary.Empty _ -> blank;
                        case SaveSlotSummary.Corrupt _ -> {
                            String err = textCatalogue.get(TextKey.CHROME_STATUS_ERROR);
                            yield new Header(err, err, 0xFC, 0xFC);
                        }
                    };
                }
            }
            return blank;
        }
    }

    private static String resolveHeaderLeftText(DesktopUiState ui, SessionProjection projection) {
        if (DesktopModalRenderer.hasBlockingModal(ui, projection)) {
            if (ui.inlineEditorKind() == DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME) {
                return "";
            }
            return ui.isModalBlinkPromptVisible() ? ui.textCatalogue().get(TextKey.CHROME_PRESS_MOUSE_BUTTON) : "";
        }
        String flash = ui.statusFlashMessage();
        if (!flash.isEmpty()) {
            return flash;
        }
        return ui.hoverCaption();
    }

    private static void finalizeFullScreenFrame(
            IndexedCanvas canvas, VgaDac dac, MediaRoleRepository repo, AdmittedMediaSet mediaSet, DesktopUiState ui) {
        SceneFadeTransitionState fade = ui.sceneFadeTransition();
        if (fade.isFadeOutActive() && fade.hasOutgoingSnapshot()) {
            canvas.restoreRows(fade.outgoingPixels(), 0, IndexedCanvas.HEIGHT);
            dac.scaleRangeBrightness(fade.outgoingDac(), 0, 255, fade.currentBrightness());
            fade.markRendered();
        } else {
            fade.captureCleanFrame(canvas, dac);
            if (fade.phase() == SceneFadeTransitionState.Phase.FADE_IN) {
                dac.scaleRangeBrightness(fade.lastCleanDac(), 0, 255, fade.currentBrightness());
                fade.markRendered();
            }
        }
        if (mediaSet.findMember(UiScreenPictureAsset.ICON_MAIN).isPresent() && ui.isPointerInScene()) {
            IndexedPicture iconMain = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.ICON_MAIN);
            dac.loadCursorPalette(iconMain);
            canvas.blitCursor(iconMain, 0, ui.pointerSceneX(), ui.pointerSceneY());
        }
    }

    private static void finalizeSharedChromeFrame(
            IndexedCanvas canvas,
            VgaDac dac,
            IndexedPicture iconMain,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            SessionProjection projection,
            DesktopUiState ui,
            boolean heroFadeIn) {
        dac.restoreSceneFontRamps();
        SceneFadeTransitionState fade = ui.sceneFadeTransition();
        boolean fadeOutFullScreen = fade.isFadeOutActive()
                && fade.hasOutgoingSnapshot()
                && fade.scope().isFullScreen();
        if (!heroFadeIn) {
            if (fade.isFadeOutActive() && fade.hasOutgoingSnapshot()) {
                if (fadeOutFullScreen) {
                    canvas.restoreRows(fade.outgoingPixels(), 0, IndexedCanvas.HEIGHT);
                } else {
                    canvas.restoreRows(
                            fade.outgoingPixels(),
                            SceneFadeTransitionState.SCENE_START_ROW,
                            SceneFadeTransitionState.SCENE_ROW_COUNT);
                }
            } else {
                fade.captureCleanFrame(canvas, dac);
            }
        }
        applyChromeOverlaysAndCursor(
                canvas,
                dac,
                iconMain,
                repo,
                mediaSet,
                catalogue,
                charset,
                projection,
                ui,
                !heroFadeIn && fade.isFadeOutActive(),
                !heroFadeIn && fadeOutFullScreen);
        if (heroFadeIn) {
            return;
        }
        if (fade.isFadeOutActive() && fade.hasOutgoingSnapshot()) {
            var scope = fade.scope();
            dac.scaleRangeBrightness(fade.outgoingDac(), scope.firstSlot(), scope.lastSlot(), fade.currentBrightness());
            if (scope.isFullScreen() && ui.isPointerInScene()) {
                dac.loadCursorPalette(iconMain);
            }
            fade.markRendered();
        } else if (fade.phase() == SceneFadeTransitionState.Phase.FADE_IN) {
            var scope = fade.scope();
            dac.scaleRangeBrightness(
                    fade.lastCleanDac(), scope.firstSlot(), scope.lastSlot(), fade.currentBrightness());
            if (scope.isFullScreen() && ui.isPointerInScene()) {
                dac.loadCursorPalette(iconMain);
            }
            fade.markRendered();
        }
    }

    private static String appendSceneFadeKey(String base, DesktopUiState ui) {
        SceneFadeTransitionState fade = ui.sceneFadeTransition();
        if (!fade.isActive()) {
            return base;
        }
        var state = fade.visualState();
        return base + ":SCENE_FADE:" + state.phase().name() + ":" + state.firstSlot() + "-" + state.lastSlot() + ":"
                + state.tick();
    }

    private static void applyChromeOverlaysAndCursor(
            IndexedCanvas canvas,
            VgaDac dac,
            IndexedPicture iconMain,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            SessionProjection projection,
            DesktopUiState ui,
            boolean suppressModals,
            boolean skipAlertBorder) {
        if (!suppressModals && DesktopModalRenderer.hasBlockingModal(ui, projection)) {
            DesktopModalRenderer.renderActiveModalBox(canvas, repo, mediaSet, catalogue, charset, projection, ui);
        }
        if (!skipAlertBorder && ui.alertFlashStep() >= 0) {
            dac.setAlertFlashStep(ui.alertFlashStep());
            // Some scenes have no index-zero pixels. Leave edge artwork intact between pulses.
            if (dac.sixBitChannel(0, 0) > 0) {
                canvas.drawRectOutlineZeroBased(0, 0, IndexedCanvas.WIDTH - 1, IndexedCanvas.HEIGHT - 1, 0);
            }
        } else {
            dac.clearAlertFlash();
        }
        if (projection.improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT) && ui.isKeyboardFocusVisible()) {
            drawKeyboardFocusCrosshair(canvas, ui.pointerSceneX(), ui.pointerSceneY());
        }
        if (ui.isPointerInScene()) {
            canvas.blitCursor(iconMain, ui.cursorId(), ui.pointerSceneX(), ui.pointerSceneY());
        }
    }

    private static void drawKeyboardFocusCrosshair(IndexedCanvas canvas, int x, int y) {
        for (int dx = -2; dx <= 2; dx++) {
            int px = x + dx;
            if (px >= 0 && px < IndexedCanvas.WIDTH && y >= 0 && y < IndexedCanvas.HEIGHT && Math.abs(dx) == 2) {
                canvas.setPixel(px, y, 0x35);
            }
        }
        for (int dy = -2; dy <= 2; dy++) {
            int py = y + dy;
            if (x >= 0 && x < IndexedCanvas.WIDTH && py >= 0 && py < IndexedCanvas.HEIGHT && Math.abs(dy) == 2) {
                canvas.setPixel(x, py, 0x35);
            }
        }
    }
}
