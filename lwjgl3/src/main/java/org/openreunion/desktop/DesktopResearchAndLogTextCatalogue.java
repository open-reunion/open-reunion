package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.RawTextTableAsset;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.MessageLogEntryView;

/** Presentation lookup helpers for inventions, recipes, Messages Log entries, civil notices, and long body names. */
final class DesktopResearchAndLogTextCatalogue {
    private static final List<TextKey> RESEARCH_PRODUCT_KEYS = List.of(
            TextKey.PRODUCT_NUCLEAR_GEN,
            TextKey.PRODUCT_MINER_DROID,
            TextKey.PRODUCT_SATELLITE,
            TextKey.PRODUCT_SAT_CARRIER,
            TextKey.PRODUCT_MINER_STATION,
            TextKey.PRODUCT_TRANSFER_SHIP,
            TextKey.PRODUCT_CONTROL_CENTRE,
            TextKey.PRODUCT_COMMUNICATOR,
            TextKey.PRODUCT_TRADE_SHIP,
            TextKey.PRODUCT_HUNTER,
            TextKey.PRODUCT_LASER_CANNON,
            TextKey.PRODUCT_RADIO,
            TextKey.PRODUCT_TWIN_LASER_GUN,
            TextKey.PRODUCT_HYPERSPACE_DRIVE,
            TextKey.PRODUCT_GALLEON,
            TextKey.PRODUCT_STARFIGHTER,
            TextKey.PRODUCT_TROOPER,
            TextKey.PRODUCT_TRACTOR_BEAM,
            TextKey.PRODUCT_PIRATE_SHIP,
            TextKey.PRODUCT_SPY_SATELLITE,
            TextKey.PRODUCT_BATTLE_TANK,
            TextKey.PRODUCT_MISSILE,
            TextKey.PRODUCT_DESTROYER,
            TextKey.PRODUCT_SPACE_STATION,
            TextKey.PRODUCT_SPY_SHIP,
            TextKey.PRODUCT_AIRCRAFT,
            TextKey.PRODUCT_SOLAR_PLANT,
            TextKey.PRODUCT_METEOR_DISINT,
            TextKey.PRODUCT_ION_CANNON,
            TextKey.PRODUCT_ANTI_RAD_SHIELD,
            TextKey.PRODUCT_PLASMA_GUN,
            TextKey.PRODUCT_MISSILE_LAUNCHER,
            TextKey.PRODUCT_CRUISER,
            TextKey.PRODUCT_MENTAL_RADAR,
            TextKey.PRODUCT_ENERGY_SHIELD);

    private static final TextCatalogue DEFAULT_CATALOGUE = TextCatalogueLoader.loadEnglish();

    private DesktopResearchAndLogTextCatalogue() {}

    record InventionText(String title, List<String> descriptionLines) {
        InventionText {
            descriptionLines = List.copyOf(descriptionLines);
        }
    }

    /** One wrapped Messages Log display line tagged with whether it comes from CP437 user media. */
    record MessageLogLine(String text, boolean cp437) {
        MessageLogLine {
            Objects.requireNonNull(text, "text");
        }
    }

    /** Returns 1-based ordinal ({@code 1..35}) of {@code inventionId} in {@code catalogue}, if present. */
    static OptionalInt findInventionOrdinal(DefinitionCatalogue catalogue, String inventionId) {
        var inventions = catalogue.inventions();
        for (int i = 0; i < inventions.size(); i++) {
            if (inventions.get(i).id().value().equals(inventionId)) {
                return OptionalInt.of(i + 1);
            }
        }
        return OptionalInt.empty();
    }

    /** Returns 1-based ordinal ({@code 1..35}) of {@code inventionId} in {@code catalogue}, or {@code 1} if absent. */
    static int inventionOrdinal(DefinitionCatalogue catalogue, String inventionId) {
        return findInventionOrdinal(catalogue, inventionId).orElse(1);
    }

    static String inventionResearchName(DefinitionCatalogue catalogue, String subjectId) {
        return inventionResearchName(catalogue, subjectId, DEFAULT_CATALOGUE);
    }

    static String inventionResearchName(DefinitionCatalogue catalogue, String subjectId, TextCatalogue textCatalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (subjectId == null || subjectId.isEmpty()) {
            return "";
        }
        String inventionId = resolveInventionIdForSubject(catalogue, subjectId);
        OptionalInt ordOpt = findInventionOrdinal(catalogue, inventionId);
        if (ordOpt.isPresent()) {
            int idx = ordOpt.getAsInt() - 1;
            if (idx >= 0 && idx < RESEARCH_PRODUCT_KEYS.size()) {
                return textCatalogue.get(RESEARCH_PRODUCT_KEYS.get(idx));
            }
        }
        return subjectId;
    }

    private static String resolveInventionIdForSubject(DefinitionCatalogue catalogue, String subjectId) {
        if (findInventionOrdinal(catalogue, subjectId).isPresent()) {
            return subjectId;
        }
        for (var recipe : catalogue.recipes()) {
            if (recipe.id().value().equals(subjectId)) {
                return recipe.invention().value();
            }
        }
        return subjectId;
    }

    static InventionText readInventionText(MediaRoleRepository repo, AdmittedMediaSet mediaSet, int ordinal1To35) {
        return readInventionText(repo, mediaSet, ordinal1To35, DEFAULT_CATALOGUE);
    }

    static InventionText readInventionText(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, int ordinal1To35, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        List<String> slots = repo.readRawSlots(mediaSet, RawTextTableAsset.DISCOVERY_SLOTS, 30);
        int base = Math.max(0, ordinal1To35 - 1) * 7;
        if (base >= slots.size()) {
            return new InventionText(textCatalogue.get(TextKey.COMMON_UNKNOWN), List.of());
        }
        String rawTitle = slots.get(base).strip();
        String title = rawTitle.isEmpty() ? textCatalogue.get(TextKey.COMMON_UNKNOWN) : rawTitle;
        var lines = new ArrayList<String>(6);
        for (int i = 1; i <= 6 && base + i < slots.size(); i++) {
            lines.add(slots.get(base + i).stripTrailing());
        }
        return new InventionText(title, lines);
    }

    static String formatMessageLogEntry(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            MessageLogEntryView msg) {
        return formatMessageLogEntry(repo, mediaSet, catalogue, null, msg, DEFAULT_CATALOGUE);
    }

    static String formatMessageLogEntry(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            MessageLogEntryView msg) {
        return formatMessageLogEntry(repo, mediaSet, catalogue, active, msg, DEFAULT_CATALOGUE);
    }

    static String formatMessageLogEntry(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            MessageLogEntryView msg,
            TextCatalogue textCatalogue) {
        return formatMessageLogEntryTyped(repo, mediaSet, catalogue, active, msg, textCatalogue)
                .text();
    }

    private static MessageLogLine formatMessageLogEntryTyped(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            MessageLogEntryView msg,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        String prefix = textCatalogue.format(
                TextKey.COMMON_MSG_DATE_PREFIX, Map.of("year", msg.year(), "month", msg.month(), "day", msg.day()));
        boolean cp437 = false;
        String text = normalisePipeDelimitedLine(textCatalogue.format(msg.detail()));
        if ("RESEARCH_COMPLETED".equals(msg.kind())) {
            text = textCatalogue.format(
                    TextKey.COMMON_RESEARCH_READY_LOG,
                    Map.of("product", inventionResearchName(catalogue, msg.subjectId(), textCatalogue)));
            cp437 = false;
        } else if ("MANUFACTURING_COMPLETED".equals(msg.kind())) {
            if (msg.subjectId() != null && !msg.subjectId().isEmpty()) {
                text = textCatalogue.format(
                        TextKey.COMMON_MANUFACTURED_LOG,
                        Map.of("product", inventionResearchName(catalogue, msg.subjectId(), textCatalogue)));
            } else {
                String fallback = textCatalogue.format(TextKey.COMMON_MANUFACTURED_LOG, Map.of("product", ""));
                if (!text.startsWith(fallback.stripTrailing())) {
                    text = textCatalogue.format(TextKey.COMMON_MANUFACTURED_LOG, Map.of("product", text));
                }
            }
            cp437 = false;
        } else if ("MESSAGE_LINE".equals(msg.kind())) {
            OptionalInt lineNoOpt = msg.messageLineNumber();
            if (lineNoOpt.isPresent()) {
                int lineNo = lineNoOpt.getAsInt();
                boolean resolvedFromMedia = false;
                if (mediaSet != null
                        && mediaSet.findMember(TextTableAsset.MESSAGES).isPresent()) {
                    List<String> lines = repo.readTextLines(mediaSet, TextTableAsset.MESSAGES);
                    if (lineNo >= 1
                            && lineNo <= lines.size()
                            && !lines.get(lineNo - 1).isBlank()) {
                        text = normalisePipeDelimitedLine(lines.get(lineNo - 1));
                        cp437 = true;
                        resolvedFromMedia = true;
                    }
                }
                if (!resolvedFromMedia) {
                    text = text.isEmpty()
                            ? textCatalogue.format(TextKey.COMMON_MESSAGE_LINE_FALLBACK, Map.of("line", lineNo))
                            : normalisePipeDelimitedLine(text);
                }
            } else {
                text = normalisePipeDelimitedLine(text);
            }
        } else if ("FLEET_ARRIVED".equals(msg.kind()) || "FIRST_CONTACT".equals(msg.kind())) {
            text = normalisePipeDelimitedLine(text);
        } else if ("CIVIL_NOTICE".equals(msg.kind())) {
            List<String> templateLines =
                    civilNoticeLines(catalogue, active, msg.bodyId(), msg.subjectId(), textCatalogue);
            if (!templateLines.isEmpty()) {
                text = normalisePipeDelimitedLine(String.join(" ", templateLines));
                cp437 = false;
            } else {
                text = normalisePipeDelimitedLine(text);
            }
        } else if ("IDEA_READY".equals(msg.kind())
                && mediaSet != null
                && mediaSet.findMember(TextTableAsset.INVENTIONS).isPresent()) {
            OptionalInt ordOpt = findInventionOrdinal(catalogue, msg.subjectId());
            if (ordOpt.isPresent()) {
                int ord = ordOpt.getAsInt();
                List<String> lines = repo.readTextLines(mediaSet, TextTableAsset.INVENTIONS);
                if (ord >= 1 && ord <= lines.size() && !lines.get(ord - 1).isBlank()) {
                    text = normalisePipeDelimitedLine(lines.get(ord - 1));
                    cp437 = true;
                }
            }
        }
        return new MessageLogLine(prefix + text, cp437);
    }

    static List<String> formatMessageLogLines(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            MessageLogEntryView msg) {
        return formatMessageLogLines(repo, mediaSet, catalogue, null, msg, DEFAULT_CATALOGUE);
    }

    static List<String> formatMessageLogLines(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            MessageLogEntryView msg) {
        return formatMessageLogLines(repo, mediaSet, catalogue, active, msg, DEFAULT_CATALOGUE);
    }

    static List<String> formatMessageLogLines(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            MessageLogEntryView msg,
            TextCatalogue textCatalogue) {
        return formatMessageLogTypedLines(repo, mediaSet, catalogue, active, msg, textCatalogue).stream()
                .map(MessageLogLine::text)
                .toList();
    }

    static List<MessageLogLine> formatMessageLogTypedLines(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            MessageLogEntryView msg,
            TextCatalogue textCatalogue) {
        MessageLogLine entry = formatMessageLogEntryTyped(repo, mediaSet, catalogue, active, msg, textCatalogue);
        List<String> wrapped = DesktopDialogueTextCatalogue.wrapLines(entry.text(), 50, 15);
        if (wrapped.isEmpty()) {
            return List.of(entry);
        }
        return wrapped.stream()
                .map(line -> new MessageLogLine(line, entry.cp437()))
                .toList();
    }

    static List<String> civilNoticeLines(
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            String bodyId,
            String kind,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (kind == null || kind.isEmpty()) {
            return List.of();
        }
        TextKey key = switch (kind) {
            case "MEDICINE" -> TextKey.NOTICE_CIVIL_MEDICINE;
            case "HOSPITAL" -> TextKey.NOTICE_CIVIL_HOSPITAL;
            case "STADIUM" -> TextKey.NOTICE_CIVIL_STADIUM;
            case "UNIVERSITY" -> TextKey.NOTICE_CIVIL_UNIVERSITY;
            case "FOOD" -> TextKey.NOTICE_CIVIL_FOOD;
            case "HOUSING" -> TextKey.NOTICE_CIVIL_HOUSING;
            case "LOW_MORALE" -> TextKey.NOTICE_CIVIL_LOW_MORALE;
            case "RADIATION_HIT" -> TextKey.NOTICE_CIVIL_RADIATION_HIT;
            case "METEOR_HARMLESS" -> TextKey.NOTICE_CIVIL_METEOR_HARMLESS;
            case "METEOR_DESTRUCTIVE" -> TextKey.NOTICE_CIVIL_METEOR_DESTRUCTIVE;
            case "COLONY_REVOLTED" -> TextKey.NOTICE_CIVIL_COLONY_REVOLTED;
            case "COLONY_COLLAPSED" -> TextKey.NOTICE_CIVIL_COLONY_COLLAPSED;
            default -> null;
        };
        if (key == null) {
            return List.of();
        }
        String longName = formatBodyLongName(catalogue, active, bodyId, textCatalogue);
        return textCatalogue.formatLines(key, Map.of("longBody", longName));
    }

    static String formatBodyLongName(
            DefinitionCatalogue catalogue, CampaignView.Active active, String bodyId, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        String shortName;
        if (bodyId == null) {
            shortName = "";
        } else if (active != null) {
            shortName = DesktopInputSupport.knownDisplayName(active, bodyId);
        } else {
            shortName = bodyId;
        }
        if (bodyId == null || bodyId.isEmpty()) {
            return shortName;
        }
        boolean inCatalogue = false;
        for (var body : catalogue.bodies()) {
            if (body.id().value().equals(bodyId)) {
                inCatalogue = true;
                break;
            }
        }
        if (!inCatalogue) {
            return shortName;
        }
        String systemName = DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, bodyId);
        String parentPlanetId = DesktopWorldTextCatalogue.resolveZoomPlanetId(catalogue, bodyId);
        if (parentPlanetId.equals(bodyId)) {
            return textCatalogue.format(
                    TextKey.COMMON_LONG_BODY_PLANET, Map.of("system", systemName, "body", shortName));
        }
        String parentName =
                active != null ? DesktopInputSupport.knownDisplayName(active, parentPlanetId) : parentPlanetId;
        return textCatalogue.format(
                TextKey.COMMON_LONG_BODY_MOON, Map.of("system", systemName, "planet", parentName, "moon", shortName));
    }

    /** Returns six per-piece ore requirements ordered {@code [Dt, En, Kr, Lp, Rn, Tx]} for {@code recipeId}. */
    static long[] recipeOres(DefinitionCatalogue catalogue, String recipeId) {
        for (var recipe : catalogue.recipes()) {
            if (recipe.id().value().equals(recipeId)) {
                var ores = recipe.ores();
                return new long[] {
                    ores.detoxin(), ores.energon(), ores.kremir(), ores.lepitium(), ores.raenium(), ores.texon()
                };
            }
        }
        return new long[6];
    }

    private static String normalisePipeDelimitedLine(String raw) {
        return raw.replace('|', ' ').replaceAll("\\s+", " ").trim();
    }
}
