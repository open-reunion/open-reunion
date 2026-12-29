package org.openreunion.session.projection;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.OreKind;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.UnitClass;

/** Redacted per-body colonisation, civil status, mining capacity, alien visibility, and storage summary. */
public record BodyEconomyView(
        String bodyId,
        boolean ownedByPlayer,
        boolean founded,
        int foundingHoursRemaining,
        int population,
        int growthRemainder,
        int hospitalRemainder,
        int development,
        int taxRate,
        double morale,
        int moraleTarget,
        int livingCapacity,
        int foodCapacity,
        int hospitalCapacity,
        boolean foodShortage,
        boolean housingShortage,
        boolean hospitalShortage,
        boolean medicineShortage,
        boolean stadiumShortage,
        boolean universityShortage,
        boolean diseaseActive,
        ColonyHazardState hazard,
        int lowMoraleHours,
        List<EpisodeView> episodes,
        int constructionPower,
        int solarSatellites,
        int deployedDroids,
        CampaignResources ores,
        long storageCapacityPerOre,
        boolean storageAlertArmed,
        Set<OreKind> storageFullOres,
        boolean cockpitRestrictedArea,
        int visibleOwnerOrdinal,
        LocalisedText visibleOwnerDisplayName,
        boolean alienColonyVisible,
        boolean alienMinerStationVisible,
        boolean hasAlienSurfaceOverlay,
        int starMapOwnerFlag,
        boolean hasZoomedVisibleBase,
        Map<UnitClass, Integer> visibleAlienGarrison,
        SatelliteState satellite,
        int spyShips,
        boolean hasZoomedAlliedForce,
        boolean foundingPending) {

    public BodyEconomyView {
        Objects.requireNonNull(bodyId, "bodyId");
        Objects.requireNonNull(episodes, "episodes");
        Objects.requireNonNull(ores, "ores");
        Objects.requireNonNull(visibleOwnerDisplayName, "visibleOwnerDisplayName");
        episodes = List.copyOf(episodes);
        storageFullOres = UnmodifiableEnumSet.copyOf(OreKind.class, storageFullOres);
        visibleAlienGarrison = UnmodifiableEnumMap.copyOf(UnitClass.class, visibleAlienGarrison);
    }

    /** Active or cooling civil shortage/service notice episode on one colony. */
    public record EpisodeView(CivilCondition condition, int tier, int clearStreak) {
        public EpisodeView {
            Objects.requireNonNull(condition, "condition");
        }
    }

    /** Creates a mutable builder requiring {@code bodyId} and {@code ores}. */
    public static Builder builder(String bodyId, CampaignResources ores) {
        return new Builder(bodyId, ores);
    }

    /** Creates a mutable builder pre-populated with this body summary. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Validated builder for {@link BodyEconomyView}. */
    public static final class Builder {
        private String bodyId;
        private boolean ownedByPlayer;
        private boolean founded;
        private int foundingHoursRemaining;
        private int population;
        private int growthRemainder;
        private int hospitalRemainder;
        private int development;
        private int taxRate;
        private double morale;
        private int moraleTarget;
        private int livingCapacity;
        private int foodCapacity;
        private int hospitalCapacity;
        private boolean foodShortage;
        private boolean housingShortage;
        private boolean hospitalShortage;
        private boolean medicineShortage;
        private boolean stadiumShortage;
        private boolean universityShortage;
        private boolean diseaseActive;
        private ColonyHazardState hazard = ColonyHazardState.NONE;
        private int lowMoraleHours;
        private List<EpisodeView> episodes = List.of();
        private int constructionPower;
        private int solarSatellites;
        private int deployedDroids;
        private CampaignResources ores;
        private long storageCapacityPerOre;
        private boolean storageAlertArmed;
        private Set<OreKind> storageFullOres = UnmodifiableEnumSet.empty(OreKind.class);
        private boolean cockpitRestrictedArea;
        private int visibleOwnerOrdinal;
        private LocalisedText visibleOwnerDisplayName = LocalisedText.NONE;
        private boolean alienColonyVisible;
        private boolean alienMinerStationVisible;
        private boolean hasAlienSurfaceOverlay;
        private int starMapOwnerFlag;
        private boolean hasZoomedVisibleBase;
        private Map<UnitClass, Integer> visibleAlienGarrison = UnmodifiableEnumMap.empty(UnitClass.class);
        private SatelliteState satellite = SatelliteState.NONE;
        private int spyShips;
        private boolean hasZoomedAlliedForce;
        private boolean foundingPending;

        private Builder(String bodyId, CampaignResources ores) {
            this.bodyId = Objects.requireNonNull(bodyId, "bodyId");
            this.ores = Objects.requireNonNull(ores, "ores");
        }

        private Builder(BodyEconomyView src) {
            this.bodyId = src.bodyId;
            this.ownedByPlayer = src.ownedByPlayer;
            this.founded = src.founded;
            this.foundingHoursRemaining = src.foundingHoursRemaining;
            this.population = src.population;
            this.growthRemainder = src.growthRemainder;
            this.hospitalRemainder = src.hospitalRemainder;
            this.development = src.development;
            this.taxRate = src.taxRate;
            this.morale = src.morale;
            this.moraleTarget = src.moraleTarget;
            this.livingCapacity = src.livingCapacity;
            this.foodCapacity = src.foodCapacity;
            this.hospitalCapacity = src.hospitalCapacity;
            this.foodShortage = src.foodShortage;
            this.housingShortage = src.housingShortage;
            this.hospitalShortage = src.hospitalShortage;
            this.medicineShortage = src.medicineShortage;
            this.stadiumShortage = src.stadiumShortage;
            this.universityShortage = src.universityShortage;
            this.diseaseActive = src.diseaseActive;
            this.hazard = src.hazard;
            this.lowMoraleHours = src.lowMoraleHours;
            this.episodes = src.episodes;
            this.constructionPower = src.constructionPower;
            this.solarSatellites = src.solarSatellites;
            this.deployedDroids = src.deployedDroids;
            this.ores = src.ores;
            this.storageCapacityPerOre = src.storageCapacityPerOre;
            this.storageAlertArmed = src.storageAlertArmed;
            this.storageFullOres = src.storageFullOres;
            this.cockpitRestrictedArea = src.cockpitRestrictedArea;
            this.visibleOwnerOrdinal = src.visibleOwnerOrdinal;
            this.visibleOwnerDisplayName = src.visibleOwnerDisplayName;
            this.alienColonyVisible = src.alienColonyVisible;
            this.alienMinerStationVisible = src.alienMinerStationVisible;
            this.hasAlienSurfaceOverlay = src.hasAlienSurfaceOverlay;
            this.starMapOwnerFlag = src.starMapOwnerFlag;
            this.hasZoomedVisibleBase = src.hasZoomedVisibleBase;
            this.visibleAlienGarrison = src.visibleAlienGarrison;
            this.satellite = src.satellite;
            this.spyShips = src.spyShips;
            this.hasZoomedAlliedForce = src.hasZoomedAlliedForce;
            this.foundingPending = src.foundingPending;
        }

        public Builder bodyId(String value) {
            this.bodyId = Objects.requireNonNull(value, "bodyId");
            return this;
        }

        public Builder ownedByPlayer(boolean value) {
            this.ownedByPlayer = value;
            return this;
        }

        public Builder founded(boolean value) {
            this.founded = value;
            return this;
        }

        public Builder foundingHoursRemaining(int value) {
            this.foundingHoursRemaining = value;
            return this;
        }

        public Builder population(int value) {
            this.population = value;
            return this;
        }

        public Builder growthRemainder(int value) {
            this.growthRemainder = value;
            return this;
        }

        public Builder hospitalRemainder(int value) {
            this.hospitalRemainder = value;
            return this;
        }

        public Builder development(int value) {
            this.development = value;
            return this;
        }

        public Builder taxRate(int value) {
            this.taxRate = value;
            return this;
        }

        public Builder morale(double value) {
            this.morale = value;
            return this;
        }

        public Builder moraleTarget(int value) {
            this.moraleTarget = value;
            return this;
        }

        public Builder livingCapacity(int value) {
            this.livingCapacity = value;
            return this;
        }

        public Builder foodCapacity(int value) {
            this.foodCapacity = value;
            return this;
        }

        public Builder hospitalCapacity(int value) {
            this.hospitalCapacity = value;
            return this;
        }

        public Builder foodShortage(boolean value) {
            this.foodShortage = value;
            return this;
        }

        public Builder housingShortage(boolean value) {
            this.housingShortage = value;
            return this;
        }

        public Builder hospitalShortage(boolean value) {
            this.hospitalShortage = value;
            return this;
        }

        public Builder medicineShortage(boolean value) {
            this.medicineShortage = value;
            return this;
        }

        public Builder stadiumShortage(boolean value) {
            this.stadiumShortage = value;
            return this;
        }

        public Builder universityShortage(boolean value) {
            this.universityShortage = value;
            return this;
        }

        public Builder diseaseActive(boolean value) {
            this.diseaseActive = value;
            return this;
        }

        public Builder hazard(ColonyHazardState value) {
            this.hazard = Objects.requireNonNull(value, "hazard");
            return this;
        }

        public Builder lowMoraleHours(int value) {
            this.lowMoraleHours = value;
            return this;
        }

        public Builder episodes(List<EpisodeView> value) {
            this.episodes = Objects.requireNonNull(value, "episodes");
            return this;
        }

        public Builder constructionPower(int value) {
            this.constructionPower = value;
            return this;
        }

        public Builder solarSatellites(int value) {
            this.solarSatellites = value;
            return this;
        }

        public Builder deployedDroids(int value) {
            this.deployedDroids = value;
            return this;
        }

        public Builder ores(CampaignResources value) {
            this.ores = Objects.requireNonNull(value, "ores");
            return this;
        }

        public Builder storageCapacityPerOre(long value) {
            this.storageCapacityPerOre = value;
            return this;
        }

        public Builder storageAlertArmed(boolean value) {
            this.storageAlertArmed = value;
            return this;
        }

        public Builder storageFullOres(Set<OreKind> value) {
            this.storageFullOres = Objects.requireNonNull(value, "storageFullOres");
            return this;
        }

        public Builder cockpitRestrictedArea(boolean value) {
            this.cockpitRestrictedArea = value;
            return this;
        }

        public Builder visibleOwnerOrdinal(int value) {
            this.visibleOwnerOrdinal = value;
            return this;
        }

        public Builder visibleOwnerDisplayName(LocalisedText value) {
            this.visibleOwnerDisplayName = Objects.requireNonNull(value, "visibleOwnerDisplayName");
            return this;
        }

        public Builder alienColonyVisible(boolean value) {
            this.alienColonyVisible = value;
            return this;
        }

        public Builder alienMinerStationVisible(boolean value) {
            this.alienMinerStationVisible = value;
            return this;
        }

        public Builder hasAlienSurfaceOverlay(boolean value) {
            this.hasAlienSurfaceOverlay = value;
            return this;
        }

        public Builder starMapOwnerFlag(int value) {
            this.starMapOwnerFlag = value;
            return this;
        }

        public Builder hasZoomedVisibleBase(boolean value) {
            this.hasZoomedVisibleBase = value;
            return this;
        }

        public Builder visibleAlienGarrison(Map<UnitClass, Integer> value) {
            this.visibleAlienGarrison = Objects.requireNonNull(value, "visibleAlienGarrison");
            return this;
        }

        public Builder satellite(SatelliteState value) {
            this.satellite = Objects.requireNonNull(value, "satellite");
            return this;
        }

        public Builder spyShips(int value) {
            this.spyShips = value;
            return this;
        }

        public Builder hasZoomedAlliedForce(boolean value) {
            this.hasZoomedAlliedForce = value;
            return this;
        }

        public Builder foundingPending(boolean value) {
            this.foundingPending = value;
            return this;
        }

        /** Validates invariants and constructs the immutable {@link BodyEconomyView}. */
        public BodyEconomyView build() {
            return new BodyEconomyView(
                    bodyId,
                    ownedByPlayer,
                    founded,
                    foundingHoursRemaining,
                    population,
                    growthRemainder,
                    hospitalRemainder,
                    development,
                    taxRate,
                    morale,
                    moraleTarget,
                    livingCapacity,
                    foodCapacity,
                    hospitalCapacity,
                    foodShortage,
                    housingShortage,
                    hospitalShortage,
                    medicineShortage,
                    stadiumShortage,
                    universityShortage,
                    diseaseActive,
                    hazard,
                    lowMoraleHours,
                    episodes,
                    constructionPower,
                    solarSatellites,
                    deployedDroids,
                    ores,
                    storageCapacityPerOre,
                    storageAlertArmed,
                    storageFullOres,
                    cockpitRestrictedArea,
                    visibleOwnerOrdinal,
                    visibleOwnerDisplayName,
                    alienColonyVisible,
                    alienMinerStationVisible,
                    hasAlienSurfaceOverlay,
                    starMapOwnerFlag,
                    hasZoomedVisibleBase,
                    visibleAlienGarrison,
                    satellite,
                    spyShips,
                    hasZoomedAlliedForce,
                    foundingPending);
        }
    }
}
