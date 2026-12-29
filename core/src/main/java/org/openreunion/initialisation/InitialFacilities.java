package org.openreunion.initialisation;

import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.BinaryDataAsset;
import org.openreunion.media.format.init.InitDecoder;

/** Constructs the initial facility registry from the admitted initialisation member. */
public final class InitialFacilities {
    public static final String ROLE = "data.initial-facilities";

    private InitialFacilities() {}

    /** Resolves all active records before returning a new detached registry, without sampling or balancing. */
    public static OrderedEntityRegistry<FacilityInstallation> load(
            DefinitionCatalogue catalogue, AdmittedMediaSet media) {
        var asset = BinaryDataAsset.INITIAL_FACILITIES;
        var member = media.findMember(asset)
                .filter(candidate -> candidate.role().equals(ROLE))
                .orElseThrow(() -> new MediaVerificationException(new MediaRejection(
                        MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                        ROLE,
                        asset.canonicalRelativePath(),
                        media.recipeId(),
                        media.recipeRevision(),
                        "The initial facilities member is not admitted")));
        if (member.sizeBytes() != InitDecoder.TABLE_BYTES) {
            throw new MediaVerificationException(new MediaRejection(
                    MediaRejectionReason.MEMBER_SIZE_MISMATCH,
                    ROLE,
                    asset.canonicalRelativePath(),
                    media.recipeId(),
                    media.recipeRevision(),
                    "Invalid initial facility table size"));
        }
        byte[] bytes = MediaAdmission.readVerifiedBytes(media, member);
        var registry = OrderedEntityRegistry.<FacilityInstallation>create(EntityKind.FACILITY);
        try {
            for (var record : InitDecoder.decode(bytes)) {
                var installation = resolve(catalogue, record);
                registry.create(_ -> installation);
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException failure) {
            throw new MediaVerificationException(
                    new MediaRejection(
                            MediaRejectionReason.MEMBER_FORMAT_INVALID,
                            ROLE,
                            asset.canonicalRelativePath(),
                            media.recipeId(),
                            media.recipeRevision(),
                            "Invalid initial facility record"),
                    failure);
        }
        return registry;
    }

    private static FacilityInstallation resolve(DefinitionCatalogue catalogue, InitDecoder.Facility record) {
        var location = record.location();
        var system = catalogue.systems().get(location.systemOrdinal() - 1).id();
        BodyRef body = location.moonOrdinal() == 0
                ? BodyRef.planet(system, location.planetOrdinal())
                : BodyRef.moon(system, location.planetOrdinal(), location.moonOrdinal());
        catalogue.bodyByRef(body);
        var type = catalogue.facilityTypes().get(record.typeOrdinal() - 1).id();
        var samples = record.samples();
        return new FacilityInstallation(
                type,
                new FacilityInstallation.Site(body, location.column(), location.row()),
                new FacilityInstallation.Work(samples.remainingWork(), samples.output()),
                new FacilityInstallation.Operation(
                        samples.powered(), samples.workers(), samples.energy(), samples.working()));
    }
}
