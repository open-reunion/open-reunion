package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.workflow.SessionCommandHandler;
import org.openreunion.session.workflow.SessionLock;
import org.openreunion.session.workflow.SessionWorkflowState;
import org.openreunion.testing.CoreTestCatalogues;

class SessionProjectionAssemblerTest {
    private static final NewGameSeed SEED = CoreTestCatalogues.standardSeed(CoreTestCatalogues.standard());
    private final SessionProjectionAssembler assembler = new SessionProjectionAssembler();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "SessionProjectionAssembler projects NotSelected, Admitted digests without host paths, and Rejected precedence")
    void projectsMediaStatePrecedenceWithoutHostPaths() throws IOException {
        byte[] picBytes = "PIC_DATA".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT_DATA".getBytes(StandardCharsets.UTF_8);
        MediaRecipe recipe = customRecipe(picBytes, initBytes);
        SessionId sessionId = SessionId.generate();
        var lock = new SessionLock();

        var unsetState = SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), false, SEED);
        SessionProjection unsetProjection =
                lock.supplyLocked(() -> assembler.assemble(sessionId, 0L, SessionHealth.HEALTHY, unsetState));
        assertThat(unsetProjection.mediaState()).isEqualTo(new MediaStateProjection.NotSelected("test-entry", 1));
        assertThat(unsetProjection.campaignCreated()).isFalse();
        assertThat(unsetProjection.legalNextCommands())
                .containsExactly("selectMediaDirectory", "cancelMediaSelection", "requestExit");

        Path validRoot = createValidMedia(picBytes, initBytes);
        var validState = SessionWorkflowState.initialise(
                lock, recipe, ApplicationPreferences.defaults().withMediaDirectory(validRoot), false, SEED);
        SessionProjection admittedProjection =
                lock.supplyLocked(() -> assembler.assemble(sessionId, 1L, SessionHealth.HEALTHY, validState));
        assertThat(admittedProjection.mediaState())
                .isInstanceOfSatisfying(MediaStateProjection.Admitted.class, admitted -> {
                    assertThat(admitted.recipeId()).isEqualTo("test-entry");
                    assertThat(admitted.syntheticTestAdmission()).isFalse();
                    assertThat(admitted.memberDigestsByPath())
                            .containsEntry("GRAFIKA/OPTIONS.PIC", MediaAdmission.sha256Hex(picBytes))
                            .containsEntry("SAVE/INIT", MediaAdmission.sha256Hex(initBytes));
                });

        // Runtime failure on a synthetic session must still project Rejected ahead of syntheticTestAdmission.
        var syntheticState =
                SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), true, SEED);
        SessionProjection rejectedProjection = lock.supplyLocked(() -> {
            syntheticState.recordMediaFailure(new MediaRejection(
                    MediaRejectionReason.MEMBER_UNREADABLE,
                    "scene.entry-menu",
                    "GRAFIKA/OPTIONS.PIC",
                    "test-entry",
                    1,
                    "File missing"));
            return assembler.assemble(sessionId, 2L, SessionHealth.HEALTHY, syntheticState);
        });
        assertThat(rejectedProjection.mediaState()).isInstanceOf(MediaStateProjection.Rejected.class);
        assertThat(rejectedProjection.activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
    }

    @Test
    @DisplayName(
            "SessionProjectionAssembler maps unavailable notices and clears legal next commands when session faults or exits")
    void mapsUnavailableSectionsAndFaultedLegalCommands() {
        var recipe = customRecipe("PIC".getBytes(StandardCharsets.UTF_8), "INIT".getBytes(StandardCharsets.UTF_8));
        var lock = new SessionLock();
        var state = SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), true, SEED);
        SessionId sessionId = SessionId.generate();

        lock.runLocked(() -> {
            SessionCommandHandler.handle(state, new GameCommand.OpenNewGameSetup());
            SessionCommandHandler.handle(state, new GameCommand.AdvanceFromNewGameSetup());
            SessionProjection heroProjection = assembler.assemble(sessionId, 2L, SessionHealth.HEALTHY, state);
            assertThat(heroProjection.activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
            assertThat(heroProjection.legalNextCommands())
                    .containsExactly("selectHero", "returnToNewGameSetup", "returnToEntryMenu", "openMediaSelection");

            SessionCommandHandler.handle(state, new GameCommand.ReturnToEntryMenu());
            SessionCommandHandler.handle(state, new GameCommand.OpenEntryDisk());
            var _ = assembler.assemble(sessionId, 4L, SessionHealth.HEALTHY, state);

            SessionProjection faultedProjection =
                    assembler.assemble(sessionId, 4L, SessionHealth.SESSION_FAULTED, state);
            assertThat(faultedProjection.legalNextCommands()).containsExactly("loadSave");

            SessionCommandHandler.handle(state, new GameCommand.RequestExit());
            SessionProjection exitedProjection = assembler.assemble(sessionId, 5L, SessionHealth.HEALTHY, state);
            assertThat(exitedProjection.legalNextCommands()).isEmpty();
        });
    }

    @Test
    @DisplayName("SessionProjectionAssembler fails fast when owning SessionLock is not held")
    void failsFastWhenOwningLockNotHeld() {
        var recipe = customRecipe("PIC".getBytes(StandardCharsets.UTF_8), "INIT".getBytes(StandardCharsets.UTF_8));
        var owningLock = new SessionLock();
        var foreignLock = new SessionLock();
        var state = SessionWorkflowState.initialise(owningLock, recipe, ApplicationPreferences.defaults(), true, SEED);
        SessionId sessionId = SessionId.generate();

        assertThatThrownBy(() -> assembler.assemble(sessionId, 0L, SessionHealth.HEALTHY, state))
                .isInstanceOf(IllegalStateException.class);
        foreignLock.runLocked(
                () -> assertThatThrownBy(() -> assembler.assemble(sessionId, 0L, SessionHealth.HEALTHY, state))
                        .isInstanceOf(IllegalStateException.class));
    }

    private Path createValidMedia(byte[] picBytes, byte[] initBytes) throws IOException {
        Path root = tempDir.resolve("media");
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.createDirectories(root.resolve("SAVE"));
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(root.resolve("SAVE/INIT"), initBytes);
        return root;
    }

    private static MediaRecipe customRecipe(byte[] picBytes, byte[] initBytes) {
        return new MediaRecipe(
                "test-entry",
                1,
                "test-edition",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "GRAFIKA/OPTIONS.PIC",
                                picBytes.length,
                                MediaAdmission.sha256Hex(picBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities",
                                "SAVE/INIT",
                                initBytes.length,
                                MediaAdmission.sha256Hex(initBytes))));
    }
}
