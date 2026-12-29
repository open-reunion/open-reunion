package org.openreunion.io.save;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.OpeningRecords.CandidateMemory;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.personnel.CourseQuote;
import org.openreunion.personnel.CourseSlot;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.PendingLocalOffer;
import org.openreunion.spacelocal.PirateDealWindow;
import org.openreunion.spacelocal.SpaceLocalState;

/** Codec and invariant validator for personnel and Space Local state inside Native Save v1 and New Game seeds. */
final class PersonnelAndSpaceLocalSaveCodec {
    private static final Map<StaffRole, Integer> ZERO_EXPERIENCE = UnmodifiableEnumMap.<StaffRole, Integer>builder(
                    StaffRole.class)
            .put(StaffRole.PILOT, 0)
            .put(StaffRole.BUILDER, 0)
            .put(StaffRole.FIGHTER, 0)
            .put(StaffRole.DEVELOPER, 0)
            .build();

    private PersonnelAndSpaceLocalSaveCodec() {}

    static void requireInactiveSeedPersonnel(PersonnelDto personnel) {
        SaveCodecSupport.requireInactive("personnel.appointments", personnel.appointments(), Map.of());
        SaveCodecSupport.requireInactive("personnel.currentExperience", personnel.currentExperience(), ZERO_EXPERIENCE);
        SaveCodecSupport.requireInactive(
                "personnel.currentSkills",
                personnel.currentSkills(),
                Map.of("mathematics", 0, "physics", 0, "electronics", 0, "artificialIntelligence", 0));
        SaveCodecSupport.requireInactive("personnel.courses", personnel.courses(), List.of());
        SaveCodecSupport.requireInactive("personnel.activeQuote", personnel.activeQuote(), Map.of("kind", "none"));
    }

    static void requireInactiveSeedSpaceLocal(SpaceLocalDto spaceLocal) {
        SaveCodecSupport.requireInactive("spaceLocal.jobs", spaceLocal.jobs(), List.of());
        SaveCodecSupport.requireInactive("spaceLocal.localFlags", spaceLocal.localFlags(), List.of());
        SaveCodecSupport.requireInactive("spaceLocal.pendingOffer", spaceLocal.pendingOffer(), Map.of("kind", "none"));
        SaveCodecSupport.requireInactive(
                "spaceLocal.windowComponentStamps", spaceLocal.windowComponentStamps(), List.of());
    }

    static Map<LocalActor, Integer> parseLocalAvailability(Map<LocalActor, Integer> localAvailability) {
        SaveCodecSupport.required(localAvailability, "local availability");
        var availByActor = UnmodifiableEnumMap.<LocalActor, Integer>builder(LocalActor.class);
        for (Map.Entry<LocalActor, Integer> entry : localAvailability.entrySet()) {
            LocalActor actor = SaveCodecSupport.required(entry.getKey(), "local availability actor");
            Integer count = entry.getValue();
            if (count == null || count < 0) {
                throw new StrictJsonException("Missing or negative numeric value in local availability");
            }
            availByActor.put(actor, count);
        }
        return availByActor.build();
    }

    static PersonnelSnapshot parseSavedPersonnel(
            ParsedJsonObject rawPersonnel, SavedPersonnelDto personnel, ImprovementSelections improvements) {
        var appointments = UnmodifiableEnumMap.<StaffRole, String>builder(StaffRole.class);
        SaveCodecSupport.required(personnel.appointments(), "personnel.appointments")
                .forEach((role, candId) -> {
                    SaveCodecSupport.required(role, "appointment role");
                    if (appointments.containsKey(role)) {
                        throw new StrictJsonException(
                                "Duplicate staff appointment for " + SaveWireSchema.wireKey(role));
                    }
                    appointments.put(role, SaveCodecSupport.required(candId, "candidate"));
                });
        var rawExp = SaveCodecSupport.required(personnel.currentExperience(), "personnel.currentExperience");
        if (rawExp.size() != StaffRole.values().length) {
            throw new StrictJsonException("personnel.currentExperience must cover all four staff roles");
        }
        var exp = UnmodifiableEnumMap.<StaffRole, Integer>builder(StaffRole.class);
        rawExp.forEach((role, val) -> {
            SaveCodecSupport.required(role, "experience role");
            exp.put(role, SaveCodecSupport.required(val, "experience"));
        });
        SkillsDto skillsDto = SaveCodecSupport.required(personnel.currentSkills(), "personnel.currentSkills");
        var skills = new DisciplineLevels(
                SaveCodecSupport.required(skillsDto.mathematics(), "skills.mathematics"),
                SaveCodecSupport.required(skillsDto.physics(), "skills.physics"),
                SaveCodecSupport.required(skillsDto.electronics(), "skills.electronics"),
                SaveCodecSupport.required(skillsDto.artificialIntelligence(), "skills.artificialIntelligence"));
        var courses = new ArrayList<CourseSlot>();
        var seenCourseRoles = EnumSet.noneOf(StaffRole.class);
        for (CourseSlotDto c : SaveCodecSupport.required(personnel.courses(), "personnel.courses")) {
            SaveCodecSupport.required(c, "course slot");
            StaffRole role = SaveCodecSupport.required(c.role(), "course.role");
            if (!seenCourseRoles.add(role)) {
                throw new StrictJsonException("Duplicate course slot for role: " + SaveWireSchema.wireKey(role));
            }
            courses.add(new CourseSlot(
                    role,
                    SaveCodecSupport.required(c.remainingHours(), "course.remainingHours"),
                    SaveCodecSupport.required(c.developerCourse(), "course.developerCourse")));
        }
        ActiveQuoteDto quoteDto = SaveCodecSupport.required(personnel.activeQuote(), "personnel.activeQuote");
        ParsedJsonObject rawQuote = rawPersonnel.requireObject("activeQuote");
        Optional<CourseQuote> quote = switch (SaveCodecSupport.required(
                quoteDto.kind(), "personnel.activeQuote.kind")) {
            case "none" -> {
                rawQuote.requireFields(Set.of("kind"));
                yield Optional.empty();
            }
            case "course-quote" -> {
                rawQuote.requireFields(Set.of("kind", "role", "developerCourse", "price"));
                StaffRole role = SaveCodecSupport.required(quoteDto.role(), "activeQuote.role");
                yield Optional.of(new CourseQuote(
                        role,
                        SaveCodecSupport.required(quoteDto.developerCourse(), "activeQuote.developerCourse"),
                        SaveCodecSupport.required(quoteDto.price(), "activeQuote.price")));
            }
            default -> throw new StrictJsonException("Unsupported personnel.activeQuote kind: " + quoteDto.kind());
        };
        int scientistLoanTimer =
                SaveCodecSupport.requireStoryTimer(personnel.scientistLoanTimer(), "personnel.scientistLoanTimer");
        if (quote.isPresent()) {
            StaffRole quoteRole = quote.get().role();
            if (!appointments.containsKey(quoteRole)) {
                throw new StrictJsonException("Course quote requires hired role: " + SaveWireSchema.wireKey(quoteRole));
            }
            if (courses.stream().anyMatch(c -> c.role() == quoteRole)
                    || (quoteRole == StaffRole.DEVELOPER && scientistLoanTimer > 0)) {
                throw new StrictJsonException(
                        "Course quote conflicts with away role: " + SaveWireSchema.wireKey(quoteRole));
            }
        }
        var parsedPersonnel =
                new PersonnelSnapshot(appointments.build(), exp.build(), skills, courses, quote, scientistLoanTimer);
        if (!improvements.isEnabled(Improvement.UNIVERSITY_COURSES)
                && parsedPersonnel.courses().size() > 1) {
            throw new StrictJsonException("Concurrent advisor courses require UNIVERSITY_COURSES enabled");
        }
        return parsedPersonnel;
    }

    static void validateAdvisorInteraction(SettledInteraction interaction, PersonnelSnapshot parsedPersonnel) {
        if (!(interaction instanceof SettledInteraction.Advisor advisor)) {
            return;
        }
        StaffRole role = advisor.role();
        if (!parsedPersonnel.appointments().containsKey(role)) {
            throw new StrictJsonException("Advisor interaction requires hired role: " + SaveWireSchema.wireKey(role));
        }
        if (parsedPersonnel.courses().stream().anyMatch(c -> c.role() == role)
                || (role == StaffRole.DEVELOPER && parsedPersonnel.scientistLoanTimer() > 0)) {
            throw new StrictJsonException(
                    "Advisor interaction conflicts with away role: " + SaveWireSchema.wireKey(role));
        }
        if (advisor.menuNumber() == 2
                && parsedPersonnel.activeQuote().filter(q -> q.role() == role).isEmpty()) {
            throw new StrictJsonException("Advisor menu 2 requires matching active course quote");
        }
    }

    static Map<String, Object> encodePersonnel(PersonnelSnapshot pSnap, List<CandidateMemory> candidateMemory) {
        var expMap = UnmodifiableEnumMap.<StaffRole, Integer>builder(StaffRole.class);
        for (StaffRole role : StaffRole.values()) {
            expMap.put(role, pSnap.currentExperience().getOrDefault(role, 0));
        }
        var skillsMap = new LinkedHashMap<String, Integer>();
        skillsMap.put("mathematics", pSnap.currentSkills().mathematics());
        skillsMap.put("physics", pSnap.currentSkills().physics());
        skillsMap.put("electronics", pSnap.currentSkills().electronics());
        skillsMap.put("artificialIntelligence", pSnap.currentSkills().artificialIntelligence());
        var coursesByRole = new EnumMap<StaffRole, CourseSlot>(StaffRole.class);
        for (CourseSlot c : pSnap.courses()) {
            coursesByRole.put(c.role(), c);
        }
        var courseList = coursesByRole.values().stream()
                .map(c -> Map.<String, Object>of(
                        "role", c.role(), "remainingHours", c.remainingHours(), "developerCourse", c.developerCourse()))
                .toList();
        var activeQuoteMap = pSnap.activeQuote()
                .<Map<String, Object>>map(q -> Map.of(
                        "kind",
                        "course-quote",
                        "role",
                        q.role(),
                        "developerCourse",
                        q.developerCourse(),
                        "price",
                        q.price()))
                .orElseGet(() -> Map.of("kind", "none"));
        var personnelMap = new LinkedHashMap<String, Object>();
        personnelMap.put("candidateMemory", candidateMemory);
        personnelMap.put("appointments", pSnap.appointments());
        personnelMap.put("currentExperience", expMap.build());
        personnelMap.put("currentSkills", skillsMap);
        personnelMap.put("courses", courseList);
        personnelMap.put("activeQuote", activeQuoteMap);
        personnelMap.put("scientistLoanTimer", pSnap.scientistLoanTimer());
        return personnelMap;
    }

    static SpaceLocalSnapshot parseSavedSpaceLocal(ParsedJsonObject rawSpaceLocal, SavedSpaceLocalDto spaceLocal) {
        List<ParsedJsonObject> rawJobs = rawSpaceLocal.requireObjectList("jobs");
        var jobs = new ArrayList<ActiveLocalJob>(rawJobs.size());
        for (ParsedJsonObject rawJob : rawJobs) {
            jobs.add(parseLocalJob(rawJob));
        }
        Set<SpaceLocalFlag> flags = parseSpaceLocalFlags(spaceLocal.localFlags());
        PendingOfferDto offerDto = SaveCodecSupport.required(spaceLocal.pendingOffer(), "spaceLocal.pendingOffer");
        ParsedJsonObject rawOffer = rawSpaceLocal.requireObject("pendingOffer");
        Optional<PendingLocalOffer> offer = switch (SaveCodecSupport.required(offerDto.kind(), "pendingOffer.kind")) {
            case "none" -> {
                rawOffer.requireFields(Set.of("kind"));
                yield Optional.empty();
            }
            case "offer" -> {
                rawOffer.requireFields(Set.of(
                        "kind",
                        "actor",
                        "menuIndex",
                        "questions",
                        "replied",
                        "selectedQuestion",
                        "replyLine",
                        "nextMenuIndex",
                        "quotedTargetFactionOrdinal",
                        "offerPrice",
                        "replyVariant",
                        "activeDealIndex"));
                yield Optional.of(new PendingLocalOffer(
                        SaveCodecSupport.required(offerDto.actor(), "offer.actor"),
                        SaveCodecSupport.required(offerDto.menuIndex(), "offer.menuIndex"),
                        SaveCodecSupport.required(offerDto.questions(), "offer.questions"),
                        SaveCodecSupport.required(offerDto.replied(), "offer.replied"),
                        SaveCodecSupport.required(offerDto.selectedQuestion(), "offer.selectedQuestion"),
                        SaveCodecSupport.required(offerDto.replyLine(), "offer.replyLine"),
                        SaveCodecSupport.required(offerDto.nextMenuIndex(), "offer.nextMenuIndex"),
                        SaveCodecSupport.required(
                                offerDto.quotedTargetFactionOrdinal(), "offer.quotedTargetFactionOrdinal"),
                        SaveCodecSupport.required(offerDto.offerPrice(), "offer.offerPrice"),
                        SaveCodecSupport.required(offerDto.replyVariant(), "offer.replyVariant"),
                        SaveCodecSupport.required(offerDto.activeDealIndex(), "offer.activeDealIndex")));
            }
            default -> throw new StrictJsonException("Unsupported pendingOffer kind: " + offerDto.kind());
        };
        var windows = new ArrayList<PirateDealWindow>();
        for (DealWindowDto w :
                SaveCodecSupport.required(spaceLocal.windowComponentStamps(), "spaceLocal.windowComponentStamps")) {
            SaveCodecSupport.required(w, "deal window");
            windows.add(new PirateDealWindow(
                    SaveCodecSupport.required(w.startYear(), "window.startYear"),
                    SaveCodecSupport.required(w.startMonth(), "window.startMonth"),
                    SaveCodecSupport.required(w.startDay(), "window.startDay"),
                    SaveCodecSupport.required(w.startHour(), "window.startHour"),
                    SaveCodecSupport.required(w.endYear(), "window.endYear"),
                    SaveCodecSupport.required(w.endMonth(), "window.endMonth"),
                    SaveCodecSupport.required(w.endDay(), "window.endDay"),
                    SaveCodecSupport.required(w.endHour(), "window.endHour")));
        }
        return new SpaceLocalSnapshot(jobs, flags, offer, windows);
    }

    static void validateSpaceLocalInteraction(SettledInteraction interaction, SpaceLocalSnapshot parsedSpaceLocal) {
        if (interaction instanceof SettledInteraction.SpaceLocal sl) {
            if (parsedSpaceLocal.pendingOffer().isEmpty()) {
                throw new StrictJsonException("space-local interaction requires spaceLocal.pendingOffer");
            }
            if (parsedSpaceLocal.pendingOffer().get().replied() != sl.locked()) {
                throw new StrictJsonException("space-local interaction phase conflicts with pendingOffer.replied");
            }
        } else if (parsedSpaceLocal.pendingOffer().isPresent()) {
            throw new StrictJsonException("pendingOffer requires space-local interaction");
        }
    }

    static void validateSpaceLocalInvariants(
            SpaceLocalSnapshot spaceLocal, Map<LocalActor, Integer> availByActor, Politics politics) {
        try {
            SpaceLocalState.restore(
                    availByActor,
                    spaceLocal.localFlags(),
                    spaceLocal.jobs(),
                    spaceLocal.windowComponentStamps(),
                    spaceLocal.pendingOffer());
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw new StrictJsonException("Invalid Space Local state invariant: " + ex.getMessage(), ex);
        }

        var jobsByActor = new EnumMap<LocalActor, ActiveLocalJob>(LocalActor.class);
        for (ActiveLocalJob job : spaceLocal.jobs()) {
            jobsByActor.put(job.actor(), job);
        }
        PendingLocalOffer pending = spaceLocal.pendingOffer().orElse(null);
        if (pending != null) {
            validateGeneralPendingOffer(pending, spaceLocal.localFlags(), availByActor, jobsByActor);
        }
        validateEranInvariants(spaceLocal.localFlags(), availByActor, jobsByActor, pending, politics);
        validateBountyHunterInvariants(spaceLocal.localFlags(), availByActor, jobsByActor, pending);
        validatePirateInvariants(spaceLocal, availByActor, jobsByActor, pending);
        validateSpyInvariants(spaceLocal.localFlags(), availByActor, jobsByActor, pending);
    }

    static Map<String, Object> encodeSpaceLocal(SpaceLocalSnapshot slSnap, Map<LocalActor, Integer> localAvailability) {
        var jobList = slSnap.jobs().stream()
                .map(PersonnelAndSpaceLocalSaveCodec::encodeLocalJob)
                .toList();
        Map<String, Object> offerMap = slSnap.pendingOffer()
                .<Map<String, Object>>map(o -> {
                    var m = new LinkedHashMap<String, Object>();
                    m.put("kind", "offer");
                    m.put("actor", o.actor());
                    m.put("menuIndex", o.menuIndex());
                    m.put("questions", o.questions());
                    m.put("replied", o.replied());
                    m.put("selectedQuestion", o.selectedQuestion());
                    m.put("replyLine", o.replyLine());
                    m.put("nextMenuIndex", o.nextMenuIndex());
                    m.put("quotedTargetFactionOrdinal", o.quotedTargetFactionOrdinal());
                    m.put("offerPrice", o.offerPrice());
                    m.put("replyVariant", o.replyVariant());
                    m.put("activeDealIndex", o.activeDealIndex());
                    return m;
                })
                .orElseGet(() -> Map.of("kind", "none"));
        var windowList = slSnap.windowComponentStamps().stream()
                .map(w -> {
                    var m = new LinkedHashMap<String, Object>();
                    m.put("startYear", w.startYear());
                    m.put("startMonth", w.startMonth());
                    m.put("startDay", w.startDay());
                    m.put("startHour", w.startHour());
                    m.put("endYear", w.endYear());
                    m.put("endMonth", w.endMonth());
                    m.put("endDay", w.endDay());
                    m.put("endHour", w.endHour());
                    return m;
                })
                .toList();
        var spaceLocalMap = new LinkedHashMap<String, Object>();
        spaceLocalMap.put("availability", localAvailability);
        spaceLocalMap.put("jobs", jobList);
        spaceLocalMap.put(
                "localFlags",
                slSnap.localFlags().stream()
                        .sorted(Comparator.comparing(SaveWireSchema::wireKey))
                        .toList());
        spaceLocalMap.put("pendingOffer", offerMap);
        spaceLocalMap.put("windowComponentStamps", windowList);
        return spaceLocalMap;
    }

    private static Set<SpaceLocalFlag> parseSpaceLocalFlags(List<SpaceLocalFlag> rawFlags) {
        SaveCodecSupport.required(rawFlags, "spaceLocal.localFlags");
        var flags = UnmodifiableEnumSet.builder(SpaceLocalFlag.class);
        for (SpaceLocalFlag flag : rawFlags) {
            SaveCodecSupport.required(flag, "spaceLocal.localFlags entry");
            if (flags.contains(flag)) {
                throw new StrictJsonException("Duplicate spaceLocal.localFlags entry: " + SaveWireSchema.wireKey(flag));
            }
            flags.add(flag);
        }
        return flags.build();
    }

    private static ActiveLocalJob parseLocalJob(ParsedJsonObject rawJob) {
        String kind = rawJob.requireString("kind");
        try {
            return switch (kind) {
                case "eran-mission" -> {
                    rawJob.requireFields(Set.of("kind", "remainingHours", "target"));
                    int remainingHours = rawJob.requireInt("remainingHours");
                    EranMissionTarget target = SaveWireSchema.parseEranMissionTarget(rawJob.requireString("target"));
                    yield new ActiveLocalJob.EranMission(remainingHours, target);
                }
                case "bounty-hunt" -> {
                    rawJob.requireFields(Set.of("kind", "remainingHours"));
                    int remainingHours = rawJob.requireInt("remainingHours");
                    yield new ActiveLocalJob.BountyHunt(remainingHours);
                }
                case "pirate-deal" -> {
                    rawJob.requireFields(Set.of("kind", "remainingHours", "dealIndex", "halfShare"));
                    int remainingHours = rawJob.requireInt("remainingHours");
                    int dealIndex = rawJob.requireInt("dealIndex");
                    boolean halfShare = rawJob.requireBoolean("halfShare");
                    yield new ActiveLocalJob.PirateDeal(remainingHours, dealIndex, halfShare);
                }
                case "spy-assignment" -> {
                    rawJob.requireFields(Set.of("kind", "remainingHours", "targetFactionOrdinal", "reportKind"));
                    int remainingHours = rawJob.requireInt("remainingHours");
                    int targetFactionOrdinal = rawJob.requireInt("targetFactionOrdinal");
                    SpyReportKind reportKind = SaveWireSchema.parseSpyReportKind(rawJob.requireString("reportKind"));
                    yield new ActiveLocalJob.SpyAssignment(remainingHours, targetFactionOrdinal, reportKind);
                }
                default -> throw new StrictJsonException("Unsupported spaceLocal job kind: " + kind);
            };
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid spaceLocal job: " + ex.getMessage(), ex);
        }
    }

    private static Map<String, Object> encodeLocalJob(ActiveLocalJob job) {
        return switch (job) {
            case ActiveLocalJob.EranMission e -> {
                var m = new LinkedHashMap<String, Object>();
                m.put("kind", "eran-mission");
                m.put("remainingHours", e.timerHours());
                m.put("target", e.target());
                yield m;
            }
            case ActiveLocalJob.BountyHunt b -> {
                var m = new LinkedHashMap<String, Object>();
                m.put("kind", "bounty-hunt");
                m.put("remainingHours", b.timerHours());
                yield m;
            }
            case ActiveLocalJob.PirateDeal p -> {
                var m = new LinkedHashMap<String, Object>();
                m.put("kind", "pirate-deal");
                m.put("remainingHours", p.timerHours());
                m.put("dealIndex", p.dealIndex());
                m.put("halfShare", p.halfShare());
                yield m;
            }
            case ActiveLocalJob.SpyAssignment s -> {
                var m = new LinkedHashMap<String, Object>();
                m.put("kind", "spy-assignment");
                m.put("remainingHours", s.timerHours());
                m.put("targetFactionOrdinal", s.targetFactionOrdinal());
                m.put("reportKind", s.reportKind());
                yield m;
            }
        };
    }

    private static void validateGeneralPendingOffer(
            PendingLocalOffer pending,
            Set<SpaceLocalFlag> localFlags,
            Map<LocalActor, Integer> availByActor,
            Map<LocalActor, ActiveLocalJob> jobsByActor) {
        LocalActor actor = pending.actor();
        int avail = availByActor.getOrDefault(actor, 0);
        boolean isMkaExitLock = actor == LocalActor.MKA_CONTACT
                && pending.replied()
                && (pending.selectedQuestion() == 8
                        || pending.selectedQuestion() == 9
                        || pending.selectedQuestion() == 10);
        if (isMkaExitLock) {
            if (avail != 1) {
                throw new StrictJsonException(
                        "Locked MKA exit reply requires MKA_CONTACT availability 1, got " + avail);
            }
            if ((pending.selectedQuestion() == 9 || pending.selectedQuestion() == 10)
                    && !localFlags.contains(SpaceLocalFlag.MKA_CONTACT_DISCLOSED)) {
                throw new StrictJsonException("Locked MKA exit question "
                        + pending.selectedQuestion()
                        + " requires flag "
                        + SaveWireSchema.wireKey(SpaceLocalFlag.MKA_CONTACT_DISCLOSED));
            }
        } else {
            boolean basePatron =
                    actor == LocalActor.SPY_HUNTER || actor == LocalActor.INFORMER || actor == LocalActor.BARTENDER;
            if (basePatron ? (avail != 0 && avail != 2) : (avail != 2)) {
                throw new StrictJsonException(
                        "Pending Space Local dialogue for " + actor + " has invalid availability " + avail);
            }
        }
        if (!pending.replied()) {
            ActiveLocalJob activeJob = jobsByActor.get(actor);
            if (activeJob != null && activeJob.timerHours() > 0) {
                throw new StrictJsonException("Unanswered " + actor + " menu cannot coexist with an active timed job");
            }
        }
    }

    private static void validateEranInvariants(
            Set<SpaceLocalFlag> localFlags,
            Map<LocalActor, Integer> availByActor,
            Map<LocalActor, ActiveLocalJob> jobsByActor,
            PendingLocalOffer pending,
            Politics politics) {
        int eranAvail = availByActor.getOrDefault(LocalActor.ERAN, 0);
        boolean bartenderTipSeen = localFlags.contains(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID);
        boolean eranDispatched = localFlags.contains(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED);
        ActiveLocalJob eranJob = jobsByActor.get(LocalActor.ERAN);
        if (eranJob != null) {
            if (!(eranJob instanceof ActiveLocalJob.EranMission)) {
                throw new StrictJsonException("Invalid ERAN job variant: " + eranJob);
            }
            if (!bartenderTipSeen || !eranDispatched || eranAvail != 2) {
                throw new StrictJsonException(
                        "Active ERAN job requires bartender-league-tip-paid, eran-league-mission-accepted, and ERAN availability 2");
            }
        }
        if (pending != null && pending.actor() == LocalActor.ERAN) {
            if (eranAvail != 2) {
                throw new StrictJsonException("ERAN dialogue requires availability 2, got " + eranAvail);
            }
            if (pending.menuIndex() >= 2 && pending.menuIndex() <= 5) {
                FactionRelation lisonianRel = politics.faction(Factions.LISONIAN)
                        .map(Politics.Faction::relation)
                        .orElse(FactionRelation.UNCONTACTED);
                FactionRelation undorlingRel = politics.faction(Factions.UNDORLING)
                        .map(Politics.Faction::relation)
                        .orElse(FactionRelation.UNCONTACTED);
                if (!bartenderTipSeen || !lisonianRel.isHostile() || !undorlingRel.isHostile()) {
                    throw new StrictJsonException(
                            "ERAN rescue menu requires Bartender tip flag and hostile Lisonian/Undorling relations");
                }
                if (!pending.replied() || pending.menuIndex() <= 4) {
                    if (eranDispatched) {
                        throw new StrictJsonException("ERAN menu " + pending.menuIndex()
                                + " cannot already have eran-league-mission-accepted");
                    }
                } else {
                    if (!eranDispatched) {
                        throw new StrictJsonException("Locked ERAN Menu 5 reply requires eran-league-mission-accepted");
                    }
                    EranMissionTarget expectedTarget =
                            pending.selectedQuestion() == 5 ? EranMissionTarget.LISONIAN : EranMissionTarget.UNDORLING;
                    if (!(eranJob instanceof ActiveLocalJob.EranMission mission)
                            || mission.target() != expectedTarget) {
                        throw new StrictJsonException("Locked ERAN Menu 5 reply requires matching active ERAN target "
                                + SaveWireSchema.wireKey(expectedTarget));
                    }
                }
            }
        }
    }

    private static void validateBountyHunterInvariants(
            Set<SpaceLocalFlag> localFlags,
            Map<LocalActor, Integer> availByActor,
            Map<LocalActor, ActiveLocalJob> jobsByActor,
            PendingLocalOffer pending) {
        int bountyAvail = availByActor.getOrDefault(LocalActor.BOUNTY_HUNTER, 0);
        boolean mkaDisclosed = localFlags.contains(SpaceLocalFlag.MKA_CONTACT_DISCLOSED);
        boolean refused = localFlags.contains(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED);
        boolean met = localFlags.contains(SpaceLocalFlag.BOUNTY_HUNTER_MET);
        ActiveLocalJob bountyJob = jobsByActor.get(LocalActor.BOUNTY_HUNTER);
        if (bountyJob != null) {
            if (!(bountyJob instanceof ActiveLocalJob.BountyHunt)) {
                throw new StrictJsonException("Invalid BOUNTY_HUNTER job variant: " + bountyJob);
            }
            if (!met || !mkaDisclosed || bountyAvail != 2) {
                throw new StrictJsonException(
                        "Active BOUNTY_HUNTER job requires bounty-hunter-met, mka-contact-disclosed, and availability 2");
            }
        }
        if (pending != null && pending.actor() == LocalActor.BOUNTY_HUNTER) {
            if (bountyAvail != 2) {
                throw new StrictJsonException("BOUNTY_HUNTER dialogue requires availability 2, got " + bountyAvail);
            }
            int menu = pending.menuIndex();
            if (menu == 1 && !pending.replied() && met) {
                throw new StrictJsonException("Unanswered BOUNTY_HUNTER menu 1 cannot have bounty-hunter-met");
            }
            if (menu >= 2 && menu <= 6 && !met) {
                throw new StrictJsonException("BOUNTY_HUNTER menu " + menu + " requires bounty-hunter-met");
            }
            if (menu == 6 && mkaDisclosed) {
                throw new StrictJsonException("BOUNTY_HUNTER menu 6 cannot have mka-contact-disclosed");
            }
            if (menu == 2 && refused) {
                throw new StrictJsonException("BOUNTY_HUNTER menu 2 cannot have bounty-hunter-refused");
            }
            if (menu == 3 && !refused) {
                throw new StrictJsonException("BOUNTY_HUNTER menu 3 requires bounty-hunter-refused");
            }
            if ((menu == 2 || menu == 3 || menu == 4 || menu == 5) && !mkaDisclosed) {
                throw new StrictJsonException("BOUNTY_HUNTER menu " + menu + " requires mka-contact-disclosed");
            }
            if (pending.replied()) {
                int q = pending.selectedQuestion();
                if (q == 1 && !met) {
                    throw new StrictJsonException("Locked BOUNTY_HUNTER q1 requires bounty-hunter-met");
                }
                if (q == 5 && !refused) {
                    throw new StrictJsonException("Locked BOUNTY_HUNTER q5 requires bounty-hunter-refused");
                }
                if ((q == 4 || q == 6) && !(bountyJob instanceof ActiveLocalJob.BountyHunt)) {
                    throw new StrictJsonException("Locked BOUNTY_HUNTER accept reply requires active bounty-hunt job");
                }
            }
        }
    }

    private static void validatePirateInvariants(
            SpaceLocalSnapshot spaceLocal,
            Map<LocalActor, Integer> availByActor,
            Map<LocalActor, ActiveLocalJob> jobsByActor,
            PendingLocalOffer pending) {
        int pirateAvail = availByActor.getOrDefault(LocalActor.PIRATE, 0);
        boolean introPaid = spaceLocal.localFlags().contains(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID);
        boolean windowsOpened = spaceLocal.localFlags().contains(SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED);
        boolean hasWindows = !spaceLocal.windowComponentStamps().isEmpty();
        ActiveLocalJob pirateJob = jobsByActor.get(LocalActor.PIRATE);
        if (pirateJob != null) {
            if (pirateAvail != 2 || !introPaid || !windowsOpened || !hasWindows) {
                throw new StrictJsonException(
                        "Active PIRATE job requires availability 2, informer-pirate-intro-paid, pirate-deal-windows-opened, and non-empty deal windows");
            }
            if (!(pirateJob instanceof ActiveLocalJob.PirateDeal)) {
                throw new StrictJsonException("Invalid PIRATE job variant: " + pirateJob);
            }
        }
        if (pending != null && pending.actor() == LocalActor.PIRATE) {
            if (pirateAvail != 2) {
                throw new StrictJsonException("PIRATE dialogue requires availability 2, got " + pirateAvail);
            }
            int menu = pending.menuIndex();
            if ((menu == 1 || menu == 2 || menu == 6) && pending.activeDealIndex() != 0) {
                throw new StrictJsonException(
                        "PIRATE menu " + menu + " cannot carry activeDealIndex " + pending.activeDealIndex());
            }
            if (menu == 1 && introPaid) {
                throw new StrictJsonException("PIRATE menu 1 cannot have informer-pirate-intro-paid");
            }
            if (menu >= 2 && menu <= 6 && !introPaid) {
                throw new StrictJsonException("PIRATE menu " + menu + " requires informer-pirate-intro-paid");
            }
            if (menu == 2 && !pending.replied() && windowsOpened) {
                throw new StrictJsonException("Unanswered PIRATE menu 2 cannot have pirate-deal-windows-opened");
            }
            if (((menu == 2 && pending.replied()) || (menu >= 3 && menu <= 6)) && (!windowsOpened || !hasWindows)) {
                throw new StrictJsonException(
                        "PIRATE menu " + menu + " requires pirate-deal-windows-opened and non-empty deal windows");
            }
            if (menu == 5
                    && pending.replied()
                    && pending.replyLine() == 6
                    && !(pirateJob instanceof ActiveLocalJob.PirateDeal)) {
                throw new StrictJsonException("Accepted PIRATE menu 5 deal reply requires active PIRATE job");
            }
        }
    }

    private static void validateSpyInvariants(
            Set<SpaceLocalFlag> localFlags,
            Map<LocalActor, Integer> availByActor,
            Map<LocalActor, ActiveLocalJob> jobsByActor,
            PendingLocalOffer pending) {
        int spyAvail = availByActor.getOrDefault(LocalActor.SPY, 0);
        boolean spyContacted = localFlags.contains(SpaceLocalFlag.SPY_CONTACTED);
        boolean hintGiven = localFlags.contains(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN);
        ActiveLocalJob spyJob = jobsByActor.get(LocalActor.SPY);
        if (spyJob != null) {
            if (!(spyJob instanceof ActiveLocalJob.SpyAssignment) || spyAvail != 2 || !spyContacted) {
                throw new StrictJsonException(
                        "Invalid SPY job: avail=" + spyAvail + ", job=" + spyJob + ", spy-contacted=" + spyContacted);
            }
        }
        if (pending != null && pending.actor() == LocalActor.SPY) {
            if (spyAvail != 2) {
                throw new StrictJsonException("SPY dialogue requires availability 2, got " + spyAvail);
            }
            int menu = pending.menuIndex();
            if (menu == 1 && (spyContacted || hintGiven)) {
                throw new StrictJsonException("SPY menu 1 cannot have spy-contacted or bartender-spy-hint-given");
            }
            if ((menu == 2 || menu == 4 || (menu == 5 && !pending.replied())) && (!hintGiven || spyContacted)) {
                throw new StrictJsonException(
                        "SPY menu " + menu + " requires bartender-spy-hint-given and not spy-contacted");
            }
            if (menu == 5 && pending.replied() && (!hintGiven || !spyContacted)) {
                throw new StrictJsonException(
                        "Locked SPY menu 5 reply requires bartender-spy-hint-given and spy-contacted");
            }
            if ((menu == 3 || (menu >= 6 && menu <= 10)) && !spyContacted) {
                throw new StrictJsonException("SPY menu " + menu + " requires spy-contacted");
            }
            if ((menu == 8 && pending.replied()) || menu == 9) {
                if (!(spyJob instanceof ActiveLocalJob.SpyAssignment spyAssignment)) {
                    throw new StrictJsonException("SPY menu " + menu + " requires an active SPY job or quote carrier");
                }
                boolean expectTimed = menu == 9 && pending.replied() && pending.selectedQuestion() == 23;
                if (expectTimed && spyAssignment.timerHours() <= 0) {
                    throw new StrictJsonException("Locked SPY menu 9 q23 requires positive SPY timerHours");
                }
                if (!expectTimed && spyAssignment.timerHours() != 0) {
                    throw new StrictJsonException(
                            "SPY quote carrier requires timerHours=0, got " + spyAssignment.timerHours());
                }
                if (pending.quotedTargetFactionOrdinal() != spyAssignment.targetFactionOrdinal()
                        || pending.offerPrice() <= 0L) {
                    throw new StrictJsonException("SPY menu " + menu
                            + " requires admitted quotedTargetFactionOrdinal and positive offerPrice");
                }
                if (menu == 8 && pending.replied()) {
                    SpyReportKind expectedKind = switch (pending.replyLine()) {
                        case 10 -> SpyReportKind.POLITICAL;
                        case 11 -> SpyReportKind.ARMY;
                        case 12 -> SpyReportKind.GARRISON;
                        case 13 -> SpyReportKind.WEAPONS;
                        default ->
                            throw new StrictJsonException(
                                    "Locked SPY menu 8 has invalid replyLine: " + pending.replyLine());
                    };
                    if (spyAssignment.reportKind() != expectedKind) {
                        throw new StrictJsonException("Locked SPY menu 8 replyLine "
                                + pending.replyLine()
                                + " requires reportKind "
                                + SaveWireSchema.wireKey(expectedKind)
                                + ", got "
                                + SaveWireSchema.wireKey(spyAssignment.reportKind()));
                    }
                }
            }
        }
    }

    record PersonnelDto(
            List<CandidateMemory> candidateMemory,
            Map<StaffRole, String> appointments,
            Map<StaffRole, Integer> currentExperience,
            Map<String, Integer> currentSkills,
            List<?> courses,
            Map<String, String> activeQuote) {}

    record SavedPersonnelDto(
            List<CandidateMemory> candidateMemory,
            Map<StaffRole, String> appointments,
            Map<StaffRole, Integer> currentExperience,
            SkillsDto currentSkills,
            List<CourseSlotDto> courses,
            ActiveQuoteDto activeQuote,
            Integer scientistLoanTimer) {}

    record SkillsDto(Integer mathematics, Integer physics, Integer electronics, Integer artificialIntelligence) {}

    record CourseSlotDto(StaffRole role, Integer remainingHours, Integer developerCourse) {}

    record ActiveQuoteDto(String kind, StaffRole role, Integer developerCourse, Long price) {}

    record SpaceLocalDto(
            Map<LocalActor, Integer> availability,
            List<?> jobs,
            List<SpaceLocalFlag> localFlags,
            Map<String, String> pendingOffer,
            List<?> windowComponentStamps) {}

    record SavedSpaceLocalDto(
            Map<LocalActor, Integer> availability,
            List<Map<String, Object>> jobs,
            List<SpaceLocalFlag> localFlags,
            PendingOfferDto pendingOffer,
            List<DealWindowDto> windowComponentStamps) {}

    record PendingOfferDto(
            String kind,
            LocalActor actor,
            Integer menuIndex,
            List<Integer> questions,
            Boolean replied,
            Integer selectedQuestion,
            Integer replyLine,
            Integer nextMenuIndex,
            Integer quotedTargetFactionOrdinal,
            Long offerPrice,
            Integer replyVariant,
            Integer activeDealIndex) {}

    record DealWindowDto(
            Integer startYear,
            Integer startMonth,
            Integer startDay,
            Integer startHour,
            Integer endYear,
            Integer endMonth,
            Integer endDay,
            Integer endHour) {}
}
