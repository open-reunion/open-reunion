package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.KeyboardFocusController.BackNavigationPolicy;
import org.openreunion.desktop.KeyboardFocusController.CardinalDirection;
import org.openreunion.desktop.KeyboardFocusController.FocusTarget;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class KeyboardFocusControllerTest {
    @Test
    @DisplayName("Fine cursor nudge uses a 5-pixel step and clamps cleanly to the 320x200 viewport")
    void fineCursorStepUsesFivePixelsAndClampsToViewport() {
        assertThat(KeyboardFocusController.FINE_CURSOR_STEP_PX).isEqualTo(5);

        assertThat(KeyboardFocusController.stepFineCursor(100, 100, CardinalDirection.RIGHT))
                .isEqualTo(new FocusTarget(105, 100));
        assertThat(KeyboardFocusController.stepFineCursor(100, 100, CardinalDirection.LEFT))
                .isEqualTo(new FocusTarget(95, 100));
        assertThat(KeyboardFocusController.stepFineCursor(100, 100, CardinalDirection.DOWN))
                .isEqualTo(new FocusTarget(100, 105));
        assertThat(KeyboardFocusController.stepFineCursor(100, 100, CardinalDirection.UP))
                .isEqualTo(new FocusTarget(100, 95));

        assertThat(KeyboardFocusController.stepFineCursor(2, 3, CardinalDirection.LEFT))
                .isEqualTo(new FocusTarget(0, 3));
        assertThat(KeyboardFocusController.stepFineCursor(2, 3, CardinalDirection.UP))
                .isEqualTo(new FocusTarget(2, 0));
        assertThat(KeyboardFocusController.stepFineCursor(317, 198, CardinalDirection.RIGHT))
                .isEqualTo(new FocusTarget(319, 198));
        assertThat(KeyboardFocusController.stepFineCursor(317, 198, CardinalDirection.DOWN))
                .isEqualTo(new FocusTarget(317, 199));
    }

    @Test
    @DisplayName(
            "Euclidean cone penalty prefers straight-ahead node over nearer off-axis node and breaks ties deterministically")
    void euclideanConePenaltySelectsPreferredCandidateAndBreaksTies() {
        // From (0, 0) going RIGHT:
        // Off-axis nearer node (30, 50): 30^2 + 6*50^2 = 15900
        // Straight-ahead node (100, 0): 100^2 + 0 = 10000 -> must win!
        var candidates = List.of(
                node(FocusRegionKind.SCENE_CONTROL, 30, 50, "off-axis"),
                node(FocusRegionKind.SCENE_CONTROL, 100, 0, "straight"));
        assertThat(KeyboardFocusController.selectDirectionalNodeIndex(candidates, 0, 0, CardinalDirection.RIGHT))
                .isEqualTo(OptionalInt.of(1));

        // Exact equal-penalty tie breaks by smaller lateral offset, then smaller index.
        // At (0, 0) going RIGHT:
        // (10, 0) -> 100; (8, 6)? No: (10, 0)=100, (10, 0)=100 -> first index wins.
        // (24, 0) -> 576; (20, 4) -> 400 + 96 = 496 (wins).
        // (10, 4) -> 100 + 96 = 196; (14, 0) -> 196 -> equal penalty, (14, 0) has lateral 0 < 4 so wins!
        var tieCandidates = List.of(
                node(FocusRegionKind.SCENE_CONTROL, 10, 4, "lateral-tie"),
                node(FocusRegionKind.SCENE_CONTROL, 14, 0, "axis-tie"),
                node(FocusRegionKind.SCENE_CONTROL, 14, 0, "axis-tie-later"));
        assertThat(KeyboardFocusController.selectDirectionalNodeIndex(tieCandidates, 0, 0, CardinalDirection.RIGHT))
                .isEqualTo(OptionalInt.of(1));

        // Returns empty when no candidate lies strictly forward.
        var behindOnly = List.of(
                node(FocusRegionKind.SCENE_CONTROL, 0, 20, "same-x"),
                node(FocusRegionKind.SCENE_CONTROL, -15, 0, "behind"));
        assertThat(KeyboardFocusController.selectDirectionalNodeIndex(behindOnly, 0, 0, CardinalDirection.RIGHT))
                .isEmpty();
    }

    @Test
    @DisplayName("BackNavigationPolicy selects highest-priority return or cancel command regardless of toolbar order")
    void backNavigationPolicyFollowsSemanticPriorityOrder() {
        assertThat(BackNavigationPolicy.selectBackCommand(
                        ToolbarSlots.of(ToolbarCommand.ABORT, ToolbarCommand.BACK_TO_MAIN)))
                .contains(ToolbarCommand.BACK_TO_MAIN);
        assertThat(BackNavigationPolicy.selectBackCommand(
                        ToolbarSlots.of(ToolbarCommand.ABORT_MOVE, ToolbarCommand.ABORT)))
                .contains(ToolbarCommand.ABORT);
        assertThat(BackNavigationPolicy.selectBackCommand(
                        ToolbarSlots.of(ToolbarCommand.ZOOM_OUT, ToolbarCommand.ABORT_MOVE)))
                .contains(ToolbarCommand.ABORT_MOVE);
        assertThat(BackNavigationPolicy.selectBackCommand(
                        ToolbarSlots.of(ToolbarCommand.CANCEL_BUY, ToolbarCommand.ZOOM_OUT)))
                .contains(ToolbarCommand.ZOOM_OUT);
        assertThat(BackNavigationPolicy.selectBackCommand(
                        ToolbarSlots.of(ToolbarCommand.CANCEL_ATTACK, ToolbarCommand.CANCEL_BUY)))
                .contains(ToolbarCommand.CANCEL_BUY);
        assertThat(BackNavigationPolicy.selectBackCommand(
                        ToolbarSlots.of(ToolbarCommand.SELECT_OFF, ToolbarCommand.CANCEL_ATTACK)))
                .contains(ToolbarCommand.CANCEL_ATTACK);
        assertThat(BackNavigationPolicy.selectBackCommand(
                        ToolbarSlots.of(ToolbarCommand.END_TALK, ToolbarCommand.SELECT_OFF)))
                .contains(ToolbarCommand.SELECT_OFF);
        assertThat(BackNavigationPolicy.selectBackCommand(ToolbarSlots.of(ToolbarCommand.END_TALK)))
                .contains(ToolbarCommand.END_TALK);
        assertThat(BackNavigationPolicy.selectBackCommand(
                        ToolbarSlots.of(ToolbarCommand.SHIP_INFO, ToolbarCommand.TRANSFER)))
                .isEmpty();
    }

    @Test
    @DisplayName("Main Computer exposes semantic directory controls instead of a 14-row scrollbar notch grid")
    void mainComputerDirectoryUsesSemanticControls() {
        List<FocusNode> nodes = KeyboardFocusController.buildMainComputerDirectoryNodes();
        assertThat(nodes).hasSize(3);
        assertThat(nodes).allMatch(n -> n.kind() == FocusRegionKind.PLANET_DIRECTORY_CONTROL);
        assertThat(nodes)
                .extracting(FocusNode::semanticTargetId)
                .containsExactly("directory.top", "directory.viewport", "directory.bottom");
    }

    @Test
    @DisplayName("Linear focus order lists toolbar slots left-to-right before scene controls in reading order")
    void linearOrderPlacesToolbarLeftToRightBeforeSceneControls() {
        var toolbarNodes = List.of(
                node(FocusRegionKind.TOOLBAR_PAGE_FLIP, 304, 16, "toolbar.page-flip"),
                node(FocusRegionKind.TOOLBAR_COMMAND, 120, 16, "toolbar.cmd.planet-info"),
                node(FocusRegionKind.TOOLBAR_COMMAND, 24, 16, "toolbar.cmd.back-to-main"));
        var sceneNodes = List.of(
                node(FocusRegionKind.SCENE_CONTROL, 200, 120, "scene.bottom-right"),
                node(FocusRegionKind.SCENE_CONTROL, 50, 80, "scene.top"),
                node(FocusRegionKind.SCENE_CONTROL, 40, 120, "scene.bottom-left"));

        List<FocusNode> ordered = KeyboardFocusController.assembleOrderedNodes(toolbarNodes, sceneNodes);
        assertThat(ordered)
                .extracting(FocusNode::semanticTargetId)
                .containsExactly(
                        "toolbar.cmd.back-to-main",
                        "toolbar.cmd.planet-info",
                        "toolbar.page-flip",
                        "scene.top",
                        "scene.bottom-left",
                        "scene.bottom-right");
    }

    @Test
    @DisplayName("OrbitFollowTarget matching requires agreement on screen, system, zoomed planet, and body ID")
    void orbitFollowTargetMatchesOnlyMatchingMapContext() {
        var target = new OrbitFollowTarget(NavigationScreen.STAR_MAP, "amnesty", "amnesty.p5", "amnesty.p5.m1");
        var apollo = new SurveyScreenHotspots.StarMapBodyPlacement("amnesty.p5.m1", 20, 120, 110, 16, false, "Apollo");
        var other = new SurveyScreenHotspots.StarMapBodyPlacement("amnesty.p5.m2", 21, 180, 110, 16, false, "Luna");

        Optional<SurveyScreenHotspots.StarMapBodyPlacement> found = KeyboardFocusController.findFollowedPlacement(
                target, NavigationScreen.STAR_MAP, "amnesty", "amnesty.p5", List.of(other, apollo));
        assertThat(found).contains(apollo);

        assertThat(KeyboardFocusController.findFollowedPlacement(
                        target, NavigationScreen.DESTINATION_PICKER, "amnesty", "amnesty.p5", List.of(apollo)))
                .isEmpty();
        assertThat(KeyboardFocusController.findFollowedPlacement(
                        target, NavigationScreen.STAR_MAP, "phoenix", "amnesty.p5", List.of(apollo)))
                .isEmpty();
        assertThat(KeyboardFocusController.findFollowedPlacement(
                        target, NavigationScreen.STAR_MAP, "amnesty", "", List.of(apollo)))
                .isEmpty();
        assertThat(KeyboardFocusController.findFollowedPlacement(
                        target, NavigationScreen.STAR_MAP, "amnesty", "amnesty.p5", List.of(other)))
                .isEmpty();
    }

    @Test
    @DisplayName("FocusNode and OrbitFollowTarget reject null required components")
    void focusRecordsRejectNullComponents() {
        assertThatThrownBy(() -> new FocusNode(null, 5, 5, "id")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new FocusNode(FocusRegionKind.SCENE_CONTROL, 5, 5, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new OrbitFollowTarget(null, "amnesty", "", "amnesty.p5"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new OrbitFollowTarget(NavigationScreen.STAR_MAP, null, "", "amnesty.p5"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new OrbitFollowTarget(NavigationScreen.STAR_MAP, "amnesty", null, "amnesty.p5"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new OrbitFollowTarget(NavigationScreen.STAR_MAP, "amnesty", "", null))
                .isInstanceOf(NullPointerException.class);
    }

    private static FocusNode node(FocusRegionKind kind, int anchorX, int anchorY, String id) {
        return new FocusNode(kind, anchorX, anchorY, id);
    }
}
