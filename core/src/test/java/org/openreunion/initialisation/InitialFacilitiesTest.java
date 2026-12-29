package org.openreunion.initialisation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.testing.CoreTestCatalogues;

class InitialFacilitiesTest {
    @TempDir
    Path root;

    @Test
    @DisplayName("A verified INIT installs ordered typed facilities with retained allocations and fresh identities")
    void resolvesActiveRows() throws IOException {
        var bytes = init(1, 5);
        var media = admit(bytes);
        var facilities =
                InitialFacilities.load(CoreTestCatalogues.minimal(), media).orderedEntries();
        assertThat(facilities).hasSize(2);
        assertThat(facilities.getFirst().id()).isEqualTo(EntityId.of(EntityKind.FACILITY, 1));
        assertThat(facilities.getFirst().value().site().body().toBodyId().value())
                .isEqualTo("amnesty.p5");
        assertThat(facilities.getLast().id()).isEqualTo(EntityId.of(EntityKind.FACILITY, 2));
        assertThat(facilities.getLast().value().site().body().toBodyId().value())
                .isEqualTo("amnesty.p5.m1");
        assertThat(facilities.getLast().value().site().column()).isEqualTo(23);
        assertThat(facilities.getLast().value().type().value()).isEqualTo("command-centre");
        assertThat(facilities.getLast().value().operation().powered()).isFalse();
        assertThat(facilities.getLast().value().operation().workers()).isEqualTo(201);
        assertThat(facilities.getLast().value().operation().energy()).isEqualTo(121);
        assertThat(facilities.getLast().value().operation().working()).isEqualTo(87);
        assertThat(facilities.getLast().value().work().remaining()).isEqualTo(4);
        assertThat(facilities.getLast().value().work().output()).isEqualTo(250);
        assertThat(InitialFacilities.load(CoreTestCatalogues.minimal(), media).orderedEntries())
                .isEqualTo(facilities);

        bytes[9] = 15;
        Files.write(root.resolve("SAVE/INIT"), bytes);
        assertThat(InitialFacilities.load(CoreTestCatalogues.minimal(), media).orderedEntries())
                .isEqualTo(facilities);
    }

    @Test
    @DisplayName("A digest-valid INIT with a dangling body reference cannot supply a facility list")
    void rejectsUnknownBody() throws IOException {
        var media = admit(init(1, 4));
        var failure = catchThrowableOfType(
                MediaVerificationException.class, () -> InitialFacilities.load(CoreTestCatalogues.minimal(), media));
        assertThat(failure.rejection().reason()).isEqualTo(MediaRejectionReason.MEMBER_FORMAT_INVALID);
        assertThat(failure.rejection().relativePath()).isEqualTo("SAVE/INIT");
    }

    private AdmittedMediaSet admit(byte[] bytes) throws IOException {
        Files.createDirectories(root.resolve("SAVE"));
        Files.write(root.resolve("SAVE/INIT"), bytes);
        var spec = new MediaRecipe.RequiredMember(
                "data.initial-facilities", "SAVE/INIT", bytes.length, MediaAdmission.sha256Hex(bytes));
        var recipe = new MediaRecipe("synthetic-init", 1, "test", 10, List.of(spec));
        var admission = (MediaAdmissionResult.Admitted) MediaAdmission.admit(root, recipe);
        return admission.mediaSet();
    }

    private static byte[] init(int type, int planet) {
        var bytes = ByteBuffer.allocate(14_002).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putShort((short) 2);
        for (int moon = 0; moon <= 1; moon++) {
            bytes.put(new byte[] {(byte) type, 1, (byte) planet, (byte) moon, 23, 14, 4, (byte) 250, 0});
            bytes.putShort((short) 201).putShort((short) 121).put((byte) 87);
        }
        return bytes.array();
    }
}
