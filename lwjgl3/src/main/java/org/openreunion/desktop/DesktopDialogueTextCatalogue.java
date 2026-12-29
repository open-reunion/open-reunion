package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.DialogueTextAsset;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.asset.TransformedTextAsset;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.RawCommanderBio;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.session.projection.PersonnelView;

/** Presentation lookup helpers for personnel, candidate bios, facility lore, dialogue tables, and text wrapping. */
final class DesktopDialogueTextCatalogue {
    private static final int[] BAR_PORTRAIT_BY_ACTOR_1_TO_10 = {16, 10, 8, 14, 6, 13, 15, 0, 3, 12};

    private static final Map<String, TextKey> CANDIDATE_NAME_KEYS = Map.ofEntries(
            Map.entry("bruce-jordan", TextKey.CANDIDATE_NAME_BRUCE_JORDAN),
            Map.entry("jack-benson", TextKey.CANDIDATE_NAME_JACK_BENSON),
            Map.entry("julie-anne-roxford", TextKey.CANDIDATE_NAME_JULIE_ANNE_ROXFORD),
            Map.entry("arwen-nielson", TextKey.CANDIDATE_NAME_ARWEN_NIELSON),
            Map.entry("elanor-brady", TextKey.CANDIDATE_NAME_ELANOR_BRADY),
            Map.entry("william-forbs", TextKey.CANDIDATE_NAME_WILLIAM_FORBS),
            Map.entry("michael-james", TextKey.CANDIDATE_NAME_MICHAEL_JAMES),
            Map.entry("kyle-douglas", TextKey.CANDIDATE_NAME_KYLE_DOUGLAS),
            Map.entry("mach", TextKey.CANDIDATE_NAME_MACH),
            Map.entry("sapphire-fox", TextKey.CANDIDATE_NAME_SAPPHIRE_FOX),
            Map.entry("thomas-dempsey", TextKey.CANDIDATE_NAME_THOMAS_DEMPSEY),
            Map.entry("klaatoo", TextKey.CANDIDATE_NAME_KLAATOO));

    private static final TextCatalogue DEFAULT_CATALOGUE = TextCatalogueLoader.loadEnglish();

    private DesktopDialogueTextCatalogue() {}

    /** Resolves 1-based staff kind ({@code 1..4}) to {@link StaffRole}. */
    static StaffRole staffRoleForKind(int staffKind1To4) {
        return switch (Math.clamp(staffKind1To4, 1, 4)) {
            case 1 -> StaffRole.PILOT;
            case 2 -> StaffRole.BUILDER;
            case 3 -> StaffRole.FIGHTER;
            default -> StaffRole.DEVELOPER;
        };
    }

    /** Resolves {@link StaffRole} to 1-based staff kind ({@code 1..4}). */
    static int staffKindForRole(StaffRole role) {
        return switch (role) {
            case PILOT -> 1;
            case BUILDER -> 2;
            case FIGHTER -> 3;
            case DEVELOPER -> 4;
        };
    }

    /** Formats candidate bio display name from candidate catalogue ID. */
    static String candidateDisplayName(String candidateId) {
        return candidateDisplayName(candidateId, DEFAULT_CATALOGUE);
    }

    /** Formats localised candidate bio display name from candidate catalogue ID. */
    static String candidateDisplayName(String candidateId, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        TextKey key = CANDIDATE_NAME_KEYS.get(candidateId);
        if (key != null) {
            return textCatalogue.get(key);
        }
        return PersonnelCatalogue.candidate(candidateId).id();
    }

    static String hiredDeveloperName(PersonnelView personnel, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        String id = personnel.appointments().get(StaffRole.DEVELOPER);
        if (id == null || id.isBlank()) {
            return "";
        }
        return PersonnelCatalogue.allCandidates().stream()
                .filter(p -> p.id().equals(id))
                .findFirst()
                .map(p -> candidateDisplayName(p.id(), textCatalogue))
                .orElse(id);
    }

    /** Returns bio record index ({@code 0..11}) into {@code TEXT/SZ_FACE.RAW}. */
    static int commanderBioIndex(StaffRole role, int rank1To3) {
        int roleOffset = (staffKindForRole(role) - 1) * 3;
        return Math.clamp(roleOffset + (rank1To3 - 1), 0, 11);
    }

    /** One candidate bio display line tagged with whether it comes from CP437 user media. */
    record BioLine(String text, boolean cp437) {
        BioLine {
            Objects.requireNonNull(text, "text");
        }
    }

    /** Reads the 4 bio display lines for candidate {@code candidate} from {@code TEXT/SZ_FACE.RAW}. */
    static List<String> formatCandidateBioLines(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            PersonnelView personnel,
            PersonnelView.CandidateView candidate) {
        return formatCandidateBioLinesTyped(repo, mediaSet, personnel, candidate, DEFAULT_CATALOGUE).stream()
                .map(BioLine::text)
                .toList();
    }

    /** Reads the 4 bio display lines tagged by encoding origin (CP437 media vs Unicode catalogue). */
    static List<BioLine> formatCandidateBioLinesTyped(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            PersonnelView personnel,
            PersonnelView.CandidateView candidate,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        List<RawCommanderBio> bios = repo.readCommanderBios(mediaSet);
        int idx = commanderBioIndex(candidate.role(), candidate.grade());
        RawCommanderBio bio = bios.get(idx);

        var profile = PersonnelCatalogue.candidate(candidate.id());
        String hiredId = personnel.appointments().get(candidate.role());
        int hiredRank = 0;
        if (hiredId != null) {
            for (var c : personnel.candidates()) {
                if (c.id().equals(hiredId)) {
                    hiredRank = c.grade();
                    break;
                }
            }
        }

        String line3;
        if (candidate.role() == StaffRole.DEVELOPER) {
            int maths;
            int phys;
            int elec;
            int ai;
            if (candidate.hired()) {
                Map<ResearchDiscipline, Integer> liveSkills = personnel.developerSkills();
                maths = liveSkills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
                phys = liveSkills.getOrDefault(ResearchDiscipline.PHYSICS, 0);
                elec = liveSkills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
                ai = liveSkills.getOrDefault(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 0);
            } else {
                var skills = profile.startingSkills();
                maths = skills.mathematics();
                phys = skills.physics();
                elec = skills.electronics();
                ai = skills.artificialIntelligence();
            }
            line3 = textCatalogue.format(
                    TextKey.CANDIDATE_BIO_DEV_SKILLS, Map.of("maths", maths, "physics", phys, "eltec", elec, "ai", ai));
        } else {
            line3 = textCatalogue.format(
                    TextKey.CANDIDATE_BIO_SCHOLARLY_LEVEL, Map.of("count", candidate.experience()));
        }

        BioLine line4;
        if (candidate.hired() || hiredRank == candidate.grade()) {
            line4 = new BioLine(textCatalogue.get(TextKey.CANDIDATE_BIO_HIRED), false);
        } else if (hiredRank > candidate.grade()) {
            line4 = new BioLine(textCatalogue.get(TextKey.CANDIDATE_BIO_OUTCLASSED), false);
        } else {
            line4 = new BioLine(bio.offerLine(), true);
        }
        return List.of(
                new BioLine(bio.introLine(), true),
                new BioLine(bio.specialityLine(), true),
                new BioLine(line3, false),
                line4);
    }

    /** Returns the 6-line encyclopaedia/lore block from {@code TEXT/SZ_FELSZ.TXT} for facility kind {@code 1..25}. */
    static List<String> facilityLoreLines(MediaRoleRepository repo, AdmittedMediaSet mediaSet, int kind1To25) {
        List<String> lines = repo.readTextLines(mediaSet, TextTableAsset.SURFACES);
        int base = (Math.clamp(kind1To25, 1, 25) - 1) * 6;
        var out = new ArrayList<String>(6);
        for (int i = 0; i < 6; i++) {
            int lineIdx = base + i;
            out.add(lineIdx < lines.size() ? lines.get(lineIdx) : "");
        }
        return out;
    }

    /** Returns display name for Space Local bar patron {@code 1..10} evaluated against {@code localFlags}. */
    static String barPatronName(LocalActor actor, Set<SpaceLocalFlag> localFlags) {
        return barPatronName(actor, localFlags, DEFAULT_CATALOGUE);
    }

    /** Returns localised display name for Space Local bar patron {@code 1..10}. */
    static String barPatronName(LocalActor actor, Set<SpaceLocalFlag> localFlags, TextCatalogue textCatalogue) {
        Objects.requireNonNull(localFlags, "localFlags");
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        return switch (actor) {
            case SPY_HUNTER -> textCatalogue.get(TextKey.PATRON_SPY_HUNTER);
            case SPY ->
                localFlags.contains(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN)
                        ? textCatalogue.get(TextKey.PATRON_SPY)
                        : textCatalogue.get(TextKey.PATRON_STRANGER);
            case UNDORLING -> textCatalogue.get(TextKey.PATRON_UNDORLING);
            case INFORMER -> textCatalogue.get(TextKey.PATRON_INFORMER);
            case ERAN -> textCatalogue.get(TextKey.PATRON_ERAN);
            case BARTENDER -> textCatalogue.get(TextKey.PATRON_BARTENDER);
            case BOUNTY_HUNTER ->
                localFlags.contains(SpaceLocalFlag.BOUNTY_HUNTER_MET)
                        ? textCatalogue.get(TextKey.PATRON_BOUNTY_HUNTER)
                        : textCatalogue.get(TextKey.PATRON_STRANGER);
            case UNCLASSIFIED_CONTACT -> textCatalogue.get(TextKey.PATRON_UNCLASSIFIED);
            case PIRATE ->
                localFlags.contains(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID)
                        ? textCatalogue.get(TextKey.PATRON_PIRATE_LEADER)
                        : textCatalogue.get(TextKey.PATRON_MORGRUL);
            case MKA_CONTACT -> textCatalogue.get(TextKey.PATRON_TREASONABLE);
        };
    }

    /** Returns {@code ALIEN<Portrait>.PIC} numeric ID for Space Local bar patron {@code 1..10}, or {@code 0}. */
    static int barPortraitNumber(int actorIndex1To10) {
        int clamped = Math.clamp(actorIndex1To10, 1, 10);
        return BAR_PORTRAIT_BY_ACTOR_1_TO_10[clamped - 1];
    }

    static List<String> readLocalMenuOptionTexts(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, int actorIndex1To10, List<Integer> questionIds) {
        return readMenuOptionTexts(
                repo, mediaSet, DialogueTextAsset.spaceLocalQuestions(Math.clamp(actorIndex1To10, 1, 10)), questionIds);
    }

    static String readLocalReplyText(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, int actorIndex1To10, int replyLine1Based) {
        return readReplyText(
                repo,
                mediaSet,
                DialogueTextAsset.spaceLocalReplies(Math.clamp(actorIndex1To10, 1, 10)),
                replyLine1Based);
    }

    static List<String> readAlienTalkMenuOptionTexts(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, int talkId, List<Integer> questionIds) {
        return readMenuOptionTexts(repo, mediaSet, DialogueTextAsset.alienTalkQuestions(talkId), questionIds);
    }

    static String readAlienTalkReplyText(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, int talkId, int replyLine1Based) {
        return readReplyText(repo, mediaSet, DialogueTextAsset.alienTalkReplies(talkId), replyLine1Based);
    }

    private static List<String> readMenuOptionTexts(
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            TransformedTextAsset asset,
            List<Integer> questionIds) {
        List<String> rawLines = repo.readTextLines(mediaSet, asset);
        var out = new ArrayList<String>(questionIds.size());
        for (int qid : questionIds) {
            int idx = qid - 1;
            String text = (idx >= 0 && idx < rawLines.size()) ? stripTwoDigitPrefix(rawLines.get(idx)) : "";
            out.add(text);
        }
        return out;
    }

    private static String readReplyText(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, TransformedTextAsset asset, int replyLine1Based) {
        List<String> rawLines = repo.readTextLines(mediaSet, asset);
        int idx = replyLine1Based - 1;
        if (idx >= 0 && idx < rawLines.size()) {
            return stripTwoDigitPrefix(rawLines.get(idx));
        }
        return "";
    }

    static List<String> readAdvisorMenuOptions(MediaRoleRepository repo, AdmittedMediaSet mediaSet, int menuIndex) {
        return readAdvisorMenuOptions(repo, mediaSet, menuIndex, DEFAULT_CATALOGUE);
    }

    static List<String> readAdvisorMenuOptions(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, int menuIndex, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        List<String> lines = repo.readTextLines(mediaSet, TextTableAsset.ADVISOR_REPEAT_QUESTIONS);
        int start;
        int count;
        switch (menuIndex) {
            case 2 -> {
                start = 5;
                count = 2;
            }
            case 3 -> {
                start = 7;
                count = 4;
            }
            default -> {
                start = 0;
                count = 5;
            }
        }
        var out = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) {
            int idx = start + i;
            String option = idx < lines.size() ? lines.get(idx) : "";
            // Both English editions misspell the second Developer training option.
            if (menuIndex == 3 && i == 1 && option.startsWith("Phisics")) {
                option = textCatalogue.get(TextKey.ADVISOR_PHYSICS_FIX) + option.substring("Phisics".length());
            }
            out.add(option);
        }
        return out;
    }

    /** Static Advisor Dialogue exchange decoded from {@code KERDES1.SP} and {@code VALASZ1.SP}. */
    record AdvisorExchange(String question, String answer1, String answer2, int nextMenu, int replyLine) {}

    static AdvisorExchange readAdvisorStaticExchange(
            MediaRoleRepository repo, AdmittedMediaSet mediaSet, int questionId1Based) {
        List<String> questions = repo.readTextLines(mediaSet, TextTableAsset.ADVISOR_QUESTIONS);
        List<String> answers = repo.readTextLines(mediaSet, TextTableAsset.ADVISOR_REPLIES);
        int qIdx = Math.clamp(questionId1Based - 1, 0, Math.max(0, questions.size() - 1));
        String qText = questions.isEmpty() ? "" : questions.get(qIdx);
        String rawLine = qIdx < answers.size() ? answers.get(qIdx) : "";
        int nextMenu = parseTwoDigitPrefix(rawLine, 1);
        String rawAns = stripTwoDigitPrefix(rawLine);
        int split = rawAns.indexOf('|');
        String a1 = split >= 0 ? rawAns.substring(0, split) : rawAns;
        String a2 = split >= 0 ? rawAns.substring(split + 1) : "";
        return new AdvisorExchange(qText, a1, a2, nextMenu, qIdx + 1);
    }

    static int parseTwoDigitPrefix(String raw, int fallbackMenu) {
        if (raw != null
                && raw.length() >= 3
                && Character.isDigit(raw.charAt(0))
                && Character.isDigit(raw.charAt(1))
                && raw.charAt(2) == ' ') {
            return ((raw.charAt(0) - '0') * 10) + (raw.charAt(1) - '0');
        }
        return fallbackMenu;
    }

    static String stripTwoDigitPrefix(String raw) {
        if (raw.length() >= 3
                && Character.isDigit(raw.charAt(0))
                && Character.isDigit(raw.charAt(1))
                && raw.charAt(2) == ' ') {
            return raw.substring(3);
        }
        return raw;
    }

    /** Wraps plain ASCII prose into at most {@code maxRows} lines of {@code maxChars} columns. */
    static List<String> wrapLines(String text, int maxChars, int maxRows) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        var rows = new ArrayList<String>(maxRows);
        String remaining = text.replace('|', ' ').trim();
        while (!remaining.isEmpty() && rows.size() < maxRows) {
            if (remaining.length() <= maxChars) {
                rows.add(remaining);
                break;
            }
            int cut = remaining.lastIndexOf(' ', maxChars);
            if (cut <= 0) {
                cut = maxChars;
            }
            rows.add(remaining.substring(0, cut).stripTrailing());
            remaining = remaining.substring(cut).stripLeading();
        }
        return rows;
    }

    /**
     * Wraps 1-based options into at most {@code maxRows} visual rows of {@code maxChars} columns, tagging each row with
     * its 1-based source option index.
     */
    static List<WrappedOptionRow> wrapOptionRows(List<String> options, int maxChars, int maxRows) {
        if (options == null || options.isEmpty() || maxRows <= 0) {
            return List.of();
        }
        var fullRows = new ArrayList<WrappedOptionRow>(maxRows);
        for (int i = 0; i < options.size(); i++) {
            int optionIndex = i + 1;
            List<String> wrapped = wrapLines(options.get(i), maxChars, maxRows + 1);
            for (String line : wrapped) {
                fullRows.add(new WrappedOptionRow(optionIndex, line));
            }
        }
        if (fullRows.size() <= maxRows || options.size() <= 1) {
            return List.copyOf(fullRows.subList(0, Math.min(fullRows.size(), maxRows)));
        }
        int rowLimit = Math.min(options.size(), maxRows);
        var compacted = new ArrayList<WrappedOptionRow>(rowLimit);
        for (int i = 0; i < rowLimit; i++) {
            compacted.add(new WrappedOptionRow(i + 1, compactSingleLine(options.get(i), maxChars)));
        }
        return List.copyOf(compacted);
    }

    private static String compactSingleLine(String text, int maxChars) {
        if (text == null || text.isEmpty() || maxChars <= 0) {
            return "";
        }
        String clean = text.replace('|', ' ').replaceAll(" +", " ").trim();
        if (clean.length() <= maxChars) {
            return clean;
        }
        if (maxChars <= 5) {
            return clean.substring(0, maxChars);
        }
        String ellipsis = " ... ";
        int maxTail = maxChars - ellipsis.length() - 8;
        int tailStart = Math.max(0, clean.length() - maxTail);
        int spaceInTail = clean.indexOf(' ', tailStart);
        if (spaceInTail > tailStart && clean.length() - (spaceInTail + 1) >= 6) {
            tailStart = spaceInTail + 1;
        }
        String tail = clean.substring(tailStart).stripLeading();
        int headBudget = maxChars - ellipsis.length() - tail.length();
        if (headBudget <= 0) {
            return clean.substring(clean.length() - maxChars);
        }
        int headCut = clean.lastIndexOf(' ', headBudget);
        if (headCut <= 0) {
            headCut = headBudget;
        }
        String head = clean.substring(0, headCut).stripTrailing();
        return head + ellipsis + tail;
    }

    record WrappedOptionRow(int optionIndex, String text) {
        WrappedOptionRow {
            Objects.requireNonNull(text, "text");
        }
    }
}
