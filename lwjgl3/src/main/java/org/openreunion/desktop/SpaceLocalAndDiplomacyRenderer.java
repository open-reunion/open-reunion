package org.openreunion.desktop;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.SpaceLocalView;

/**
 * Composites Space Local Bar, Alien Talk, Alien Cutscenes, and Scene 10 prisoner intro into the canonical
 * {@code 320x200} indexed canvas.
 */
final class SpaceLocalAndDiplomacyRenderer {
    private static final int[] ALIEN_TALK_PORTRAITS_1_TO_10 = {2, 2, 2, 2, 4, 3, 5, 4, 6, 11};

    private SpaceLocalAndDiplomacyRenderer() {}

    /**
     * Renders the Space Local Bar ({@code KOCSMA.PIC}, {@code PIRATES.PIC}, {@code KOCSMAAN.PIC}) and patron dialogue
     * ({@code BESZED*.PIC}, {@code KOCSMB*}, {@code ALIEN*}).
     */
    static void renderSpaceLocal(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        SpaceLocalView local = active.economy().spaceLocal();
        if (local.pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active offer) {
            renderSpaceLocalDialogue(canvas, dac, repo, mediaSet, charset, offer, ui);
            return;
        }
        IndexedPicture barPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.KOCSMA);
        dac.loadScenePaletteRange(barPic, 0x40, 176);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(barPic, 0, 0, 320, 151, 0, 49, 0x40);

        IndexedPicture piratesPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.PIRATES);
        IndexedPicture kocsAnim = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.KOCSMAAN);
        var states = new int[11];
        var timerZero = new boolean[11];
        for (int actorIdx = 1; actorIdx <= 10; actorIdx++) {
            LocalActor actor = LocalActor.fromIndex(actorIdx);
            states[actorIdx] = availabilityState(local, actor);
            timerZero[actorIdx] = isJobTimerZero(local, actor);
        }

        for (int actorIdx = 9; actorIdx >= 1; actorIdx--) {
            if ((states[actorIdx] == 2 || states[actorIdx] == 3) && timerZero[actorIdx]) {
                drawBarPatronOverlay(canvas, piratesPic, actorIdx);
            }
        }
        drawBarAnim(canvas, kocsAnim, ui, 0);
        drawBarAnim(canvas, kocsAnim, ui, 1);
        if ((states[10] == 2 || states[10] == 3) && timerZero[10]) {
            drawBarPatronOverlay(canvas, piratesPic, 10);
        }
        if (states[10] != 2 || !timerZero[10]) {
            drawBarAnim(canvas, kocsAnim, ui, 2);
        }
        drawBarAnim(canvas, kocsAnim, ui, 3);
        if (states[9] != 2 || !timerZero[9]) {
            drawBarAnim(canvas, kocsAnim, ui, 4);
        }
        drawBarAnim(canvas, kocsAnim, ui, 5);
        drawBarAnim(canvas, kocsAnim, ui, 6);
        if (states[7] != 2 || !timerZero[7]) {
            drawBarAnim(canvas, kocsAnim, ui, 7);
        }
        if (states[3] != 2 || !timerZero[3]) {
            drawBarAnim(canvas, kocsAnim, ui, 8);
        }
    }

    static boolean[] barPatronsVisible(SpaceLocalView local) {
        var visible = new boolean[10];
        for (int idx = 1; idx <= 10; idx++) {
            if (idx == 8) {
                visible[idx - 1] = false;
                continue;
            }
            LocalActor actor = LocalActor.fromIndex(idx);
            int state = availabilityState(local, actor);
            visible[idx - 1] = (state == 0 || state == 2) && isJobTimerZero(local, actor);
        }
        return visible;
    }

    static String[] barPatronCaptions(SpaceLocalView local, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        var names = new String[10];
        for (int idx = 1; idx <= 10; idx++) {
            names[idx - 1] = DesktopDialogueTextCatalogue.barPatronName(
                    LocalActor.fromIndex(idx), local.localFlags(), textCatalogue);
        }
        return names;
    }

    /**
     * Renders Alien Talk ({@code PICS/ATVEZETO.PIC}, {@code SZEK2.PIC}, {@code SAJAT<hero>.PIC}, {@code ALIEN2.PIC},
     * and {@code .AT} dialogue).
     */
    static void renderAlienTalk(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        if (!(active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk)) {
            canvas.fillRect(0, 49, 320, 151, 0x40);
            return;
        }
        IndexedPicture bg = repo.readIndexedPicture(mediaSet, DiplomacyScenePictureAsset.ATVEZETO);
        dac.loadScenePaletteRange(bg, 0x40, 176);
        canvas.blitOpaque(bg, 0, 0, 320, 151, 0, 49, 0x40);

        int portraitIdx = (talk.talkId() >= 1 && talk.talkId() <= ALIEN_TALK_PORTRAITS_1_TO_10.length)
                ? ALIEN_TALK_PORTRAITS_1_TO_10[talk.talkId() - 1]
                : 2;
        IndexedPicture szek = repo.readIndexedPicture(mediaSet, DiplomacyScenePictureAsset.chair(portraitIdx));
        canvas.blitOpaque(szek, 1, 1, 106, 80, 115, 50, 0x40);

        DiplomacyScenePictureAsset heroPicAsset = active.hero() == HeroId.HERO_TWO
                ? DiplomacyScenePictureAsset.SAJAT2
                : DiplomacyScenePictureAsset.SAJAT1;
        IndexedPicture sajat = repo.readIndexedPicture(mediaSet, heroPicAsset);
        canvas.blitOpaque(sajat, 1, 1, 65, 80, 23, 50, 0x40);

        IndexedPicture alienFace = repo.readIndexedPicture(mediaSet, AlienPictureAsset.portrait(portraitIdx));
        dac.loadScenePaletteRange(alienFace, 0xB0, 64);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(alienFace, 2, 1, 95, 149, 224, 50, 0xB0);

        canvas.fillRect(6, 134, 216, 63, 0x40);
        if (talk.locked()) {
            String rawReply = DesktopDialogueTextCatalogue.readAlienTalkReplyText(
                    repo, mediaSet, talk.talkId(), talk.replyLine());
            List<String> lines = DesktopDialogueTextCatalogue.wrapLines(rawReply, 36, 7);
            ui.syncTypewriter("atalk:" + talk.talkId() + ":" + talk.replyLine(), String.join("", lines));
            List<String> shownLines = ui.sliceTypewriterLines(lines);
            for (int r = 0; r < shownLines.size(); r++) {
                String line = shownLines.get(r);
                if (!line.isEmpty()) {
                    CharsetBlitter.drawCp437Text6x8(canvas, charset, 6, 134 + (r * 9), 36, line, 0xF9);
                }
            }
        } else {
            List<String> opts = DesktopDialogueTextCatalogue.readAlienTalkMenuOptionTexts(
                    repo, mediaSet, talk.talkId(), talk.questions());
            List<DesktopDialogueTextCatalogue.WrappedOptionRow> rows =
                    DesktopDialogueTextCatalogue.wrapOptionRows(opts, 36, 7);
            int hoveredOption = (ui.alienTalkHoverRow() >= 1 && ui.alienTalkHoverRow() <= rows.size())
                    ? rows.get(ui.alienTalkHoverRow() - 1).optionIndex()
                    : 0;
            for (int r = 0; r < Math.min(7, rows.size()); r++) {
                DesktopDialogueTextCatalogue.WrappedOptionRow row = rows.get(r);
                int colour = (hoveredOption > 0 && row.optionIndex() == hoveredOption) ? 0xFC : 0xF9;
                CharsetBlitter.drawCp437Text6x8(canvas, charset, 6, 134 + (r * 9), 36, row.text(), colour);
            }
        }
    }

    /**
     * Renders full-screen Alien Cutscenes ({@code PICS/PIC1.PIC} + {@code MAIN10.ANI}, {@code PIC2.PIC},
     * {@code PIC3.PIC}, and {@code PIC4..7, 9.PIC}).
     */
    static void renderAlienScene(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CampaignView campaign,
            DesktopUiState ui) {
        int scene = campaign instanceof CampaignView.Active active
                ? active.economy().diplomacy().activeAlienScene()
                : 1;
        if (scene == 9 && mediaSet.findMember(DiplomacyScenePictureAsset.PIC9).isPresent()) {
            IndexedPicture bg = repo.readIndexedPicture(mediaSet, DiplomacyScenePictureAsset.PIC9);
            dac.loadCutscenePalette(bg);
            canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0x40);
            CommandRoomAnimAsset animAsset =
                    ui.scene9Phase() == 0 ? CommandRoomAnimAsset.of(8) : CommandRoomAnimAsset.of(9);
            if (mediaSet.findMember(animAsset).isPresent()) {
                List<IndexedPicture> frames = repo.readAnimFrames(mediaSet, animAsset);
                if (!frames.isEmpty()) {
                    IndexedPicture frame = frames.get(Math.clamp(ui.alienSceneFrame(), 0, frames.size() - 1));
                    canvas.blitOpaque(
                            frame,
                            0,
                            0,
                            Math.min(frame.width(), IndexedCanvas.WIDTH),
                            Math.min(frame.height(), IndexedCanvas.HEIGHT),
                            0,
                            0,
                            0x40);
                }
            }
            return;
        }
        if (scene >= 4 && scene <= 8) {
            Optional<DiplomacyScenePictureAsset> sceneAsset = DiplomacyScenePictureAsset.tryScene(scene)
                    .filter(asset -> mediaSet.findMember(asset).isPresent());
            if (sceneAsset.isPresent()) {
                IndexedPicture bg = repo.readIndexedPicture(mediaSet, sceneAsset.get());
                dac.loadCutscenePalette(bg);
                canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0x40);
                return;
            }
        }
        if (scene == 3 && mediaSet.findMember(DiplomacyScenePictureAsset.PIC3).isPresent()) {
            IndexedPicture bg = repo.readIndexedPicture(mediaSet, DiplomacyScenePictureAsset.PIC3);
            dac.loadCutscenePalette(bg);
            canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0x40);
            return;
        }
        if (scene == 2 && mediaSet.findMember(DiplomacyScenePictureAsset.PIC2).isPresent()) {
            IndexedPicture bg = repo.readIndexedPicture(mediaSet, DiplomacyScenePictureAsset.PIC2);
            dac.loadCutscenePalette(bg);
            canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0x40);
            CommandRoomAnimAsset main14 = CommandRoomAnimAsset.of(14);
            if (mediaSet.findMember(main14).isPresent()) {
                List<IndexedPicture> frames = repo.readAnimFrames(mediaSet, main14);
                if (!frames.isEmpty()) {
                    IndexedPicture frame = frames.get(Math.clamp(ui.alienSceneFrame(), 0, frames.size() - 1));
                    canvas.blitOpaque(
                            frame,
                            0,
                            0,
                            Math.min(frame.width(), IndexedCanvas.WIDTH),
                            Math.min(frame.height(), IndexedCanvas.HEIGHT),
                            0,
                            0,
                            0x40);
                }
            }
            return;
        }
        IndexedPicture bg = repo.readIndexedPicture(mediaSet, DiplomacyScenePictureAsset.PIC1);
        dac.loadCutscenePalette(bg);
        canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0x40);

        List<IndexedPicture> frames = repo.readAnimFrames(mediaSet, CommandRoomAnimAsset.of(10));
        if (!frames.isEmpty()) {
            IndexedPicture frame = frames.get(ui.alienSceneFrame() % frames.size());
            canvas.blitOpaque(frame, 0, 0, frame.width(), frame.height(), 0, 0, 0x40);
        }
    }

    /**
     * Renders full-screen Scene 10 ({@code PICS/PIC10.PIC} cropped {@code 320x200} + {@code ANIM/MAIN13.ANI} 41 frames)
     * for Talk 6.
     */
    static void renderPrisonerIntroScene10(
            IndexedCanvas canvas, VgaDac dac, MediaRoleRepository repo, AdmittedMediaSet mediaSet, DesktopUiState ui) {
        IndexedPicture bg = repo.readIndexedPicture(mediaSet, DiplomacyScenePictureAsset.PIC10);
        dac.loadCutscenePalette(bg);
        canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0x40);

        CommandRoomAnimAsset main13 = CommandRoomAnimAsset.of(13);
        if (mediaSet.findMember(main13).isPresent()) {
            List<IndexedPicture> frames = repo.readAnimFrames(mediaSet, main13);
            if (!frames.isEmpty()) {
                IndexedPicture frame = frames.get(Math.clamp(ui.prisonerIntroFrame(), 0, frames.size() - 1));
                canvas.blitOpaque(
                        frame,
                        0,
                        0,
                        Math.min(frame.width(), IndexedCanvas.WIDTH),
                        Math.min(frame.height(), IndexedCanvas.HEIGHT),
                        0,
                        0,
                        0x40);
            }
        }
    }

    private static void renderSpaceLocalDialogue(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            SpaceLocalView.PendingOfferView.Active offer,
            DesktopUiState ui) {
        LocalActor actor = offer.actor();
        int actorIdx = actor.actorIndex();
        if (actor == LocalActor.BARTENDER) {
            IndexedPicture bg2 = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.BESZED2);
            dac.loadScenePaletteRange(bg2, 0x40, 176);
            canvas.blitOpaque(bg2, 0, 0, 320, 151, 0, 49, 0x40);
        } else {
            IndexedPicture bg1 = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.BESZED);
            dac.loadScenePaletteRange(bg1, 0x40, 176);
            canvas.blitOpaque(bg1, 0, 0, 320, 151, 0, 49, 0x40);
            Optional<AlienPictureAsset> patronAsset = AlienPictureAsset.tryBarPatron(actorIdx)
                    .filter(asset -> mediaSet.findMember(asset).isPresent());
            if (patronAsset.isPresent()) {
                IndexedPicture sil = repo.readIndexedPicture(mediaSet, patronAsset.get());
                canvas.blitKeyed(sil, 1, 1, 79, 76, 77, 49, 0x40, 0x40);
            }
        }
        int portraitNum = DesktopDialogueTextCatalogue.barPortraitNumber(actorIdx);
        IndexedPicture alienFace = repo.readIndexedPicture(mediaSet, AlienPictureAsset.portrait(portraitNum));
        dac.loadScenePaletteRange(alienFace, 0xB0, 64);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(alienFace, 1, 1, 95, 143, 224, 50, 0xB0);

        canvas.fillRect(6, 134, 216, 63, 0x40);
        if (offer.replied()) {
            String formatted;
            boolean cp437;
            if (actor == LocalActor.SPY && offer.replyLine() >= 10 && offer.replyLine() <= 13) {
                TextKey offerKey = offer.replyVariant() == 0
                        ? TextKey.COMMON_SPACE_LOCAL_OFFER_A
                        : TextKey.COMMON_SPACE_LOCAL_OFFER_B;
                formatted = ui.textCatalogue().format(offerKey, Map.of("price", offer.offerPrice()));
                cp437 = false;
            } else {
                String rawReply =
                        DesktopDialogueTextCatalogue.readLocalReplyText(repo, mediaSet, actorIdx, offer.replyLine());
                formatted = offer.offerPrice() > 0 && rawReply.contains("<")
                        ? rawReply.replaceAll("<[^>]+>", Long.toString(offer.offerPrice()))
                        : rawReply;
                cp437 = true;
            }
            List<String> lines = DesktopDialogueTextCatalogue.wrapLines(formatted, 36, 7);
            ui.syncTypewriter(
                    "bar:" + actorIdx + ":" + offer.replyLine() + ":" + offer.offerPrice(), String.join("", lines));
            List<String> shownLines = ui.sliceTypewriterLines(lines);
            for (int r = 0; r < shownLines.size(); r++) {
                String line = shownLines.get(r);
                if (!line.isEmpty()) {
                    if (cp437) {
                        CharsetBlitter.drawCp437Text6x8(canvas, charset, 6, 134 + (r * 9), 36, line, 0xF9);
                    } else {
                        CharsetBlitter.drawText6x8(canvas, charset, 6, 134 + (r * 9), 36, line, 0xF9);
                    }
                }
            }
        } else {
            List<String> opts =
                    DesktopDialogueTextCatalogue.readLocalMenuOptionTexts(repo, mediaSet, actorIdx, offer.questions());
            List<DesktopDialogueTextCatalogue.WrappedOptionRow> rows =
                    DesktopDialogueTextCatalogue.wrapOptionRows(opts, 36, 7);
            int hoveredOption = (ui.barHoverRow() >= 1 && ui.barHoverRow() <= rows.size())
                    ? rows.get(ui.barHoverRow() - 1).optionIndex()
                    : 0;
            for (int r = 0; r < Math.min(7, rows.size()); r++) {
                DesktopDialogueTextCatalogue.WrappedOptionRow row = rows.get(r);
                int colour = (hoveredOption > 0 && row.optionIndex() == hoveredOption) ? 0xFC : 0xF9;
                CharsetBlitter.drawCp437Text6x8(canvas, charset, 6, 134 + (r * 9), 36, row.text(), colour);
            }
        }
    }

    private static void drawBarPatronOverlay(IndexedCanvas canvas, IndexedPicture piratesPic, int actorIdx) {
        switch (actorIdx) {
            case 2 -> canvas.blitKeyed(piratesPic, 135, 1, 45, 93, 236, 89, 0x40, 0x40);
            case 3 -> canvas.blitKeyed(piratesPic, 105, 1, 28, 97, 258, 61, 0x40, 0x40);
            case 5 -> canvas.blitKeyed(piratesPic, 182, 1, 92, 69, 75, 131, 0x40, 0x40);
            case 7 -> canvas.blitKeyed(piratesPic, 1, 1, 56, 118, 163, 82, 0x40, 0x40);
            case 9 -> canvas.blitKeyed(piratesPic, 182, 71, 69, 68, 106, 54, 0x40, 0x40);
            case 10 -> canvas.blitKeyed(piratesPic, 276, 2, 40, 36, 199, 50, 0x40, 0x40);
            default -> {}
        }
    }

    private static void drawBarAnim(IndexedCanvas canvas, IndexedPicture kocsAnim, DesktopUiState ui, int index) {
        DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS
                .get(index)
                .blitFrame(canvas, kocsAnim, ui.spaceLocalFrameIndex(index));
    }

    static int availabilityState(SpaceLocalView local, LocalActor actor) {
        return local.availability().getOrDefault(actor, 1);
    }

    private static boolean isJobTimerZero(SpaceLocalView local, LocalActor actor) {
        for (SpaceLocalView.LocalJobView job : local.activeJobs()) {
            if (job.actor() == actor && job.timerHours() > 0) {
                return false;
            }
        }
        return true;
    }
}
