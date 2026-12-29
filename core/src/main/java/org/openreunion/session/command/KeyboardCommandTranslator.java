package org.openreunion.session.command;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Pure keyboard-input translator mapping normalised key actions into {@link GameCommand} instances.
 *
 * <p>General keyboard navigation and shortcuts require {@link Improvement#KEYBOARD_INPUT}. {@link KeyAction#KEY_F11}
 * (and {@link KeyAction#KEY_F5} when {@code KEYBOARD_INPUT} is disabled) translates to {@link GameCommand.QuickSave} on
 * waiting campaign screens without an active blocking notice or shortcut suppression whenever
 * {@link Improvement#AUTOSAVE} is enabled. When {@code KEYBOARD_INPUT} is enabled, {@code F5} is reserved for desktop
 * screen navigation while {@code F11} remains available for quick-saving.
 */
public final class KeyboardCommandTranslator {
    private KeyboardCommandTranslator() {}

    /** Normalised discrete keyboard actions produced by a front-end input poll. */
    public enum KeyAction {
        ENTER,
        SPACE,
        SHIFT_SPACE,
        KEY_T,
        KEY_D,
        KEY_F5,
        KEY_F11,
        ESCAPE
    }

    /**
     * Translates {@code key} on {@code screen} into a {@link GameCommand} using {@code improvements}, returning empty
     * when the required improvement ({@link Improvement#KEYBOARD_INPUT}, or {@link Improvement#AUTOSAVE} for
     * {@link KeyAction#KEY_F11} and {@code KEYBOARD_INPUT}-off {@link KeyAction#KEY_F5}) is disabled or no command
     * applies.
     */
    public static Optional<GameCommand> translate(
            ImprovementSelections improvements, NavigationScreen screen, String pendingNoticeIdOrNull, KeyAction key) {
        return translate(improvements, screen, pendingNoticeIdOrNull, false, key);
    }

    /**
     * Translates a semantic UI key event for the given screen and optional active blocking notice, suppressing
     * non-notice subscreen shortcuts when {@code suppressSubscreenShortcuts} is {@code true} (such as an open
     * manufacturing editor, owed hour, or locked local dialogue reply).
     */
    public static Optional<GameCommand> translate(
            ImprovementSelections improvements,
            NavigationScreen screen,
            String pendingNoticeIdOrNull,
            boolean suppressSubscreenShortcuts,
            KeyAction key) {
        return translate(improvements, screen, pendingNoticeIdOrNull, suppressSubscreenShortcuts, false, key);
    }

    /**
     * Translates a semantic UI key event while distinguishing subscreen shortcut suppression from an active locked
     * local reply on {@link NavigationScreen#SPACE_LOCAL} (where {@link KeyAction#KEY_D} remains permitted for
     * in-interaction Disk operations per the Desktop UI specification).
     */
    public static Optional<GameCommand> translate(
            ImprovementSelections improvements,
            NavigationScreen screen,
            String pendingNoticeIdOrNull,
            boolean suppressSubscreenShortcuts,
            boolean allowDiskShortcutDuringSuppression,
            KeyAction key) {
        Objects.requireNonNull(improvements, "improvements");
        Objects.requireNonNull(screen, "screen");
        Objects.requireNonNull(key, "key");
        boolean autosaveEnabled = improvements.isEnabled(Improvement.AUTOSAVE);
        boolean waitingScreen = screen == NavigationScreen.COMMAND_ROOM
                || screen == NavigationScreen.COLONY_SURFACE
                || screen == NavigationScreen.COLONY_INFO
                || screen == NavigationScreen.PERSONNEL
                || screen == NavigationScreen.SPACE_LOCAL
                || screen == NavigationScreen.RESEARCH
                || screen == NavigationScreen.INFO_BUY
                || screen == NavigationScreen.STAR_MAP
                || screen == NavigationScreen.FLEET_CONTROL
                || screen == NavigationScreen.CARGO_MANIFEST
                || screen == NavigationScreen.GROUP_COMPOSITION
                || screen == NavigationScreen.TRADE_ROUTE_INSPECTOR
                || screen == NavigationScreen.SHIP_INFO
                || screen == NavigationScreen.MAIN_COMPUTER
                || screen == NavigationScreen.MESSAGES_LOG;
        boolean noNotice = pendingNoticeIdOrNull == null || pendingNoticeIdOrNull.isBlank();
        if (!improvements.isEnabled(Improvement.KEYBOARD_INPUT)) {
            if (autosaveEnabled
                    && (key == KeyAction.KEY_F5 || key == KeyAction.KEY_F11)
                    && waitingScreen
                    && noNotice
                    && !suppressSubscreenShortcuts) {
                return Optional.of(new GameCommand.QuickSave());
            }
            return Optional.empty();
        }
        return switch (screen) {
            case COMMAND_ROOM ->
                translateCommandRoom(pendingNoticeIdOrNull, suppressSubscreenShortcuts, key, autosaveEnabled);
            case COLONY_SURFACE,
                    COLONY_INFO,
                    PERSONNEL,
                    RESEARCH,
                    INFO_BUY,
                    STAR_MAP,
                    FLEET_CONTROL,
                    CARGO_MANIFEST,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR,
                    SHIP_INFO,
                    MAIN_COMPUTER,
                    MESSAGES_LOG ->
                translateColonySubscreen(
                        pendingNoticeIdOrNull, suppressSubscreenShortcuts, false, key, autosaveEnabled);
            case SPACE_LOCAL ->
                translateColonySubscreen(
                        pendingNoticeIdOrNull,
                        suppressSubscreenShortcuts,
                        allowDiskShortcutDuringSuppression,
                        key,
                        autosaveEnabled);
            case DESTINATION_PICKER -> {
                if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
                    yield switch (key) {
                        case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                        case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
                    };
                }
                yield (!suppressSubscreenShortcuts && key == KeyAction.ESCAPE)
                        ? Optional.of(new GameCommand.CancelDestinationPicker())
                        : Optional.empty();
            }
            case COLONISATION -> {
                if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
                    yield switch (key) {
                        case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                        case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
                    };
                }
                yield (!suppressSubscreenShortcuts && key == KeyAction.ESCAPE)
                        ? Optional.of(new GameCommand.CancelColonisation())
                        : Optional.empty();
            }
            case NEW_FLEET_GROUP -> {
                if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
                    yield switch (key) {
                        case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                        case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
                    };
                }
                yield (!suppressSubscreenShortcuts && key == KeyAction.ESCAPE)
                        ? Optional.of(new GameCommand.CancelNewFleetEditor())
                        : Optional.empty();
            }
            case CAMPAIGN_DISK -> translateCampaignDisk(pendingNoticeIdOrNull, key);
            case ALIEN_TALK -> {
                if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
                    yield switch (key) {
                        case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                        case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
                    };
                }
                yield (!suppressSubscreenShortcuts && key == KeyAction.KEY_D)
                        ? Optional.of(new GameCommand.OpenCampaignDisk())
                        : Optional.empty();
            }
            case ALIEN_SCENE -> {
                if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
                    yield switch (key) {
                        case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                        case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
                    };
                }
                yield (!suppressSubscreenShortcuts
                                && (key == KeyAction.ENTER || key == KeyAction.SPACE || key == KeyAction.ESCAPE))
                        ? Optional.of(new GameCommand.DismissAlienScene())
                        : Optional.empty();
            }
            case SPACE_COMBAT, SPACE_COMBAT_RESULT, GROUND_ASSIGNMENT, GROUND_COMBAT, GROUND_COMBAT_RESULT -> {
                if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
                    yield switch (key) {
                        case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                        case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
                    };
                }
                yield Optional.empty();
            }
            case ENTRY_DISK ->
                switch (key) {
                    case ESCAPE -> Optional.of(new GameCommand.ReturnToEntryMenu());
                    case ENTER, SPACE, SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11 -> Optional.empty();
                };
            case NEW_GAME_SETUP ->
                switch (key) {
                    case ENTER -> Optional.of(new GameCommand.AdvanceFromNewGameSetup());
                    case ESCAPE -> Optional.of(new GameCommand.ReturnToEntryMenu());
                    case SPACE, SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11 -> Optional.empty();
                };
            case HERO_SELECTION ->
                switch (key) {
                    case ESCAPE -> Optional.of(new GameCommand.ReturnToNewGameSetup());
                    case ENTER, SPACE, SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11 -> Optional.empty();
                };
            case MEDIA_BOOTSTRAP, ENTRY_MENU, DEFEAT_ENDING, VICTORY_ENDING, EXITED -> Optional.empty();
        };
    }

    private static Optional<GameCommand> translateCampaignDisk(String pendingNoticeIdOrNull, KeyAction key) {
        if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
            return switch (key) {
                case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
            };
        }
        return switch (key) {
            case ESCAPE -> Optional.of(new GameCommand.ReturnToCommandRoom());
            case ENTER, SPACE, SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11 -> Optional.empty();
        };
    }

    private static Optional<GameCommand> translateColonySubscreen(
            String pendingNoticeIdOrNull,
            boolean suppressSubscreenShortcuts,
            boolean allowDiskShortcutDuringSuppression,
            KeyAction key,
            boolean autosaveEnabled) {
        if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
            return switch (key) {
                case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
            };
        }
        if (suppressSubscreenShortcuts) {
            if (allowDiskShortcutDuringSuppression && key == KeyAction.KEY_D) {
                return Optional.of(new GameCommand.OpenCampaignDisk());
            }
            return Optional.empty();
        }
        return switch (key) {
            case ESCAPE -> Optional.of(new GameCommand.ReturnToCommandRoom());
            case KEY_D -> Optional.of(new GameCommand.OpenCampaignDisk());
            case KEY_F11 -> autosaveEnabled ? Optional.of(new GameCommand.QuickSave()) : Optional.empty();
            case ENTER, SPACE, SHIFT_SPACE, KEY_T, KEY_F5 -> Optional.empty();
        };
    }

    private static Optional<GameCommand> translateCommandRoom(
            String pendingNoticeIdOrNull, boolean suppressSubscreenShortcuts, KeyAction key, boolean autosaveEnabled) {
        if (pendingNoticeIdOrNull != null && !pendingNoticeIdOrNull.isBlank()) {
            return switch (key) {
                case ENTER, SPACE -> Optional.of(new GameCommand.AcknowledgeNotice(pendingNoticeIdOrNull));
                case SHIFT_SPACE, KEY_T, KEY_D, KEY_F5, KEY_F11, ESCAPE -> Optional.empty();
            };
        }
        if (suppressSubscreenShortcuts) {
            return Optional.empty();
        }
        return switch (key) {
            case SPACE -> Optional.of(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            case SHIFT_SPACE -> Optional.of(new GameCommand.BoostClock(ClockGesture.LEFT_HELD));
            case KEY_T -> Optional.of(new GameCommand.AdvanceOpportunity(Phase.WAITING));
            case KEY_D -> Optional.of(new GameCommand.OpenCampaignDisk());
            case KEY_F11 -> autosaveEnabled ? Optional.of(new GameCommand.QuickSave()) : Optional.empty();
            case ESCAPE -> Optional.of(new GameCommand.RequestExit());
            case ENTER, KEY_F5 -> Optional.empty();
        };
    }
}
