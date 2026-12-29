package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.asset.VectorAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PreparedVecModel;
import org.openreunion.media.presentation.VecViewportRenderer;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.HeroId;
import org.openreunion.model.StaffRole;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.ui.screen.colony.AbsentStaffVisibility;
import org.openreunion.ui.screen.colony.AbsentStaffVisibility.RedrawKind;

/**
 * Composites the Command Room, Commanders / Hiring, and Advisor Dialogue scenes directly into the canonical
 * {@code 320x200} indexed framebuffer.
 */
final class CommandRoomAndPersonnelRenderer {
    private static final int SCENE_PALETTE_OFFSET = 0x40;

    private static final int PORTRAIT_STRIP_TOP_SRC_X = 1;
    private static final int PORTRAIT_STRIP_TOP_SRC_Y = 1;
    private static final int PORTRAIT_STRIP_TOP_DST_X = 1;
    private static final int PORTRAIT_STRIP_TOP_DST_Y = 50;
    private static final int PORTRAIT_STRIP_BODY_SRC_X = 0;
    private static final int PORTRAIT_STRIP_BODY_SRC_Y = 2;
    private static final int PORTRAIT_STRIP_BODY_DST_X = 0;
    private static final int PORTRAIT_STRIP_BODY_DST_Y = 51;
    private static final int PORTRAIT_STRIP_MAX_BODY_ROWS = 108;

    private record CandidateFrame(int left, int top, int right, int bottom) {}

    private record AdvisorSpriteSpec(
            int rank1SrcX, int rank2SrcX, int rank3SrcX, int srcY, int width, int height, int dstX, int dstY) {
        int srcXForRank(int rank1To3) {
            return switch (rank1To3) {
                case 1 -> rank1SrcX;
                case 2 -> rank2SrcX;
                default -> rank3SrcX;
            };
        }
    }

    private static final List<CandidateFrame> CANDIDATE_PORTRAIT_FRAMES = List.of(
            new CandidateFrame(4, 49, 104, 159),
            new CandidateFrame(109, 49, 209, 159),
            new CandidateFrame(215, 49, 315, 159));

    private static final AdvisorSpriteSpec PILOT_ADVISOR_SPRITE =
            new AdvisorSpriteSpec(152, 203, 254, 1, 50, 97, 245, 103);
    private static final AdvisorSpriteSpec BUILDER_ADVISOR_SPRITE =
            new AdvisorSpriteSpec(175, 222, 269, 100, 46, 65, 200, 100);
    private static final AdvisorSpriteSpec FIGHTER_ADVISOR_SPRITE =
            new AdvisorSpriteSpec(1, 59, 117, 100, 57, 84, 77, 87);
    private static final AdvisorSpriteSpec DEVELOPER_ADVISOR_SPRITE =
            new AdvisorSpriteSpec(1, 51, 101, 1, 49, 95, 43, 105);

    private static final int[] ADVISOR_DRAW_ORDER = {3, 2, 4, 1};
    private static final int[][] LEFT_CONSOLE_LIGHTS = {
        {4, 118}, {8, 117}, {12, 116}, {1, 120}, {3, 120}, {6, 119}, {9, 119}, {13, 118}, {1, 123}, {14, 120}, {15, 119}
    };
    private static final int[][] TOGGLE_CONSOLE_LIGHTS = {
        {224, 51}, {232, 59}, {235, 55}, {126, 51}, {134, 52}, {136, 51}, {138, 52}, {142, 51}
    };

    private CommandRoomAndPersonnelRenderer() {}

    /**
     * Renders the Command Room scene ({@code GRAFIKA/MAIN.PIC}, {@code HEROES.PIC}, {@code MAINFACE.PIC}, and optional
     * ambient console lights).
     */
    static void renderCommandRoom(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture mainPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.MAIN);
        dac.loadScenePaletteRange(
                mainPic, SCENE_PALETTE_OFFSET, VgaDac.SCENE_MAX_SLOT_EXCLUSIVE - VgaDac.SCENE_MIN_SLOT);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(mainPic, 0, 0, 320, 151, 0, 49, SCENE_PALETTE_OFFSET);

        if (ui.isCommandRoomAmbientActive()) {
            renderAmbientRoomLights(canvas, repo, mediaSet, ui);
            if (ui.commandRoomDoor() != DesktopUiState.CommandRoomDoor.SHIP_INFO) {
                renderAmbientBuilderDoor(canvas, repo, mediaSet, ui);
            }
        }
        if (ui.commandRoomDoor() == DesktopUiState.CommandRoomDoor.COMMANDERS) {
            IndexedPicture mainA2 = repo.readIndexedPicture(
                    mediaSet,
                    DesktopSceneAnimations.COMMAND_ROOM_COMMANDERS_DOOR_DEF
                            .grid()
                            .asset());
            DesktopSceneAnimations.COMMAND_ROOM_COMMANDERS_DOOR_DEF.blitFrame(
                    canvas, mainA2, ui.commandRoomDoorFrame());
        } else if (ui.commandRoomDoor() == DesktopUiState.CommandRoomDoor.INFO_BUY) {
            IndexedPicture mainA1 = repo.readIndexedPicture(
                    mediaSet,
                    DesktopSceneAnimations.COMMAND_ROOM_INFO_BUY_DOOR_DEF.grid().asset());
            DesktopSceneAnimations.COMMAND_ROOM_INFO_BUY_DOOR_DEF.blitFrame(canvas, mainA1, ui.commandRoomDoorFrame());
        } else if (ui.commandRoomDoor() == DesktopUiState.CommandRoomDoor.SHIP_INFO) {
            SheetAnimationDef def;
            int frame = ui.commandRoomDoorFrame();
            if (ui.isShipInfoDoorPhase2()) {
                def = DesktopSceneAnimations.COMMAND_ROOM_SHIP_INFO_PHASE2_DEF;
            } else if (ui.isShipInfoDoorReverse()) {
                def = DesktopSceneAnimations.COMMAND_ROOM_BUILDER_DOOR_DEF;
                frame = 15 - frame;
            } else {
                def = DesktopSceneAnimations.COMMAND_ROOM_SHIP_INFO_PHASE1_DEF;
            }
            IndexedPicture doorPic =
                    repo.readIndexedPicture(mediaSet, def.grid().asset());
            def.blitFrame(canvas, doorPic, frame);
        }

        IndexedPicture heroesPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.HEROES);
        int heroSrcX = active.hero() == HeroId.HERO_TWO ? 1 : 69;
        canvas.blitKeyed(heroesPic, heroSrcX, 1, 67, 59, 131, 99, SCENE_PALETTE_OFFSET, SCENE_PALETTE_OFFSET);

        IndexedPicture mainFacePic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.MAINFACE);
        PersonnelView personnel = active.economy().personnel();
        for (int staffKind : ADVISOR_DRAW_ORDER) {
            drawAdvisorIfVisible(canvas, mainFacePic, personnel, staffKind);
        }

        CommandRoomHologramState hologram = ui.commandRoomHologram();
        if (hologram.isActive()) {
            renderCommandRoomHologram(canvas, dac, repo, mediaSet, active.hero(), hologram);
        }
    }

    /**
     * Renders the Commanders / Hiring scene ({@code GRAFIKA/FACES.PIC}, {@code FACES1..4.PIC}, candidate frames, and
     * {@code TEXT/SZ_FACE.RAW} bio).
     */
    static void renderCommandersHiring(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture facesBg = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.FACES);
        dac.loadScenePaletteRange(facesBg, SCENE_PALETTE_OFFSET, 177);
        canvas.blitOpaque(facesBg, 0, 0, 320, 151, 0, 49, SCENE_PALETTE_OFFSET);

        int kind = DesktopDialogueTextCatalogue.staffKindForRole(ui.selectedHireRole());
        IndexedPicture strip = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.commanderPortraitSheet(kind));
        dac.loadScenePaletteRange(strip, SCENE_PALETTE_OFFSET, 144);
        dac.restoreSceneFontRamps();

        blitCandidatePortraitStrip(canvas, strip);

        // 0-based perimeter frames around the three 99x109 candidate portraits.
        int selectedIdx = selectedCandidateRankIndex(active.economy().personnel(), ui.selectedHireRole(), ui);
        for (CandidateFrame frame : CANDIDATE_PORTRAIT_FRAMES) {
            canvas.drawRectOutlineZeroBased(frame.left(), frame.top(), frame.right(), frame.bottom(), 0xE8);
        }
        if (selectedIdx >= 0 && selectedIdx < CANDIDATE_PORTRAIT_FRAMES.size()) {
            CandidateFrame selected = CANDIDATE_PORTRAIT_FRAMES.get(selectedIdx);
            canvas.drawRectOutlineZeroBased(selected.left(), selected.top(), selected.right(), selected.bottom(), 0xE9);
        }

        canvas.fillRect(10, 164, 300, 32, 0xF9);
        if (!ui.hireStatusReply().isEmpty()) {
            String msg = clipToWidth(ui.hireStatusReply(), 50);
            ui.syncTypewriter("cmd-reply:" + msg, msg);
            String shown = ui.sliceTypewriterLines(List.of(msg)).getFirst();
            if (!shown.isEmpty()) {
                CharsetBlitter.drawText6x8(canvas, charset, 10, 164, 50, shown, 0xF9);
            }
            return;
        }
        PersonnelView.CandidateView candidate =
                selectedCandidateView(active.economy().personnel(), ui);
        if (candidate != null) {
            TextCatalogue catalogue = ui.textCatalogue();
            List<DesktopDialogueTextCatalogue.BioLine> bioLines =
                    DesktopDialogueTextCatalogue.formatCandidateBioLinesTyped(
                            repo, mediaSet, active.economy().personnel(), candidate, catalogue);
            var clippedLines = new ArrayList<String>(4);
            var fullBio = new StringBuilder();
            for (int row = 0; row < bioLines.size() && row < 4; row++) {
                String clipped = clipToWidth(bioLines.get(row).text(), 50);
                clippedLines.add(clipped);
                fullBio.append(clipped);
            }
            ui.syncTypewriter("cmd-bio:" + ui.selectedHireRole().name() + ":" + candidate.id(), fullBio.toString());
            List<String> shownLines = ui.sliceTypewriterLines(clippedLines);
            for (int row = 0; row < shownLines.size() && row < 4; row++) {
                String line = shownLines.get(row);
                if (!line.isEmpty()) {
                    if (bioLines.get(row).cp437()) {
                        CharsetBlitter.drawCp437Text6x8(canvas, charset, 10, 164 + (row * 8), 50, line, 0xF9);
                    } else {
                        CharsetBlitter.drawText6x8(canvas, charset, 10, 164 + (row * 8), 50, line, 0xF9);
                    }
                }
            }
        }
    }

    /**
     * Renders the Advisor Dialogue scene ({@code GRAFIKA/DUMA.PIC}, {@code YOU.PIC}, {@code FACES<kind>.PIC}, dialogue
     * strip, and interactive menu).
     */
    static void renderAdvisorDialogue(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture dumaBg = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.DUMA);
        dac.loadScenePaletteRange(dumaBg, SCENE_PALETTE_OFFSET, 177);
        canvas.blitOpaque(dumaBg, 0, 0, 320, 151, 0, 49, SCENE_PALETTE_OFFSET);

        IndexedPicture youPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.YOU);
        dac.loadScenePaletteRange(youPic, SCENE_PALETTE_OFFSET, 112);
        int youSrcX = active.hero() == HeroId.HERO_TWO ? 1 : 101;
        canvas.blitOpaque(youPic, youSrcX, 1, 100, 109, 217, 90, SCENE_PALETTE_OFFSET);

        int kind = ui.advisorStaffKind();
        int rank = hiredRankForKind(active.economy().personnel(), kind);
        if (rank >= 1) {
            IndexedPicture advisorSheet =
                    repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.commanderPortraitSheet(kind));
            dac.loadScenePaletteRange(advisorSheet, SCENE_PALETTE_OFFSET, 144);
            int srcX = 5 + ((rank - 1) * 106);
            canvas.blitOpaque(advisorSheet, srcX, 1, 98, 109, 5, 90, SCENE_PALETTE_OFFSET);
        }
        dac.restoreSceneFontRamps();

        TextCatalogue catalogue = ui.textCatalogue();
        String q = ui.advisorQuestionLine();
        String a1 = ui.advisorAnswerLine1();
        String a2 = ui.advisorAnswerLine2();
        boolean exchangeCp437 = ui.isAdvisorExchangeCp437();
        if (q.isEmpty() && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.Advisor adv) {
            if (adv.locked() && adv.menuNumber() == 1 && adv.replyLine() >= 1) {
                var exchange = DesktopDialogueTextCatalogue.readAdvisorStaticExchange(repo, mediaSet, adv.replyLine());
                q = exchange.question();
                a1 = exchange.answer1();
                a2 = exchange.answer2();
                exchangeCp437 = true;
            } else if (adv.menuNumber() == 2
                    && active.economy().personnel().activeQuote()
                            instanceof PersonnelView.ActiveCourseQuoteView.Quoted quoted) {
                q = catalogue.get(TextKey.ADVISOR_COURSE_CONFIRM);
                a1 = catalogue.format(TextKey.ADVISOR_COURSE_PRICE, Map.of("price", quoted.price()));
                a2 = "";
                exchangeCp437 = false;
            }
        }
        q = clipToWidth(q, 52);
        a1 = clipToWidth(a1, 51);
        a2 = clipToWidth(a2, 51);
        ui.syncTypewriter("adv:" + q + "|" + a1 + "|" + a2, q + a1 + a2);
        List<String> shown = ui.sliceTypewriterLines(List.of(q, a1, a2));
        if (!shown.get(0).isEmpty()) {
            drawDialogueLine(canvas, charset, 6, 54, 52, shown.get(0), 0xFC, exchangeCp437);
        }
        if (!shown.get(1).isEmpty()) {
            drawDialogueLine(canvas, charset, 12, 62, 51, shown.get(1), 0xF9, exchangeCp437);
        }
        if (!shown.get(2).isEmpty()) {
            drawDialogueLine(canvas, charset, 12, 70, 51, shown.get(2), 0xF9, exchangeCp437);
        }

        List<String> options =
                DesktopDialogueTextCatalogue.readAdvisorMenuOptions(repo, mediaSet, ui.advisorMenuIndex(), catalogue);
        for (int i = 0; i < 5; i++) {
            int y = 84 + ((i + 1) * 9);
            String label = i < options.size() ? options.get(i) : "";
            int colour = (i < options.size() && ui.advisorHoverRow() == (i + 1)) ? 0xFC : 0xF9;
            CharsetBlitter.drawCp437Text6x8(canvas, charset, 112, y, 16, label, colour);
        }
    }

    private static void drawDialogueLine(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int x,
            int y,
            int width,
            String text,
            int colour,
            boolean cp437) {
        if (cp437) {
            CharsetBlitter.drawCp437Text6x8(canvas, charset, x, y, width, text, colour);
        } else {
            CharsetBlitter.drawText6x8(canvas, charset, x, y, width, text, colour);
        }
    }

    private static String clipToWidth(String text, int maxChars) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text.length() > maxChars ? text.substring(0, maxChars) : text;
    }

    static boolean[] computeVisibleAdvisors(PersonnelView personnel) {
        var visible = new boolean[4];
        for (int kind = 1; kind <= 4; kind++) {
            visible[kind - 1] = isAdvisorVisible(personnel, kind);
        }
        return visible;
    }

    static String[] computeAdvisorCaptions(PersonnelView personnel, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        var captions = new String[4];
        for (int kind = 1; kind <= 4; kind++) {
            StaffRole role = DesktopDialogueTextCatalogue.staffRoleForKind(kind);
            String id = personnel.appointments().get(role);
            if (id != null) {
                captions[kind - 1] = DesktopDialogueTextCatalogue.candidateDisplayName(id, catalogue);
            } else {
                TextKey roleKey = switch (role) {
                    case PILOT -> TextKey.HOTSPOT_ROLE_PILOT;
                    case BUILDER -> TextKey.HOTSPOT_ROLE_BUILDER;
                    case FIGHTER -> TextKey.HOTSPOT_ROLE_FIGHTER;
                    case DEVELOPER -> TextKey.HOTSPOT_ROLE_DEVELOPER;
                };
                captions[kind - 1] = catalogue.get(roleKey);
            }
        }
        return captions;
    }

    static int hiredRankForKind(PersonnelView personnel, int staffKind1To4) {
        StaffRole role = DesktopDialogueTextCatalogue.staffRoleForKind(staffKind1To4);
        String id = personnel.appointments().get(role);
        if (id == null) {
            return 0;
        }
        return PersonnelCatalogue.candidate(id).grade();
    }

    static boolean isAdvisorVisible(PersonnelView personnel, int staffKind1To4) {
        StaffRole role = DesktopDialogueTextCatalogue.staffRoleForKind(staffKind1To4);
        String appointedId = personnel.appointments().get(role);
        boolean hired = appointedId != null;
        boolean awayOnCourse = personnel.candidates().stream().anyMatch(c -> c.hired() && c.role() == role && c.away());
        boolean awayOnLoan = staffKind1To4 == 4 && personnel.scientistLoanTimer() > 0;
        return AbsentStaffVisibility.isVisibleInCommandRoom(RedrawKind.WINDOW, hired, awayOnCourse, awayOnLoan);
    }

    private static void renderCommandRoomHologram(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            HeroId hero,
            CommandRoomHologramState hologram) {
        var phase = hologram.phase();
        UiScreenPictureAsset holoAsset =
                hero == HeroId.HERO_TWO ? UiScreenPictureAsset.HOLO2 : UiScreenPictureAsset.HOLO1;
        IndexedPicture holoPic = repo.readIndexedPicture(mediaSet, holoAsset);
        if (phase != CommandRoomHologramState.Phase.IRIS_CLOSE) {
            dac.loadScenePaletteRange(holoPic, SCENE_PALETTE_OFFSET, 176);
        } else {
            dac.restoreSceneFontRamps();
        }
        if (phase == CommandRoomHologramState.Phase.BEAM_RISE) {
            int topY = CommandRoomHologramState.BEAM_BASE_Y - hologram.beamHeight();
            for (int y = Math.max(49, topY); y <= CommandRoomHologramState.BEAM_BASE_Y; y++) {
                int picY = y - 49;
                if (picY >= 0 && picY < holoPic.height()) {
                    for (int x = CommandRoomHologramState.BEAM_X_MIN; x <= CommandRoomHologramState.BEAM_X_MAX; x++) {
                        canvas.setPixel(x, y, (holoPic.indexAt(x, picY) + SCENE_PALETTE_OFFSET) & 0xFF);
                    }
                }
            }
            dac.restoreSceneFontRamps();
            return;
        }

        int step = phase == CommandRoomHologramState.Phase.SPINNING
                ? CommandRoomHologramState.IRIS_MAX_STEP
                : hologram.irisStep();
        for (int n = 0; n <= step; n++) {
            copyHoloLine(
                    canvas,
                    holoPic,
                    CommandRoomHologramState.IRIS_CENTRE_X + n,
                    CommandRoomHologramState.IRIS_TOP_Y,
                    CommandRoomHologramState.IRIS_CENTRE_X,
                    CommandRoomHologramState.BEAM_BASE_Y);
            copyHoloLine(
                    canvas,
                    holoPic,
                    CommandRoomHologramState.IRIS_CENTRE_X - n,
                    CommandRoomHologramState.IRIS_TOP_Y,
                    CommandRoomHologramState.IRIS_CENTRE_X,
                    CommandRoomHologramState.BEAM_BASE_Y);
        }
        if (phase == CommandRoomHologramState.Phase.SPINNING) {
            canvas.blitOpaque(
                    holoPic,
                    VecViewportRenderer.COMMAND_ROOM_HOLO_X,
                    VecViewportRenderer.COMMAND_ROOM_HOLO_Y - 49,
                    VecViewportRenderer.COMMAND_ROOM_HOLO_W,
                    VecViewportRenderer.COMMAND_ROOM_HOLO_H,
                    VecViewportRenderer.COMMAND_ROOM_HOLO_X,
                    VecViewportRenderer.COMMAND_ROOM_HOLO_Y,
                    SCENE_PALETTE_OFFSET);
            dac.setSceneColour(VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR, 0, 56, 0);
            VectorAsset vecAsset = VectorAsset.tryOf(hologram.vecOrdinal())
                    .filter(asset -> mediaSet.findMember(asset).isPresent())
                    .orElse(VectorAsset.of(9));
            PreparedVecModel vecModel = repo.prepareVecModel(mediaSet, vecAsset);
            VecViewportRenderer.renderHologramWireframe(
                    canvas,
                    vecModel,
                    hologram.angleXThirdDeg(),
                    hologram.angleYThirdDeg(),
                    hologram.angleZThirdDeg(),
                    VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR);
        }
        dac.restoreSceneFontRamps();
    }

    private static void copyHoloLine(IndexedCanvas canvas, IndexedPicture holoPic, int x0, int y0, int x1, int y1) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;
        int x = x0;
        int y = y0;
        while (true) {
            int picY = y - 49;
            if (x >= 0 && x < holoPic.width() && picY >= 0 && picY < holoPic.height()) {
                canvas.setPixel(x, y, (holoPic.indexAt(x, picY) + SCENE_PALETTE_OFFSET) & 0xFF);
            }
            if (x == x1 && y == y1) {
                break;
            }
            int e2 = 2 * err;
            if (e2 > -dy) {
                err -= dy;
                x += sx;
            }
            if (e2 < dx) {
                err += dx;
                y += sy;
            }
        }
    }

    private static void blitCandidatePortraitStrip(IndexedCanvas canvas, IndexedPicture strip) {
        if (strip.height() <= PORTRAIT_STRIP_TOP_SRC_Y) {
            return;
        }
        // Preserve (0, 50) from FACES.PIC and blit rows 50..158 opaquely with scene palette shift 0x40.
        if (strip.width() > PORTRAIT_STRIP_TOP_SRC_X) {
            canvas.blitOpaque(
                    strip,
                    PORTRAIT_STRIP_TOP_SRC_X,
                    PORTRAIT_STRIP_TOP_SRC_Y,
                    strip.width() - PORTRAIT_STRIP_TOP_SRC_X,
                    1,
                    PORTRAIT_STRIP_TOP_DST_X,
                    PORTRAIT_STRIP_TOP_DST_Y,
                    SCENE_PALETTE_OFFSET);
        }
        int remainingRows = Math.min(PORTRAIT_STRIP_MAX_BODY_ROWS, strip.height() - PORTRAIT_STRIP_BODY_SRC_Y);
        if (remainingRows > 0) {
            canvas.blitOpaque(
                    strip,
                    PORTRAIT_STRIP_BODY_SRC_X,
                    PORTRAIT_STRIP_BODY_SRC_Y,
                    strip.width(),
                    remainingRows,
                    PORTRAIT_STRIP_BODY_DST_X,
                    PORTRAIT_STRIP_BODY_DST_Y,
                    SCENE_PALETTE_OFFSET);
        }
    }

    private static void drawAdvisorIfVisible(
            IndexedCanvas canvas, IndexedPicture mainFacePic, PersonnelView personnel, int staffKind) {
        if (!isAdvisorVisible(personnel, staffKind)) {
            return;
        }
        int rank = Math.clamp(hiredRankForKind(personnel, staffKind), 1, 3);
        switch (staffKind) {
            case 1 -> blitAdvisor(canvas, mainFacePic, PILOT_ADVISOR_SPRITE, rank);
            case 2 -> blitAdvisor(canvas, mainFacePic, BUILDER_ADVISOR_SPRITE, rank);
            case 3 -> blitAdvisor(canvas, mainFacePic, FIGHTER_ADVISOR_SPRITE, rank);
            case 4 -> blitAdvisor(canvas, mainFacePic, DEVELOPER_ADVISOR_SPRITE, rank);
            default -> {}
        }
    }

    private static void blitAdvisor(
            IndexedCanvas canvas, IndexedPicture mainFacePic, AdvisorSpriteSpec sprite, int rank1To3) {
        canvas.blitKeyed(
                mainFacePic,
                sprite.srcXForRank(rank1To3),
                sprite.srcY(),
                sprite.width(),
                sprite.height(),
                sprite.dstX(),
                sprite.dstY(),
                SCENE_PALETTE_OFFSET,
                SCENE_PALETTE_OFFSET);
    }

    private static void renderAmbientRoomLights(
            IndexedCanvas canvas, MediaRoleRepository repo, AdmittedMediaSet mediaSet, DesktopUiState ui) {
        IndexedPicture mainA5 = repo.readIndexedPicture(
                mediaSet, DesktopSceneAnimations.COMMAND_ROOM_RADAR_DEF.grid().asset());
        DesktopSceneAnimations.COMMAND_ROOM_RADAR_DEF.blitFrame(canvas, mainA5, ui.commandRoomRadarFrame());
        DesktopSceneAnimations.COMMAND_ROOM_MONITOR_DEF.blitFrame(canvas, mainA5, ui.commandRoomMonitorFrame());
        int step = ui.commandRoomLeftLightStep();
        for (int i = 0; i < LEFT_CONSOLE_LIGHTS.length; i++) {
            int val = SCENE_PALETTE_OFFSET
                    + (((step * 37) + (i * 19)) % DesktopSceneAnimations.COMMAND_ROOM_LEFT_LIGHT_CYCLE_STEPS);
            canvas.setPixel(LEFT_CONSOLE_LIGHTS[i][0], LEFT_CONSOLE_LIGHTS[i][1], val);
        }
        int togglePhase = ui.commandRoomToggleLightPhase();
        for (int i = 0; i < TOGGLE_CONSOLE_LIGHTS.length; i++) {
            boolean alt = ((togglePhase + i) & 1) == 0;
            canvas.setPixel(TOGGLE_CONSOLE_LIGHTS[i][0], TOGGLE_CONSOLE_LIGHTS[i][1], alt ? 0x70 : 0x82);
        }
    }

    private static void renderAmbientBuilderDoor(
            IndexedCanvas canvas, MediaRoleRepository repo, AdmittedMediaSet mediaSet, DesktopUiState ui) {
        int frame = ui.commandRoomBuilderDoorFrame();
        if (frame <= 0) {
            return;
        }
        IndexedPicture mainA4 = repo.readIndexedPicture(
                mediaSet,
                DesktopSceneAnimations.COMMAND_ROOM_BUILDER_DOOR_DEF.grid().asset());
        DesktopSceneAnimations.COMMAND_ROOM_BUILDER_DOOR_DEF.blitFrame(canvas, mainA4, frame);
    }

    private static PersonnelView.CandidateView selectedCandidateView(PersonnelView personnel, DesktopUiState ui) {
        if (ui.selectedCandidateId().isEmpty()) {
            return null;
        }
        for (var c : personnel.candidates()) {
            if (c.id().equals(ui.selectedCandidateId())) {
                return c;
            }
        }
        return null;
    }

    private static int selectedCandidateRankIndex(PersonnelView personnel, StaffRole role, DesktopUiState ui) {
        if (ui.selectedCandidateId().isEmpty()) {
            return -1;
        }
        int idx = 0;
        for (var c : personnel.candidates()) {
            if (c.role() == role) {
                if (c.id().equals(ui.selectedCandidateId())) {
                    return idx;
                }
                idx++;
            }
        }
        return -1;
    }
}
