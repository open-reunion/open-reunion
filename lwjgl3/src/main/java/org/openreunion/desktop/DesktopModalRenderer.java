package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;

/**
 * Formats and renders blocking modal notice boxes and inline discovery naming prompts on the {@code 320x200} canvas.
 */
final class DesktopModalRenderer {
    static final int MODAL_LINE_MAX_CHARS = 54;
    static final int MODAL_MAX_LINES = 7;

    private DesktopModalRenderer() {}

    private record ModalContent(List<String> lines, boolean cp437, boolean editable, int editCol, int editLine) {}

    static boolean hasBlockingModal(DesktopUiState ui, SessionProjection projection) {
        if (ui.localModal() != null) {
            return true;
        }
        if (projection.campaign() instanceof CampaignView.Active active) {
            return !(active.pendingNotice() instanceof PendingNoticeView.None)
                    && !ui.survey().defersNotice(active.pendingNotice());
        }
        return false;
    }

    static void renderActiveModalBox(
            IndexedCanvas canvas,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            SessionProjection projection,
            DesktopUiState ui) {
        TextCatalogue textCatalogue = ui.textCatalogue();
        ModalContent content;
        if (ui.localModal() != null) {
            content = new ModalContent(
                    ui.localModal().lines(),
                    false,
                    ui.localModal().editable(),
                    ui.localModal().editCol(),
                    ui.localModal().editLine());
        } else if (projection.campaign() instanceof CampaignView.Active active
                && !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            PendingNoticeView notice = active.pendingNotice();
            if (notice instanceof PendingNoticeView.DiscoveryPrompt prompt) {
                if (ui.isDiscoveryNamingActive(prompt.noticeId())) {
                    String systemName = DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, prompt.bodyId());
                    String prefix = " "
                            + textCatalogue.format(TextKey.NOTICE_DISCOVERY_PROMPT, Map.of("system", systemName))
                            + " ";
                    content = new ModalContent(
                            List.of("", prefix + "          ", ""), false, true, prefix.length() + 1, 2);
                } else {
                    content = new ModalContent(
                            formatDiscoveryAnnouncementLines(catalogue, prompt, textCatalogue), false, false, 1, 1);
                }
            } else {
                content = formatNoticeModalContent(repo, mediaSet, catalogue, active, notice, textCatalogue);
            }
        } else {
            return;
        }

        List<String> lines = content.lines();
        if (lines.isEmpty()) {
            return;
        }
        int lineCount = Math.min(MODAL_MAX_LINES, lines.size());
        int maxW = 1;
        var clampedLines = new ArrayList<String>(lineCount);
        for (int i = 0; i < lineCount; i++) {
            String line = lines.get(i);
            if (line.length() > MODAL_LINE_MAX_CHARS) {
                line = line.substring(0, MODAL_LINE_MAX_CHARS);
            }
            clampedLines.add(line);
            maxW = Math.max(maxW, line.length());
        }
        if (content.editable()) {
            maxW = Math.max(maxW, (content.editCol() - 1) + 9);
        }
        int height = lineCount * 9;
        int x0 = 160 - ((maxW * 6) / 2);
        int y0 = 124 - (height / 2);

        canvas.fillRect(x0 - 3, y0 - 3, (maxW * 6) + 6, height + 6, 0x02);
        canvas.drawRectOutlineZeroBased(x0 - 3, y0 - 3, x0 + (maxW * 6) + 2, y0 + height + 2, 0x04);
        for (int i = 0; i < lineCount; i++) {
            if (content.cp437()) {
                CharsetBlitter.drawCp437Text6x8(canvas, charset, x0, y0 + 1 + (i * 9), maxW, clampedLines.get(i), 0xF9);
            } else {
                CharsetBlitter.drawText6x8(canvas, charset, x0, y0 + 1 + (i * 9), maxW, clampedLines.get(i), 0xF9);
            }
        }
        if (content.editable()) {
            int ix = x0 + ((content.editCol() - 1) * 6);
            int iy = y0 + 1 + ((content.editLine() - 1) * 9);
            DesktopCanvasText.renderInlineEditor(
                    canvas, charset, ix, iy, 9, ui.inlineText(), ui.isInlineUnderlineLit());
        }
    }

    static List<String> splitModalLines(String pipeDelimited) {
        String[] parts = pipeDelimited.split("\\|", -1);
        var out = new ArrayList<String>(MODAL_MAX_LINES);
        for (String p : parts) {
            if (out.size() >= MODAL_MAX_LINES) {
                break;
            }
            out.add(p.length() > MODAL_LINE_MAX_CHARS ? p.substring(0, MODAL_LINE_MAX_CHARS) : p);
        }
        return out;
    }

    static List<String> formatDiscoveryAnnouncementLines(
            DefinitionCatalogue catalogue, PendingNoticeView.DiscoveryPrompt prompt) {
        return formatDiscoveryAnnouncementLines(catalogue, prompt, TextCatalogueLoader.loadEnglish());
    }

    static List<String> formatDiscoveryAnnouncementLines(
            DefinitionCatalogue catalogue, PendingNoticeView.DiscoveryPrompt prompt, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        String systemName = DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, prompt.bodyId());
        TextKey key = switch (prompt.route()) {
            case FLEET -> TextKey.NOTICE_DISCOVERY_PILOT;
            case MENTAL_RADAR -> TextKey.NOTICE_DISCOVERY_PSY;
            case JADE_DEADLINE, OBSERVATORY -> TextKey.NOTICE_DISCOVERY_OBS;
        };
        return textCatalogue.formatLines(key, Map.of("system", systemName));
    }

    /**
     * Formats centred modal lines without an active campaign projection; callers without campaign context pass no
     * player-renamed body lookup so civil notices fall back to catalogue or raw {@code bodyId} resolution.
     */
    static List<String> formatNoticeModalLines(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            PendingNoticeView notice) {
        return formatNoticeModalLines(repo, mediaSet, catalogue, null, notice, TextCatalogueLoader.loadEnglish());
    }

    static List<String> formatNoticeModalLines(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            PendingNoticeView notice) {
        return formatNoticeModalLines(repo, mediaSet, catalogue, active, notice, TextCatalogueLoader.loadEnglish());
    }

    static List<String> formatNoticeModalLines(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            PendingNoticeView notice,
            TextCatalogue textCatalogue) {
        return formatNoticeModalContent(repo, mediaSet, catalogue, active, notice, textCatalogue)
                .lines();
    }

    private static ModalContent formatNoticeModalContent(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            PendingNoticeView notice,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        return switch (notice) {
            case PendingNoticeView.IdeaReady idea -> {
                OptionalInt ordOpt =
                        DesktopResearchAndLogTextCatalogue.findInventionOrdinal(catalogue, idea.inventionId());
                if (ordOpt.isPresent()
                        && mediaSet != null
                        && mediaSet.findMember(TextTableAsset.INVENTIONS).isPresent()) {
                    int ord = ordOpt.getAsInt();
                    List<String> lines = repo.readTextLines(mediaSet, TextTableAsset.INVENTIONS);
                    if (ord >= 1 && ord <= lines.size() && !lines.get(ord - 1).isBlank()) {
                        yield new ModalContent(splitModalLines(lines.get(ord - 1)), true, false, 1, 1);
                    }
                }
                String title = DesktopResearchAndLogTextCatalogue.inventionResearchName(
                        catalogue, idea.inventionId(), textCatalogue);
                yield new ModalContent(
                        textCatalogue.formatLines(TextKey.NOTICE_IDEA_FALLBACK, Map.of("product", title)),
                        false,
                        false,
                        1,
                        1);
            }
            case PendingNoticeView.CourseCompleted _ ->
                new ModalContent(textCatalogue.getLines(TextKey.NOTICE_COURSE_DONE), false, false, 1, 1);
            case PendingNoticeView.LocalJobReturned job -> {
                int messageLine = switch (job.kind()) {
                    case "SPY_REPORT_READY" -> 39;
                    case "ERAN_RETURNED" -> 40;
                    case "BOUNTY_RETURNED" -> 41;
                    default -> 0;
                };
                if (messageLine > 0) {
                    List<String> mediaLines = readMessageTxtLines(repo, mediaSet, messageLine);
                    if (!mediaLines.isEmpty()) {
                        yield new ModalContent(mediaLines, true, false, 1, 1);
                    }
                }
                List<String> fallbackLines = formatLocalisedLines(job.detail(), textCatalogue);
                if (!fallbackLines.isEmpty()) {
                    yield new ModalContent(fallbackLines, false, false, 1, 1);
                }
                yield new ModalContent(
                        textCatalogue.formatLines(
                                TextKey.NOTICE_LOCAL_JOB_FALLBACK, Map.of("kind", job.kind(), "detail", "")),
                        false,
                        false,
                        1,
                        1);
            }
            case PendingNoticeView.CivilNotice civil ->
                new ModalContent(formatCivilNoticeLines(catalogue, active, civil, textCatalogue), false, false, 1, 1);
            case PendingNoticeView.DiscoveryPrompt prompt ->
                new ModalContent(
                        formatDiscoveryAnnouncementLines(catalogue, prompt, textCatalogue), false, false, 1, 1);
            case PendingNoticeView.ResearchCompleted research -> {
                String title = DesktopResearchAndLogTextCatalogue.inventionResearchName(
                        catalogue, research.inventionId(), textCatalogue);
                String text = textCatalogue.format(TextKey.NOTICE_RESEARCH_READY, Map.of("product", title));
                yield new ModalContent(
                        DesktopDialogueTextCatalogue.wrapLines(text, 48, MODAL_MAX_LINES), false, false, 1, 1);
            }
            case PendingNoticeView.ResearchAdvisory advisory -> {
                List<String> mediaLines = readMessageTxtLines(repo, mediaSet, advisory.messageLine());
                if (!mediaLines.isEmpty()) {
                    yield new ModalContent(mediaLines, true, false, 1, 1);
                }
                String title = DesktopResearchAndLogTextCatalogue.inventionResearchName(
                        catalogue, advisory.inventionId(), textCatalogue);
                yield new ModalContent(
                        textCatalogue.formatLines(
                                TextKey.NOTICE_RESEARCH_ADVISORY_FALLBACK,
                                Map.of("product", title, "line", advisory.messageLine())),
                        false,
                        false,
                        1,
                        1);
            }
            case PendingNoticeView.MoonExploration moon -> {
                TextKey key = moon.byCarrier() ? TextKey.NOTICE_MOON_CARRIER : TextKey.NOTICE_MOON_FLEET;
                yield new ModalContent(
                        textCatalogue.formatLines(key, Map.of("body", moon.bodyName())), false, false, 1, 1);
            }
            case PendingNoticeView.ReconNotice recon ->
                new ModalContent(resolveNoticeLines(recon.detail(), textCatalogue), false, false, 1, 1);
            case PendingNoticeView.SatelliteTheft theft ->
                new ModalContent(resolveNoticeLines(theft.detail(), textCatalogue), false, false, 1, 1);
            case PendingNoticeView.FirstContact contact ->
                new ModalContent(resolveNoticeLines(contact.text(), textCatalogue), false, false, 1, 1);
            case PendingNoticeView.StoryMessageLine storyMsg -> {
                List<String> mediaLines = readMessageTxtLines(repo, mediaSet, storyMsg.lineNumber());
                if (!mediaLines.isEmpty()) {
                    yield new ModalContent(mediaLines, true, false, 1, 1);
                }
                yield new ModalContent(
                        textCatalogue.formatLines(TextKey.NOTICE_STORY_FALLBACK, Map.of("line", storyMsg.lineNumber())),
                        false,
                        false,
                        1,
                        1);
            }
            case PendingNoticeView.ColonyFounded founded ->
                new ModalContent(
                        textCatalogue.formatLines(TextKey.NOTICE_COLONY_FOUNDED, Map.of("body", founded.bodyName())),
                        false,
                        false,
                        1,
                        1);
            case PendingNoticeView.CampaignAlert alert ->
                new ModalContent(resolveNoticeLines(alert.text(), textCatalogue), false, false, 1, 1);
            case PendingNoticeView.None _ -> new ModalContent(List.of(), false, false, 1, 1);
        };
    }

    private static List<String> formatLocalisedLines(LocalisedText localised, TextCatalogue textCatalogue) {
        if (!(localised instanceof LocalisedText.None)) {
            return textCatalogue.formatLines(localised);
        }
        return List.of();
    }

    private static List<String> resolveNoticeLines(LocalisedText localised, TextCatalogue textCatalogue) {
        if (localised instanceof LocalisedText.Plain(String rawText)) {
            if (rawText.indexOf('|') >= 0) {
                return splitModalLines(rawText);
            }
            return DesktopDialogueTextCatalogue.wrapLines(rawText, MODAL_LINE_MAX_CHARS, 5);
        }
        return formatLocalisedLines(localised, textCatalogue);
    }

    private static List<String> formatCivilNoticeLines(
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            PendingNoticeView.CivilNotice civil,
            TextCatalogue textCatalogue) {
        List<String> templateLines = DesktopResearchAndLogTextCatalogue.civilNoticeLines(
                catalogue, active, civil.bodyId(), civil.kind(), textCatalogue);
        if (!templateLines.isEmpty()) {
            return templateLines;
        }
        List<String> localised = formatLocalisedLines(civil.detail(), textCatalogue);
        if (!localised.isEmpty()) {
            return localised;
        }
        return List.of(
                civil.homeLost()
                        ? textCatalogue.get(TextKey.NOTICE_CIVIL_HOME_LOST)
                        : textCatalogue.format(TextKey.NOTICE_CIVIL_FALLBACK, Map.of("kind", civil.kind())));
    }

    private static List<String> readMessageTxtLines(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, int oneBasedLine) {
        if (mediaSet == null || mediaSet.findMember(TextTableAsset.MESSAGES).isEmpty()) {
            return List.of();
        }
        List<String> lines = repo.readTextLines(mediaSet, TextTableAsset.MESSAGES);
        int idx = oneBasedLine - 1;
        if (idx >= 0 && idx < lines.size() && !lines.get(idx).isBlank()) {
            return splitModalLines(lines.get(idx));
        }
        return List.of();
    }
}
