package org.openreunion.session.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.KeyboardCommandTranslator.KeyAction;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class KeyboardCommandTranslatorTest {
    @Test
    @DisplayName("KeyboardCommandTranslator emits nothing when KEYBOARD_INPUT is disabled")
    void disabledKeyboardInputEmitsNoCommands() {
        var off = ImprovementSelections.allOff();
        for (NavigationScreen screen : NavigationScreen.values()) {
            for (KeyAction action : KeyAction.values()) {
                assertThat(KeyboardCommandTranslator.translate(off, screen, "notice#1", action))
                        .isEmpty();
            }
        }
    }

    @Test
    @DisplayName("KeyboardCommandTranslator maps Command Room, notice ACK, QuickSave, and Disk keys when enabled")
    void enabledKeyboardInputMapsExpectedCommands() {
        var on = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);

        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, null, KeyAction.SPACE))
                .contains(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, null, KeyAction.SHIFT_SPACE))
                .contains(new GameCommand.BoostClock(ClockGesture.LEFT_HELD));
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_T))
                .contains(new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_D))
                .contains(new GameCommand.OpenCampaignDisk());
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F5))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COLONY_SURFACE, null, KeyAction.KEY_F5))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F11))
                .isEmpty();

        var both = on.with(Improvement.AUTOSAVE, true);
        assertThat(KeyboardCommandTranslator.translate(both, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F5))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(both, NavigationScreen.COLONY_SURFACE, null, KeyAction.KEY_F5))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(both, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F11))
                .contains(new GameCommand.QuickSave());
        assertThat(KeyboardCommandTranslator.translate(both, NavigationScreen.COLONY_SURFACE, null, KeyAction.KEY_F11))
                .contains(new GameCommand.QuickSave());

        // While a blocking notice is active, only ACK keys map to AcknowledgeNotice.
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, "notice#1", KeyAction.ENTER))
                .contains(new GameCommand.AcknowledgeNotice("notice#1"));
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, "notice#1", KeyAction.SPACE))
                .contains(new GameCommand.AcknowledgeNotice("notice#1"));
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, "notice#1", KeyAction.KEY_T))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.COMMAND_ROOM, "notice#1", KeyAction.ESCAPE))
                .isEmpty();

        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.CAMPAIGN_DISK, null, KeyAction.ESCAPE))
                .contains(new GameCommand.ReturnToCommandRoom());
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.CAMPAIGN_DISK, null, KeyAction.ENTER))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.CAMPAIGN_DISK, "notice#1", KeyAction.ENTER))
                .contains(new GameCommand.AcknowledgeNotice("notice#1"));
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.CAMPAIGN_DISK, "notice#1", KeyAction.SPACE))
                .contains(new GameCommand.AcknowledgeNotice("notice#1"));
        assertThat(KeyboardCommandTranslator.translate(
                        on, NavigationScreen.CAMPAIGN_DISK, "notice#1", KeyAction.ESCAPE))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.NEW_GAME_SETUP, null, KeyAction.ENTER))
                .contains(new GameCommand.AdvanceFromNewGameSetup());
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.NEW_GAME_SETUP, null, KeyAction.ESCAPE))
                .contains(new GameCommand.ReturnToEntryMenu());
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.HERO_SELECTION, null, KeyAction.ESCAPE))
                .contains(new GameCommand.ReturnToNewGameSetup());
        assertThat(KeyboardCommandTranslator.translate(on, NavigationScreen.ENTRY_DISK, null, KeyAction.ESCAPE))
                .contains(new GameCommand.ReturnToEntryMenu());
        for (NavigationScreen blocked :
                List.of(NavigationScreen.MEDIA_BOOTSTRAP, NavigationScreen.ENTRY_MENU, NavigationScreen.EXITED)) {
            for (KeyAction action : KeyAction.values()) {
                assertThat(KeyboardCommandTranslator.translate(on, blocked, "notice#1", action))
                        .isEmpty();
            }
        }
    }

    @Test
    @DisplayName("QuickSave F5 and F11 fire when AUTOSAVE is enabled and KEYBOARD_INPUT is disabled")
    void quickSaveWorksWhenAutosaveEnabledAndKeyboardInputDisabled() {
        var autosaveOnly = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F5))
                .contains(new GameCommand.QuickSave());
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.COLONY_SURFACE, null, KeyAction.KEY_F5))
                .contains(new GameCommand.QuickSave());
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F11))
                .contains(new GameCommand.QuickSave());
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.COLONY_SURFACE, null, KeyAction.KEY_F11))
                .contains(new GameCommand.QuickSave());
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.COMMAND_ROOM, "notice#1", KeyAction.KEY_F5))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.COMMAND_ROOM, "notice#1", KeyAction.KEY_F11))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.CAMPAIGN_DISK, null, KeyAction.KEY_F5))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.COMMAND_ROOM, null, KeyAction.SPACE))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(
                        autosaveOnly, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_D))
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Suppressing subscreen shortcuts blocks F5/F11 and navigation shortcuts on busy subscreens while keeping notice ACK active")
    void suppressesSubscreenAndQuickSaveShortcutsWhileAllowingNoticeAck() {
        var both =
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true).with(Improvement.KEYBOARD_INPUT, true);
        var autosaveOnly = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);

        for (NavigationScreen screen : List.of(NavigationScreen.COMMAND_ROOM, NavigationScreen.INFO_BUY)) {
            assertThat(KeyboardCommandTranslator.translate(autosaveOnly, screen, null, true, KeyAction.KEY_F5))
                    .isEmpty();
            assertThat(KeyboardCommandTranslator.translate(autosaveOnly, screen, null, true, KeyAction.KEY_F11))
                    .isEmpty();
            for (KeyAction action : List.of(
                    KeyAction.KEY_F5,
                    KeyAction.KEY_F11,
                    KeyAction.KEY_D,
                    KeyAction.KEY_T,
                    KeyAction.SPACE,
                    KeyAction.SHIFT_SPACE,
                    KeyAction.ESCAPE)) {
                assertThat(KeyboardCommandTranslator.translate(both, screen, null, true, action))
                        .isEmpty();
            }
            assertThat(KeyboardCommandTranslator.translate(both, screen, "notice#9", true, KeyAction.ENTER))
                    .contains(new GameCommand.AcknowledgeNotice("notice#9"));
            assertThat(KeyboardCommandTranslator.translate(both, screen, "notice#9", true, KeyAction.SPACE))
                    .contains(new GameCommand.AcknowledgeNotice("notice#9"));
        }
    }
}
