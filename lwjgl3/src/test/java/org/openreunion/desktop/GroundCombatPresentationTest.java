package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ProjectileHeading;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.GroundCombatView.GroundBaseView;
import org.openreunion.session.projection.GroundCombatView.GroundProjectileView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.input.PointerButtons;

class GroundCombatPresentationTest {
    private static final SessionId TEST_SESSION_ID =
            new SessionId(UUID.fromString("00000000-0000-0000-0000-000000000001"));

    @Test
    @DisplayName(
            "GroundCombatActions dispatches exact command payloads and plays SFX 20/21/22, silence on rejection, pause, and retreat sequence")
    void groundCombatActionsCommandsAndSfx() {
        var events = new ArrayList<String>();
        var commands = new ArrayList<GameCommand>();
        var nextStatus = new CommandStatus[] {CommandStatus.APPLIED};
        var actions = new GroundCombatActions(
                cmd -> {
                    commands.add(cmd);
                    events.add("CMD:" + cmd.getClass().getSimpleName());
                    return nextStatus[0] == CommandStatus.APPLIED
                            ? stubOutcome(CommandStatus.APPLIED, RejectionReason.NONE, "ok")
                            : stubOutcome(CommandStatus.REJECTED, RejectionReason.INVALID_TARGET, "no");
                },
                new GroundCombatActions.AudioSink() {
                    @Override
                    public void playGroundSfx(int groundSoundId) {
                        events.add("GSFX:" + groundSoundId);
                    }

                    @Override
                    public void playNamedSfx(String cueName) {
                        events.add("SFX:" + cueName);
                    }

                    @Override
                    public void stopRegularVoices() {
                        events.add("STOP_VOICES");
                    }
                });

        actions.selectUnit(true, 3);
        actions.selectUnit(true, 21);
        actions.selectUnit(false, 2);
        actions.clearSelection();
        actions.issueMoveOrder(3, 5, 4);
        actions.issueAttackOrder(3, 2);
        actions.setPaused(true);
        actions.retreat();
        assertThat(events)
                .containsExactly(
                        "CMD:SelectGroundUnit",
                        "GSFX:20",
                        "CMD:SelectGroundUnit",
                        "CMD:SelectGroundUnit",
                        "CMD:SelectGroundUnit",
                        "CMD:IssueGroundMoveOrder",
                        "GSFX:21",
                        "CMD:IssueGroundAttackOrder",
                        "GSFX:22",
                        "CMD:ToggleGroundCombatPause",
                        "STOP_VOICES",
                        "SFX:retreat",
                        "CMD:RetreatFromGroundCombat");
        assertThat(commands)
                .containsExactly(
                        new GameCommand.SelectGroundUnit(true, 3),
                        new GameCommand.SelectGroundUnit(true, 21),
                        new GameCommand.SelectGroundUnit(false, 2),
                        new GameCommand.SelectGroundUnit(true, 0),
                        new GameCommand.IssueGroundMoveOrder(3, 5, 4),
                        new GameCommand.IssueGroundAttackOrder(3, 2),
                        new GameCommand.ToggleGroundCombatPause(true),
                        new GameCommand.RetreatFromGroundCombat());

        events.clear();
        nextStatus[0] = CommandStatus.REJECTED;
        actions.selectUnit(true, 3);
        actions.issueMoveOrder(3, 5, 4);
        actions.issueAttackOrder(3, 2);
        assertThat(events)
                .containsExactly("CMD:SelectGroundUnit", "CMD:IssueGroundMoveOrder", "CMD:IssueGroundAttackOrder");
    }

    @Test
    @DisplayName(
            "ClassicGroundCombatView renders to indexed canvas, matches canonical effect frames, picks 2x2 and 1x1 bases, and handles two-step UX and right-click cancel")
    void classicGroundCombatViewSeamPickingAndInteraction() {
        var portrait = new GroundCombatPortraitPlayer();
        TextCatalogue textCatalogue = TextCatalogueLoader.loadEnglish();
        GroundCombatPresentation view = new ClassicGroundCombatView(portrait, textCatalogue);
        assertThat(view.rendersToIndexedCanvas()).isTrue();
        Map<GroundCombatEffect, Integer> expectedFrames = UnmodifiableEnumMap.<GroundCombatEffect, Integer>builder(
                        GroundCombatEffect.class)
                .put(GroundCombatEffect.TROOPER_FIRE, 4)
                .put(GroundCombatEffect.BATTLE_TANK_FIRE, 4)
                .put(GroundCombatEffect.AIRCRAFT_FIRE, 4)
                .put(GroundCombatEffect.MISSILE_LAUNCHER_FIRE, 4)
                .put(GroundCombatEffect.ARTILLERY_LAUNCH, 9)
                .put(GroundCombatEffect.DEFENDER_ARTILLERY_LAUNCH, 9)
                .put(GroundCombatEffect.DESTROYED, 10)
                .put(GroundCombatEffect.HIT, 4)
                .build();
        for (Map.Entry<GroundCombatEffect, Integer> entry : expectedFrames.entrySet()) {
            assertThat(ClassicGroundCombatView.effectFrameCount(entry.getKey())).isEqualTo(entry.getValue());
        }
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClassicGroundCombatView.effectFrameCount(GroundCombatEffect.NONE));
        assertThatNullPointerException().isThrownBy(() -> ClassicGroundCombatView.effectFrameCount(null));

        var offEncounter = new PendingGroundEncounterView(
                true,
                1L,
                "mirach.p3",
                "mirach.p3",
                "humans",
                LocalisedText.plain("Humans"),
                true,
                false,
                1,
                1,
                true,
                List.of(
                        unit(true, 1, GroundUnitType.TROOPER, 10, 2, 4, GroundCombatEffect.NONE, 20),
                        unit(false, 1, GroundUnitType.BATTLE_TANK, 10, 12, 4, GroundCombatEffect.NONE, 130)),
                List.of(
                        new GroundBaseView(BattleSide.ATTACKER, 21, 0, 4, false),
                        new GroundBaseView(BattleSide.DEFENDER, 21, 14, 4, true)),
                List.of(),
                List.of(0, 0, 0, 0));

        assertThat(ClassicGroundCombatView.sceneToTileX(64 + (14 * 16) + 4)).isEqualTo(14);
        assertThat(ClassicGroundCombatView.sceneToTileY(52 + (5 * 16) + 4)).isEqualTo(5);
        assertThat(ClassicGroundCombatView.pickTargetAtTile(offEncounter, 15, 5, false))
                .containsInstanceOf(ClassicGroundCombatView.GroundSelectionTarget.Base.class)
                .get()
                .extracting(ClassicGroundCombatView.GroundSelectionTarget::slotIndex)
                .isEqualTo(21);
        assertThat(ClassicGroundCombatView.pickMobileUnitAtTile(offEncounter, 15, 5, false))
                .isEmpty();
        assertThat(ClassicGroundCombatView.pickTargetAtTile(offEncounter, 1, 5, true))
                .isEmpty();
        assertThat(ClassicGroundCombatView.pickTargetAtTile(offEncounter, 0, 4, true))
                .containsInstanceOf(ClassicGroundCombatView.GroundSelectionTarget.Base.class)
                .get()
                .extracting(ClassicGroundCombatView.GroundSelectionTarget::slotIndex)
                .isEqualTo(21);
        assertThat(ClassicGroundCombatView.pickTargetAtTile(offEncounter, 2, 4, true))
                .containsInstanceOf(ClassicGroundCombatView.GroundSelectionTarget.Unit.class)
                .get()
                .extracting(ClassicGroundCombatView.GroundSelectionTarget::slotIndex)
                .isEqualTo(1);

        var defEncounter = new PendingGroundEncounterView(
                true,
                2L,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                LocalisedText.plain("Morgrul"),
                false,
                false,
                1,
                1,
                true,
                List.of(),
                List.of(
                        new GroundBaseView(BattleSide.ATTACKER, 21, 0, 4, true),
                        new GroundBaseView(BattleSide.DEFENDER, 21, 15, 4, false)),
                List.of(),
                List.of(0, 0, 0, 0));
        assertThat(ClassicGroundCombatView.pickTargetAtTile(defEncounter, 1, 5, true))
                .containsInstanceOf(ClassicGroundCombatView.GroundSelectionTarget.Base.class)
                .get()
                .extracting(ClassicGroundCombatView.GroundSelectionTarget::slotIndex)
                .isEqualTo(21);
        assertThat(ClassicGroundCombatView.pickTargetAtTile(defEncounter, 14, 4, false))
                .isEmpty();

        var dispatched = new ArrayList<GameCommand>();
        var sfx = new ArrayList<Integer>();
        var actions = new GroundCombatActions(
                cmd -> {
                    dispatched.add(cmd);
                    return stubOutcome(CommandStatus.APPLIED, RejectionReason.NONE, "ok");
                },
                new GroundCombatActions.AudioSink() {
                    @Override
                    public void playGroundSfx(int groundSoundId) {
                        sfx.add(groundSoundId);
                    }

                    @Override
                    public void playNamedSfx(String cueName) {}

                    @Override
                    public void stopRegularVoices() {}
                });
        var ui = new DesktopUiState();

        var baseSelectedEncounter = new PendingGroundEncounterView(
                true,
                1L,
                "mirach.p3",
                "mirach.p3",
                "humans",
                LocalisedText.plain("Humans"),
                true,
                false,
                1,
                21,
                true,
                offEncounter.units(),
                offEncounter.bases(),
                List.of(),
                List.of(0, 0, 0, 0));
        view.handleScreenClick(baseSelectedEncounter, ui, actions, 2, PointerButtons.LEFT_BUTTON_BIT, 10, 175);
        assertThat(ui.groundOrderMode()).isEqualTo(GroundOrderMode.NONE);
        view.handleScreenClick(baseSelectedEncounter, ui, actions, 3, PointerButtons.LEFT_BUTTON_BIT, 10, 190);
        assertThat(ui.groundOrderMode()).isEqualTo(GroundOrderMode.NONE);
        assertThat(dispatched).isEmpty();

        view.handleScreenClick(offEncounter, ui, actions, 2, PointerButtons.LEFT_BUTTON_BIT, 10, 175);
        assertThat(ui.groundOrderMode()).isEqualTo(GroundOrderMode.MOVE);
        view.handleScreenClick(offEncounter, ui, actions, 1, PointerButtons.RIGHT_BUTTON_BIT, 128, 116);
        assertThat(ui.groundOrderMode()).isEqualTo(GroundOrderMode.NONE);
        assertThat(dispatched).isEmpty();

        view.handleScreenClick(offEncounter, ui, actions, 2, PointerButtons.LEFT_BUTTON_BIT, 10, 175);
        view.handleScreenClick(
                offEncounter, ui, actions, 1, PointerButtons.LEFT_BUTTON_BIT, 64 + (5 * 16) + 1, 52 + (4 * 16) + 1);
        assertThat(dispatched).containsExactly(new GameCommand.IssueGroundMoveOrder(1, 5, 4));
        assertThat(sfx).containsExactly(21);
        assertThat(ui.groundOrderMode()).isEqualTo(GroundOrderMode.NONE);

        dispatched.clear();
        sfx.clear();
        view.handleScreenClick(offEncounter, ui, actions, 3, PointerButtons.LEFT_BUTTON_BIT, 10, 190);
        view.handleScreenClick(
                offEncounter, ui, actions, 1, PointerButtons.LEFT_BUTTON_BIT, 64 + (12 * 16) + 1, 52 + (4 * 16) + 1);
        assertThat(dispatched).containsExactly(new GameCommand.IssueGroundAttackOrder(1, 1));
        assertThat(sfx).containsExactly(22);

        dispatched.clear();
        sfx.clear();
        view.handleScreenClick(
                offEncounter, ui, actions, 1, PointerButtons.LEFT_BUTTON_BIT, 64 + (2 * 16) + 1, 52 + (4 * 16) + 1);
        view.handleScreenClick(
                offEncounter, ui, actions, 1, PointerButtons.LEFT_BUTTON_BIT, 64 + (8 * 16) + 1, 52 + (1 * 16) + 1);
        assertThat(dispatched)
                .containsExactly(new GameCommand.SelectGroundUnit(true, 1), new GameCommand.SelectGroundUnit(true, 0));
        assertThat(sfx).containsExactly(20);

        view.reset();
        view.dispose();
        assertThat(portrait.currentClipId()).isZero();
        assertThat(portrait.currentFrameIndex()).isEqualTo(-1);
        assertThat(view.visualStateStamp()).isEqualTo(0xFFFFFFFFL);
    }

    @Test
    @DisplayName(
            "ClassicGroundCombatView projects board-space projectiles with ARENA_X=64 and ARENA_ORIGIN_Y=52 offsets")
    void classicGroundCombatViewProjectileProjection() {
        var canvas = new IndexedCanvas();
        canvas.clear(0);
        byte[] fxPixels = new byte[320 * 32];
        // Sprite 0 starts at (1, 16) with size 11x10; paint non-zero index 7 at its top-left pixel.
        fxPixels[(16 * 320) + 1] = 7;
        var fxSheet = new IndexedPicture(320, 32, fxPixels, new byte[IndexedPicture.PALETTE_BYTES], "src");

        // Board-space projectile halfway between (32, 16) and (80, 32) -> (56, 24) -> screen (120, 76).
        var projectile =
                new GroundProjectileView(BattleSide.ATTACKER, 32, 16, 80, 32, 1, 2, ProjectileHeading.SOUTH, 45);
        ClassicGroundCombatView.renderProjectiles(canvas, fxSheet, List.of(projectile));
        assertThat(canvas.pixelAt(64 + 56, 52 + 24)).isEqualTo(7 + 64);
        assertThat(canvas.pixelAt(56, 24)).isZero();
    }

    @Test
    @DisplayName(
            "GroundBattleScreensRenderer defines canonical decimal pool counter coordinates and renders pool and casualty text onto a synthetic canvas")
    void groundBattleScreensRendererLayoutAndSyntheticRender() {
        TextCatalogue textCatalogue = TextCatalogueLoader.loadEnglish();
        assertThat(GroundBattleScreensRenderer.POOL_COUNTERS)
                .containsExactlyEntriesOf(
                        UnmodifiableEnumMap.<GroundUnitType, GroundBattleScreensRenderer.PoolCounterLayout>builder(
                                        GroundUnitType.class)
                                .put(
                                        GroundUnitType.TROOPER,
                                        new GroundBattleScreensRenderer.PoolCounterLayout(
                                                TextKey.GROUND_ASSIGN_TROOPER, 60, 176, 130, 11))
                                .put(
                                        GroundUnitType.BATTLE_TANK,
                                        new GroundBattleScreensRenderer.PoolCounterLayout(
                                                TextKey.GROUND_ASSIGN_TANK, 60, 186, 130, 11))
                                .put(
                                        GroundUnitType.AIRCRAFT,
                                        new GroundBattleScreensRenderer.PoolCounterLayout(
                                                TextKey.GROUND_ASSIGN_AIRCRAFT, 160, 176, 260, 16))
                                .put(
                                        GroundUnitType.MISSILE_LAUNCHER,
                                        new GroundBattleScreensRenderer.PoolCounterLayout(
                                                TextKey.GROUND_ASSIGN_MISSILE, 160, 186, 260, 16))
                                .build());

        var canvas = new IndexedCanvas();
        canvas.clear(0);
        byte[] glyphBytes = new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT];
        Arrays.fill(glyphBytes, (byte) 1);
        var charset = new CharsetGlyphSheet(true, glyphBytes, "sha");

        Map<GroundUnitType, Integer> forceTotals = UnmodifiableEnumMap.<GroundUnitType, Integer>builder(
                        GroundUnitType.class)
                .put(GroundUnitType.TROOPER, 10)
                .put(GroundUnitType.BATTLE_TANK, 0)
                .put(GroundUnitType.AIRCRAFT, 5)
                .put(GroundUnitType.MISSILE_LAUNCHER, 0)
                .build();
        GroundBattleScreensRenderer.renderPoolCounters(
                canvas, charset, forceTotals, List.of(4, 0, 2, 0), textCatalogue);
        assertThat(canvas.pixelAt(60, 176)).isEqualTo(250);
        assertThat(canvas.pixelAt(130, 176)).isEqualTo(250);
        assertThat(canvas.pixelAt(60, 186)).isZero();
        assertThat(canvas.pixelAt(160, 176)).isEqualTo(250);

        canvas.clear(0);
        GroundBattleScreensRenderer.renderCasualtyColumn(canvas, charset, List.of(3, 0, 1, 2), 88);
        assertThat(canvas.pixelAt(87, 88)).isEqualTo(250);
        assertThat(canvas.pixelAt(87, 97)).isEqualTo(250);
        assertThat(canvas.pixelAt(87, 115)).isEqualTo(250);
    }

    @Test
    @DisplayName(
            "ClassicGroundCombatView always picks intact static bases and renders Colony/Base Dmg:none sidebar card from bases()")
    void classicGroundCombatViewStaticBasePickingAndSidebarCard() {
        CharsetGlyphSheet charset = encodedGlyphSheet();
        var canvas = new IndexedCanvas();

        // Offensive encounter: attacker 1x1 "Base" at slot 21, defender 2x2 "Colony" at slot 21.
        // Static base records live solely in bases(), never in units().
        var baseSelected = new PendingGroundEncounterView(
                true,
                1L,
                "mirach.p3",
                "mirach.p3",
                "humans",
                LocalisedText.plain("Humans"),
                true,
                false,
                1,
                21,
                true,
                List.of(),
                List.of(
                        new GroundBaseView(BattleSide.ATTACKER, 21, 0, 4, false),
                        new GroundBaseView(BattleSide.DEFENDER, 21, 14, 4, true)),
                List.of(),
                List.of(0, 0, 0, 0));
        assertThat(ClassicGroundCombatView.pickTargetAtTile(baseSelected, 0, 4, true))
                .containsInstanceOf(ClassicGroundCombatView.GroundSelectionTarget.Base.class)
                .get()
                .extracting(ClassicGroundCombatView.GroundSelectionTarget::slotIndex)
                .isEqualTo(21);
        assertThat(ClassicGroundCombatView.pickTargetAtTile(baseSelected, 15, 5, false))
                .containsInstanceOf(ClassicGroundCombatView.GroundSelectionTarget.Base.class)
                .get()
                .extracting(ClassicGroundCombatView.GroundSelectionTarget::slotIndex)
                .isEqualTo(21);

        TextCatalogue textCatalogue = TextCatalogueLoader.loadEnglish();
        canvas.clear(0);
        ClassicGroundCombatView.renderSelectedUnitCard(canvas, charset, baseSelected, textCatalogue);
        assertThat(decodeText(canvas, 5, 136, 8, 252)).isEqualTo("Base    ");
        assertThat(decodeText(canvas, 5, 146, 9, 249)).isEqualTo("Dmg:none ");
        assertThat(canvas.pixelAt(5, 156)).isZero();

        // Now select the 2x2 defending "Colony".
        var colonySelected = new PendingGroundEncounterView(
                true,
                1L,
                "mirach.p3",
                "mirach.p3",
                "humans",
                LocalisedText.plain("Humans"),
                true,
                false,
                1,
                21,
                false,
                List.of(),
                baseSelected.bases(),
                List.of(),
                List.of(0, 0, 0, 0));
        canvas.clear(0);
        ClassicGroundCombatView.renderSelectedUnitCard(canvas, charset, colonySelected, textCatalogue);
        assertThat(decodeText(canvas, 5, 136, 8, 252)).isEqualTo("Colony  ");
        assertThat(decodeText(canvas, 5, 146, 9, 249)).isEqualTo("Dmg:none ");
        assertThat(canvas.pixelAt(5, 156)).isZero();

        // Now verify mobile unit sidebar renders the projected displayStrength directly.
        var mobileSelected = new PendingGroundEncounterView(
                true,
                1L,
                "mirach.p3",
                "mirach.p3",
                "humans",
                LocalisedText.plain("Humans"),
                true,
                false,
                1,
                1,
                true,
                List.of(unit(true, 1, GroundUnitType.BATTLE_TANK, 10, 2, 4, GroundCombatEffect.NONE, 137)),
                baseSelected.bases(),
                List.of(),
                List.of(0, 0, 0, 0));
        canvas.clear(0);
        ClassicGroundCombatView.renderSelectedUnitCard(canvas, charset, mobileSelected, textCatalogue);
        assertThat(decodeText(canvas, 5, 156, 7, 249)).isEqualTo("Str:137");
    }

    private static CharsetGlyphSheet encodedGlyphSheet() {
        byte[] glyphBytes = new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT];
        for (int ordinal = 0; ordinal < 80; ordinal++) {
            int srcX = (ordinal % 40) * 8;
            int srcY = (ordinal / 40) * 8;
            for (int bit = 0; bit < 7; bit++) {
                int px = srcX + (bit % 6);
                int py = srcY + (bit / 6);
                glyphBytes[(py * CharsetGlyphSheet.SHEET_WIDTH) + px] = (byte) ((ordinal >>> bit) & 1);
            }
        }
        return new CharsetGlyphSheet(true, glyphBytes, "encoded");
    }

    private static String decodeText(IndexedCanvas canvas, int x, int y, int widthChars, int baseColour) {
        StringBuilder out = new StringBuilder(widthChars);
        for (int i = 0; i < widthChars; i++) {
            int ordinal = 0;
            int charX = x + (i * CharsetGlyphSheet.GLYPH_WIDTH);
            for (int bit = 0; bit < 7; bit++) {
                int px = charX + (bit % 6);
                int py = y + (bit / 6);
                int raw = (canvas.pixelAt(px, py) - baseColour) & 0xFF;
                ordinal |= (raw & 1) << bit;
            }
            if (ordinal < CharsetGlyphSheet.BASE_GLYPH_ORDER.length()) {
                out.append(CharsetGlyphSheet.BASE_GLYPH_ORDER.charAt(ordinal));
            } else {
                out.append(' ');
            }
        }
        return out.toString();
    }

    private static CommandOutcome stubOutcome(CommandStatus status, RejectionReason reason, String detail) {
        var projection = new SessionProjection(
                TEST_SESSION_ID,
                1L,
                SessionHealth.HEALTHY,
                NavigationScreen.GROUND_COMBAT,
                true,
                new MediaStateProjection.Admitted("test", 1, "Synthetic", Map.of(), 0, true),
                ImprovementSelections.allOff(),
                new CampaignView.None(),
                new SaveRequestStatus.None(),
                List.of());
        return new CommandOutcome(
                status, reason, detail, TEST_SESSION_ID, 1L, List.of(), projection, LocalisedText.NONE);
    }

    private static GroundUnitView unit(
            boolean attackerSide,
            int slotIndex,
            GroundUnitType unitKind,
            int count,
            int x,
            int y,
            GroundCombatEffect effect,
            int displayStrength) {
        return new GroundUnitView(
                attackerSide ? BattleSide.ATTACKER : BattleSide.DEFENDER,
                slotIndex,
                unitKind,
                count,
                100,
                x,
                y,
                CardinalDirection.EAST,
                0,
                GroundUnitMode.HOLD,
                0,
                0,
                0,
                0,
                0,
                effect,
                0,
                0,
                false,
                displayStrength);
    }
}
