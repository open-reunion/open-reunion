package org.openreunion.initialisation;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.model.OreAmounts;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.politics.Politics;
import org.openreunion.time.GameDate;

/** Admitted starting values for an ordinary campaign. Session-specific values are allocated at New Game. */
public record NewGameSeed(
        String catalogueSetId,
        String catalogueFingerprint,
        GameDate date,
        int credits,
        OreAmounts homeOres,
        int productionRate,
        int storyGrade,
        UniverseKnowledge universe,
        List<InventionEntry> inventions,
        Politics politics,
        StartingForces forces,
        OpeningRecords records) {
    public NewGameSeed {
        Objects.requireNonNull(catalogueSetId, "catalogueSetId");
        Objects.requireNonNull(catalogueFingerprint, "catalogueFingerprint");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(homeOres, "homeOres");
        Objects.requireNonNull(universe, "universe");
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(forces, "forces");
        Objects.requireNonNull(records, "records");
        inventions = List.copyOf(inventions);
        if (productionRate <= 0 || storyGrade < 1) {
            throw new IllegalArgumentException("Invalid opening production rate or story grade");
        }
    }

    /** Refuses use with a different catalogue assembly. */
    public void requireCatalogue(DefinitionCatalogue catalogue) {
        if (!catalogueSetId.equals(catalogue.catalogueSetId())
                || !catalogueFingerprint.equals(catalogue.semanticFingerprint())) {
            throw new IllegalArgumentException("New Game seed is incompatible with the catalogue");
        }
    }

    /** Creates a mutable builder initialised with this seed's values. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Validated builder for {@link NewGameSeed}. */
    public static final class Builder {
        private String catalogueSetId;
        private String catalogueFingerprint;
        private GameDate date;
        private int credits;
        private OreAmounts homeOres;
        private int productionRate;
        private int storyGrade;
        private UniverseKnowledge universe;
        private List<InventionEntry> inventions;
        private Politics politics;
        private StartingForces forces;
        private OpeningRecords records;

        private Builder(NewGameSeed src) {
            this.catalogueSetId = src.catalogueSetId;
            this.catalogueFingerprint = src.catalogueFingerprint;
            this.date = src.date;
            this.credits = src.credits;
            this.homeOres = src.homeOres;
            this.productionRate = src.productionRate;
            this.storyGrade = src.storyGrade;
            this.universe = src.universe;
            this.inventions = src.inventions;
            this.politics = src.politics;
            this.forces = src.forces;
            this.records = src.records;
        }

        public Builder catalogueSetId(String value) {
            this.catalogueSetId = Objects.requireNonNull(value, "catalogueSetId");
            return this;
        }

        public Builder catalogueFingerprint(String value) {
            this.catalogueFingerprint = Objects.requireNonNull(value, "catalogueFingerprint");
            return this;
        }

        public Builder date(GameDate value) {
            this.date = Objects.requireNonNull(value, "date");
            return this;
        }

        public Builder credits(int value) {
            this.credits = value;
            return this;
        }

        public Builder homeOres(OreAmounts value) {
            this.homeOres = Objects.requireNonNull(value, "homeOres");
            return this;
        }

        public Builder productionRate(int value) {
            this.productionRate = value;
            return this;
        }

        public Builder storyGrade(int value) {
            this.storyGrade = value;
            return this;
        }

        public Builder universe(UniverseKnowledge value) {
            this.universe = Objects.requireNonNull(value, "universe");
            return this;
        }

        public Builder inventions(List<InventionEntry> value) {
            this.inventions = Objects.requireNonNull(value, "inventions");
            return this;
        }

        public Builder politics(Politics value) {
            this.politics = Objects.requireNonNull(value, "politics");
            return this;
        }

        public Builder forces(StartingForces value) {
            this.forces = Objects.requireNonNull(value, "forces");
            return this;
        }

        public Builder records(OpeningRecords value) {
            this.records = Objects.requireNonNull(value, "records");
            return this;
        }

        /** Validates invariants and constructs the immutable {@link NewGameSeed}. */
        public NewGameSeed build() {
            return new NewGameSeed(
                    catalogueSetId,
                    catalogueFingerprint,
                    date,
                    credits,
                    homeOres,
                    productionRate,
                    storyGrade,
                    universe,
                    inventions,
                    politics,
                    forces,
                    records);
        }
    }
}
