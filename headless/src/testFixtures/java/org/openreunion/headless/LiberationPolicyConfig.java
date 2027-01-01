package org.openreunion.headless;

import java.util.List;
import java.util.Objects;
import org.openreunion.model.HeroId;

/**
 * Immutable configuration governing hero selection, optional defence/diplomacy route branches, and active enhanced
 * improvement exercise behaviour for {@link LiberationPolicy}.
 */
public final class LiberationPolicyConfig {

    private final HeroId hero;
    private final boolean buildEnergyShield;
    private final boolean eranAlliance;
    private final List<String> leagueConquestOrder;
    private final boolean exerciseEnhancedImprovements;
    private final boolean qualificationMode;
    private final String policyId;

    private LiberationPolicyConfig(Builder builder) {
        this.hero = Objects.requireNonNull(builder.hero, "hero");
        Objects.requireNonNull(builder.leagueConquestOrder, "leagueConquestOrder");
        if (builder.leagueConquestOrder.isEmpty()) {
            throw new IllegalArgumentException("leagueConquestOrder must not be empty");
        }
        for (String target : builder.leagueConquestOrder) {
            if (target == null || target.isBlank()) {
                throw new IllegalArgumentException("leagueConquestOrder entries must be non-blank");
            }
        }
        this.leagueConquestOrder = List.copyOf(builder.leagueConquestOrder);
        this.buildEnergyShield = builder.buildEnergyShield;
        this.eranAlliance = builder.eranAlliance;
        this.exerciseEnhancedImprovements = builder.exerciseEnhancedImprovements;
        this.qualificationMode = builder.qualificationMode;
        if (builder.policyId == null) {
            this.policyId = derivePolicyId(
                    hero,
                    buildEnergyShield,
                    eranAlliance,
                    leagueConquestOrder,
                    exerciseEnhancedImprovements,
                    qualificationMode);
        } else {
            if (builder.policyId.isBlank()) {
                throw new IllegalArgumentException("policyId must not be blank");
            }
            this.policyId = builder.policyId;
        }
    }

    /** Returns the reference default policy matching the established Hero One campaign trajectory byte-for-byte. */
    public static LiberationPolicyConfig referenceDefaults() {
        return builder()
                .hero(HeroId.HERO_ONE)
                .buildEnergyShield(false)
                .eranAlliance(true)
                .leagueConquestOrder(LeagueResolutionPolicy.DEFAULT_CONQUEST_ORDER)
                .exerciseEnhancedImprovements(false)
                .policyId("reference-default-hero1")
                .build();
    }

    /** Returns a classic profile policy for {@code hero} with no enhanced-improvement exercise commands. */
    public static LiberationPolicyConfig classic(HeroId hero) {
        Objects.requireNonNull(hero, "hero");
        return builder()
                .hero(hero)
                .buildEnergyShield(false)
                .eranAlliance(true)
                .leagueConquestOrder(LeagueResolutionPolicy.DEFAULT_CONQUEST_ORDER)
                .exerciseEnhancedImprovements(false)
                .policyId("classic-" + heroSlug(hero))
                .build();
    }

    /** Returns an enhanced profile policy for {@code hero} exercising active enhanced improvements mid-campaign. */
    public static LiberationPolicyConfig enhanced(HeroId hero) {
        Objects.requireNonNull(hero, "hero");
        return builder()
                .hero(hero)
                .buildEnergyShield(false)
                .eranAlliance(true)
                .leagueConquestOrder(LeagueResolutionPolicy.DEFAULT_CONQUEST_ORDER)
                .exerciseEnhancedImprovements(true)
                .qualificationMode(false)
                .policyId("enhanced-" + heroSlug(hero))
                .build();
    }

    /** Returns a classic qualification policy ({@code v1.1-qual}) for {@code hero} with no enhanced exercises. */
    public static LiberationPolicyConfig classicQualification(HeroId hero) {
        Objects.requireNonNull(hero, "hero");
        return builder()
                .hero(hero)
                .buildEnergyShield(false)
                .eranAlliance(true)
                .leagueConquestOrder(LeagueResolutionPolicy.DEFAULT_CONQUEST_ORDER)
                .exerciseEnhancedImprovements(false)
                .qualificationMode(true)
                .policyId("classic-qual-" + heroSlug(hero))
                .build();
    }

    /**
     * Returns an enhanced qualification policy ({@code v1.1-qual}) for {@code hero} exercising active enhanced
     * improvements organically across Acts 2–5.
     */
    public static LiberationPolicyConfig enhancedQualification(HeroId hero) {
        Objects.requireNonNull(hero, "hero");
        return builder()
                .hero(hero)
                .buildEnergyShield(false)
                .eranAlliance(true)
                .leagueConquestOrder(LeagueResolutionPolicy.DEFAULT_CONQUEST_ORDER)
                .exerciseEnhancedImprovements(true)
                .qualificationMode(true)
                .policyId("enhanced-qual-" + heroSlug(hero))
                .build();
    }

    /**
     * Returns a direct-war policy skipping the Eran alliance, conquering all four League principals, and constructing
     * an optional powered Energy Shield on Home.
     */
    public static LiberationPolicyConfig directWarWithShield(HeroId hero, boolean exerciseEnhanced) {
        Objects.requireNonNull(hero, "hero");
        return builder()
                .hero(hero)
                .buildEnergyShield(true)
                .eranAlliance(false)
                .leagueConquestOrder(LeagueResolutionPolicy.DIRECT_WAR_CONQUEST_ORDER)
                .exerciseEnhancedImprovements(exerciseEnhanced)
                .policyId((exerciseEnhanced ? "enhanced" : "standard") + "-direct-war-shield-" + heroSlug(hero))
                .build();
    }

    /** Returns a new mutable builder initialised to reference defaults. */
    public static Builder builder() {
        return new Builder();
    }

    /** Returns the hero selected at New Game setup. */
    public HeroId hero() {
        return hero;
    }

    /** Returns whether an optional powered Energy Shield should be constructed on Home once unlocked. */
    public boolean buildEnergyShield() {
        return buildEnergyShield;
    }

    /** Returns whether the policy pursues the Eran Undorling alliance instead of four-principal direct war. */
    public boolean eranAlliance() {
        return eranAlliance;
    }

    /** Returns the immutable ordered sequence of League principal target body IDs to conquer. */
    public List<String> leagueConquestOrder() {
        return leagueConquestOrder;
    }

    /** Returns whether the policy actively exercises enhanced improvements during late Act 5 build-up. */
    public boolean exerciseEnhancedImprovements() {
        return exerciseEnhancedImprovements;
    }

    /** Returns whether {@code v1.1-qual} qualification-mode behaviours are enabled. */
    public boolean qualificationMode() {
        return qualificationMode;
    }

    /** Returns the non-blank identifying label for this policy configuration. */
    public String policyId() {
        return policyId;
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || (other instanceof LiberationPolicyConfig that
                        && hero == that.hero
                        && buildEnergyShield == that.buildEnergyShield
                        && eranAlliance == that.eranAlliance
                        && exerciseEnhancedImprovements == that.exerciseEnhancedImprovements
                        && qualificationMode == that.qualificationMode
                        && leagueConquestOrder.equals(that.leagueConquestOrder)
                        && policyId.equals(that.policyId));
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                hero,
                buildEnergyShield,
                eranAlliance,
                leagueConquestOrder,
                exerciseEnhancedImprovements,
                qualificationMode,
                policyId);
    }

    @Override
    public String toString() {
        return "LiberationPolicyConfig[policyId="
                + policyId
                + ", hero="
                + hero
                + ", buildEnergyShield="
                + buildEnergyShield
                + ", eranAlliance="
                + eranAlliance
                + ", leagueConquestOrder="
                + leagueConquestOrder
                + ", exerciseEnhancedImprovements="
                + exerciseEnhancedImprovements
                + ", qualificationMode="
                + qualificationMode
                + "]";
    }

    private static String derivePolicyId(
            HeroId hero,
            boolean buildEnergyShield,
            boolean eranAlliance,
            List<String> conquestOrder,
            boolean exerciseEnhanced,
            boolean qualificationMode) {
        var sb = new StringBuilder();
        sb.append(exerciseEnhanced ? "enhanced" : "standard");
        if (!eranAlliance) {
            sb.append("-direct-war");
        }
        if (buildEnergyShield) {
            sb.append("-shield");
        }
        if (eranAlliance && !LeagueResolutionPolicy.DEFAULT_CONQUEST_ORDER.equals(conquestOrder)) {
            sb.append("-custom-league");
        } else if (!eranAlliance && !LeagueResolutionPolicy.DIRECT_WAR_CONQUEST_ORDER.equals(conquestOrder)) {
            sb.append("-custom-league");
        }
        if (qualificationMode) {
            sb.append("-qual");
        }
        sb.append('-').append(heroSlug(hero));
        return sb.toString();
    }

    private static String heroSlug(HeroId hero) {
        return switch (hero) {
            case HERO_ONE -> "hero1";
            case HERO_TWO -> "hero2";
        };
    }

    /**
     * Public-observation evidence collected during a {@link LiberationPolicy} run confirming which enhanced
     * improvements were actively exercised.
     *
     * @param maxConcurrentUniversityCourses peak number of simultaneous university courses observed
     * @param maxMinerStationsOnOutpost peak number of miner stations observed on a single non-founded outpost body
     * @param stationExpansionBodyId body ID that achieved expanded miner station deployment, or empty when none
     * @param automatedTradeRouteTransferred whether an automated trade route loaded and unloaded ore at Home
     * @param storageAlertObserved whether a {@code STORAGE_FULL} message log entry was observed
     * @param autosaveEnabled whether {@code AUTOSAVE} was enabled on the active campaign projection
     */
    public record EnhancedExerciseEvidence(
            int maxConcurrentUniversityCourses,
            int maxMinerStationsOnOutpost,
            String stationExpansionBodyId,
            boolean automatedTradeRouteTransferred,
            boolean storageAlertObserved,
            boolean autosaveEnabled) {
        public EnhancedExerciseEvidence {
            Objects.requireNonNull(stationExpansionBodyId, "stationExpansionBodyId");
        }
    }

    /** Validated fluent builder for {@link LiberationPolicyConfig}. */
    public static final class Builder {
        private HeroId hero = HeroId.HERO_ONE;
        private boolean buildEnergyShield;
        private boolean eranAlliance = true;
        private List<String> leagueConquestOrder = LeagueResolutionPolicy.DEFAULT_CONQUEST_ORDER;
        private boolean exerciseEnhancedImprovements;
        private boolean qualificationMode;
        private String policyId;

        private Builder() {}

        /** Sets the hero selected during New Game setup. */
        public Builder hero(HeroId hero) {
            this.hero = Objects.requireNonNull(hero, "hero");
            return this;
        }

        /** Sets whether an optional powered Energy Shield is built on Home once unlocked. */
        public Builder buildEnergyShield(boolean buildEnergyShield) {
            this.buildEnergyShield = buildEnergyShield;
            return this;
        }

        /** Sets whether the Eran Undorling alliance is pursued prior to League conquest. */
        public Builder eranAlliance(boolean eranAlliance) {
            this.eranAlliance = eranAlliance;
            return this;
        }

        /** Sets the ordered sequence of League principal target body IDs to conquer. */
        public Builder leagueConquestOrder(List<String> leagueConquestOrder) {
            this.leagueConquestOrder = Objects.requireNonNull(leagueConquestOrder, "leagueConquestOrder");
            return this;
        }

        /** Sets whether enhanced improvements are actively exercised during late Act 5 build-up. */
        public Builder exerciseEnhancedImprovements(boolean exerciseEnhancedImprovements) {
            this.exerciseEnhancedImprovements = exerciseEnhancedImprovements;
            return this;
        }

        /** Sets whether {@code v1.1-qual} qualification-mode behaviours are enabled. */
        public Builder qualificationMode(boolean qualificationMode) {
            this.qualificationMode = qualificationMode;
            return this;
        }

        /** Sets an explicit non-blank identifying label; omit to derive one from the configuration fields. */
        public Builder policyId(String policyId) {
            this.policyId = Objects.requireNonNull(policyId, "policyId");
            return this;
        }

        /** Validates all invariants and returns the immutable {@link LiberationPolicyConfig}. */
        public LiberationPolicyConfig build() {
            return new LiberationPolicyConfig(this);
        }
    }
}
