package org.openreunion.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TaxonomyAndValuesTest {

    @Test
    @DisplayName("UnitClass resolves canonical keys, classifies space and ground domains, and rejects null keys")
    void unitClassKeysDomainsAndNullRejection() {
        for (UnitClass unitClass : UnitClass.values()) {
            assertThat(UnitClass.fromKey(unitClass.key())).contains(unitClass);
        }
        assertThat(UnitClass.fromKey("unknown")).isEmpty();
        assertThat(UnitClass.fromKey("HUNTER")).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> UnitClass.fromKey(null));

        assertThat(UnitClass.HUNTER.domain()).isEqualTo(UnitClass.Domain.SPACE);
        assertThat(UnitClass.STARFIGHTER.domain()).isEqualTo(UnitClass.Domain.SPACE);
        assertThat(UnitClass.DESTROYER.domain()).isEqualTo(UnitClass.Domain.SPACE);
        assertThat(UnitClass.CRUISER.domain()).isEqualTo(UnitClass.Domain.SPACE);
        assertThat(UnitClass.TROOPER.domain()).isEqualTo(UnitClass.Domain.GROUND);
        assertThat(UnitClass.BATTLE_TANK.domain()).isEqualTo(UnitClass.Domain.GROUND);
        assertThat(UnitClass.AIRCRAFT.domain()).isEqualTo(UnitClass.Domain.GROUND);
        assertThat(UnitClass.MISSILE_LAUNCHER.domain()).isEqualTo(UnitClass.Domain.GROUND);
    }

    @Test
    @DisplayName(
            "GroundUnitType and SpaceUnitType round-trip with matching UnitClass values and reject wrong-domain or null classes")
    void groundAndSpaceUnitTypesBridgeToUnitClass() {
        for (GroundUnitType ground : GroundUnitType.values()) {
            assertThat(ground.unitClass().domain()).isEqualTo(UnitClass.Domain.GROUND);
            assertThat(GroundUnitType.fromUnitClass(ground.unitClass())).isEqualTo(ground);
            assertThat(ground.unitClass().key()).isEqualTo(ground.key());
        }
        assertThatNullPointerException().isThrownBy(() -> GroundUnitType.fromUnitClass(null));
        assertThatIllegalArgumentException().isThrownBy(() -> GroundUnitType.fromUnitClass(UnitClass.HUNTER));

        for (SpaceUnitType space : SpaceUnitType.values()) {
            assertThat(space.unitClass().domain()).isEqualTo(UnitClass.Domain.SPACE);
            assertThat(SpaceUnitType.fromUnitClass(space.unitClass())).isEqualTo(space);
            assertThat(space.unitClass().key()).isEqualTo(space.key());
        }
        assertThatNullPointerException().isThrownBy(() -> SpaceUnitType.fromUnitClass(null));
        assertThatIllegalArgumentException().isThrownBy(() -> SpaceUnitType.fromUnitClass(UnitClass.TROOPER));

        for (UnitClass unitClass : UnitClass.values()) {
            switch (unitClass.domain()) {
                case SPACE -> {
                    assertThat(SpaceUnitType.fromUnitClass(unitClass).unitClass())
                            .isEqualTo(unitClass);
                    assertThatIllegalArgumentException().isThrownBy(() -> GroundUnitType.fromUnitClass(unitClass));
                }
                case GROUND -> {
                    assertThat(GroundUnitType.fromUnitClass(unitClass).unitClass())
                            .isEqualTo(unitClass);
                    assertThatIllegalArgumentException().isThrownBy(() -> SpaceUnitType.fromUnitClass(unitClass));
                }
            }
        }
    }

    @Test
    @DisplayName("HeroId resolves stable ids, keeps non-localised fallback ids, and rejects null ids")
    void heroIdRoundTripsAndRejectsNull() {
        assertThat(HeroId.fromId("hero-1")).contains(HeroId.HERO_ONE);
        assertThat(HeroId.fromId("hero-2")).contains(HeroId.HERO_TWO);
        assertThat(HeroId.HERO_ONE.displayName()).isEqualTo("hero-1");
        assertThat(HeroId.HERO_TWO.displayName()).isEqualTo("hero-2");
        assertThat(HeroId.fromId("hero-3")).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> HeroId.fromId(null));
    }

    @Test
    @DisplayName("OreKind and OreAmounts resolve canonical keys, index values, and reject negative or null inputs")
    void oreKindAndOreAmountsContracts() {
        for (OreKind ore : OreKind.values()) {
            assertThat(OreKind.fromKey(ore.key())).contains(ore);
        }
        assertThat(OreKind.fromKey("unobtainium")).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> OreKind.fromKey(null));

        var amounts = new OreAmounts(1, 2, 3, 4, 5, 6);
        assertThat(amounts.get(OreKind.DETOXIN)).isEqualTo(1);
        assertThat(amounts.get(OreKind.ENERGON)).isEqualTo(2);
        assertThat(amounts.get(OreKind.KREMIR)).isEqualTo(3);
        assertThat(amounts.get(OreKind.LEPITIUM)).isEqualTo(4);
        assertThat(amounts.get(OreKind.RAENIUM)).isEqualTo(5);
        assertThat(amounts.get(OreKind.TEXON)).isEqualTo(6);
        assertThat(OreAmounts.ZERO).isEqualTo(new OreAmounts(0, 0, 0, 0, 0, 0));
        assertThatNullPointerException().isThrownBy(() -> amounts.get(null));
        assertThatIllegalArgumentException().isThrownBy(() -> new OreAmounts(-1, 0, 0, 0, 0, 0));
    }

    @Test
    @DisplayName(
            "ResearchDiscipline and DisciplineLevels resolve canonical keys, index values, and reject negative or null inputs")
    void researchDisciplineAndDisciplineLevelsContracts() {
        for (ResearchDiscipline discipline : ResearchDiscipline.values()) {
            assertThat(ResearchDiscipline.fromKey(discipline.key())).contains(discipline);
        }
        assertThat(ResearchDiscipline.fromKey("artificial_intelligence")).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> ResearchDiscipline.fromKey(null));

        var levels = new DisciplineLevels(2, 3, 4, 5);
        assertThat(levels.get(ResearchDiscipline.MATHEMATICS)).isEqualTo(2);
        assertThat(levels.get(ResearchDiscipline.PHYSICS)).isEqualTo(3);
        assertThat(levels.get(ResearchDiscipline.ELECTRONICS)).isEqualTo(4);
        assertThat(levels.get(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE)).isEqualTo(5);
        assertThat(DisciplineLevels.ZERO).isEqualTo(new DisciplineLevels(0, 0, 0, 0));
        assertThatNullPointerException().isThrownBy(() -> levels.get(null));
        assertThatIllegalArgumentException().isThrownBy(() -> new DisciplineLevels(0, 0, 0, -1));
    }
}
