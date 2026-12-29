package org.openreunion.desktop;

import java.util.Objects;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.GroundCombatView.GroundBaseView;

/**
 * Renderer-agnostic helper dispatching ground combat {@link GameCommand}s and matching sound effects.
 *
 * <p>Shared by Classic {@code 320x200} interaction and future alternate ground combat views so command payloads and
 * audio cues remain identical across UX styles.
 */
final class GroundCombatActions {
    static final int SFX_SELECT_UNIT = 20;
    static final int SFX_MOVE_ORDER = 21;
    static final int SFX_ATTACK_ORDER = 22;
    private static final String SFX_RETREAT = "retreat";

    @FunctionalInterface
    interface CommandDispatcher {
        CommandOutcome dispatch(GameCommand command);
    }

    interface AudioSink {
        void playGroundSfx(int groundSoundId);

        void playNamedSfx(String cueName);

        void stopRegularVoices();
    }

    private final CommandDispatcher dispatcher;
    private final AudioSink audio;

    GroundCombatActions(CommandDispatcher dispatcher, AudioSink audio) {
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.audio = Objects.requireNonNull(audio, "audio");
    }

    /** Selects a ground unit or base, playing {@link #SFX_SELECT_UNIT} for applied own combat-unit selections. */
    CommandOutcome selectUnit(boolean ownSide, int slotIndex) {
        CommandOutcome outcome = dispatcher.dispatch(new GameCommand.SelectGroundUnit(ownSide, slotIndex));
        if (outcome.status() == CommandStatus.APPLIED
                && ownSide
                && slotIndex >= 1
                && slotIndex != GroundBaseView.BASE_SLOT) {
            audio.playGroundSfx(SFX_SELECT_UNIT);
        }
        return outcome;
    }

    /** Clears the current tactical ground unit selection without playing a sound cue. */
    CommandOutcome clearSelection() {
        return dispatcher.dispatch(new GameCommand.SelectGroundUnit(true, 0));
    }

    /** Issues a manual Move order, playing {@link #SFX_MOVE_ORDER} when applied. */
    CommandOutcome issueMoveOrder(int ownSlotIndex, int tileX, int tileY) {
        CommandOutcome outcome = dispatcher.dispatch(new GameCommand.IssueGroundMoveOrder(ownSlotIndex, tileX, tileY));
        if (outcome.status() == CommandStatus.APPLIED) {
            audio.playGroundSfx(SFX_MOVE_ORDER);
        }
        return outcome;
    }

    /** Issues a manual Attack order, playing {@link #SFX_ATTACK_ORDER} when applied. */
    CommandOutcome issueAttackOrder(int ownSlotIndex, int enemySlotIndex) {
        CommandOutcome outcome =
                dispatcher.dispatch(new GameCommand.IssueGroundAttackOrder(ownSlotIndex, enemySlotIndex));
        if (outcome.status() == CommandStatus.APPLIED) {
            audio.playGroundSfx(SFX_ATTACK_ORDER);
        }
        return outcome;
    }

    /** Sets the tactical ground combat pause state. */
    CommandOutcome setPaused(boolean paused) {
        return dispatcher.dispatch(new GameCommand.ToggleGroundCombatPause(paused));
    }

    /** Stops regular voices, plays the retreat cue, and dispatches {@link GameCommand.RetreatFromGroundCombat}. */
    CommandOutcome retreat() {
        audio.stopRegularVoices();
        audio.playNamedSfx(SFX_RETREAT);
        return dispatcher.dispatch(new GameCommand.RetreatFromGroundCombat());
    }
}
