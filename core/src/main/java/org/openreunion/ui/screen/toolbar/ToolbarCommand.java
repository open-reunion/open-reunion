package org.openreunion.ui.screen.toolbar;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.asset.UiSfxAsset;

/**
 * Closed catalogue of active original toolbar commands and gated trade-route extension commands.
 *
 * <p>Each constant carries its own {@code ICON/ICON.ALL} index (empty for the three synthesised trade-route badges),
 * localisation hover key, optional {@link UiSfxAsset} click sound-effect handle (empty when silent), and whether it
 * belongs to the original command set or the optional trade-routes extension.
 */
public enum ToolbarCommand {
    DISK_OPERATIONS(1, TextKey.CMD_DISK_OPERATIONS, UiSfxAsset.DISK, true),
    RESEARCH_DESIGN(2, TextKey.CMD_RESEARCH_DESIGN, UiSfxAsset.RESEARCH, true),
    TRANSFER(3, TextKey.CMD_TRANSFER, UiSfxAsset.TRANSFER, true),
    MESSAGES(4, TextKey.CMD_MESSAGES, UiSfxAsset.MESSAGES, true),
    COLONISATION(5, TextKey.CMD_COLONISATION, UiSfxAsset.BUILDCOL, true),
    GAME_CREDITS(6, TextKey.CMD_GAME_CREDITS, UiSfxAsset.X, true),
    PLANET_INFO(9, TextKey.CMD_PLANET_INFO, UiSfxAsset.PLANETIN, true),
    ADD_MINER_STATION(10, TextKey.CMD_ADD_MINER_STATION, UiSfxAsset.ADDSTAT, true),
    OK_ATTACK(53, TextKey.CMD_OK_ATTACK, UiSfxAsset.ATTACK, true),
    ADD_TROOPER(12, TextKey.CMD_ADD_TROOPER, UiSfxAsset.UNITADD, true),
    SHIP_INFO(13, TextKey.CMD_SHIP_INFO, UiSfxAsset.BASEEFF, true),
    COMMANDERS(14, TextKey.CMD_COMMANDERS, UiSfxAsset.COMMANDE, true),
    NEW_UNIT(15, TextKey.CMD_NEW_UNIT, UiSfxAsset.GROUPNEW, true),
    CONTROL_PANEL(16, TextKey.CMD_CONTROL_PANEL, UiSfxAsset.CPANEL, true),
    BUY_ITEM(18, TextKey.CMD_BUY_ITEM, UiSfxAsset.BUY, true),
    ADD_TANK(19, TextKey.CMD_ADD_TANK, UiSfxAsset.UNITADD, true),
    ADD_SATELLITE(20, TextKey.CMD_ADD_SATELLITE, UiSfxAsset.SAT1, true),
    PROJECT_DOWN(21, TextKey.CMD_PROJECT_DOWN, UiSfxAsset.X, true),
    PROJECT_UP(22, TextKey.CMD_PROJECT_UP, UiSfxAsset.X, true),
    INFO_BUY(23, TextKey.CMD_INFO_BUY, UiSfxAsset.PRODUCTI, true),
    BACK_TO_MAIN(24, TextKey.CMD_BACK_TO_MAIN, UiSfxAsset.BACK, true),
    ADD_DROIDS(25, TextKey.CMD_ADD_DROIDS, true),
    ADD_ONE(26, TextKey.CMD_ADD_ONE, UiSfxAsset.X, true),
    MINUS_ONE(27, TextKey.CMD_MINUS_ONE, UiSfxAsset.X, true),
    ADD_TEN(28, TextKey.CMD_ADD_TEN, UiSfxAsset.X, true),
    MINUS_TEN(29, TextKey.CMD_MINUS_TEN, UiSfxAsset.X, true),
    OK_BUY(30, TextKey.CMD_OK_BUY, UiSfxAsset.OKAY, true),
    SELECT(31, TextKey.CMD_SELECT, true),
    CANCEL_BUY(32, TextKey.CMD_CANCEL_BUY, UiSfxAsset.NOTHANKS, true),
    ZOOM_OUT(33, TextKey.CMD_ZOOM_OUT, UiSfxAsset.ZOOMOUT, true),
    GALACTIC_MAP(34, TextKey.CMD_GALACTIC_MAP, UiSfxAsset.STARMAP, true),
    SELECT_OFF(23, TextKey.CMD_SELECT_OFF, UiSfxAsset.SELECT, true),
    ADD_MISSILE(38, TextKey.CMD_ADD_MISSILE, UiSfxAsset.UNITADD, true),
    DISBAND_UNIT(48, TextKey.CMD_DISBAND_UNIT, UiSfxAsset.GROUPDIS, true),
    INCREASE_TAX(35, TextKey.CMD_INCREASE_TAX, UiSfxAsset.TAXINC, true),
    DECREASE_TAX(11, TextKey.CMD_DECREASE_TAX, UiSfxAsset.TAXDEC, true),
    HIRE_MAN(36, TextKey.CMD_HIRE_MAN, true),
    PLANET_MAIN(37, TextKey.CMD_PLANET_MAIN, UiSfxAsset.SURFACE, true),
    CANCEL_ATTACK(52, TextKey.CMD_CANCEL_ATTACK, UiSfxAsset.CANCEL, true),
    SPACEPORT(13, TextKey.CMD_SPACEPORT, UiSfxAsset.BASEEFF, true),
    ADD_AIRCRAFT(49, TextKey.CMD_ADD_AIRCRAFT, UiSfxAsset.UNITADD, true),
    SPACE_LOCAL(39, TextKey.CMD_SPACE_LOCAL, UiSfxAsset.LOCAL, true),
    BODY_GALACTIC_MAP(34, TextKey.CMD_BODY_GALACTIC_MAP, UiSfxAsset.STARMAP, true),
    LOAD(41, TextKey.CMD_LOAD, UiSfxAsset.LOAD, true),
    SAVE(40, TextKey.CMD_SAVE, UiSfxAsset.SAVE, true),
    GROUP(42, TextKey.CMD_GROUP, UiSfxAsset.GROUP, true),
    PILOTS(43, TextKey.CMD_PILOTS, true),
    BUILDERS(44, TextKey.CMD_BUILDERS, true),
    FIGHTERS(45, TextKey.CMD_FIGHTERS, true),
    DEVELOPERS(46, TextKey.CMD_DEVELOPERS, true),
    END_TALK(47, TextKey.CMD_END_TALK, UiSfxAsset.X, true),
    ATTACK(50, TextKey.CMD_ATTACK, UiSfxAsset.ATTACK, true),
    MOVE_UNITS(51, TextKey.CMD_MOVE_UNITS, UiSfxAsset.X, true),
    ABORT_MOVE(52, TextKey.CMD_ABORT_MOVE, UiSfxAsset.ABORT, true),
    ABORT(52, TextKey.CMD_ABORT, UiSfxAsset.ABORT, true),
    OK_BUILD_IT(53, TextKey.CMD_OK_BUILD_IT, UiSfxAsset.BUILDCOL, true),
    OK_CREATE_IT(53, TextKey.CMD_OK_CREATE_IT, UiSfxAsset.X, true),
    RETREAT(54, TextKey.CMD_RETREAT, true),
    END_BATTLE(57, TextKey.CMD_END_BATTLE, true),
    PLANET_FORCES(58, TextKey.CMD_PLANET_FORCES, UiSfxAsset.PLANETFO, true),
    ADD_SPY_SAT(59, TextKey.CMD_ADD_SPY_SAT, UiSfxAsset.SAT2, true),
    ADD_SPY_SHIP(60, TextKey.CMD_ADD_SPY_SHIP, UiSfxAsset.SAT3, true),
    ADD_SOLAR_SAT(61, TextKey.CMD_ADD_SOLAR_SAT, UiSfxAsset.SAT4, true),
    ADD_SATELLITE_STOCK(20, TextKey.CMD_ADD_SATELLITE_STOCK, UiSfxAsset.SAT1, true),
    GROUND_WAR(62, TextKey.CMD_GROUND_WAR, UiSfxAsset.X, true),
    GROUND_RETREAT(65, TextKey.CMD_GROUND_RETREAT, true),
    EXIT_TO_DOS(66, TextKey.CMD_EXIT_TO_DOS, UiSfxAsset.X, true),
    MAIN_COMPUTER(4, TextKey.CMD_MAIN_COMPUTER, UiSfxAsset.MAINCPU, true),
    YOUR_PLANETS(56, TextKey.CMD_YOUR_PLANETS, true),
    USEFUL_PLANETS(63, TextKey.CMD_USEFUL_PLANETS, true),
    ALIEN_PLANETS(67, TextKey.CMD_ALIEN_PLANETS, true),
    ROUTE(7, TextKey.CMD_ROUTE, UiSfxAsset.CONTROLL, false),
    ROUTE_ADD(TextKey.CMD_ROUTE_ADD, UiSfxAsset.UNITADD, false),
    ROUTE_DELETE(TextKey.CMD_ROUTE_DELETE, UiSfxAsset.CANCEL, false),
    ROUTE_OK(53, TextKey.CMD_ROUTE_OK, UiSfxAsset.OKAY, false),
    ROUTE_UNDO(TextKey.CMD_ROUTE_UNDO, UiSfxAsset.CANCEL, false);

    private final boolean hasIcon;
    private final int iconIndex;
    private final TextKey hoverKey;
    private final UiSfxAsset soundEffect;
    private final boolean original;

    ToolbarCommand(int iconIndex, TextKey hoverKey, UiSfxAsset soundEffect, boolean original) {
        if (iconIndex <= 0) {
            throw new IllegalArgumentException("iconIndex must be positive: " + iconIndex);
        }
        this.hasIcon = true;
        this.iconIndex = iconIndex;
        this.hoverKey = Objects.requireNonNull(hoverKey, "hoverKey");
        this.soundEffect = Objects.requireNonNull(soundEffect, "soundEffect");
        this.original = original;
    }

    ToolbarCommand(int iconIndex, TextKey hoverKey, boolean original) {
        if (iconIndex <= 0) {
            throw new IllegalArgumentException("iconIndex must be positive: " + iconIndex);
        }
        this.hasIcon = true;
        this.iconIndex = iconIndex;
        this.hoverKey = Objects.requireNonNull(hoverKey, "hoverKey");
        this.soundEffect = null;
        this.original = original;
    }

    ToolbarCommand(TextKey hoverKey, UiSfxAsset soundEffect, boolean original) {
        this.hasIcon = false;
        this.iconIndex = 0;
        this.hoverKey = Objects.requireNonNull(hoverKey, "hoverKey");
        this.soundEffect = Objects.requireNonNull(soundEffect, "soundEffect");
        this.original = original;
    }

    /** Returns the positive {@code ICON/ICON.ALL} index, or empty for synthesised trade-route badges. */
    public OptionalInt iconIndex() {
        return hasIcon ? OptionalInt.of(iconIndex) : OptionalInt.empty();
    }

    /** Returns the semantic localisation key for this command's hover caption. */
    public TextKey hoverKey() {
        return hoverKey;
    }

    /** Returns the typed {@code SOUND/*.SMP} sound-effect handle played on click, or empty when silent. */
    public Optional<UiSfxAsset> soundEffect() {
        return Optional.ofNullable(soundEffect);
    }

    /** Returns {@code true} for original commands and {@code false} for gated trade-route extensions. */
    public boolean original() {
        return original;
    }

    /** Returns whether this command is active under the given trade-routes improvement setting. */
    public boolean isAvailable(boolean tradeRoutesEnabled) {
        return original || tradeRoutesEnabled;
    }

    /** Returns this command's hover key when available under {@code tradeRoutesEnabled}, or empty when gated off. */
    public Optional<TextKey> hoverKey(boolean tradeRoutesEnabled) {
        return isAvailable(tradeRoutesEnabled) ? Optional.of(hoverKey) : Optional.empty();
    }

    /** Returns the localised hover caption when available under {@code tradeRoutesEnabled}, or {@code ""}. */
    public String hoverCaption(boolean tradeRoutesEnabled, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return isAvailable(tradeRoutesEnabled) ? catalogue.get(hoverKey) : "";
    }
}
