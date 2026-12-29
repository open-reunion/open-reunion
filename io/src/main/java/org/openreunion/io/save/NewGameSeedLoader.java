package org.openreunion.io.save;

import static org.openreunion.io.save.SaveCodecSupport.required;
import static org.openreunion.io.save.SaveCodecSupport.same;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.io.save.ColonyEconomySaveCodec.DeploymentDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.ManufacturingDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.SeedColonyDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.StarterTaskDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.StoresDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.TreasuryDto;
import org.openreunion.io.save.PersonnelAndSpaceLocalSaveCodec.PersonnelDto;
import org.openreunion.io.save.PersonnelAndSpaceLocalSaveCodec.SpaceLocalDto;
import org.openreunion.io.save.SaveCodecSupport.DateDto;
import org.openreunion.io.save.StrategicStateCodec.ForcesDto;
import org.openreunion.io.save.StrategicStateCodec.PoliticsDto;
import org.openreunion.io.save.UniverseAndTechnologySaveCodec.TechnologyDto;
import org.openreunion.io.save.UniverseAndTechnologySaveCodec.UniverseDto;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.politics.Politics;

/** Admits the standard authored starting state independently of native save admission. */
public final class NewGameSeedLoader {
    private static final String STANDARD_RESOURCE = "/org/openreunion/new-game/standard.json";

    private NewGameSeedLoader() {}

    /** Loads and validates the bundled standard seed for this catalogue assembly. */
    public static NewGameSeed loadStandard(DefinitionCatalogue catalogue) {
        try (var input = NewGameSeedLoader.class.getResourceAsStream(STANDARD_RESOURCE)) {
            if (input == null) {
                throw new StrictJsonException("Missing standard New Game seed resource");
            }
            return decode(input.readNBytes(JsonBudget.CATALOGUE.maxBytes() + 1), catalogue);
        } catch (IOException failure) {
            throw new StrictJsonException("Unable to read standard New Game seed", failure);
        }
    }

    /** Validates a complete seed without installing a session or issuing runtime identities. */
    public static NewGameSeed decode(byte[] bytes, DefinitionCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        var envelope = StrictJson.parseObject(bytes, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
        var dto = SaveWireSchema.BINDER.bind(envelope, NewGameSeedEnvelope.class);
        same("seed version", dto.seedVersion(), 1);
        same("seed catalogue set", dto.catalogueSetId(), catalogue.catalogueSetId());
        same("seed catalogue fingerprint", dto.catalogueFingerprint(), catalogue.semanticFingerprint());
        try {
            return admit(dto, envelope.requireObject("state"), catalogue);
        } catch (IllegalArgumentException | ArithmeticException failure) {
            throw new StrictJsonException("Invalid New Game seed: " + failure.getMessage(), failure);
        }
    }

    private static NewGameSeed admit(
            NewGameSeedEnvelope envelope, ParsedJsonObject rawState, DefinitionCatalogue catalogue) {
        var seed = required(envelope.state(), "seed state");
        var session = required(seed.session(), "seed session");
        var treasury = required(seed.treasury(), "seed treasury");
        var story = required(seed.story(), "seed story");
        var facilities = required(seed.facilities(), "seed facilities");
        var stores = required(seed.stores(), "seed stores");
        var manufacturing = required(seed.manufacturing(), "seed manufacturing");
        var technology = required(seed.technology(), "seed technology");
        same("seed treasury carry", treasury.carry(), 0);
        same("seed starter tasks", facilities.starterTasks(), List.of());
        same("seed remote ores", stores.remoteOres(), List.of());
        same("seed storage alerts", stores.storageAlertState(), List.of());
        var date = SaveCodecSupport.parseDate(required(session.date(), "seed date"));
        var universe =
                UniverseAndTechnologySaveCodec.parseUniverse(required(seed.universe(), "seed universe"), catalogue);
        same(
                "seed system coverage",
                universe.systems().size(),
                catalogue.systems().size());
        same("seed parent coverage", universe.planets().size(), (int) catalogue.bodies().stream()
                .filter(body -> !body.location().isMoon())
                .count());
        same(
                "seed body order",
                universe.bodies().stream().map(entry -> entry.body()).toList(),
                catalogue.bodies().stream().map(BodyDefinition::location).toList());
        same("seed names coverage", universe.names().size(), catalogue.bodies().size());
        var politics = StrategicStateCodec.politics(seed.politics(), catalogue);
        same(
                "seed faction coverage",
                politics.factions().size(),
                catalogue.factions().size());
        var forces = StrategicStateCodec.startingForces(seed.forces(), politics, catalogue);
        same("starting ownership count", politics.ownership().size(), 34);
        same("starting local force count", forces.localForces().size(), 1);
        same("starting garrison count", forces.garrisons().size(), 33);
        same("starting foreign force count", forces.foreignForces().size(), 34);
        same(
                "starting dormant force count",
                forces.foreignForces().stream()
                        .filter(row -> row.force().activity() == ForeignForceActivity.DORMANT)
                        .count(),
                8L);
        var factionOrder =
                politics.factions().stream().map(Politics.Faction::id).toList();
        var foreignOrder = forces.foreignForces().stream()
                .map(row -> factionOrder.indexOf(row.faction()))
                .toList();
        same(
                "starting force faction order",
                foreignOrder,
                foreignOrder.stream().sorted().toList());
        same("starting force scope coverage", new HashSet<>(foreignOrder).size(), factionOrder.size());
        var rawColonies = rawState.requireObjectList("colonies");
        var rawDeployments = rawState.requireObject("facilities").requireObjectList("deployments");
        var personnel = required(seed.personnel(), "personnel");
        var spaceLocal = required(seed.spaceLocal(), "space Local");
        PersonnelAndSpaceLocalSaveCodec.requireInactiveSeedPersonnel(personnel);
        PersonnelAndSpaceLocalSaveCodec.requireInactiveSeedSpaceLocal(spaceLocal);
        var parsedColonies = ColonyEconomySaveCodec.parseSeedColonies(rawColonies, seed.colonies(), catalogue);
        var parsedDeployments = ColonyEconomySaveCodec.parseDeployments(rawDeployments, facilities.deployments());
        var openingRecords = new OpeningRecords(
                parsedColonies,
                parsedDeployments,
                ColonyEconomySaveCodec.requireSignedShortValues(
                        facilities.retainedConstructionPower(), "retained construction power"),
                required(personnel.candidateMemory(), "candidate memory"),
                ColonyEconomySaveCodec.requireQuantities(technology.work(), "technology work"),
                ColonyEconomySaveCodec.requireQuantities(manufacturing.queue(), "manufacturing queue"),
                ColonyEconomySaveCodec.requireQuantities(manufacturing.pieceWork(), "manufacturing piece work"),
                ColonyEconomySaveCodec.requireQuantities(stores.items(), "item stock"),
                PersonnelAndSpaceLocalSaveCodec.parseLocalAvailability(spaceLocal.availability()));
        ColonyEconomySaveCodec.validateSeedColonies(openingRecords.colonies(), catalogue);
        var records = ColonyEconomySaveCodec.validateCommonOpeningRecords(openingRecords, catalogue);
        same("seed candidate count", records.candidateMemory().size(), 12);
        same("seed local availability count", records.localAvailability().size(), 10);
        same(
                "seed research work coverage",
                records.researchWork().size(),
                catalogue.inventions().size());
        same(
                "seed manufacturing queue coverage",
                records.queue().size(),
                catalogue.recipes().size());
        same(
                "seed manufacturing work coverage",
                records.pieceWork().size(),
                catalogue.recipes().size());
        same(
                "seed item stock coverage",
                records.items().keySet(),
                new HashSet<>(catalogue.recipes().stream()
                        .map(recipe -> recipe.item().value())
                        .toList()));
        var inventions = UniverseAndTechnologySaveCodec.parseTechnology(technology, catalogue);
        same("seed idea timers", new HashSet<>(technology.ideas().values()), Set.of(-1));
        return new NewGameSeed(
                envelope.catalogueSetId(),
                envelope.catalogueFingerprint(),
                date,
                Math.toIntExact(required(treasury.credits(), "seed credits")),
                SaveCodecSupport.parseHomeOres(stores.homeOres()),
                required(manufacturing.rate(), "seed rate"),
                required(story.grade(), "seed grade"),
                universe,
                inventions,
                politics,
                forces,
                records);
    }

    record NewGameSeedEnvelope(
            Integer seedVersion, String catalogueSetId, String catalogueFingerprint, StateDto state) {}

    record StateDto(
            UniverseDto universe,
            PoliticsDto politics,
            List<SeedColonyDto> colonies,
            SeedFacilitiesDto facilities,
            PersonnelDto personnel,
            TechnologyDto technology,
            ManufacturingDto manufacturing,
            StoresDto stores,
            TreasuryDto treasury,
            ForcesDto forces,
            StorySeedDto story,
            SpaceLocalDto spaceLocal,
            SessionSeedDto session) {}

    record SeedFacilitiesDto(
            List<DeploymentDto> deployments,
            Map<String, Integer> retainedConstructionPower,
            List<StarterTaskDto> starterTasks) {}

    record StorySeedDto(Integer grade) {}

    record SessionSeedDto(DateDto date) {}
}
