package org.openreunion.desktop;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.InfoPictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.asset.VectorAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VecViewportRenderer;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;

/**
 * Composites {@code 320x200} Research-Design and Info-Buy scenes strictly via {@link IndexedCanvas}, {@link VgaDac},
 * {@link VecViewportRenderer}, and {@link CharsetBlitter}.
 */
final class ResearchAndManufacturingRenderer {
    private static final ResearchDiscipline[] DEV_SKILL_KEYS = {
        ResearchDiscipline.MATHEMATICS,
        ResearchDiscipline.PHYSICS,
        ResearchDiscipline.ELECTRONICS,
        ResearchDiscipline.ARTIFICIAL_INTELLIGENCE
    };
    private static final int[] DEV_SKILL_X = {136, 203, 259, 296};
    private static final int RESEARCH_PHYSICS_Y_GLYPH_X = 163;
    private static final int RESEARCH_PHYSICS_LABEL_Y = 188;
    private static final int[] ORE_Y = {142, 151, 160};
    private static final TextKey[] ORE_LABEL_KEYS = {
        TextKey.INFOBUY_ORE_DT,
        TextKey.INFOBUY_ORE_EN,
        TextKey.INFOBUY_ORE_KR,
        TextKey.INFOBUY_ORE_LP,
        TextKey.INFOBUY_ORE_RN,
        TextKey.INFOBUY_ORE_TX
    };

    private ResearchAndManufacturingRenderer() {}

    /**
     * Renders Research-Design ({@code GRAFIKA/RESEARCH.PIC}, {@code GRAFIKA/CDS.PIC}, ascending completion readout,
     * disciplines, and developer strip).
     */
    static void renderResearch(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        TextCatalogue textCatalogue = ui.textCatalogue();
        IndexedPicture researchPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.RESEARCH);
        dac.loadScenePaletteRange(researchPic, 0x40, 177);
        canvas.blitOpaque(researchPic, 0, 0, 320, 151, 0, 49, 0x40);
        patchResearchPhysicsLabelTypo(canvas, charset);

        IndexedPicture cdsPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.CDS);
        dac.loadScenePaletteRange(cdsPic, 0x40, 32);

        SurveyUiState survey = ui.survey();
        var research = active.economy().research();
        List<ResearchProjectView> projects = research.projects();
        var inventions = catalogue.inventions();

        for (int idx = 0; idx < 35 && idx < projects.size(); idx++) {
            ResearchProjectView proj = projects.get(idx);
            ResearchKnowledge state = proj.knowledge();
            if (state == ResearchKnowledge.UNKNOWN) {
                continue;
            }
            int frame = survey.researchTileFrame(idx + 1, proj, research.developerAvailable());
            int tileRow = frame / 10;
            int tileCol = frame % 10;
            int dstX = (idx % 5) * 32;
            int dstY = ((idx / 5) * 16) + 53;
            canvas.blitOpaque(cdsPic, tileCol * 32, tileRow * 16, 31, 14, dstX, dstY, 0x40);
        }

        int selIdx = survey.researchSelectedSlot() - 1;
        ResearchProjectView selectedProj = selIdx >= 0 && selIdx < projects.size() ? projects.get(selIdx) : null;
        if (selectedProj != null) {
            boolean activeProject = selectedProj.knowledge() == ResearchKnowledge.DEVELOPING
                    || selectedProj.knowledge() == ResearchKnowledge.ANALYSING;
            int x = (selIdx % 5) * 32 + 26;
            int y = (selIdx / 5) * 16 + (activeProject ? 55 : 64);
            int colour = switch (survey.researchMarker()) {
                case RESET -> activeProject ? 0x41 : 0x50;
                case BRIGHT -> 0x50;
                case DIM -> 0x41;
            };
            canvas.drawHorizontalLine(x, x + 1, y, colour);
        }

        // Developer activity indicator sprites (OFF/ON + LED) from CDS.PIC row y=79
        boolean activeWorking = !research.activeInventionId().isEmpty() && research.developerAvailable();
        canvas.blitOpaque(cdsPic, activeWorking ? 18 : 0, 79, 11, 5, 76, 170, 0x40);
        canvas.blitOpaque(cdsPic, activeWorking ? 30 : 12, 79, 5, 5, 149, 170, 0x40);

        dac.restoreSceneFontRamps();

        boolean maskedDevice = selectedProj != null
                && "hyperspace-drive".equals(selectedProj.inventionId())
                && !research.deviceRevealed();
        boolean knownSelected =
                selectedProj != null && selectedProj.knowledge() != ResearchKnowledge.UNKNOWN && !maskedDevice;
        String projTitle = knownSelected
                ? DesktopResearchAndLogTextCatalogue.inventionResearchName(
                        catalogue, selectedProj.inventionId(), textCatalogue)
                : textCatalogue.get(TextKey.RESEARCH_UNKNOWN);
        String stateText = knownSelected ? formatKnowledgeLabel(selectedProj.knowledge(), textCatalogue) : "";

        CharsetBlitter.drawText6x8(
                canvas, charset, 190, 76, 18, textCatalogue.get(TextKey.RESEARCH_PROJECT_NAME_LABEL), 0xF9);
        CharsetBlitter.drawText6x8(canvas, charset, 200, 88, 16, projTitle, 0xF9);
        CharsetBlitter.drawText6x8(canvas, charset, 190, 100, 18, stateText, 0xF9);

        // Active projects print "No developer" or ascending completion percentage while a developer is hired.
        String progressLine = "";
        if (selectedProj != null
                && (selectedProj.knowledge() == ResearchKnowledge.DEVELOPING
                        || selectedProj.knowledge() == ResearchKnowledge.ANALYSING)) {
            progressLine = research.developerHiredWithExperience()
                    ? textCatalogue.format(
                            TextKey.RESEARCH_COMPLETED_PERCENT, Map.of("percent", selectedProj.completedPercent()))
                    : textCatalogue.get(TextKey.RESEARCH_NO_DEVELOPER);
        }
        CharsetBlitter.drawText6x8(canvas, charset, 190, 112, 18, progressLine, 0xF9);

        canvas.fillRect(189, 139, 114, 20, 0x40);
        if (knownSelected && selIdx < inventions.size()) {
            var req = inventions.get(selIdx).research().requiredSkills();
            CharsetBlitter.drawText6x8(
                    canvas, charset, 189, 139, 6, textCatalogue.get(TextKey.RESEARCH_SKILL_MATHS), 0xF9);
            CharsetBlitter.drawText6x8(canvas, charset, 224, 139, 1, Integer.toString(req.mathematics()), 0xFC);
            CharsetBlitter.drawText6x8(
                    canvas, charset, 235, 139, 8, textCatalogue.get(TextKey.RESEARCH_SKILL_PHYSICS), 0xF9);
            CharsetBlitter.drawText6x8(canvas, charset, 282, 139, 1, Integer.toString(req.physics()), 0xFC);
            CharsetBlitter.drawText6x8(
                    canvas, charset, 189, 149, 6, textCatalogue.get(TextKey.RESEARCH_SKILL_ELTEC), 0xF9);
            CharsetBlitter.drawText6x8(canvas, charset, 224, 149, 1, Integer.toString(req.electronics()), 0xFC);
            CharsetBlitter.drawText6x8(
                    canvas, charset, 235, 149, 8, textCatalogue.get(TextKey.RESEARCH_SKILL_AI), 0xF9);
            CharsetBlitter.drawText6x8(
                    canvas, charset, 282, 149, 1, Integer.toString(req.artificialIntelligence()), 0xFC);
        }

        String devName =
                DesktopDialogueTextCatalogue.hiredDeveloperName(active.economy().personnel(), textCatalogue);
        boolean hasDev = !devName.isEmpty();
        CharsetBlitter.drawText6x8(
                canvas, charset, 8, 188, 14, hasDev ? devName : textCatalogue.get(TextKey.RESEARCH_NO_DEVELOPER), 0xF9);
        var skills = active.economy().personnel().developerSkills();
        for (int k = 0; k < 4; k++) {
            String val = hasDev ? Integer.toString(skills.getOrDefault(DEV_SKILL_KEYS[k], 0)) : "-";
            CharsetBlitter.drawText6x8(canvas, charset, DEV_SKILL_X[k], 188, 1, val, 0xF9);
        }
    }

    /** Replaces the baked 'i' typo in {@code GRAFIKA/RESEARCH.PIC} ("Phisics:") with 'y' ("Physics:") at runtime. */
    private static void patchResearchPhysicsLabelTypo(IndexedCanvas canvas, CharsetGlyphSheet charset) {
        CharsetGlyphSheet.GlyphRegion glyphY = charset.glyphRegionFor('y');
        for (int row = 0; row < CharsetGlyphSheet.GLYPH_HEIGHT; row++) {
            int dstY = RESEARCH_PHYSICS_LABEL_Y + row;
            for (int col = 0; col < CharsetGlyphSheet.GLYPH_WIDTH; col++) {
                int rawPx = charset.rawPixelAt(glyphY.srcX() + col, glyphY.srcY() + row);
                int canvasColour = switch (rawPx) {
                    case 1 -> 0x60;
                    case 2 -> 0x61;
                    default -> 0x40;
                };
                canvas.setPixel(RESEARCH_PHYSICS_Y_GLYPH_X + col, dstY, canvasColour);
            }
        }
    }

    /** Renders the 3D vector viewport, product list, and buy quantity editor on {@code GRAFIKA/INFO.PIC}. */
    static void renderInfoBuy(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        TextCatalogue textCatalogue = ui.textCatalogue();
        IndexedPicture infoPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.INFO);
        dac.loadScenePaletteRange(infoPic, 0x40, 177);
        canvas.blitOpaque(infoPic, 0, 0, 320, 151, 0, 49, 0x40);

        SurveyUiState survey = ui.survey();
        List<ManufacturingEntryView> unlocked = survey.availableProducts(active.economy());
        ManufacturingEntryView selected = unlocked.isEmpty()
                ? null
                : unlocked.get(Math.clamp(survey.infoBuySelectedIndex(), 0, unlocked.size() - 1));
        boolean editing = active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open;

        if (survey.isInfoBuyListMode()) {
            IndexedPicture selectPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.SELECT);
            dac.loadScenePaletteRange(selectPic, 0x40, 32);
            canvas.blitOpaque(selectPic, 0, 0, 126, 126, 0, 49, 0x40);
        } else if (selected != null) {
            int ord = DesktopResearchAndLogTextCatalogue.inventionOrdinal(catalogue, selected.inventionId());
            VectorAsset vecAsset = VectorAsset.of(ord);
            if (!survey.wireframe()) {
                survey.viewport()
                        .render(canvas, dac, repo.prepareInfoBuyModel(mediaSet, vecAsset), ord, survey.vecSpinTick());
            } else {
                VecViewportRenderer.renderWireframe(
                        canvas,
                        repo.prepareVecModel(mediaSet, vecAsset),
                        VecViewportRenderer.INFO_BUY_VIEWPORT_X,
                        VecViewportRenderer.INFO_BUY_VIEWPORT_Y,
                        VecViewportRenderer.INFO_BUY_VIEWPORT_W,
                        VecViewportRenderer.INFO_BUY_VIEWPORT_H,
                        survey.vecYawRadians(),
                        survey.vecPitchRadians(),
                        0x40,
                        0x42,
                        0x44,
                        0x46);
            }
        }

        boolean showPicture = selected != null && survey.isInfoBuyShowPicture() && !editing;
        if (showPicture) {
            int ord = DesktopResearchAndLogTextCatalogue.inventionOrdinal(catalogue, selected.inventionId());
            IndexedPicture itemPic = repo.readIndexedPicture(mediaSet, InfoPictureAsset.of(ord));
            dac.loadScenePaletteRange(itemPic, 0x60, 96);
            canvas.blitOpaque(itemPic, 6, 6, 180, 115, 134, 55, 0x60);
        } else {
            canvas.fillRect(134, 55, 180, 115, 0x40);
        }

        dac.restoreSceneFontRamps();

        if (survey.isInfoBuyListMode()) {
            int top = Math.clamp(survey.infoBuyListTop(), 0, Math.max(0, unlocked.size() - 1));
            for (int r = 0; r < 13 && top + r < unlocked.size(); r++) {
                int entryIdx = top + r;
                ManufacturingEntryView item = unlocked.get(entryIdx);
                int ord = DesktopResearchAndLogTextCatalogue.inventionOrdinal(catalogue, item.inventionId());
                String title = DesktopResearchAndLogTextCatalogue.readInventionText(repo, mediaSet, ord, textCatalogue)
                        .title();
                int colour =
                        entryIdx == Math.clamp(survey.infoBuySelectedIndex(), 0, unlocked.size() - 1) ? 0xFC : 0xF9;
                CharsetBlitter.drawCp437Text6x8(canvas, charset, 16, 55 + (r * 9), 16, title, colour);
            }
        }

        if (!showPicture && selected != null) {
            int ord = DesktopResearchAndLogTextCatalogue.inventionOrdinal(catalogue, selected.inventionId());
            var infoText = DesktopResearchAndLogTextCatalogue.readInventionText(repo, mediaSet, ord, textCatalogue);
            CharsetBlitter.drawCp437Text6x8(canvas, charset, 136, 59, 29, infoText.title(), 0xF4);
            for (int i = 0; i < infoText.descriptionLines().size() && i < 6; i++) {
                CharsetBlitter.drawCp437Text6x8(
                        canvas,
                        charset,
                        136,
                        71 + (i * 10),
                        29,
                        infoText.descriptionLines().get(i),
                        0xF1);
            }
            long[] perPieceOres = DesktopResearchAndLogTextCatalogue.recipeOres(catalogue, selected.recipeId());
            int existingQueue = editing
                    ? ((ActiveManufacturingEditorView.Open)
                                    active.economy().manufacturing().editor())
                            .existingQueue()
                    : 0;
            int qtyForOres = editing
                    ? Math.max(
                            1,
                            ((ActiveManufacturingEditorView.Open)
                                            active.economy().manufacturing().editor())
                                    .stagedQuantity())
                    : 1;
            String oreHdr = textCatalogue.formatPlural(
                    TextKey.INFOBUY_ORE_NEEDED_ONE, TextKey.INFOBUY_ORE_NEEDED_OTHER, qtyForOres);
            CharsetBlitter.drawText6x8(canvas, charset, 136, 132, 29, oreHdr, 0xF4);
            renderOreCostGrid(
                    canvas,
                    charset,
                    perPieceOres,
                    homeOres(active),
                    qtyForOres,
                    existingQueue,
                    editing,
                    survey,
                    textCatalogue);
        } else if (!showPicture) {
            CharsetBlitter.drawText6x8(
                    canvas, charset, 136, 59, 29, textCatalogue.get(TextKey.INFOBUY_NO_PRODUCTS), 0xF4);
        }

        if (selected != null) {
            int shownQty = editing
                    ? ((ActiveManufacturingEditorView.Open)
                                    active.economy().manufacturing().editor())
                            .stagedQuantity()
                    : selected.queue();
            if (editing || shownQty > 0) {
                int timeRemaining = estimateTimeRemaining(
                        selected, active.economy().manufacturing().productionRate(), shownQty);
                long totalPrice = (long) shownQty * selected.unitPrice();
                CharsetBlitter.drawText6x8(
                        canvas, charset, 14, 180, 15, textCatalogue.get(TextKey.INFOBUY_BOUGHT_ITEMS), 0xF9);
                CharsetBlitter.drawText6x8(canvas, charset, 100, 180, 5, Integer.toString(shownQty), 0xFC);
                CharsetBlitter.drawText6x8(
                        canvas, charset, 160, 180, 17, textCatalogue.get(TextKey.INFOBUY_TIME_TO_GO), 0xF9);
                CharsetBlitter.drawText6x8(canvas, charset, 264, 180, 6, Integer.toString(timeRemaining), 0xFC);
                CharsetBlitter.drawText6x8(
                        canvas, charset, 14, 189, 19, textCatalogue.get(TextKey.INFOBUY_STORES), 0xF9);
                CharsetBlitter.drawText6x8(canvas, charset, 100, 189, 10, Integer.toString(selected.stock()), 0xFC);
                CharsetBlitter.drawText6x8(
                        canvas, charset, 160, 189, 17, textCatalogue.get(TextKey.INFOBUY_TOTAL_PRICE), 0xF9);
                CharsetBlitter.drawText6x8(canvas, charset, 264, 189, 8, Long.toString(totalPrice), 0xFC);
            } else {
                CharsetBlitter.drawText6x8(
                        canvas, charset, 14, 189, 19, textCatalogue.get(TextKey.INFOBUY_STORES), 0xF9);
                CharsetBlitter.drawText6x8(canvas, charset, 100, 189, 10, Integer.toString(selected.stock()), 0xFC);
            }
        }
    }

    private static void renderOreCostGrid(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            long[] perPiece,
            CampaignResources home,
            int qty,
            int existingQueue,
            boolean editing,
            SurveyUiState survey,
            TextCatalogue textCatalogue) {
        long[] needed = {
            perPiece[0] * (long) qty,
            perPiece[1] * (long) qty,
            perPiece[2] * (long) qty,
            perPiece[3] * (long) qty,
            perPiece[4] * (long) qty,
            perPiece[5] * (long) qty
        };
        long[] available = {
            home.detoxin() + ((long) existingQueue * perPiece[0]),
            home.energon() + ((long) existingQueue * perPiece[1]),
            home.kremir() + ((long) existingQueue * perPiece[2]),
            home.lepitium() + ((long) existingQueue * perPiece[3]),
            home.raenium() + ((long) existingQueue * perPiece[4]),
            home.texon() + ((long) existingQueue * perPiece[5])
        };
        for (int idx = 0; idx < 6; idx++) {
            int row = idx % 3;
            int col = idx / 3;
            int x = col == 0 ? 142 : 225;
            int width = col == 0 ? 13 : 14;
            boolean red;
            if (editing) {
                red = survey.isInfoBuyOreShortFlashing(idx);
            } else {
                red = available[idx] < needed[idx];
            }
            int ink = red ? 0xF4 : 0xF1;
            String cell = String.format(
                    Locale.ROOT, "%s%5d", textCatalogue.get(ORE_LABEL_KEYS[idx]), Math.min(99_999L, needed[idx]));
            CharsetBlitter.drawText6x8(canvas, charset, x, ORE_Y[row], width, cell, ink);
        }
    }

    private static CampaignResources homeOres(CampaignView.Active active) {
        return active.resources();
    }

    static int estimateTimeRemaining(ManufacturingEntryView entry, int prodRate, int qty) {
        if (qty <= 0 || entry.baseProductionTime() <= 0 || prodRate <= 0) {
            return 0;
        }
        int totalWork = entry.pieceWork() > 0
                ? entry.pieceWork() + ((qty - 1) * entry.baseProductionTime())
                : qty * entry.baseProductionTime();
        return (totalWork + prodRate - 1) / prodRate;
    }

    private static String formatKnowledgeLabel(ResearchKnowledge knowledge, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        return switch (knowledge) {
            case AVAILABLE -> textCatalogue.get(TextKey.RESEARCH_STATUS_AVAILABLE);
            case DEVELOPING -> textCatalogue.get(TextKey.RESEARCH_STATUS_DEVELOPING);
            case FOR_ANALYSIS -> textCatalogue.get(TextKey.RESEARCH_STATUS_NEW);
            case ANALYSING -> textCatalogue.get(TextKey.RESEARCH_STATUS_DEVELOP);
            case DONE -> textCatalogue.get(TextKey.RESEARCH_STATUS_DEVELOPED);
            case UNKNOWN -> "";
        };
    }
}
