package org.openreunion.desktop;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.platform.DirectoryChooser;
import org.openreunion.desktop.platform.InitialDirectory;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.preferences.MediaDirectoryPreference;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.input.PressGate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/**
 * Coordinates pre-campaign media-bootstrap and new-game-setup interactions, async {@link DirectoryChooser} state,
 * status banners, and missing-media fault reporting without referencing concrete GPU/UI toolkits.
 */
final class DesktopBootstrapCoordinator {
    private static final Logger LOG = LoggerFactory.getLogger(DesktopBootstrapCoordinator.class);

    private record PendingDirectoryChoice(long requestedRevision, DirectoryChoice choice) {}

    private final PlaySession session;
    private final DesktopPreferencesCoordinator preferences;
    private final DirectoryChooser directoryChooser;
    private final DesktopInputRouter inputRouter;
    private final PressGate preCampaignPointerGate = new PressGate();
    private final AtomicBoolean chooserPending = new AtomicBoolean(false);
    private final AtomicReference<PendingDirectoryChoice> pendingChoice = new AtomicReference<>();
    private TextCatalogue textCatalogue;
    private String statusBanner;

    DesktopBootstrapCoordinator(
            PlaySession session,
            DesktopPreferencesCoordinator preferences,
            DirectoryChooser directoryChooser,
            DesktopInputRouter inputRouter,
            TextCatalogue textCatalogue,
            String initialStatusBanner) {
        this.session = Objects.requireNonNull(session, "session");
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.directoryChooser = Objects.requireNonNull(directoryChooser, "directoryChooser");
        this.inputRouter = Objects.requireNonNull(inputRouter, "inputRouter");
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        this.statusBanner = Objects.requireNonNull(initialStatusBanner, "initialStatusBanner");
    }

    void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        this.directoryChooser.setTextCatalogue(textCatalogue);
    }

    String statusBanner() {
        return statusBanner;
    }

    void clearStatusBanner() {
        this.statusBanner = "";
    }

    void setStatusBanner(String statusBanner) {
        this.statusBanner = Objects.requireNonNull(statusBanner, "statusBanner");
    }

    boolean isChooserPending() {
        return chooserPending.get();
    }

    void disarmPointerGate() {
        preCampaignPointerGate.disarm();
    }

    boolean admitPointer(int buttonMask) {
        return preCampaignPointerGate.admit(buttonMask);
    }

    void cancelChooser() {
        directoryChooser.cancelActive();
    }

    void pollPendingDirectoryChoice(Consumer<CommandOutcome> outcomeRecorder) {
        var completion = pendingChoice.getAndSet(null);
        if (completion == null) {
            return;
        }
        chooserPending.set(false);
        if (session.gateway().readProjection().revision() != completion.requestedRevision()) {
            return;
        }
        switch (completion.choice()) {
            case DirectoryChoice.Selected(Path directory) -> {
                CommandOutcome outcome = submitDirectoryChoice(
                        completion.requestedRevision(), new GameCommand.SelectMediaDirectory(directory));
                outcomeRecorder.accept(outcome);
                if (outcome.status() == CommandStatus.APPLIED) {
                    preferences.persistMediaDirectory(directory);
                }
            }
            case DirectoryChoice.Cancelled() ->
                outcomeRecorder.accept(
                        submitDirectoryChoice(completion.requestedRevision(), new GameCommand.CancelMediaSelection()));
            case DirectoryChoice.Unavailable(String reason) -> {
                statusBanner = reason;
                LOG.warn("Native directory chooser unavailable: {}", reason);
            }
        }
    }

    void handleMediaBootstrapClick(
            SessionProjection projection,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            Consumer<CommandOutcome> outcomeRecorder) {
        DesktopUiLayout.MediaBootstrapLayout layout = DesktopUiLayout.mediaBootstrap(viewportW, viewportH);
        if (layout.selectButton().contains(logicalX, logicalY)) {
            startAsyncDirectoryChooser(projection.revision());
            preCampaignPointerGate.disarm();
            return;
        }
        if (layout.cancelButton().contains(logicalX, logicalY)) {
            GameCommand action =
                    canRetryMedia(projection) ? new GameCommand.RetryMedia() : new GameCommand.CancelMediaSelection();
            outcomeRecorder.accept(submit(action));
            preCampaignPointerGate.disarm();
            return;
        }
        if (layout.exitButton().contains(logicalX, logicalY)) {
            outcomeRecorder.accept(submit(new GameCommand.RequestExit()));
            preCampaignPointerGate.disarm();
        }
    }

    void handleNewGameSetupClick(
            SessionProjection projection,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            Consumer<CommandOutcome> outcomeRecorder) {
        DesktopUiLayout.NewGameSetupLayout layout = DesktopUiLayout.newGameSetup(viewportW, viewportH);
        for (DesktopUiLayout.ImprovementRow row : layout.rows()) {
            if (row.rowRect().contains(logicalX, logicalY)) {
                boolean current = projection.improvementSelections().isEnabled(row.improvement());
                outcomeRecorder.accept(submit(new GameCommand.SetImprovement(row.improvement(), !current)));
                return;
            }
        }
        if (layout.backButton().contains(logicalX, logicalY)) {
            outcomeRecorder.accept(submit(new GameCommand.ReturnToEntryMenu()));
            preCampaignPointerGate.disarm();
            return;
        }
        if (layout.nextButton().contains(logicalX, logicalY)) {
            outcomeRecorder.accept(submit(new GameCommand.AdvanceFromNewGameSetup()));
            preCampaignPointerGate.disarm();
            inputRouter.disarmAll();
        }
    }

    void startAsyncDirectoryChooser(long requestedRevision) {
        if (!chooserPending.compareAndSet(false, true)) {
            return;
        }
        statusBanner = textCatalogue.get(TextKey.PLATFORM_CHOOSER_WAITING);
        InitialDirectory initialDir = switch (preferences.current().mediaDirectory()) {
            case MediaDirectoryPreference.Remembered(Path directory) -> new InitialDirectory.AtPath(directory);
            case MediaDirectoryPreference.Unset() -> new InitialDirectory.SystemDefault();
        };
        Thread pickerThread = new Thread(
                () -> {
                    try {
                        DirectoryChoice choice = directoryChooser.chooseDirectory(
                                textCatalogue.get(TextKey.PLATFORM_CHOOSER_TITLE), initialDir);
                        pendingChoice.set(new PendingDirectoryChoice(requestedRevision, choice));
                    } catch (RuntimeException | Error failure) {
                        OperationalFailure.report(LOG, Level.WARN, "Unexpected directory chooser error", failure);
                        pendingChoice.set(new PendingDirectoryChoice(
                                requestedRevision,
                                new DirectoryChoice.Unavailable(textCatalogue.get(TextKey.PLATFORM_CHOOSER_FAILED))));
                    }
                },
                "openreunion-media-chooser");
        pickerThread.setDaemon(true);
        pickerThread.start();
    }

    void reportMissingMedia(SessionProjection projection) {
        MediaStateProjection mediaState = projection.mediaState();
        if (mediaState instanceof MediaStateProjection.Admitted admitted && admitted.syntheticTestAdmission()) {
            return;
        }
        String expectedId = switch (mediaState) {
            case MediaStateProjection.NotSelected(String id, int _) -> id;
            case MediaStateProjection.Rejected(MediaRejection r) -> r.expectedRecipeId();
            case MediaStateProjection.Admitted(String id, int _, var _, var _, int _, boolean _) -> id;
        };
        int expectedRev = switch (mediaState) {
            case MediaStateProjection.NotSelected(String _, int rev) -> rev;
            case MediaStateProjection.Rejected(MediaRejection r) -> r.expectedRecipeRevision();
            case MediaStateProjection.Admitted(String _, int rev, var _, var _, int _, boolean _) -> rev;
        };
        session.reportMediaFailure(new MediaRejection(
                MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                "screen.backdrop",
                UiScreenPictureAsset.OPTIONS.canonicalRelativePath(),
                expectedId,
                expectedRev,
                "Original media set is not admitted"));
    }

    static boolean canRetryMedia(SessionProjection projection) {
        return projection.legalNextCommands().contains("retryMedia");
    }

    static boolean isNonOriginalView(NavigationScreen screen) {
        return screen == NavigationScreen.MEDIA_BOOTSTRAP || screen == NavigationScreen.NEW_GAME_SETUP;
    }

    private CommandOutcome submitDirectoryChoice(long expectedRevision, GameCommand command) {
        return session.gateway()
                .submit(CommandEnvelope.atRevision(
                        session.sessionId(), expectedRevision, CommandSource.POINTER, command));
    }

    private CommandOutcome submit(GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, command));
    }
}
