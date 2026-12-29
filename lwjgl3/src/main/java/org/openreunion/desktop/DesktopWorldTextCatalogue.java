package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;

/** Presentation lookup helpers for systems, bodies, factions, facilities, surfaces, and colonisation labels. */
final class DesktopWorldTextCatalogue {
    static final List<String> FACILITY_KIND_IDS = List.of(
            "command-centre",
            "nuclear-generator",
            "windtrap",
            "mine",
            "derrick",
            "observatory",
            "housing",
            "leisure-centre",
            "stadium",
            "church",
            "storage-bay",
            "spaceport",
            "university",
            "park",
            "hospital",
            "farm",
            "radar",
            "ion-cannon",
            "radiation-shield",
            "energy-shield",
            "food-resources",
            "builder-plant",
            "vehicle-plant",
            "medicine-plant",
            "miner-station");

    private static final List<TextKey> FACILITY_NAME_KEYS = List.of(
            TextKey.FACILITY_COMMAND_CENTRE,
            TextKey.FACILITY_NUCLEAR_GENERATOR,
            TextKey.FACILITY_WINDTRAP,
            TextKey.FACILITY_MINE,
            TextKey.FACILITY_DERRICK,
            TextKey.FACILITY_OBSERVATORY,
            TextKey.FACILITY_HOUSING,
            TextKey.FACILITY_LEISURE_CENTRE,
            TextKey.FACILITY_STADIUM,
            TextKey.FACILITY_CHURCH,
            TextKey.FACILITY_STORAGE_BAY,
            TextKey.FACILITY_SPACEPORT,
            TextKey.FACILITY_UNIVERSITY,
            TextKey.FACILITY_PARK,
            TextKey.FACILITY_HOSPITAL,
            TextKey.FACILITY_FARM,
            TextKey.FACILITY_RADAR,
            TextKey.FACILITY_ION_CANNON,
            TextKey.FACILITY_RADIATION_SHIELD,
            TextKey.FACILITY_ENERGY_SHIELD,
            TextKey.FACILITY_FOOD_RESOURCES,
            TextKey.FACILITY_BUILDER_PLANT,
            TextKey.FACILITY_VEHICLE_PLANT,
            TextKey.FACILITY_MEDICINE_PLANT,
            TextKey.FACILITY_MINER_STATION);

    private static final Map<String, Integer> SYSTEM_ORDINALS = Map.of(
            "amnesty", 1,
            "phoenix", 2,
            "mirach", 3,
            "antares", 4,
            "orionis", 5,
            "lyrae", 6,
            "rigel", 7,
            "sun", 8);

    private static final Map<String, TextKey> FACTION_SINGULAR_KEYS = Map.ofEntries(
            Map.entry("jaanosian", TextKey.FACTION_SINGULAR_JAANOSIAN),
            Map.entry("morgrul", TextKey.FACTION_SINGULAR_MORGRUL),
            Map.entry("kall", TextKey.FACTION_SINGULAR_KALL),
            Map.entry("phelonian", TextKey.FACTION_SINGULAR_PHELONIAN),
            Map.entry("eran", TextKey.FACTION_SINGULAR_ERAN),
            Map.entry("lisonian", TextKey.FACTION_SINGULAR_LISONIAN),
            Map.entry("undorling", TextKey.FACTION_SINGULAR_UNDORLING),
            Map.entry("hirachi", TextKey.FACTION_SINGULAR_HIRACHI),
            Map.entry("druedian", TextKey.FACTION_SINGULAR_DRUEDIAN),
            Map.entry("syonian", TextKey.FACTION_SINGULAR_SYONIAN),
            Map.entry("earthling", TextKey.FACTION_SINGULAR_EARTHLING));

    private static final Map<String, TextKey> FACTION_PLURAL_KEYS = Map.ofEntries(
            Map.entry("jaanosian", TextKey.FACTION_PLURAL_JAANOSIAN),
            Map.entry("morgrul", TextKey.FACTION_PLURAL_MORGRUL),
            Map.entry("kall", TextKey.FACTION_PLURAL_KALL),
            Map.entry("phelonian", TextKey.FACTION_PLURAL_PHELONIAN),
            Map.entry("eran", TextKey.FACTION_PLURAL_ERAN),
            Map.entry("lisonian", TextKey.FACTION_PLURAL_LISONIAN),
            Map.entry("undorling", TextKey.FACTION_PLURAL_UNDORLING),
            Map.entry("hirachi", TextKey.FACTION_PLURAL_HIRACHI),
            Map.entry("druedian", TextKey.FACTION_PLURAL_DRUEDIAN),
            Map.entry("syonian", TextKey.FACTION_PLURAL_SYONIAN),
            Map.entry("earthling", TextKey.FACTION_PLURAL_EARTHLING));

    private static final TextCatalogue DEFAULT_CATALOGUE = TextCatalogueLoader.loadEnglish();

    private DesktopWorldTextCatalogue() {}

    static PlanetPictureAsset resolveCockpitSurfaceAsset(
            DefinitionCatalogue catalogue, ColonyEconomyView eco, String bodyId) {
        if ("amnesty.p7".equals(bodyId)) {
            boolean restricted =
                    eco.body(bodyId).map(BodyEconomyView::cockpitRestrictedArea).orElse(true);
            if (restricted) {
                return PlanetPictureAsset.largeGlobe(12);
            }
        }
        var desc = describeBodySurface(catalogue, bodyId);
        int surf = Math.clamp(desc.surfaceCode(), 0, 12);
        return PlanetPictureAsset.largeGlobe(surf);
    }

    /** Returns 1-based facility kind ordinal ({@code 1..25}) matching {@code EPULET/EPULET<k>.PIC}. */
    static int facilityKindOrdinal(String facilityTypeId) {
        int idx = FACILITY_KIND_IDS.indexOf(facilityTypeId);
        return idx >= 0 ? idx + 1 : 1;
    }

    /** Returns canonical facility type ID for 1-based ordinal ({@code 1..25}). */
    static String facilityTypeIdForKind(int kind1To25) {
        int clamped = Math.clamp(kind1To25, 1, FACILITY_KIND_IDS.size());
        return FACILITY_KIND_IDS.get(clamped - 1);
    }

    /** Returns localised display name suitable for the 14-char/18-char Colony Surface labels. */
    static String facilityDisplayName(int kind1To25, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        int clamped = Math.clamp(kind1To25, 1, FACILITY_NAME_KEYS.size());
        return textCatalogue.get(FACILITY_NAME_KEYS.get(clamped - 1));
    }

    /** Resolves 1-based star system ordinal ({@code 1..8}) for {@code PLANETS/NAPR<n>.PIC}. */
    static int systemOrdinal(DefinitionCatalogue catalogue, String systemId) {
        Integer known = SYSTEM_ORDINALS.get(systemId);
        if (known != null) {
            return known;
        }
        int idx = 1;
        for (var sys : catalogue.systems()) {
            if (sys.id().value().equals(systemId)) {
                return idx;
            }
            idx++;
        }
        return 1;
    }

    /** Resolves capitalised star system name for {@code bodyId} (e.g. {@code "amnesty.p3"} -> {@code "Amnesty"}). */
    static String resolveSystemDisplayName(DefinitionCatalogue catalogue, String bodyId) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (bodyId == null || bodyId.isEmpty()) {
            return "";
        }
        int dot = bodyId.indexOf('.');
        String rawSystemId = dot >= 0 ? bodyId.substring(0, dot) : bodyId;
        return capitaliseSystemName(rawSystemId);
    }

    private static String capitaliseSystemName(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    /** Returns whether {@code tileIndex} on {@code terrainBinding} blocks facility placement. */
    static boolean isTerrainTileBlocked(DefinitionCatalogue catalogue, int terrainBinding, int tileIndex) {
        Objects.requireNonNull(catalogue, "catalogue");
        return catalogue.terrainPolicy(terrainBinding).isBlocked(tileIndex);
    }

    /** Returns true if {@code catalogue} allows building {@code facilityTypeId} on {@code bodyId}. */
    static boolean isFacilityBuildableOnBody(DefinitionCatalogue catalogue, String bodyId, String facilityTypeId) {
        for (var body : catalogue.bodies()) {
            if (body.id().value().equals(bodyId)) {
                var profile = catalogue.surfaceProfile(body.surfaceProfile());
                for (var fac : catalogue.facilityTypes()) {
                    if (fac.id().value().equals(facilityTypeId)) {
                        return profile.facilityOutputFactor(fac.id()) > 0;
                    }
                }
            }
        }
        return false;
    }

    /** Returns facility category ordinal ({@code 0..9}) driving Colony Surface info row layout. */
    static int facilityCategoryOrdinal(String typeId) {
        return switch (typeId) {
            case "park" -> 0;
            case "nuclear-generator", "windtrap" -> 1;
            case "mine", "derrick" -> 2;
            case "observatory",
                    "leisure-centre",
                    "stadium",
                    "church",
                    "storage-bay",
                    "spaceport",
                    "university",
                    "hospital" -> 3;
            case "radar" -> 4;
            case "ion-cannon", "radiation-shield", "energy-shield" -> 5;
            case "farm", "food-resources", "builder-plant", "vehicle-plant", "medicine-plant" -> 6;
            case "housing" -> 7;
            case "command-centre" -> 8;
            case "miner-station" -> 9;
            default -> 0;
        };
    }

    /**
     * Returns {@code {productionRow, workersRow, energyRow}} ({@code 1}/{@code 2} when shown, {@code -1} when omitted).
     */
    static int[] surfaceCategoryRows(int category) {
        return switch (category) {
            case 1, 8 -> new int[] {1, 2, -1};
            case 2 -> new int[] {1, -1, 2};
            case 3, 6 -> new int[] {-1, 1, 2};
            case 4, 5, 7 -> new int[] {-1, -1, 1};
            case 9 -> new int[] {1, -1, -1};
            default -> new int[] {-1, -1, -1};
        };
    }

    /**
     * Checks facility build-selector eligibility across research, builder availability, mining readiness, and terrain.
     */
    static boolean isFacilitySelectableOnBody(
            DefinitionCatalogue catalogue, CampaignView.Active active, String bodyId, String facilityTypeId) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(bodyId, "bodyId");
        Objects.requireNonNull(facilityTypeId, "facilityTypeId");

        ColonyEconomyView eco = active.economy();
        boolean mineable = DesktopInputSupport.isBodyMiningReady(active, bodyId);
        if ("mine".equals(facilityTypeId) && !mineable) {
            return false;
        }
        if ("derrick".equals(facilityTypeId)
                && (!mineable || describeBodySurface(catalogue, bodyId).deposit(0) < 10)) {
            return false;
        }
        BuildGuardInfo guard = describeBuildGuardInfo(catalogue, facilityTypeId);
        if (guard.requiredInvention().isEmpty()) {
            int builderExp = eco.personnel().experience().getOrDefault(StaffRole.BUILDER, 0);
            if (builderExp < guard.requiredBuilderRank()) {
                return false;
            }
        } else {
            String requiredInvention = guard.requiredInvention().get();
            boolean done = eco.research().projects().stream()
                    .anyMatch(
                            p -> requiredInvention.equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
            if (!done) {
                return false;
            }
        }
        return isFacilityBuildableOnBody(catalogue, bodyId, facilityTypeId);
    }

    /** Returns the lowest facility kind ({@code 1..25}) selectable on {@code bodyId}, falling back to {@code 1}. */
    static int firstSelectableFacilityKind(DefinitionCatalogue catalogue, CampaignView.Active active, String bodyId) {
        for (int kind = 1; kind <= FACILITY_KIND_IDS.size(); kind++) {
            if (isFacilitySelectableOnBody(catalogue, active, bodyId, facilityTypeIdForKind(kind))) {
                return kind;
            }
        }
        return 1;
    }

    /** Resolves surface profile info and ore deposits via {@code var} without importing definition subpackages. */
    static BodySurfaceDescriptor describeBodySurface(DefinitionCatalogue catalogue, String bodyId) {
        for (var body : catalogue.bodies()) {
            if (body.id().value().equals(bodyId)) {
                var profile = catalogue.surfaceProfile(body.surfaceProfile());
                var binding = body.mapBinding();
                var loc = body.location();
                var richness = body.oreRichness();
                boolean moon = loc.isMoon();
                int planetOrdinal = loc.planetOrdinal();
                int moonOrdinalWithinSystem = moon ? moonSystemOrdinal(catalogue, bodyId) : 0;
                int[] deposits = {
                    richness.detoxin(),
                    richness.energon(),
                    richness.kremir(),
                    richness.lepitium(),
                    richness.raenium(),
                    richness.texon()
                };
                return new BodySurfaceDescriptor(
                        systemOrdinal(catalogue, loc.system().value()),
                        moon,
                        planetOrdinal,
                        moonOrdinalWithinSystem,
                        profile.surfaceCode(),
                        profile.terrainBinding(),
                        profile.colonisable(),
                        binding.surfaceCode(),
                        binding.variant(),
                        deposits);
            }
        }
        return new BodySurfaceDescriptor(1, false, 5, 0, 1, 1, true, 1, 0, new int[] {0, 40, 20, 10, 0, 10});
    }

    /** Returns whether {@code bodyId} has the {@code gaseous} surface profile. */
    static boolean isGaseousBody(DefinitionCatalogue catalogue, String bodyId) {
        for (var body : catalogue.bodies()) {
            if (body.id().value().equals(bodyId)) {
                return "gaseous".equals(body.surfaceProfile().value());
            }
        }
        return false;
    }

    /** Resolves the zoomed parent planet ID for a moon, or returns {@code bodyId} when already a planet. */
    static String resolveZoomPlanetId(DefinitionCatalogue catalogue, String bodyId) {
        for (var body : catalogue.bodies()) {
            if (body.id().value().equals(bodyId)) {
                var loc = body.location();
                if (!loc.isMoon()) {
                    return bodyId;
                }
                for (var candidate : catalogue.bodies()) {
                    var candLoc = candidate.location();
                    if (candLoc.system().equals(loc.system())
                            && !candLoc.isMoon()
                            && candLoc.planetOrdinal() == loc.planetOrdinal()) {
                        return candidate.id().value();
                    }
                }
                return bodyId;
            }
        }
        return bodyId;
    }

    private static int moonSystemOrdinal(DefinitionCatalogue catalogue, String targetBodyId) {
        String targetSystem = null;
        for (var b : catalogue.bodies()) {
            if (b.id().value().equals(targetBodyId)) {
                targetSystem = b.location().system().value();
                break;
            }
        }
        if (targetSystem == null) {
            return 1;
        }
        int moonCount = 0;
        for (var b : catalogue.bodies()) {
            if (b.location().system().value().equals(targetSystem)
                    && b.location().isMoon()) {
                moonCount++;
                if (b.id().value().equals(targetBodyId)) {
                    return moonCount;
                }
            }
        }
        return 1;
    }

    /** Resolves facility definition fields via {@code var} without importing restricted definition subpackages. */
    static FacilityInfo describeFacility(DefinitionCatalogue catalogue, String facilityTypeId) {
        for (var f : catalogue.facilityTypes()) {
            if (f.id().value().equals(facilityTypeId)) {
                return new FacilityInfo(f.cost(), f.workerDemand(), f.energyDemand(), f.powerGeneration());
            }
        }
        return new FacilityInfo(0, 0, 0, 0);
    }

    /** Resolves facility construction prerequisites via {@code var} without importing definition subpackages. */
    static BuildGuardInfo describeBuildGuardInfo(DefinitionCatalogue catalogue, String facilityTypeId) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(facilityTypeId, "facilityTypeId");
        for (var f : catalogue.facilityTypes()) {
            if (f.id().value().equals(facilityTypeId)) {
                var prereqs = f.buildPrerequisites();
                var reqIds = new ArrayList<String>();
                for (var req : prereqs.requiredFacilities()) {
                    reqIds.add(req.value());
                }
                var reqInv = prereqs.requiredInvention().map(id -> id.value());
                return new BuildGuardInfo(prereqs.requiredBuilderRank(), reqIds, reqInv);
            }
        }
        return new BuildGuardInfo(0, List.of(), Optional.empty());
    }

    /** Formats localised tax rate level {@code 0..7} for Planet Info. */
    static String formatTaxRateName(int taxRate, boolean ownBody, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (!ownBody) {
            return textCatalogue.get(TextKey.TAX_NO);
        }
        return switch (Math.clamp(taxRate, 0, 7)) {
            case 0 -> textCatalogue.get(TextKey.TAX_NONE);
            case 1 -> textCatalogue.get(TextKey.TAX_MINIMAL);
            case 2 -> textCatalogue.get(TextKey.TAX_LOW);
            case 3 -> textCatalogue.get(TextKey.TAX_NORMAL);
            case 4 -> textCatalogue.get(TextKey.TAX_HIGH);
            case 5 -> textCatalogue.get(TextKey.TAX_DIFFICULT);
            case 6 -> textCatalogue.get(TextKey.TAX_VERY_DIFFICULT);
            case 7 -> textCatalogue.get(TextKey.TAX_OPPRESSING);
            default -> textCatalogue.get(TextKey.TAX_NO);
        };
    }

    /** Formats localised development / resistance level label for Planet Info. */
    static String formatDevelopmentLabel(int development, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        int step = (development >= 0 && development < 70) ? (development / 10) : -1;
        return switch (step) {
            case 0 -> textCatalogue.get(TextKey.DEV_NO);
            case 1 -> textCatalogue.get(TextKey.DEV_UNDER_DEVELOPED);
            case 2 -> textCatalogue.get(TextKey.DEV_POOR);
            case 3 -> textCatalogue.get(TextKey.DEV_DEVELOPING);
            case 4 -> textCatalogue.get(TextKey.DEV_ENHANCED);
            case 5 -> textCatalogue.get(TextKey.DEV_HIGH_TECH);
            case 6 -> textCatalogue.get(TextKey.DEV_SUPER_TECH);
            default -> textCatalogue.get(TextKey.DEV_UNKNOWN);
        };
    }

    /** Formats localised Planet Info development / resistance label gated by foreign {@code infoLevel}. */
    static String formatDevelopmentLabel(BodyEconomyView body, int infoLevel, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (!body.ownedByPlayer() && body.hasAlienSurfaceOverlay()) {
            if (infoLevel < 30) {
                return textCatalogue.get(TextKey.DEV_NO);
            }
            if (infoLevel < 40) {
                return textCatalogue.get(TextKey.DEV_UNKNOWN);
            }
        }
        return formatDevelopmentLabel(body.development(), textCatalogue);
    }

    /** Formats surface classification and colony suffix for Planet Info. */
    static String formatSurfaceTypeSummary(
            BodySurfaceDescriptor desc, BodyEconomyView body, int infoLevel, boolean surveyed) {
        return formatSurfaceTypeSummary(desc, body, infoLevel, surveyed, DEFAULT_CATALOGUE);
    }

    /** Formats localised surface classification and colony suffix for Planet Info. */
    static String formatSurfaceTypeSummary(
            BodySurfaceDescriptor desc,
            BodyEconomyView body,
            int infoLevel,
            boolean surveyed,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (infoLevel < 6) {
            return textCatalogue.get(TextKey.SURFACE_TYPE_UNKNOWN);
        }
        String base = switch (desc.surfaceCode()) {
            case 1 -> textCatalogue.get(TextKey.SURFACE_TYPE_1);
            case 2 -> textCatalogue.get(TextKey.SURFACE_TYPE_2);
            case 3 -> textCatalogue.get(TextKey.SURFACE_TYPE_3);
            case 4 -> textCatalogue.get(TextKey.SURFACE_TYPE_4);
            case 5 -> textCatalogue.get(TextKey.SURFACE_TYPE_5);
            case 6 -> textCatalogue.get(TextKey.SURFACE_TYPE_6);
            case 7 -> textCatalogue.get(TextKey.SURFACE_TYPE_7);
            case 8 -> textCatalogue.get(TextKey.SURFACE_TYPE_8);
            case 9 -> textCatalogue.get(TextKey.SURFACE_TYPE_9);
            case 10 -> textCatalogue.get(TextKey.SURFACE_TYPE_10);
            default -> textCatalogue.get(TextKey.SURFACE_TYPE_NO_DATA);
        };
        boolean colonisable = desc.colonisable();
        String suffix = "";
        if (infoLevel >= 20) {
            suffix = (!surveyed || !colonisable)
                    ? textCatalogue.get(TextKey.SURFACE_TYPE_UNINHABITABLE)
                    : textCatalogue.get(TextKey.SURFACE_TYPE_LIFE_SUPPORTING);
        }
        if (infoLevel >= 30 && infoLevel < 40 && !body.ownedByPlayer() && body.hasAlienSurfaceOverlay()) {
            suffix = textCatalogue.get(TextKey.SURFACE_TYPE_ENEMY_MOVEMENT);
        }
        if (surveyed && colonisable && infoLevel >= 40) {
            if (body.ownedByPlayer()) {
                if (body.founded()) {
                    suffix = textCatalogue.get(TextKey.SURFACE_TYPE_COLONY);
                } else if (body.foundingPending() || body.foundingHoursRemaining() > 0) {
                    suffix = textCatalogue.get(TextKey.SURFACE_TYPE_UNDER_COLONISATION);
                }
            } else if (body.hasAlienSurfaceOverlay() && body.alienColonyVisible()) {
                suffix = textCatalogue.get(TextKey.SURFACE_TYPE_ALIEN_COLONY);
            }
        }
        return suffix.isEmpty() ? base : base + ", " + suffix;
    }

    /** Formats the Planet Info population and attitude line using delivered colony morale. */
    static String formatPopulationAttitude(BodyEconomyView body) {
        return formatPopulationAttitude(body, DEFAULT_CATALOGUE);
    }

    /** Formats the localised Planet Info population and attitude line using delivered colony morale. */
    static String formatPopulationAttitude(BodyEconomyView body, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (!body.ownedByPlayer()) {
            return body.population() == 0
                    ? textCatalogue.get(TextKey.ATTITUDE_EMPTY_PLANET)
                    : textCatalogue.get(TextKey.ATTITUDE_UNKNOWN);
        }
        if (body.population() == 0) {
            return textCatalogue.get(TextKey.ATTITUDE_NO);
        }
        double morale = body.morale();
        int step = (Double.isFinite(morale) && morale >= 0.0 && morale < 70.0) ? ((int) Math.floor(morale)) / 10 : -1;
        Map<String, Integer> countArg = Map.of("count", body.population());
        return switch (step) {
            case 0 -> textCatalogue.format(TextKey.ATTITUDE_MORALE_0, countArg);
            case 1 -> textCatalogue.format(TextKey.ATTITUDE_MORALE_1, countArg);
            case 2 -> textCatalogue.format(TextKey.ATTITUDE_MORALE_2, countArg);
            case 3 -> textCatalogue.format(TextKey.ATTITUDE_MORALE_3, countArg);
            case 4 -> textCatalogue.format(TextKey.ATTITUDE_MORALE_4, countArg);
            case 5 -> textCatalogue.format(TextKey.ATTITUDE_MORALE_5, countArg);
            case 6 -> textCatalogue.format(TextKey.ATTITUDE_MORALE_6, countArg);
            default -> Integer.toString(body.population());
        };
    }

    /** Formats the Planet Info population and attitude line including foreign intelligence thresholds. */
    static String formatPopulationAttitude(
            BodyEconomyView body, BodySurfaceDescriptor desc, int infoLevel, boolean surveyed) {
        return formatPopulationAttitude(body, desc, infoLevel, surveyed, DEFAULT_CATALOGUE);
    }

    /** Formats the localised Planet Info population and attitude line including foreign intelligence thresholds. */
    static String formatPopulationAttitude(
            BodyEconomyView body,
            BodySurfaceDescriptor desc,
            int infoLevel,
            boolean surveyed,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (!body.ownedByPlayer() && body.hasAlienSurfaceOverlay()) {
            if (infoLevel < 30) {
                return textCatalogue.get(TextKey.ATTITUDE_NO);
            }
            if (infoLevel < 40) {
                return textCatalogue.get(TextKey.ATTITUDE_UNKNOWN);
            }
            String countText = body.population() == 0
                    ? textCatalogue.get(TextKey.ATTITUDE_NO)
                    : Integer.toString(body.population());
            return textCatalogue.format(TextKey.ATTITUDE_ALIEN, Map.of("count", countText));
        }
        if (body.ownedByPlayer() && body.population() > 0) {
            return formatPopulationAttitude(body, textCatalogue);
        }
        if (surveyed
                && desc.colonisable()
                && infoLevel >= 30
                && (!body.ownedByPlayer()
                        || (!body.founded() && !body.foundingPending() && body.foundingHoursRemaining() == 0))) {
            return textCatalogue.get(TextKey.ATTITUDE_EMPTY_PLANET);
        }
        return textCatalogue.get(TextKey.ATTITUDE_NO);
    }

    /** Returns localised hover captions for the six Colonisation starter slots ({@code 1..6}). */
    static List<String> colonisationStarterCaptions(TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        var captions = new ArrayList<String>(ColonyStarterCatalogue.SLOT_COUNT);
        for (ColonyStarterCatalogue.Entry entry : ColonyStarterCatalogue.entries()) {
            captions.add(facilityDisplayName(
                    facilityKindOrdinal(entry.facilityTypeId().value()), textCatalogue));
        }
        return List.copyOf(captions);
    }

    /** Formats localised diameter readout below InfoLevel 3. */
    static String formatDiameter(int infoLevel, BodySurfaceDescriptor desc, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (infoLevel < 3) {
            return textCatalogue.get(TextKey.PLANET_INFO_UNKNOWN_DIAMETER);
        }
        int km;
        if (desc.moon()) {
            km = 3_200 + (desc.planetOrdinal() * 420) + (desc.moonSystemOrdinal() * 260);
        } else {
            km = 9_600 + (desc.surfaceCode() * 850) + (desc.planetOrdinal() * 310);
        }
        return String.format(Locale.ROOT, "%6d", km);
    }

    /** Formats localised temperature readout below InfoLevel 5. */
    static String formatTemperature(int infoLevel, int surfaceCode, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (infoLevel < 5) {
            return textCatalogue.get(TextKey.PLANET_INFO_UNKNOWN_TEMP);
        }
        int temp = switch (surfaceCode) {
            case 1 -> 22;
            case 3 -> -65;
            case 4 -> 18;
            case 5 -> 34;
            case 6 -> 45;
            case 7 -> 28;
            case 8 -> -15;
            case 9 -> 320;
            default -> -120;
        };
        return String.format(Locale.ROOT, "%4d", temp);
    }

    /** Returns the canonical faction ordinal ({@code 2..12}) matching authored order, or {@code -1} if unknown. */
    static int factionOrdinal(DefinitionCatalogue catalogue, String factionId) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (factionId == null || factionId.isEmpty()) {
            return -1;
        }
        var defs = catalogue.factions();
        for (int i = 0; i < defs.size(); i++) {
            if (defs.get(i).id().value().equals(factionId)) {
                return i + 2;
            }
        }
        return -1;
    }

    /** Resolves a singular faction display name from {@code textCatalogue}, falling back to {@code fallback}. */
    static String resolveFactionSingularName(String factionId, String fallback, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        TextKey key = factionId == null ? null : FACTION_SINGULAR_KEYS.get(factionId);
        if (key != null) {
            return textCatalogue.get(key);
        }
        return fallback == null ? "" : fallback;
    }

    /** Resolves a plural faction display name by canonical ordinal ({@code 2..12}), falling back cleanly. */
    static String resolveFactionPluralByOrdinal(
            DefinitionCatalogue catalogue, int visibleOwnerOrdinal, String fallback, TextCatalogue textCatalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (visibleOwnerOrdinal >= 2) {
            int idx = visibleOwnerOrdinal - 2;
            String factionId = idx < catalogue.factions().size()
                    ? catalogue.factions().get(idx).id().value()
                    : null;
            TextKey key = factionId == null ? null : FACTION_PLURAL_KEYS.get(factionId);
            if (key != null) {
                return textCatalogue.get(key);
            }
        }
        return fallback == null ? "" : fallback;
    }

    record BodySurfaceDescriptor(
            int systemOrdinal,
            boolean moon,
            int planetOrdinal,
            int moonSystemOrdinal,
            int surfaceCode,
            int terrainBinding,
            boolean colonisable,
            int mapSurfaceCode,
            int mapVariant,
            int[] deposits) {
        BodySurfaceDescriptor {
            Objects.requireNonNull(deposits, "deposits");
            if (deposits.length != 6) {
                throw new IllegalArgumentException("Expected 6 ore deposits, got " + deposits.length);
            }
            deposits = deposits.clone();
        }

        @Override
        public int[] deposits() {
            return deposits.clone();
        }

        int deposit(int idx) {
            return deposits[Math.clamp(idx, 0, deposits.length - 1)];
        }

        SurfaceMapAsset mapAsset() {
            return SurfaceMapAsset.of(mapSurfaceCode, mapVariant);
        }

        String mapRelativePath() {
            return mapAsset().canonicalRelativePath();
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof BodySurfaceDescriptor that)) {
                return false;
            }
            return systemOrdinal == that.systemOrdinal
                    && moon == that.moon
                    && planetOrdinal == that.planetOrdinal
                    && moonSystemOrdinal == that.moonSystemOrdinal
                    && surfaceCode == that.surfaceCode
                    && terrainBinding == that.terrainBinding
                    && colonisable == that.colonisable
                    && mapSurfaceCode == that.mapSurfaceCode
                    && mapVariant == that.mapVariant
                    && Arrays.equals(deposits, that.deposits);
        }

        @Override
        public int hashCode() {
            int result = Objects.hash(
                    systemOrdinal,
                    moon,
                    planetOrdinal,
                    moonSystemOrdinal,
                    surfaceCode,
                    terrainBinding,
                    colonisable,
                    mapSurfaceCode,
                    mapVariant);
            return (31 * result) + Arrays.hashCode(deposits);
        }

        @Override
        public String toString() {
            return "BodySurfaceDescriptor[systemOrdinal="
                    + systemOrdinal
                    + ", moon="
                    + moon
                    + ", planetOrdinal="
                    + planetOrdinal
                    + ", moonSystemOrdinal="
                    + moonSystemOrdinal
                    + ", surfaceCode="
                    + surfaceCode
                    + ", terrainBinding="
                    + terrainBinding
                    + ", colonisable="
                    + colonisable
                    + ", mapSurfaceCode="
                    + mapSurfaceCode
                    + ", mapVariant="
                    + mapVariant
                    + ", deposits="
                    + Arrays.toString(deposits)
                    + "]";
        }
    }

    record BuildGuardInfo(
            int requiredBuilderRank, List<String> requiredFacilityIds, Optional<String> requiredInvention) {
        BuildGuardInfo {
            requiredFacilityIds = List.copyOf(requiredFacilityIds);
            Objects.requireNonNull(requiredInvention, "requiredInvention");
        }
    }

    record FacilityInfo(int cost, int workerDemand, int energyDemand, int powerGeneration) {}
}
