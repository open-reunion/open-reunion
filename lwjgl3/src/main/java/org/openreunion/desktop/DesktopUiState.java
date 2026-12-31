package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.model.HeroId;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Purely transient desktop presentation state separated from canonical persisted gameplay state.
 *
 * <p>Tracks top-chrome paging, sub-screens inside shared-screen navigation states, modal alerts, inline text prompts,
 * flash timers, hover captions, hardware-aligned cursor indices, and keyboard focus visibility.
 */
final class DesktopUiState implements GroundCombatUiView, VictoryEndingUiView {
    /** Active subscreen within {@link NavigationScreen#PERSONNEL}. */
    enum PersonnelSubscreen {
        COMMANDERS_HIRING,
        ADVISOR_DIALOGUE
    }

    /** Active submode within {@link NavigationScreen#COLONY_SURFACE}. */
    enum SurfaceMode {
        BROWSE,
        BUILD,
        CATALOGUE_INFO,
        INSPECT,
        DEMOLISH
    }

    /** Active continuous-hold gesture driving frame-cadence updates. */
    enum ActiveHold {
        NONE,
        CLOCK_SLOW,
        CLOCK_FAST,
        SURFACE_EDGE_LEFT,
        SURFACE_EDGE_RIGHT,
        SURFACE_EDGE_UP,
        SURFACE_EDGE_DOWN,
        SURFACE_RIGHT_DRAG,
        SURFACE_RADAR_DRAG,
        ADVISOR_MENU_DRAG,
        BAR_MENU_DRAG,
        ALIEN_TALK_MENU_DRAG,
        CARGO_TRANSFER,
        SHIP_COUNT,
        DISK_SLOT_DRAG,
        MAIN_COMPUTER_SCROLL_DRAG,
        INFO_BUY_SCROLL_UP,
        INFO_BUY_SCROLL_DOWN
    }

    /** Active {@code 320x200} inline text-entry mode. */
    enum InlineEditorKind {
        NONE,
        DISK_SAVE_NAME,
        DISCOVERY_PLANET_NAME
    }

    /** Two-stage Original planet discovery modal lifecycle. */
    enum DiscoveryModalStage {
        NONE,
        ANNOUNCEMENT,
        NAMING
    }

    /** Talk 6 inline Scene 10 animation step transition. */
    enum PrisonerIntroStep {
        NONE,
        PLAY_TRACTOR,
        FINISHED
    }

    /** Scene 9 inline animation SFX/completion transition. */
    enum Scene9Step {
        NONE,
        PLAY_SATROBB1,
        PLAY_SATROBB2,
        PLAY_SATROBB3,
        FINISHED
    }

    /** Animated Command Room door transition target. */
    enum CommandRoomDoor {
        NONE,
        COMMANDERS,
        INFO_BUY,
        SHIP_INFO
    }

    /** Disk CD tray and disc-fly animation phase. */
    enum DiskTrayPhase {
        IDLE_OPEN,
        IDLE_CLOSED,
        DISC_INSERTING,
        TRAY_CLOSING,
        TRAY_OPENING,
        DISC_EJECTING
    }

    /** Blocking {@code 320x200} modal prompt displayed inside the scene band. */
    record BlockingModal(String key, List<String> lines, boolean editable, int editCol, int editLine) {
        BlockingModal {
            Objects.requireNonNull(key, "key");
            lines = List.copyOf(lines);
        }
    }

    static final int DEFAULT_HERO_SPLASH_FRAMES = 120;
    static final int COMMAND_ROOM_DOOR_FRAMES =
            DesktopSceneAnimations.COMMAND_ROOM_COMMANDERS_DOOR_DEF.grid().frames();
    static final int COMMAND_ROOM_DOOR_TICKS_PER_FRAME =
            DesktopSceneAnimations.COMMAND_ROOM_COMMANDERS_DOOR_DEF.pacing().ticksPerFrame();

    private static final int TYPEWRITER_TICKS_PER_CHAR = 2;
    private static final int SURFACE_KIND_MIN = 1;
    private static final int SURFACE_KIND_MAX = 25;

    private TextCatalogue textCatalogue;
    private SessionId lastSession;
    private NavigationScreen lastScreen;

    DesktopUiState() {
        this(TextCatalogueLoader.loadEnglish());
    }

    DesktopUiState(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        this.groundCombatPresentation = new ClassicGroundCombatView(groundCombatPortrait, this.textCatalogue);
    }

    /** Returns the active {@link TextCatalogue} bound to this desktop UI session. */
    public TextCatalogue textCatalogue() {
        return textCatalogue;
    }

    void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        this.groundCombatPresentation.setTextCatalogue(this.textCatalogue);
    }

    /** Returns the localised candidate hire acceptance reply line. */
    String hireAcceptanceReply() {
        return textCatalogue.get(TextKey.CANDIDATE_BIO_HIRE_ACCEPTED);
    }

    /**
     * Returns the typewriter frame count needed to reveal the hire acceptance line plus one trailing step so the final
     * punctuation renders before the follow-up greeting sound plays.
     */
    int hireAcceptanceFrames() {
        return (hireAcceptanceReply().length() + 1) * TYPEWRITER_TICKS_PER_CHAR;
    }

    // Top chrome & hover
    private final ToolbarTransitionState toolbarTransition = new ToolbarTransitionState();
    private final SceneFadeTransitionState sceneFadeTransition = new SceneFadeTransitionState();
    private boolean toolbarInterlaceEnabled;
    private boolean toolbarPageScrollEnabled;
    private boolean screenFadesEnabled;
    private int toolbarPage;
    private int savedCommandRoomToolbarPage;
    private String hoverCaption = "";
    private String statusFlashMessage = "";
    private int statusFlashFrames;
    private int creditsFlashFrames;
    private int alertFlashStep;
    private int alertFlashCyclesRemaining;
    private int modalBlinkCounter;
    private int animTick;

    // Pointer / cursor state (canonical 320x200)
    private int pointerSceneX = 160;
    private int pointerSceneY = 100;
    private boolean pointerInScene = true;
    private int cursorId;
    private double lastMouseMoveCheckX = Double.NaN;
    private double lastMouseMoveCheckY = Double.NaN;

    private static final int BACKSPACE_REPEAT_INITIAL_TICKS = 24;
    private static final int BACKSPACE_REPEAT_INTERVAL_TICKS = 3;

    // Keyboard focus reticle and held-key barriers (Improvement.KEYBOARD_INPUT)
    private boolean keyboardFocusVisible;
    private int focusTargetIndex;
    private boolean clockHoldKeyBlockedUntilRelease;
    private boolean clockHoldKeyArmed;
    private boolean backspaceHoldBlockedUntilRelease;
    private int backspaceHoldTicks;
    private OrbitFollowTarget orbitFollowTarget;
    private boolean orbitingFollowSuppressedByHold;

    // Continuous hold & timed confirmations
    private ActiveHold activeHold = ActiveHold.NONE;
    private GameCommand.AdjustGroupUnit heldShipChange;
    private int shipHoldTicks;
    private final HeroConfirmationSequence heroConfirmation = new HeroConfirmationSequence();
    private HeroConfirmationSequence.AudioCue pendingHeroAudioCue = HeroConfirmationSequence.AudioCue.NONE;
    private CommandRoomDoor commandRoomDoor = CommandRoomDoor.NONE;
    private CommandRoomDoor completedCommandRoomDoor = CommandRoomDoor.NONE;

    // Declarative 60 Hz animation tracks
    private final AnimationTrack commandRoomRadarTrack =
            AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_RADAR_DEF);
    private final AnimationTrack commandRoomMonitorTrack =
            AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_MONITOR_DEF);
    private final AnimationTrack commandRoomBuilderDoorTrack =
            AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_BUILDER_DOOR_DEF);
    private final AnimationTrack commandRoomCommandersDoorTrack =
            AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_COMMANDERS_DOOR_DEF);
    private final AnimationTrack commandRoomInfoBuyDoorTrack =
            AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_INFO_BUY_DOOR_DEF);
    private final AnimationTrack commandRoomShipInfoPhase1Track =
            AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_SHIP_INFO_PHASE1_DEF);
    private final AnimationTrack commandRoomShipInfoPhase2Track =
            AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_SHIP_INFO_PHASE2_DEF);
    private boolean shipInfoDoorPhase2;
    private boolean shipInfoDoorReverse;
    private final AnimationTrack commandRoomLeftLightsTrack = new AnimationTrack(
            DesktopSceneAnimations.COMMAND_ROOM_LEFT_LIGHT_CYCLE_STEPS,
            DesktopSceneAnimations.COMMAND_ROOM_LEFT_LIGHTS_PACING);
    private final AnimationTrack commandRoomToggleLightsTrack = new AnimationTrack(
            DesktopSceneAnimations.COMMAND_ROOM_TOGGLE_LIGHT_CYCLE_STEPS,
            DesktopSceneAnimations.COMMAND_ROOM_TOGGLE_LIGHTS_PACING);
    private final AnimationTrack surfaceTerrainTrack = new AnimationTrack(
            DesktopSceneAnimations.SURFACE_TERRAIN_FRAMES, DesktopSceneAnimations.SURFACE_TERRAIN_PACING);
    private final List<AnimationTrack> spaceLocalTracks = DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS.stream()
            .map(AnimationTrack::of)
            .toList();

    // Visual typewriter reveal state
    private String typewriterKey = "";
    private String typewriterText = "";
    private int typewriterTotalChars;
    private int typewriterRevealedChars;
    private int typewriterTick;
    private boolean typewriterChirpPending;

    // Command Room / Commanders / Advisor Dialogue
    private PersonnelSubscreen personnelSubscreen = PersonnelSubscreen.COMMANDERS_HIRING;
    private StaffRole selectedHireRole = StaffRole.PILOT;
    private String selectedCandidateId = "";
    private String hireStatusReply = "";
    private String pendingHireCandidateId = "";
    private String completedHireCandidateId = "";
    private int hireAcceptanceHoldTicksRemaining;
    private int advisorStaffKind = 1;
    private int advisorMenuIndex = 1;
    private int advisorHoverRow;
    private String advisorQuestionLine = "";
    private String advisorAnswerLine1 = "";
    private String advisorAnswerLine2 = "";
    private boolean advisorExchangeCp437;

    // Colony Surface and Mine views
    private boolean surfaceShowingMine;
    private SurfaceMode surfaceMode = SurfaceMode.BROWSE;
    private int selectedFacilityKind = 1;
    private String lastSurfaceBodyId = "";
    private String inspectedFacilityId = "";
    private int surfaceScrollX;
    private int surfaceScrollY;
    private int surfaceBlinkCounter;

    // Planet Info and Surface return tracking
    private int colonyInfoMode;
    private boolean planetInfoFromFleetControl;
    private boolean surfaceFromFleetControl;

    // Space Local Bar
    private int barHoverRow;

    // Alien Talk, Cutscene, and Command Room Hologram
    private static final int PRISONER_INTRO_FRAMES = 41;
    private static final int PRISONER_INTRO_TICKS_PER_FRAME = 5;
    private int alienTalkHoverRow;
    private int activeAlienSceneNumber = 1;
    private int alienSceneFrame;
    private int alienSceneTick;
    private int scene2HoldTicks;
    private int scene9Phase;
    private int scene9Tick;
    private boolean prisonerIntroActive;
    private int prisonerIntroFrame;
    private int prisonerIntroTick;
    private boolean prisonerIntroPlayedForTalk;
    private int lastHandledHologramCue;
    private final CommandRoomHologramState commandRoomHologram = new CommandRoomHologramState();
    private final SpaceCombatCinemaPlayer spaceCombatCinema = new SpaceCombatCinemaPlayer();
    private final GroundCombatPortraitPlayer groundCombatPortrait = new GroundCombatPortraitPlayer();
    private final GroundCombatPresentation groundCombatPresentation;
    private VictoryEndingPresentation victoryEndingPresentation = new ClassicVictoryEndingView();
    private GroundOrderMode groundOrderMode = GroundOrderMode.NONE;
    private int groundLossAnimFrame;
    private int groundLossAnimTick;
    private boolean groundResultDefeat;
    private int defeatEndingSlide;
    private int defeatEndingTick;
    private int defeatAnimFrame;
    private int defeatAnimTick;
    private boolean defeatCameFromGround;
    private VictoryStage victoryStage = VictoryStage.TX1;
    private int victoryStageTick;
    private boolean victoryExitDispatched;

    // Cargo transfer hold-repeat cadence (12 Hz = every 5 ticks at 60 Hz)
    private int cargoTransferHotspotId;
    private boolean cargoTransferHoldLeft = true;
    private int cargoTransferHoldTicks;

    // Disk Operations
    private int diskSelectedSlot = SaveSlot.ManualSlot.MIN_SLOT;
    private int diskMusicTrack;
    private int diskSoundFxState;
    private MusicFormat diskMusicFormat = MusicFormat.MOD;
    private boolean diskMusicDspEnabled = AudioPreferences.DEFAULT_MUSIC_DSP_ENABLED;
    private boolean diskAudioBackendEnabled;
    private DiskTrayPhase diskTrayPhase = DiskTrayPhase.IDLE_OPEN;
    private final AniTrackPlayer diskTrayAniPlayer =
            new AniTrackPlayer(23, DesktopSceneAnimations.DISK_TRAY_STEP_TICKS, 22);
    private int diskDiscStep;
    private int diskDiscHoldTick;
    private boolean diskTraySwapPending;
    private int diskPressedButton;
    private int diskPressedButtonFrames;

    // Extended Survey Operations UI State and satellite launch overlay
    private final SurveyUiState survey = new SurveyUiState();
    private final FleetUiState fleet = new FleetUiState();
    private boolean surveyResearchSpinning;
    private boolean surveyVecSpinning;
    private boolean surveyStarMapOrbiting;
    private List<MessageLogEntryView> observedMessages = List.of();
    private List<String> messagesReadTail = List.of();
    private List<String> messagesViewedWhileOnScreen = List.of();
    private int mainComputerTopIndex;
    private int lastHyperspaceSfxElapsedHours = -1;
    private final Set<String> hyperspaceSfxFleetIdsForHour = new HashSet<>();

    // Modal alert and inline text-entry state
    private BlockingModal localModal;
    private InlineEditorKind inlineEditorKind = InlineEditorKind.NONE;
    private int inlineEditSlot = SaveSlot.ManualSlot.MIN_SLOT;
    private final StringBuilder inlineBuffer = new StringBuilder();
    private int inlineBlinkFrame = 1;
    private String discoveryNoticeId = "";
    private DiscoveryModalStage discoveryModalStage = DiscoveryModalStage.NONE;
    private String lastPlayedNoticeSfxId = "";

    /**
     * Count fresh alerts even when a full log evicts older entries. Restoring a campaign establishes a new baseline.
     */
    int observeMessageAlerts(List<MessageLogEntryView> messages, boolean baseline) {
        var previous = observedMessages;
        observedMessages = messages;
        if (baseline || previous == messages || messages.isEmpty()) {
            return 0;
        }
        int start = retainedMessageCount(previous, messages);
        int alerts = 0;
        for (int i = start; i < messages.size(); i++) {
            switch (messages.get(i).kind()) {
                case "STORAGE_FULL", "FLEET_ARRIVED", "TRADE_ROUTE_ENDED", "TRADE_ROUTE_HUB_FULL" -> alerts++;
                default -> {}
            }
        }
        return alerts;
    }

    boolean syncScreenTransition(SessionId sessionId, NavigationScreen currentScreen) {
        boolean replaced = lastSession != null && !lastSession.equals(sessionId);
        if (!replaced && currentScreen == lastScreen) {
            return false;
        }
        NavigationScreen previousScreen = lastScreen;
        if (!replaced
                && previousScreen == NavigationScreen.MESSAGES_LOG
                && currentScreen != NavigationScreen.MESSAGES_LOG) {
            commitViewedMessages();
        }
        lastSession = sessionId;
        lastScreen = currentScreen;

        setActiveHold(ActiveHold.NONE);
        hoverCaption = "";
        cursorId = 0;
        keyboardFocusVisible = false;
        focusTargetIndex = 0;
        clearOrbitingFocusFollow();
        orbitingFollowSuppressedByHold = false;
        clockHoldKeyBlockedUntilRelease = true;
        clockHoldKeyArmed = false;
        backspaceHoldBlockedUntilRelease = true;
        backspaceHoldTicks = 0;
        cancelInlineEditor();
        localModal = null;
        commandRoomDoor = CommandRoomDoor.NONE;
        commandRoomCommandersDoorTrack.reset();
        commandRoomInfoBuyDoorTrack.reset();
        commandRoomShipInfoPhase1Track.reset();
        commandRoomShipInfoPhase2Track.reset();
        shipInfoDoorPhase2 = false;
        shipInfoDoorReverse = false;
        completedCommandRoomDoor = CommandRoomDoor.NONE;
        pendingHireCandidateId = "";
        completedHireCandidateId = "";
        hireAcceptanceHoldTicksRemaining = 0;
        resetTypewriter();

        boolean keepHeroSplash = !replaced
                && previousScreen == NavigationScreen.HERO_SELECTION
                && currentScreen == NavigationScreen.COMMAND_ROOM;
        if (!keepHeroSplash) {
            clearHeroConfirmationSplash();
        }

        if (currentScreen == NavigationScreen.COMMAND_ROOM) {
            commandRoomBuilderDoorTrack.reset();
            toolbarPage = savedCommandRoomToolbarPage;
        } else {
            toolbarPage = 0;
        }

        if (replaced) {
            animTick = 0;
            surfaceBlinkCounter = 0;
            modalBlinkCounter = 0;
            inlineBlinkFrame = 1;
            creditsFlashFrames = 0;
            statusFlashFrames = 0;
            statusFlashMessage = "";
            alertFlashStep = 0;
            alertFlashCyclesRemaining = 0;
            discoveryNoticeId = "";
            discoveryModalStage = DiscoveryModalStage.NONE;
            lastPlayedNoticeSfxId = "";
            inlineEditorKind = InlineEditorKind.NONE;
            inlineEditSlot = SaveSlot.ManualSlot.MIN_SLOT;
            inlineBuffer.setLength(0);
            resetAllAnimationTracks();
            toolbarTransition.reset();
            sceneFadeTransition.reset();
            savedCommandRoomToolbarPage = 0;
            toolbarPage = 0;
            enterCommandersFromRoom();
            surfaceShowingMine = false;
            surfaceMode = SurfaceMode.BROWSE;
            selectedFacilityKind = 1;
            lastSurfaceBodyId = "";
            inspectedFacilityId = "";
            surfaceScrollX = 0;
            surfaceScrollY = 0;
            colonyInfoMode = 0;
            planetInfoFromFleetControl = false;
            surfaceFromFleetControl = false;
            barHoverRow = 0;
            alienTalkHoverRow = 0;
            activeAlienSceneNumber = 1;
            alienSceneFrame = 0;
            alienSceneTick = 0;
            scene2HoldTicks = 0;
            scene9Phase = 0;
            scene9Tick = 0;
            prisonerIntroActive = false;
            prisonerIntroFrame = 0;
            prisonerIntroTick = 0;
            prisonerIntroPlayedForTalk = false;
            lastHandledHologramCue = 0;
            commandRoomHologram.reset();
            spaceCombatCinema.reset();
            groundCombatPresentation.reset();
            groundOrderMode = GroundOrderMode.NONE;
            groundLossAnimFrame = 0;
            groundLossAnimTick = 0;
            groundResultDefeat = false;
            defeatEndingSlide = 0;
            defeatEndingTick = 0;
            defeatAnimFrame = 0;
            defeatAnimTick = 0;
            defeatCameFromGround = false;
            resetVictoryEnding();
            cargoTransferHotspotId = 0;
            cargoTransferHoldLeft = true;
            cargoTransferHoldTicks = 0;
            diskSelectedSlot = SaveSlot.ManualSlot.MIN_SLOT;
            diskMusicTrack = 0;
            diskSoundFxState = 0;
            diskPressedButton = 0;
            diskPressedButtonFrames = 0;
            diskTrayPhase = DiskTrayPhase.IDLE_OPEN;
            diskTrayAniPlayer.jumpTo(22);
            diskDiscStep = 0;
            diskDiscHoldTick = 0;
            diskTraySwapPending = false;
            survey.resetAll();
            fleet.resetAll();
            surveyResearchSpinning = false;
            surveyVecSpinning = false;
            surveyStarMapOrbiting = false;
            messagesReadTail = List.of();
            messagesViewedWhileOnScreen = List.of();
            mainComputerTopIndex = 0;
            lastHyperspaceSfxElapsedHours = -1;
            hyperspaceSfxFleetIdsForHour.clear();
            return true;
        }

        if (currentScreen == NavigationScreen.PERSONNEL && previousScreen != NavigationScreen.CAMPAIGN_DISK) {
            selectedCandidateId = "";
            hireStatusReply = "";
            pendingHireCandidateId = "";
            completedHireCandidateId = "";
            hireAcceptanceHoldTicksRemaining = 0;
            advisorHoverRow = 0;
        }
        boolean prevSurfaceFromFleet = surfaceFromFleetControl;
        boolean prevPlanetInfoFromFleet = planetInfoFromFleetControl;
        if (currentScreen == NavigationScreen.COLONY_SURFACE) {
            if (previousScreen != NavigationScreen.COLONY_SURFACE && previousScreen != NavigationScreen.CAMPAIGN_DISK) {
                surfaceFromFleetControl = previousScreen == NavigationScreen.FLEET_CONTROL
                        || (previousScreen == NavigationScreen.COLONY_INFO && prevPlanetInfoFromFleet);
            }
        } else if (currentScreen != NavigationScreen.CAMPAIGN_DISK) {
            surfaceShowingMine = false;
            surfaceMode = SurfaceMode.BROWSE;
            inspectedFacilityId = "";
            surfaceFromFleetControl = false;
        }
        if (currentScreen == NavigationScreen.COLONY_INFO) {
            if (previousScreen != NavigationScreen.COLONY_INFO && previousScreen != NavigationScreen.CAMPAIGN_DISK) {
                planetInfoFromFleetControl = previousScreen == NavigationScreen.FLEET_CONTROL
                        || (previousScreen == NavigationScreen.COLONY_SURFACE && prevSurfaceFromFleet);
            }
        } else if (currentScreen != NavigationScreen.CAMPAIGN_DISK) {
            colonyInfoMode = 0;
            planetInfoFromFleetControl = false;
        } else {
            colonyInfoMode = 0;
        }
        if (currentScreen == NavigationScreen.MAIN_COMPUTER
                && previousScreen != NavigationScreen.MAIN_COMPUTER
                && previousScreen != NavigationScreen.CAMPAIGN_DISK) {
            mainComputerTopIndex = 0;
        }
        if (currentScreen == NavigationScreen.SPACE_COMBAT
                || previousScreen == NavigationScreen.SPACE_COMBAT
                || currentScreen == NavigationScreen.SPACE_COMBAT_RESULT
                || previousScreen == NavigationScreen.SPACE_COMBAT_RESULT) {}
        if (currentScreen != NavigationScreen.SPACE_COMBAT) {
            spaceCombatCinema.reset();
        }
        if (currentScreen != NavigationScreen.COMMAND_ROOM) {
            commandRoomHologram.reset();
        }
        if (currentScreen != NavigationScreen.ALIEN_TALK) {
            alienTalkHoverRow = 0;
            prisonerIntroActive = false;
            prisonerIntroFrame = 0;
            prisonerIntroTick = 0;
        }
        if (currentScreen != NavigationScreen.ALIEN_TALK && currentScreen != NavigationScreen.CAMPAIGN_DISK) {
            prisonerIntroPlayedForTalk = false;
        }
        if (currentScreen != NavigationScreen.ALIEN_SCENE) {
            alienSceneFrame = 0;
            alienSceneTick = 0;
            scene2HoldTicks = 0;
        }
        if (currentScreen != NavigationScreen.RESEARCH) {
            survey.clearDrawers();
        }
        if (currentScreen != NavigationScreen.INFO_BUY) {
            survey.clearInfoBuyOreShortFlash();
        } else if (previousScreen != NavigationScreen.INFO_BUY && previousScreen != NavigationScreen.CAMPAIGN_DISK) {
            survey.resetModel();
        }
        if (currentScreen != NavigationScreen.CARGO_MANIFEST) {
            cargoTransferHotspotId = 0;
            cargoTransferHoldLeft = true;
            cargoTransferHoldTicks = 0;
        }
        if (currentScreen != NavigationScreen.SPACE_LOCAL) {
            barHoverRow = 0;
        } else {
            for (AnimationTrack track : spaceLocalTracks) {
                track.reset();
            }
        }
        if (currentScreen == NavigationScreen.CAMPAIGN_DISK || currentScreen == NavigationScreen.ENTRY_DISK) {
            diskPressedButton = 0;
            diskPressedButtonFrames = 0;
            diskDiscStep = 0;
            diskDiscHoldTick = 0;
            diskTraySwapPending = false;
            if (diskMusicTrack == 0) {
                diskTrayPhase = DiskTrayPhase.IDLE_OPEN;
                diskTrayAniPlayer.jumpTo(22);
            } else {
                diskTrayPhase = DiskTrayPhase.IDLE_CLOSED;
                diskTrayAniPlayer.jumpTo(0);
            }
        } else {
            survey.setCreditsSubscreenActive(false);
        }
        groundOrderMode = GroundOrderMode.NONE;
        if (currentScreen != NavigationScreen.GROUND_COMBAT) {
            groundCombatPresentation.reset();
        }
        if (currentScreen == NavigationScreen.GROUND_COMBAT_RESULT) {
            groundLossAnimFrame = 0;
            groundLossAnimTick = 0;
        } else {
            groundResultDefeat = false;
        }
        if (currentScreen == NavigationScreen.ALIEN_SCENE) {
            alienSceneFrame = 0;
            alienSceneTick = 0;
            scene2HoldTicks = 0;
            scene9Phase = 0;
            scene9Tick = 0;
        }
        if (currentScreen == NavigationScreen.DEFEAT_ENDING) {
            defeatCameFromGround = !replaced
                    && (previousScreen == NavigationScreen.GROUND_COMBAT
                            || previousScreen == NavigationScreen.GROUND_COMBAT_RESULT);
            defeatEndingSlide = 0;
            defeatEndingTick = 0;
            defeatAnimFrame = 0;
            defeatAnimTick = 0;
        }
        if (currentScreen == NavigationScreen.VICTORY_ENDING || previousScreen == NavigationScreen.VICTORY_ENDING) {
            if (currentScreen == NavigationScreen.VICTORY_ENDING) {
                hoverCaption = "";
                cursorId = 0;
                keyboardFocusVisible = false;
                clearOrbitingFocusFollow();
                resetVictoryEnding();
            } else if (currentScreen == NavigationScreen.EXITED && victoryStage == VictoryStage.COMPLETED) {
                victoryEndingPresentation.reset();
            } else {
                resetVictoryEnding();
            }
        }
        return false;
    }

    static boolean isCombatOrAssignmentScreen(NavigationScreen screen) {
        return screen == NavigationScreen.SPACE_COMBAT
                || screen == NavigationScreen.SPACE_COMBAT_RESULT
                || screen == NavigationScreen.GROUND_ASSIGNMENT
                || screen == NavigationScreen.GROUND_COMBAT
                || screen == NavigationScreen.GROUND_COMBAT_RESULT;
    }

    void advanceFrameTimers() {
        animTick++;
        commandRoomRadarTrack.advanceOneTick();
        commandRoomMonitorTrack.advanceOneTick();
        commandRoomBuilderDoorTrack.advanceOneTick();
        commandRoomLeftLightsTrack.advanceOneTick();
        commandRoomToggleLightsTrack.advanceOneTick();
        surfaceTerrainTrack.advanceOneTick();
        for (AnimationTrack track : spaceLocalTracks) {
            track.advanceOneTick();
        }
        surfaceBlinkCounter = (surfaceBlinkCounter + 1) % 20;
        modalBlinkCounter = (modalBlinkCounter + 1) % 50;
        inlineBlinkFrame = (inlineBlinkFrame % 20) + 1;
        toolbarTransition.advanceOneTick();
        sceneFadeTransition.advanceOneTick();
        HeroConfirmationSequence.AudioCue cue = heroConfirmation.advanceOneTick();
        if (cue != HeroConfirmationSequence.AudioCue.NONE) {
            pendingHeroAudioCue = cue;
        }
        if (commandRoomDoor == CommandRoomDoor.SHIP_INFO) {
            if (!shipInfoDoorPhase2) {
                commandRoomShipInfoPhase1Track.advanceOneTick();
                if (commandRoomShipInfoPhase1Track.isCompleted()) {
                    shipInfoDoorPhase2 = true;
                    shipInfoDoorReverse = false;
                    commandRoomShipInfoPhase2Track.reset();
                }
            } else {
                commandRoomShipInfoPhase2Track.advanceOneTick();
                if (commandRoomShipInfoPhase2Track.isCompleted()) {
                    completedCommandRoomDoor = CommandRoomDoor.SHIP_INFO;
                    commandRoomDoor = CommandRoomDoor.NONE;
                    shipInfoDoorPhase2 = false;
                    shipInfoDoorReverse = false;
                    commandRoomShipInfoPhase1Track.reset();
                    commandRoomShipInfoPhase2Track.reset();
                }
            }
        } else if (commandRoomDoor != CommandRoomDoor.NONE) {
            AnimationTrack activeDoor = commandRoomDoor == CommandRoomDoor.INFO_BUY
                    ? commandRoomInfoBuyDoorTrack
                    : commandRoomCommandersDoorTrack;
            activeDoor.advanceOneTick();
            if (activeDoor.isCompleted()) {
                completedCommandRoomDoor = commandRoomDoor;
                commandRoomDoor = CommandRoomDoor.NONE;
                activeDoor.reset();
            }
        }
        if (typewriterRevealedChars < typewriterTotalChars) {
            typewriterTick++;
            if (typewriterTick >= TYPEWRITER_TICKS_PER_CHAR) {
                typewriterTick = 0;
                int revealedIdx = typewriterRevealedChars;
                typewriterRevealedChars++;
                if (revealedIdx < typewriterText.length()
                        && !Character.isWhitespace(typewriterText.charAt(revealedIdx))) {
                    typewriterChirpPending = true;
                }
            }
        } else if (!pendingHireCandidateId.isEmpty()) {
            if (hireAcceptanceHoldTicksRemaining > 1) {
                hireAcceptanceHoldTicksRemaining--;
            } else {
                hireAcceptanceHoldTicksRemaining = 0;
                completedHireCandidateId = pendingHireCandidateId;
                pendingHireCandidateId = "";
            }
        }
        if (creditsFlashFrames > 0) {
            creditsFlashFrames--;
        }
        if (statusFlashFrames > 0) {
            statusFlashFrames--;
            if (statusFlashFrames == 0) {
                statusFlashMessage = "";
            }
        }
        if (diskPressedButtonFrames > 0) {
            diskPressedButtonFrames--;
            if (diskPressedButtonFrames == 0) {
                diskPressedButton = 0;
            }
        }
        if (isDiskTrayAnimating()) {
            advanceDiskTrayStep();
        }
        if (alertFlashCyclesRemaining > 0) {
            if (alertFlashStep > 1) {
                alertFlashStep--;
            } else {
                alertFlashCyclesRemaining--;
                if (alertFlashCyclesRemaining > 0) {
                    alertFlashStep = 61;
                }
            }
        }
        if (lastScreen == NavigationScreen.RESEARCH) {
            survey.advanceResearchMarker();
        }
        survey.advanceOneTick(surveyResearchSpinning, surveyVecSpinning, surveyStarMapOrbiting);
        commandRoomHologram.tick60Hz();
        if (lastScreen == NavigationScreen.ALIEN_SCENE && activeAlienSceneNumber == 1) {
            alienSceneTick++;
            if (alienSceneTick >= 10) {
                alienSceneTick = 0;
                alienSceneFrame = (alienSceneFrame + 1) % 3;
            }
        }
        if (lastScreen == NavigationScreen.GROUND_COMBAT_RESULT && groundResultDefeat) {
            groundLossAnimTick = (groundLossAnimTick + 1) % 13;
            if (groundLossAnimTick == 0) {
                groundLossAnimFrame = (groundLossAnimFrame + 1) % 3;
            }
        }
        if (lastScreen == NavigationScreen.DEFEAT_ENDING) {
            advanceDefeatEndingOneTick();
        }
        if (lastScreen == NavigationScreen.VICTORY_ENDING) {
            advanceVictoryEndingOneTick();
        }
    }

    void updatePointerLocation(double rawX, double rawY, int sceneX, int sceneY, boolean inScene) {
        observePhysicalPointer(rawX, rawY, sceneX, sceneY, inScene, false);
    }

    /**
     * Updates pointer coordinates from a physical mouse sample unless keyboard focus is active and the physical pointer
     * remained stationary without a pressed mouse button. Returns {@code true} when keyboard focus wins.
     */
    boolean observePhysicalPointer(
            double rawX, double rawY, int sceneX, int sceneY, boolean inScene, boolean physicalButtonDown) {
        orbitingFollowSuppressedByHold = physicalButtonDown;
        boolean moved = Double.isNaN(lastMouseMoveCheckX)
                || Double.isNaN(lastMouseMoveCheckY)
                || Math.abs(rawX - lastMouseMoveCheckX) > 0.25
                || Math.abs(rawY - lastMouseMoveCheckY) > 0.25;
        if (moved || !keyboardFocusVisible) {
            lastMouseMoveCheckX = rawX;
            lastMouseMoveCheckY = rawY;
            if (moved) {
                keyboardFocusVisible = false;
                clearOrbitingFocusFollow();
            }
            this.pointerSceneX = sceneX;
            this.pointerSceneY = sceneY;
            this.pointerInScene = inScene;
            return false;
        }
        return true;
    }

    /** Moves the virtual scene pointer via keyboard navigation without resetting the physical mouse baseline. */
    void setKeyboardPointerLocation(int sceneX, int sceneY, boolean showFocus) {
        clearOrbitingFocusFollow();
        this.pointerSceneX = Math.clamp(sceneX, 0, 319);
        this.pointerSceneY = Math.clamp(sceneY, 0, 199);
        this.pointerInScene = true;
        this.keyboardFocusVisible = showFocus;
    }

    void trackOrbitingBody(OrbitFollowTarget target) {
        this.orbitFollowTarget = Objects.requireNonNull(target, "target");
    }

    void clearOrbitingFocusFollow() {
        this.orbitFollowTarget = null;
    }

    Optional<OrbitFollowTarget> orbitFollowTarget() {
        return Optional.ofNullable(orbitFollowTarget);
    }

    String trackedOrbitBodyId() {
        return orbitFollowTarget == null ? "" : orbitFollowTarget.bodyId();
    }

    boolean isOrbitFollowSuppressedByHold() {
        return orbitingFollowSuppressedByHold;
    }

    void updateFollowedPointerLocation(int sceneX, int sceneY) {
        this.pointerSceneX = Math.clamp(sceneX, 0, 319);
        this.pointerSceneY = Math.clamp(sceneY, 0, 199);
        this.pointerInScene = true;
    }

    /**
     * Clears physical pointer state when the OS pointer leaves the game window, preserving an active keyboard-focus
     * virtual pointer unless a physical button is held.
     */
    boolean clearPhysicalPointerOutsideWindow(boolean physicalButtonDown) {
        lastMouseMoveCheckX = Double.NaN;
        lastMouseMoveCheckY = Double.NaN;
        orbitingFollowSuppressedByHold = physicalButtonDown;
        if (keyboardFocusVisible && !physicalButtonDown) {
            return true;
        }
        if (physicalButtonDown) {
            keyboardFocusVisible = false;
            clearOrbitingFocusFollow();
        }
        pointerSceneX = -1;
        pointerSceneY = -1;
        pointerInScene = false;
        return false;
    }

    void triggerCreditsFlash() {
        creditsFlashFrames = 6;
    }

    void triggerStatusMessage(String message, int frames) {
        statusFlashMessage = message == null ? "" : message;
        statusFlashFrames = Math.max(0, frames);
    }

    void triggerAlertFlash() {
        alertFlashStep = 61;
        alertFlashCyclesRemaining = 4;
    }

    void toggleToolbarPage(NavigationScreen activeScreen, ToolbarSlots slots, boolean tradeRoutesEnabled) {
        int fromPage = toolbarPage;
        toolbarPage = fromPage == 0 ? 1 : 0;
        if (activeScreen == NavigationScreen.COMMAND_ROOM) {
            savedCommandRoomToolbarPage = toolbarPage;
        }
        toolbarTransition.startPageScroll(slots, fromPage, toolbarPage, tradeRoutesEnabled, toolbarPageScrollEnabled);
    }

    void resetToolbarPage() {
        toolbarPage = 0;
    }

    void enterCommandersFromRoom() {
        personnelSubscreen = PersonnelSubscreen.COMMANDERS_HIRING;
        selectedHireRole = StaffRole.PILOT;
        selectedCandidateId = "";
        hireStatusReply = "";
        pendingHireCandidateId = "";
        completedHireCandidateId = "";
        hireAcceptanceHoldTicksRemaining = 0;
        advisorStaffKind = 1;
        advisorMenuIndex = 1;
        advisorHoverRow = 0;
        clearAdvisorTranscript();
        resetTypewriter();
    }

    void enterAdvisorFromRoom(int staffKind) {
        personnelSubscreen = PersonnelSubscreen.ADVISOR_DIALOGUE;
        advisorStaffKind = Math.clamp(staffKind, 1, 4);
        advisorMenuIndex = 1;
        advisorHoverRow = 0;
        clearAdvisorTranscript();
        resetTypewriter();
    }

    void clearAdvisorTranscript() {
        advisorQuestionLine = "";
        advisorAnswerLine1 = "";
        advisorAnswerLine2 = "";
        advisorExchangeCp437 = false;
    }

    void showLocalModal(String key, List<String> lines) {
        localModal = new BlockingModal(key, lines, false, 0, 0);
        modalBlinkCounter = 0;
        hoverCaption = "";
    }

    void clearLocalModal() {
        localModal = null;
        hoverCaption = "";
    }

    void beginDiskSaveEditor(int slot1To12, String initialText) {
        inlineEditorKind = InlineEditorKind.DISK_SAVE_NAME;
        inlineEditSlot = Math.clamp(slot1To12, SaveSlot.ManualSlot.MIN_SLOT, SaveSlot.ManualSlot.MAX_SLOT);
        inlineBuffer.setLength(0);
        String sanitised = SaveSlotLabelStore.sanitiseLabel(initialText);
        inlineBuffer.append(sanitised);
        inlineBlinkFrame = 1;
        hoverCaption = "";
    }

    boolean syncDiscoveryPrompt(String noticeId) {
        if (noticeId == null || noticeId.isEmpty()) {
            discoveryNoticeId = "";
            discoveryModalStage = DiscoveryModalStage.NONE;
            if (inlineEditorKind == InlineEditorKind.DISCOVERY_PLANET_NAME) {
                inlineEditorKind = InlineEditorKind.NONE;
                inlineBuffer.setLength(0);
            }
            return false;
        }
        if (!noticeId.equals(discoveryNoticeId)) {
            discoveryNoticeId = noticeId;
            discoveryModalStage = DiscoveryModalStage.ANNOUNCEMENT;
            if (inlineEditorKind == InlineEditorKind.DISCOVERY_PLANET_NAME) {
                inlineEditorKind = InlineEditorKind.NONE;
                inlineBuffer.setLength(0);
            }
            modalBlinkCounter = 0;
            hoverCaption = "";
            return true;
        }
        return false;
    }

    boolean markBlockingNoticeSfxPlayed(String noticeId) {
        if (noticeId == null || noticeId.isEmpty()) {
            lastPlayedNoticeSfxId = "";
            return false;
        }
        if (noticeId.equals(lastPlayedNoticeSfxId)) {
            return false;
        }
        lastPlayedNoticeSfxId = noticeId;
        return true;
    }

    void advanceDiscoveryToNaming(String noticeId, String currentName) {
        if (noticeId == null || noticeId.isEmpty()) {
            return;
        }
        if (!noticeId.equals(discoveryNoticeId)) {
            discoveryNoticeId = noticeId;
        }
        discoveryModalStage = DiscoveryModalStage.NAMING;
        inlineEditorKind = InlineEditorKind.DISCOVERY_PLANET_NAME;
        inlineBuffer.setLength(0);
        String sanitised = SaveSlotLabelStore.sanitiseDiscoveryName(currentName);
        inlineBuffer.append(sanitised, 0, Math.min(sanitised.length(), inlineMaxLength()));
        inlineBlinkFrame = 1;
        hoverCaption = "";
    }

    DiscoveryModalStage discoveryModalStage() {
        return discoveryModalStage;
    }

    boolean isDiscoveryAnnouncementActive(String noticeId) {
        return discoveryModalStage == DiscoveryModalStage.ANNOUNCEMENT
                && noticeId != null
                && !noticeId.isEmpty()
                && noticeId.equals(discoveryNoticeId);
    }

    boolean isDiscoveryNamingActive(String noticeId) {
        return discoveryModalStage == DiscoveryModalStage.NAMING
                && noticeId != null
                && !noticeId.isEmpty()
                && noticeId.equals(discoveryNoticeId);
    }

    void appendInlineChar(char ch) {
        boolean allowed = switch (inlineEditorKind) {
            case NONE -> false;
            case DISK_SAVE_NAME -> SaveSlotLabelStore.isAllowedLabelChar(ch);
            case DISCOVERY_PLANET_NAME -> SaveSlotLabelStore.isAllowedInputChar(ch);
        };
        if (!allowed) {
            return;
        }
        int maxLen = inlineMaxLength();
        if (inlineBuffer.length() < maxLen) {
            inlineBuffer.append(ch);
        } else if (maxLen > 0) {
            inlineBuffer.setCharAt(maxLen - 1, ch);
        }
    }

    void backspaceInlineChar() {
        if (inlineEditorKind != InlineEditorKind.NONE && !inlineBuffer.isEmpty()) {
            inlineBuffer.setLength(inlineBuffer.length() - 1);
        }
    }

    void cancelInlineEditor() {
        backspaceHoldTicks = 0;
        if (inlineEditorKind == InlineEditorKind.DISK_SAVE_NAME) {
            inlineEditorKind = InlineEditorKind.NONE;
            inlineBuffer.setLength(0);
        }
    }

    void resetBackspaceHold() {
        backspaceHoldTicks = 0;
    }

    boolean isBackspaceHoldBlockedUntilRelease() {
        return backspaceHoldBlockedUntilRelease;
    }

    void blockBackspaceHoldUntilRelease() {
        this.backspaceHoldBlockedUntilRelease = true;
        this.backspaceHoldTicks = 0;
    }

    void clearBackspaceHoldBarrier() {
        this.backspaceHoldBlockedUntilRelease = false;
        this.backspaceHoldTicks = 0;
    }

    boolean stepBackspaceHoldTick() {
        backspaceHoldTicks++;
        return backspaceHoldTicks >= BACKSPACE_REPEAT_INITIAL_TICKS
                && (backspaceHoldTicks - BACKSPACE_REPEAT_INITIAL_TICKS) % BACKSPACE_REPEAT_INTERVAL_TICKS == 0;
    }

    int inlineMaxLength() {
        return switch (inlineEditorKind) {
            case DISK_SAVE_NAME -> SaveSlotLabelStore.MAX_LABEL_LENGTH;
            case DISCOVERY_PLANET_NAME -> 9;
            case NONE -> 0;
        };
    }

    ToolbarTransitionState toolbarTransition() {
        return toolbarTransition;
    }

    SceneFadeTransitionState sceneFadeTransition() {
        return sceneFadeTransition;
    }

    boolean isSceneFadeOutActive() {
        return sceneFadeTransition.isFadeOutActive();
    }

    boolean isToolbarInterlaceEnabled() {
        return toolbarInterlaceEnabled;
    }

    void setToolbarInterlaceEnabled(boolean enabled) {
        this.toolbarInterlaceEnabled = enabled;
        if (!enabled) {
            toolbarTransition.finishInterlace();
        }
    }

    boolean isToolbarPageScrollEnabled() {
        return toolbarPageScrollEnabled;
    }

    void setToolbarPageScrollEnabled(boolean enabled) {
        this.toolbarPageScrollEnabled = enabled;
        if (!enabled) {
            toolbarTransition.finishScroll();
        }
    }

    boolean isScreenFadesEnabled() {
        return screenFadesEnabled;
    }

    void setScreenFadesEnabled(boolean enabled) {
        this.screenFadesEnabled = enabled;
        if (!enabled) {
            sceneFadeTransition.finish();
        }
    }

    void finishScreenTransitions() {
        toolbarTransition.finish();
        sceneFadeTransition.finish();
    }

    int toolbarPage() {
        return toolbarPage;
    }

    String hoverCaption() {
        return hoverCaption;
    }

    void setHoverCaption(String caption) {
        hoverCaption = caption == null ? "" : caption;
    }

    String statusFlashMessage() {
        return statusFlashFrames > 0 ? statusFlashMessage : "";
    }

    boolean isCreditsFlashActive() {
        return creditsFlashFrames > 0;
    }

    private int visibleAlertFlashStep() {
        if (lastScreen == NavigationScreen.ALIEN_SCENE
                || lastScreen == NavigationScreen.DEFEAT_ENDING
                || lastScreen == NavigationScreen.VICTORY_ENDING
                || (lastScreen == NavigationScreen.ALIEN_TALK && isPrisonerIntroActive())
                || heroConfirmation.activeSplashHero() != null) {
            return -1;
        }
        return alertFlashStep();
    }

    int alertFlashStep() {
        return alertFlashCyclesRemaining > 0 ? alertFlashStep : -1;
    }

    boolean isModalBlinkPromptVisible() {
        return modalBlinkCounter < 25;
    }

    int animTick() {
        return animTick;
    }

    int pointerSceneX() {
        return pointerSceneX;
    }

    int pointerSceneY() {
        return pointerSceneY;
    }

    boolean isPointerInScene() {
        return pointerInScene;
    }

    int cursorId() {
        return cursorId;
    }

    void setCursorId(int cursorId) {
        this.cursorId = Math.clamp(cursorId, 0, 5);
    }

    boolean isKeyboardFocusVisible() {
        return keyboardFocusVisible;
    }

    int focusTargetIndex() {
        return focusTargetIndex;
    }

    void setFocusTargetIndex(int focusTargetIndex) {
        this.focusTargetIndex = Math.max(0, focusTargetIndex);
    }

    boolean isClockHoldKeyBlockedUntilRelease() {
        return clockHoldKeyBlockedUntilRelease;
    }

    void blockClockHoldKeyUntilRelease() {
        this.clockHoldKeyBlockedUntilRelease = true;
        this.clockHoldKeyArmed = false;
    }

    void clearClockHoldKeyBarrier() {
        this.clockHoldKeyBlockedUntilRelease = false;
        this.clockHoldKeyArmed = false;
    }

    boolean isClockHoldKeyArmed() {
        return clockHoldKeyArmed;
    }

    void armClockHoldKey() {
        this.clockHoldKeyArmed = true;
    }

    void disarmClockHoldKey() {
        this.clockHoldKeyArmed = false;
    }

    ActiveHold activeHold() {
        return activeHold;
    }

    void setActiveHold(ActiveHold activeHold) {
        this.activeHold = Objects.requireNonNull(activeHold, "activeHold");
        if (activeHold != ActiveHold.SHIP_COUNT) {
            heldShipChange = null;
        }
    }

    HeroId heroConfirmationSplash() {
        return heroConfirmation.activeSplashHero();
    }

    HeroConfirmationSequence heroConfirmation() {
        return heroConfirmation;
    }

    boolean isClassicHeroTransitionBlockingMusic() {
        return heroConfirmation.isBlockingCampaignMusic();
    }

    HeroConfirmationSequence.AudioCue consumePendingHeroAudioCue() {
        HeroConfirmationSequence.AudioCue cue = pendingHeroAudioCue;
        pendingHeroAudioCue = HeroConfirmationSequence.AudioCue.NONE;
        return cue;
    }

    int heroSplashFramesRemaining() {
        return heroConfirmation.staticFramesRemaining();
    }

    void showHeroConfirmationSplash(HeroId hero, int frames) {
        pendingHeroAudioCue = HeroConfirmationSequence.AudioCue.NONE;
        heroConfirmation.startStatic(hero, frames);
    }

    void showClassicHeroConfirmationSplash(HeroId hero, boolean fmAudioMode) {
        pendingHeroAudioCue = HeroConfirmationSequence.AudioCue.NONE;
        heroConfirmation.startClassic(hero, fmAudioMode);
    }

    void clearHeroConfirmationSplash() {
        pendingHeroAudioCue = HeroConfirmationSequence.AudioCue.NONE;
        heroConfirmation.clear();
    }

    boolean isCommandRoomAmbientActive() {
        return animTick > 0;
    }

    int commandRoomLeftLightStep() {
        return commandRoomLeftLightsTrack.frameIndex();
    }

    int commandRoomToggleLightPhase() {
        return commandRoomToggleLightsTrack.frameIndex();
    }

    int commandRoomRadarFrame() {
        return commandRoomRadarTrack.frameIndex();
    }

    int commandRoomMonitorFrame() {
        return commandRoomMonitorTrack.frameIndex();
    }

    int commandRoomBuilderDoorFrame() {
        return commandRoomBuilderDoorTrack.frameIndex();
    }

    int surfaceTerrainFrameIndex() {
        return surfaceTerrainTrack.frameIndex();
    }

    int spaceLocalFrameIndex(int trackIndex) {
        return spaceLocalTracks.get(trackIndex).frameIndex();
    }

    private void resetAllAnimationTracks() {
        commandRoomRadarTrack.reset();
        commandRoomMonitorTrack.reset();
        commandRoomBuilderDoorTrack.reset();
        commandRoomCommandersDoorTrack.reset();
        commandRoomInfoBuyDoorTrack.reset();
        commandRoomShipInfoPhase1Track.reset();
        commandRoomShipInfoPhase2Track.reset();
        shipInfoDoorPhase2 = false;
        shipInfoDoorReverse = false;
        commandRoomLeftLightsTrack.reset();
        commandRoomToggleLightsTrack.reset();
        surfaceTerrainTrack.reset();
        for (AnimationTrack track : spaceLocalTracks) {
            track.reset();
        }
    }

    void startCommandRoomDoor(CommandRoomDoor door) {
        Objects.requireNonNull(door, "door");
        boolean reverseShipInfo =
                door == CommandRoomDoor.SHIP_INFO && isCommandRoomAmbientActive() && commandRoomBuilderDoorFrame() > 0;
        commandRoomCommandersDoorTrack.reset();
        commandRoomInfoBuyDoorTrack.reset();
        commandRoomShipInfoPhase1Track.reset();
        commandRoomShipInfoPhase2Track.reset();
        shipInfoDoorPhase2 = false;
        shipInfoDoorReverse = reverseShipInfo;
        if (door == CommandRoomDoor.NONE) {
            commandRoomDoor = CommandRoomDoor.NONE;
            completedCommandRoomDoor = CommandRoomDoor.NONE;
            return;
        }
        commandRoomDoor = door;
        completedCommandRoomDoor = CommandRoomDoor.NONE;
    }

    boolean isCommandRoomDoorAnimating() {
        return commandRoomDoor != CommandRoomDoor.NONE;
    }

    CommandRoomDoor commandRoomDoor() {
        return commandRoomDoor;
    }

    boolean isShipInfoDoorPhase2() {
        return commandRoomDoor == CommandRoomDoor.SHIP_INFO && shipInfoDoorPhase2;
    }

    boolean isShipInfoDoorReverse() {
        return commandRoomDoor == CommandRoomDoor.SHIP_INFO && !shipInfoDoorPhase2 && shipInfoDoorReverse;
    }

    int commandRoomDoorFrame() {
        return switch (commandRoomDoor) {
            case NONE -> 0;
            case COMMANDERS -> commandRoomCommandersDoorTrack.frameIndex();
            case INFO_BUY -> commandRoomInfoBuyDoorTrack.frameIndex();
            case SHIP_INFO ->
                shipInfoDoorPhase2
                        ? commandRoomShipInfoPhase2Track.frameIndex()
                        : commandRoomShipInfoPhase1Track.frameIndex();
        };
    }

    CommandRoomDoor pollCompletedCommandRoomDoor() {
        CommandRoomDoor completed = completedCommandRoomDoor;
        completedCommandRoomDoor = CommandRoomDoor.NONE;
        return completed;
    }

    void syncTypewriter(String key, String fullText) {
        String normalisedKey = key == null ? "" : key;
        String safeText = fullText == null ? "" : fullText;
        if (!normalisedKey.equals(typewriterKey)) {
            typewriterKey = normalisedKey;
            typewriterText = safeText;
            typewriterTotalChars = safeText.length();
            typewriterRevealedChars = 0;
            typewriterTick = 0;
            typewriterChirpPending = false;
        }
    }

    boolean pollTypewriterChirpPending() {
        boolean pending = typewriterChirpPending;
        typewriterChirpPending = false;
        return pending;
    }

    boolean isTypewriterTyping() {
        return typewriterRevealedChars < typewriterTotalChars;
    }

    void completeTypewriter() {
        typewriterRevealedChars = typewriterTotalChars;
        typewriterTick = 0;
        typewriterChirpPending = false;
    }

    void resetTypewriter() {
        typewriterKey = "";
        typewriterText = "";
        typewriterTotalChars = 0;
        typewriterRevealedChars = 0;
        typewriterTick = 0;
        typewriterChirpPending = false;
    }

    List<String> sliceTypewriterLines(List<String> fullLines) {
        Objects.requireNonNull(fullLines, "fullLines");
        var result = new ArrayList<String>(fullLines.size());
        int remaining = typewriterRevealedChars;
        for (String line : fullLines) {
            String safe = line == null ? "" : line;
            if (remaining <= 0) {
                result.add("");
            } else if (remaining >= safe.length()) {
                result.add(safe);
                remaining -= safe.length();
            } else {
                result.add(safe.substring(0, remaining));
                remaining = 0;
            }
        }
        return List.copyOf(result);
    }

    PersonnelSubscreen personnelSubscreen() {
        return personnelSubscreen;
    }

    StaffRole selectedHireRole() {
        return selectedHireRole;
    }

    void setSelectedHireRole(StaffRole role) {
        this.selectedHireRole = Objects.requireNonNull(role, "role");
        this.selectedCandidateId = "";
        this.hireStatusReply = "";
        this.pendingHireCandidateId = "";
        this.completedHireCandidateId = "";
        this.hireAcceptanceHoldTicksRemaining = 0;
        resetTypewriter();
    }

    String selectedCandidateId() {
        return selectedCandidateId;
    }

    void setSelectedCandidateId(String selectedCandidateId) {
        this.selectedCandidateId = selectedCandidateId == null ? "" : selectedCandidateId;
        this.hireStatusReply = "";
        this.pendingHireCandidateId = "";
        this.completedHireCandidateId = "";
        this.hireAcceptanceHoldTicksRemaining = 0;
        resetTypewriter();
    }

    String hireStatusReply() {
        return hireStatusReply;
    }

    void setHireStatusReply(String hireStatusReply) {
        this.hireStatusReply = hireStatusReply == null ? "" : hireStatusReply;
        this.pendingHireCandidateId = "";
        this.completedHireCandidateId = "";
        this.hireAcceptanceHoldTicksRemaining = 0;
        resetTypewriter();
    }

    void startHireAcceptance(String candidateId) {
        Objects.requireNonNull(candidateId, "candidateId");
        String reply = hireAcceptanceReply();
        this.pendingHireCandidateId = candidateId;
        this.completedHireCandidateId = "";
        this.hireAcceptanceHoldTicksRemaining = TYPEWRITER_TICKS_PER_CHAR;
        this.hireStatusReply = reply;
        resetTypewriter();
        syncTypewriter("cmd-reply:" + reply, reply);
    }

    boolean isHireAcceptancePending() {
        return !pendingHireCandidateId.isEmpty();
    }

    String pollCompletedHireAcceptance() {
        String completed = completedHireCandidateId;
        completedHireCandidateId = "";
        return completed;
    }

    int advisorStaffKind() {
        return advisorStaffKind;
    }

    int advisorMenuIndex() {
        return advisorMenuIndex;
    }

    void setAdvisorMenuIndex(int advisorMenuIndex) {
        this.advisorMenuIndex = Math.clamp(advisorMenuIndex, 1, 3);
    }

    int advisorHoverRow() {
        return advisorHoverRow;
    }

    void setAdvisorHoverRow(int advisorHoverRow) {
        this.advisorHoverRow = Math.max(0, advisorHoverRow);
    }

    String advisorQuestionLine() {
        return advisorQuestionLine;
    }

    String advisorAnswerLine1() {
        return advisorAnswerLine1;
    }

    String advisorAnswerLine2() {
        return advisorAnswerLine2;
    }

    boolean isAdvisorExchangeCp437() {
        return advisorExchangeCp437;
    }

    void setAdvisorExchange(String question, String answer1, String answer2) {
        setAdvisorExchange(question, answer1, answer2, false);
    }

    void setAdvisorExchange(String question, String answer1, String answer2, boolean cp437) {
        advisorQuestionLine = question == null ? "" : question;
        advisorAnswerLine1 = answer1 == null ? "" : answer1;
        advisorAnswerLine2 = answer2 == null ? "" : answer2;
        advisorExchangeCp437 = cp437;
        resetTypewriter();
    }

    boolean isSurfaceShowingMine() {
        return surfaceShowingMine;
    }

    void setSurfaceShowingMine(boolean surfaceShowingMine) {
        this.surfaceShowingMine = surfaceShowingMine;
    }

    SurfaceMode surfaceMode() {
        return surfaceMode;
    }

    void setSurfaceMode(SurfaceMode surfaceMode) {
        this.surfaceMode = Objects.requireNonNull(surfaceMode, "surfaceMode");
    }

    int selectedFacilityKind() {
        return selectedFacilityKind;
    }

    void setSelectedFacilityKind(int selectedFacilityKind) {
        this.selectedFacilityKind = Math.clamp(selectedFacilityKind, SURFACE_KIND_MIN, SURFACE_KIND_MAX);
    }

    String lastSurfaceBodyId() {
        return lastSurfaceBodyId;
    }

    void setLastSurfaceBodyId(String bodyId) {
        this.lastSurfaceBodyId = bodyId == null ? "" : bodyId;
    }

    String inspectedFacilityId() {
        return inspectedFacilityId;
    }

    void setInspectedFacilityId(String inspectedFacilityId) {
        this.inspectedFacilityId = inspectedFacilityId == null ? "" : inspectedFacilityId;
    }

    int surfaceScrollX() {
        return surfaceScrollX;
    }

    int surfaceScrollY() {
        return surfaceScrollY;
    }

    void setSurfaceScroll(int scrollX, int scrollY, int mapW, int mapH) {
        this.surfaceScrollX = Math.clamp(scrollX, 0, Math.max(0, mapW - 14));
        this.surfaceScrollY = Math.clamp(scrollY, 0, Math.max(0, mapH - 9));
    }

    void centreSurfaceOnMap(int mapW, int mapH) {
        setSurfaceScroll((mapW / 2) - 7, (mapH / 2) - 4, mapW, mapH);
    }

    void centreSurfaceOnFootprint(
            int col1Based, int row1Based, int footprintCols, int footprintRows, int mapW, int mapH) {
        int scrollX = (col1Based - 1) - ((14 - footprintCols) / 2);
        int scrollY = (row1Based - 1) - ((9 - footprintRows) / 2);
        setSurfaceScroll(scrollX, scrollY, mapW, mapH);
    }

    void scrollSurfaceBy(int dx, int dy, int mapW, int mapH) {
        setSurfaceScroll(surfaceScrollX + dx, surfaceScrollY + dy, mapW, mapH);
    }

    boolean isSurfaceBlinkOn() {
        return surfaceBlinkCounter < 10;
    }

    int colonyInfoMode() {
        return colonyInfoMode;
    }

    void setColonyInfoMode(int colonyInfoMode) {
        this.colonyInfoMode = colonyInfoMode;
    }

    int barHoverRow() {
        return barHoverRow;
    }

    void setBarHoverRow(int barHoverRow) {
        this.barHoverRow = Math.max(0, barHoverRow);
    }

    boolean isPlanetInfoFromFleetControl() {
        return planetInfoFromFleetControl;
    }

    boolean isSurfaceFromFleetControl() {
        return surfaceFromFleetControl;
    }

    int alienTalkHoverRow() {
        return alienTalkHoverRow;
    }

    void setAlienTalkHoverRow(int alienTalkHoverRow) {
        this.alienTalkHoverRow = Math.max(0, alienTalkHoverRow);
    }

    int alienSceneFrame() {
        return alienSceneFrame;
    }

    CommandRoomHologramState commandRoomHologram() {
        return commandRoomHologram;
    }

    void syncActiveInteraction(NavigationScreen currentScreen, CampaignView.Active active) {
        groundResultDefeat = currentScreen == NavigationScreen.GROUND_COMBAT_RESULT
                && active.economy().groundCombat().result().active()
                && !active.economy().groundCombat().result().playerWon();
        if (currentScreen == NavigationScreen.PERSONNEL
                && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.Advisor adv) {
            personnelSubscreen = PersonnelSubscreen.ADVISOR_DIALOGUE;
            advisorStaffKind = DesktopDialogueTextCatalogue.staffKindForRole(adv.role());
            advisorMenuIndex = adv.menuNumber();
        }
    }

    boolean syncCommandRoomHologram(NavigationScreen activeScreen, int currentCue, int vecOrdinal) {
        if (!commandRoomHologram.isActive() && currentCue < lastHandledHologramCue) {
            lastHandledHologramCue = currentCue;
            return false;
        }
        if (activeScreen == NavigationScreen.COMMAND_ROOM && currentCue > lastHandledHologramCue) {
            lastHandledHologramCue = currentCue;
            commandRoomHologram.start(vecOrdinal);
            return true;
        }
        return false;
    }

    void startShipHold(GameCommand.AdjustGroupUnit change) {
        heldShipChange = change;
        shipHoldTicks = 0;
        activeHold = ActiveHold.SHIP_COUNT;
    }

    GameCommand.AdjustGroupUnit heldShipChange() {
        return Objects.requireNonNull(heldShipChange);
    }

    /** At 60 Hz, repeat at 6, 15 and 60 units per second after 0.4, 1.2 and 2.5 seconds. */
    boolean stepShipHoldTick() {
        shipHoldTicks++;
        if (shipHoldTicks >= 150) {
            return true;
        }
        if (shipHoldTicks >= 72) {
            return (shipHoldTicks - 72) % 4 == 0;
        }
        return shipHoldTicks >= 24 && (shipHoldTicks - 24) % 10 == 0;
    }

    void startCargoTransferHold(int hotspotId, boolean heldLeft) {
        this.cargoTransferHotspotId = hotspotId;
        this.cargoTransferHoldLeft = heldLeft;
        this.cargoTransferHoldTicks = 0;
        this.activeHold = ActiveHold.CARGO_TRANSFER;
    }

    int cargoTransferHotspotId() {
        return cargoTransferHotspotId;
    }

    boolean isCargoTransferHoldLeft() {
        return cargoTransferHoldLeft;
    }

    boolean stepCargoTransferHoldTick() {
        cargoTransferHoldTicks++;
        if (cargoTransferHoldTicks >= 5) {
            cargoTransferHoldTicks = 0;
            return true;
        }
        return false;
    }

    void clearCargoTransferHold() {
        this.cargoTransferHotspotId = 0;
        this.cargoTransferHoldLeft = true;
        this.cargoTransferHoldTicks = 0;
        if (this.activeHold == ActiveHold.CARGO_TRANSFER) {
            this.activeHold = ActiveHold.NONE;
        }
    }

    int mainComputerTopIndex() {
        return mainComputerTopIndex;
    }

    void setMainComputerTopIndex(int topIndex) {
        this.mainComputerTopIndex = Math.max(0, topIndex);
    }

    void scrollMainComputerToY(int sy, int rowCount) {
        int maxTop = Math.max(0, rowCount - 15);
        int rel = Math.clamp(sy - 56, 0, 138);
        this.mainComputerTopIndex = (rel * maxTop) / 138;
    }

    boolean markHyperspaceSfxPlayed(int elapsedHours, String fleetId) {
        Objects.requireNonNull(fleetId, "fleetId");
        if (this.lastHyperspaceSfxElapsedHours != elapsedHours) {
            this.lastHyperspaceSfxElapsedHours = elapsedHours;
            this.hyperspaceSfxFleetIdsForHour.clear();
        }
        return this.hyperspaceSfxFleetIdsForHour.add(fleetId);
    }

    void advanceScene2OneTick(int main14Frames) {
        if (activeAlienSceneNumber != 2 || main14Frames <= 1) {
            return;
        }
        if (alienSceneFrame >= main14Frames - 1) {
            return;
        }
        if (alienSceneFrame == 0 && scene2HoldTicks < 20) {
            scene2HoldTicks++;
            if (scene2HoldTicks < 20) {
                return;
            }
            alienSceneFrame = 1;
            alienSceneTick = 0;
            return;
        }
        alienSceneTick++;
        if (alienSceneTick >= 6) {
            alienSceneTick = 0;
            alienSceneFrame++;
        }
    }

    SpaceCombatCinemaPlayer spaceCombatCinema() {
        return spaceCombatCinema;
    }

    GroundCombatPortraitPlayer groundCombatPortrait() {
        return groundCombatPortrait;
    }

    GroundCombatPresentation groundCombatPresentation() {
        return groundCombatPresentation;
    }

    VictoryEndingPresentation victoryEndingPresentation() {
        return victoryEndingPresentation;
    }

    /**
     * Replaces the active {@code VICTORY_ENDING} view. Callers retain ownership of disposing any previously installed
     * custom view.
     */
    void setVictoryEndingPresentation(VictoryEndingPresentation victoryEndingPresentation) {
        this.victoryEndingPresentation = Objects.requireNonNull(victoryEndingPresentation, "victoryEndingPresentation");
    }

    @Override
    public GroundOrderMode groundOrderMode() {
        return groundOrderMode;
    }

    @Override
    public void setGroundOrderMode(GroundOrderMode groundOrderMode) {
        this.groundOrderMode = Objects.requireNonNull(groundOrderMode, "groundOrderMode");
    }

    int groundLossAnimFrame() {
        return groundLossAnimFrame;
    }

    boolean defeatCameFromGround() {
        return defeatCameFromGround;
    }

    int defeatEndingSlide() {
        return defeatEndingSlide;
    }

    int defeatAnimFrame() {
        return defeatAnimFrame;
    }

    void advanceDefeatEndingSlide() {
        if (defeatEndingSlide < 2) {
            defeatEndingSlide++;
            defeatEndingTick = 0;
            defeatAnimFrame = 0;
            defeatAnimTick = 0;
        }
    }

    private void advanceDefeatEndingOneTick() {
        defeatEndingTick++;
        if (defeatEndingSlide == 0) {
            if (defeatEndingTick >= 720) {
                advanceDefeatEndingSlide();
            }
        } else if (defeatEndingSlide == 1) {
            defeatAnimTick++;
            if (defeatAnimTick >= 7) {
                defeatAnimTick = 0;
                defeatAnimFrame++;
            }
            if (defeatEndingTick >= 1_660) {
                advanceDefeatEndingSlide();
            }
        } else {
            defeatAnimTick++;
            if (defeatAnimTick >= 12) {
                defeatAnimTick = 0;
                if (defeatAnimFrame < 58) {
                    defeatAnimFrame++;
                }
            }
        }
    }

    @Override
    public VictoryStage victoryStage() {
        return victoryStage;
    }

    @Override
    public int victoryStageTick() {
        return victoryStageTick;
    }

    @Override
    public int victoryAnimFrame() {
        return victoryStage == VictoryStage.ANIM1 ? Math.min(15, victoryStageTick / 5) : 0;
    }

    @Override
    public int victoryScrollLine() {
        return victoryStage == VictoryStage.CREDITS_SCROLL
                ? Math.clamp(victoryStageTick, 0, VictoryStage.CREDITS_SCROLL.lastTick())
                : 0;
    }

    boolean isVictoryEndingCompleted() {
        return victoryStage == VictoryStage.COMPLETED;
    }

    boolean isVictoryExitDispatched() {
        return victoryExitDispatched;
    }

    void markVictoryExitDispatched() {
        this.victoryExitDispatched = true;
    }

    private void resetVictoryEnding() {
        this.victoryStage = VictoryStage.TX1;
        this.victoryStageTick = 0;
        this.victoryExitDispatched = false;
        this.victoryEndingPresentation.reset();
    }

    private void advanceVictoryEndingOneTick() {
        if (victoryStage == VictoryStage.COMPLETED) {
            return;
        }
        if (victoryStageTick < victoryStage.lastTick()) {
            victoryStageTick++;
            return;
        }
        VictoryStage[] all = VictoryStage.values();
        int nextIdx = victoryStage.ordinal() + 1;
        if (nextIdx < all.length) {
            victoryStage = all[nextIdx];
            victoryStageTick = 0;
        }
    }

    void setActiveAlienSceneNumber(int sceneNumber) {
        this.activeAlienSceneNumber = sceneNumber;
    }

    int scene9Phase() {
        return scene9Phase;
    }

    Scene9Step advanceScene9OneTick(int main8Frames, int main9Frames) {
        if (activeAlienSceneNumber != 9) {
            return Scene9Step.NONE;
        }
        if (scene9Phase == 0) {
            if (scene9Tick == 0 && alienSceneFrame == 4) {
                scene9Tick++;
                return Scene9Step.PLAY_SATROBB1;
            }
            scene9Tick++;
            if (scene9Tick < 2) {
                return Scene9Step.NONE;
            }
            scene9Tick = 0;
            alienSceneFrame++;
            if (alienSceneFrame >= main8Frames) {
                scene9Phase = 1;
                alienSceneFrame = 0;
                scene9Tick = 0;
                return Scene9Step.PLAY_SATROBB2;
            }
            return Scene9Step.NONE;
        }
        if (scene9Phase == 1) {
            if (scene9Tick == 0 && alienSceneFrame == 17) {
                scene9Tick++;
                return Scene9Step.PLAY_SATROBB3;
            }
            int threshold = alienSceneFrame > 28 ? 5 : 1;
            scene9Tick++;
            if (scene9Tick < threshold) {
                return Scene9Step.NONE;
            }
            scene9Tick = 0;
            alienSceneFrame++;
            if (alienSceneFrame >= main9Frames) {
                return Scene9Step.FINISHED;
            }
        }
        return Scene9Step.NONE;
    }

    boolean isPrisonerIntroActive() {
        return prisonerIntroActive;
    }

    int prisonerIntroFrame() {
        return prisonerIntroFrame;
    }

    void startPrisonerIntroIfNeeded(boolean suppressIntro) {
        if (suppressIntro) {
            prisonerIntroPlayedForTalk = true;
            return;
        }
        if (!prisonerIntroPlayedForTalk) {
            prisonerIntroActive = true;
            prisonerIntroFrame = 0;
            prisonerIntroTick = 0;
            prisonerIntroPlayedForTalk = true;
        }
    }

    PrisonerIntroStep advancePrisonerIntroOneTick() {
        if (!prisonerIntroActive) {
            return PrisonerIntroStep.NONE;
        }
        prisonerIntroTick++;
        if (prisonerIntroTick < PRISONER_INTRO_TICKS_PER_FRAME) {
            return PrisonerIntroStep.NONE;
        }
        prisonerIntroTick = 0;
        prisonerIntroFrame++;
        if (prisonerIntroFrame >= PRISONER_INTRO_FRAMES) {
            prisonerIntroActive = false;
            return PrisonerIntroStep.FINISHED;
        }
        if (prisonerIntroFrame == 9) {
            return PrisonerIntroStep.PLAY_TRACTOR;
        }
        return PrisonerIntroStep.NONE;
    }

    void dismissPrisonerIntro() {
        prisonerIntroActive = false;
        prisonerIntroTick = 0;
    }

    int diskSelectedSlot() {
        return diskSelectedSlot;
    }

    void setDiskSelectedSlot(int diskSelectedSlot, boolean autosaveEnabled) {
        int maxSlot = autosaveEnabled ? 13 : SaveSlot.ManualSlot.MAX_SLOT;
        this.diskSelectedSlot = Math.clamp(diskSelectedSlot, 1, maxSlot);
    }

    int diskMusicTrack() {
        return diskMusicTrack;
    }

    int diskSoundFxState() {
        return diskSoundFxState;
    }

    MusicFormat diskMusicFormat() {
        return diskMusicFormat;
    }

    void setDiskMusicFormat(MusicFormat musicFormat) {
        this.diskMusicFormat = Objects.requireNonNull(musicFormat, "musicFormat");
    }

    boolean isDiskMusicDspEnabled() {
        return diskMusicDspEnabled;
    }

    void setDiskMusicDspEnabled(boolean enabled) {
        this.diskMusicDspEnabled = enabled;
    }

    boolean isDiskAudioBackendEnabled() {
        return diskAudioBackendEnabled;
    }

    void setDiskAudioBackendEnabled(boolean enabled) {
        this.diskAudioBackendEnabled = enabled;
        if (!enabled) {
            this.diskSoundFxState = 0;
        } else if (this.diskSoundFxState == 0) {
            this.diskSoundFxState = 2;
        }
    }

    void syncDiskAudioState(
            boolean backendEnabled,
            int activeTrack,
            boolean sfxEnabled,
            MusicFormat musicFormat,
            boolean musicDspEnabled) {
        this.diskAudioBackendEnabled = backendEnabled;
        if (!backendEnabled) {
            this.diskSoundFxState = 0;
        } else if (sfxEnabled) {
            this.diskSoundFxState = 2;
        } else {
            this.diskSoundFxState = 1;
        }
        this.diskMusicFormat = Objects.requireNonNull(musicFormat, "musicFormat");
        this.diskMusicDspEnabled = musicDspEnabled;
        if (!isDiskTrayAnimating()) {
            int clampedTrack = Math.clamp(activeTrack, 0, 3);
            this.diskMusicTrack = clampedTrack;
            if (clampedTrack == 0) {
                this.diskTrayPhase = DiskTrayPhase.IDLE_OPEN;
                this.diskTrayAniPlayer.jumpTo(22);
            } else {
                this.diskTrayPhase = DiskTrayPhase.IDLE_CLOSED;
                this.diskTrayAniPlayer.jumpTo(0);
            }
        }
    }

    NavigationScreen lastScreen() {
        return lastScreen;
    }

    SurveyUiState survey() {
        return survey;
    }

    FleetUiState fleet() {
        return fleet;
    }

    void updateSurveyAnimationFlags(boolean researchSpinning, boolean vecSpinning, boolean starMapOrbiting) {
        this.surveyResearchSpinning = researchSpinning;
        this.surveyVecSpinning = vecSpinning;
        this.surveyStarMapOrbiting = starMapOrbiting;
    }

    void resetMessagesReadHistory() {
        this.messagesReadTail = List.of();
        this.messagesViewedWhileOnScreen = List.of();
    }

    void recordMessagesViewed(List<MessageLogEntryView> current) {
        this.messagesViewedWhileOnScreen = messageKeys(current);
    }

    void commitViewedMessages() {
        if (!messagesViewedWhileOnScreen.isEmpty()) {
            this.messagesReadTail = messagesViewedWhileOnScreen;
            this.messagesViewedWhileOnScreen = List.of();
        }
    }

    int messagesReadCutoff(List<MessageLogEntryView> current) {
        if (messagesReadTail.isEmpty() || current.isEmpty()) {
            return 0;
        }
        return retainedMessageCount(messagesReadTail, messageKeys(current));
    }

    private static <T> int retainedMessageCount(List<T> previous, List<T> current) {
        int c = current.size();
        int r = previous.size();
        for (int shift = Math.max(0, r - c); shift < r; shift++) {
            int overlap = r - shift;
            if (previous.subList(shift, r).equals(current.subList(0, overlap))) {
                return overlap;
            }
        }
        return 0;
    }

    private static List<String> messageKeys(List<MessageLogEntryView> messages) {
        if (messages.isEmpty()) {
            return List.of();
        }
        var keys = new ArrayList<String>(messages.size());
        for (var m : messages) {
            keys.add(m.year() + ":" + m.month() + ":" + m.day() + ":" + m.hour() + ":" + m.kind() + ":" + m.bodyId()
                    + ":" + m.subjectId() + ":" + m.detail());
        }
        return List.copyOf(keys);
    }

    DiskTrayPhase diskTrayPhase() {
        return diskTrayPhase;
    }

    boolean isDiskTrayAnimating() {
        return diskTrayPhase != DiskTrayPhase.IDLE_OPEN && diskTrayPhase != DiskTrayPhase.IDLE_CLOSED;
    }

    boolean isDiskDiscSpriteVisible() {
        return diskTrayPhase == DiskTrayPhase.DISC_INSERTING || diskTrayPhase == DiskTrayPhase.DISC_EJECTING;
    }

    int diskDiscStep() {
        return Math.clamp(diskDiscStep, 0, 21);
    }

    AniTrackPlayer diskTrayAniPlayer() {
        return diskTrayAniPlayer;
    }

    void triggerDiskButtonPressOnly(int buttonId) {
        diskPressedButton = Math.clamp(buttonId, 1, 4);
        diskPressedButtonFrames = 20;
    }

    void triggerDiskButton(int buttonId) {
        triggerDiskButtonPressOnly(buttonId);
        switch (diskPressedButton) {
            case 1, 2 -> {
                if (isDiskTrayAnimating()) {
                    return;
                }
                if (diskMusicTrack == 0) {
                    diskMusicTrack = diskPressedButton;
                    diskTraySwapPending = false;
                    diskTrayPhase = DiskTrayPhase.DISC_INSERTING;
                    diskTrayAniPlayer.jumpTo(22);
                    diskDiscStep = 21;
                    diskDiscHoldTick = 0;
                } else if (diskMusicTrack != diskPressedButton) {
                    diskMusicTrack = diskPressedButton;
                    diskTraySwapPending = true;
                    diskTrayPhase = DiskTrayPhase.TRAY_OPENING;
                    diskTrayAniPlayer.jumpTo(0);
                    diskTrayAniPlayer.playTo(22);
                }
            }
            case 3 -> {
                if (isDiskTrayAnimating()) {
                    return;
                }
                if (diskMusicTrack != 0) {
                    diskMusicTrack = 0;
                    diskTraySwapPending = false;
                    diskTrayPhase = DiskTrayPhase.TRAY_OPENING;
                    diskTrayAniPlayer.jumpTo(0);
                    diskTrayAniPlayer.playTo(22);
                }
            }
            case 4 -> {
                if (diskAudioBackendEnabled) {
                    diskSoundFxState = diskSoundFxState == 2 ? 1 : 2;
                }
            }
            default -> {}
        }
    }

    int diskPressedButton() {
        return diskPressedButtonFrames > 0 ? diskPressedButton : 0;
    }

    int diskTrayFrameIndex() {
        return diskTrayAniPlayer.currentFrame();
    }

    int diskDiscFrameIndex() {
        return Math.clamp(
                diskDiscStep / 5,
                0,
                DesktopSceneAnimations.DISK_FLYING_DISC_DEF.grid().frames() - 1);
    }

    int diskDiscDstY() {
        return Math.max(49, 152 - (diskDiscStep * 5));
    }

    private void advanceDiskTrayStep() {
        switch (diskTrayPhase) {
            case DISC_INSERTING -> {
                diskDiscHoldTick++;
                if (diskDiscHoldTick < DesktopSceneAnimations.DISK_TRAY_STEP_TICKS) {
                    return;
                }
                diskDiscHoldTick = 0;
                if (diskDiscStep > 0) {
                    diskDiscStep--;
                } else {
                    diskTrayPhase = DiskTrayPhase.TRAY_CLOSING;
                    diskTrayAniPlayer.jumpTo(22);
                    diskTrayAniPlayer.playTo(0);
                }
            }
            case TRAY_CLOSING -> {
                diskTrayAniPlayer.advanceOneTick();
                if (diskTrayAniPlayer.isAtTarget()) {
                    diskTrayPhase = DiskTrayPhase.IDLE_CLOSED;
                }
            }
            case TRAY_OPENING -> {
                diskTrayAniPlayer.advanceOneTick();
                if (diskTrayAniPlayer.isAtTarget()) {
                    diskTrayPhase = DiskTrayPhase.DISC_EJECTING;
                    diskDiscStep = 0;
                    diskDiscHoldTick = 0;
                }
            }
            case DISC_EJECTING -> {
                diskDiscHoldTick++;
                if (diskDiscHoldTick < DesktopSceneAnimations.DISK_TRAY_STEP_TICKS) {
                    return;
                }
                diskDiscHoldTick = 0;
                if (diskDiscStep < 21) {
                    diskDiscStep++;
                } else if (diskTraySwapPending) {
                    diskTraySwapPending = false;
                    diskTrayPhase = DiskTrayPhase.DISC_INSERTING;
                    diskDiscStep = 21;
                } else {
                    diskTrayPhase = DiskTrayPhase.IDLE_OPEN;
                    diskTrayAniPlayer.jumpTo(22);
                }
            }
            case IDLE_OPEN, IDLE_CLOSED -> {}
        }
    }

    BlockingModal localModal() {
        return localModal;
    }

    InlineEditorKind inlineEditorKind() {
        return inlineEditorKind;
    }

    int inlineEditSlot() {
        return inlineEditSlot;
    }

    String inlineText() {
        return inlineBuffer.toString();
    }

    boolean isInlineUnderlineLit() {
        return inlineBlinkFrame < 10;
    }

    private sealed interface SceneFrames {}

    private enum StaticScene implements SceneFrames {
        STILL
    }

    private record CommandRoomFrames(int leftLights, int toggleLights, int radar, int monitor, int builderDoor)
            implements SceneFrames {}

    private record TerrainFrame(int index) implements SceneFrames {}

    private record BarFrames(List<Integer> indices) implements SceneFrames {}

    private record CinemaFrame(long revision) implements SceneFrames {}

    private SceneFrames sceneFrames() {
        if (lastScreen == NavigationScreen.COMMAND_ROOM
                && isCommandRoomAmbientActive()
                && heroConfirmation.activeSplashHero() == null) {
            return new CommandRoomFrames(
                    commandRoomLeftLightStep(),
                    commandRoomToggleLightPhase(),
                    commandRoomRadarFrame(),
                    commandRoomMonitorFrame(),
                    commandRoomDoor == CommandRoomDoor.SHIP_INFO ? 0 : commandRoomBuilderDoorFrame());
        }
        if (lastScreen == NavigationScreen.COLONY_SURFACE && !surfaceShowingMine) {
            return new TerrainFrame(surfaceTerrainFrameIndex());
        }
        if (lastScreen == NavigationScreen.SPACE_LOCAL) {
            return new BarFrames(
                    spaceLocalTracks.stream().map(AnimationTrack::frameIndex).toList());
        }
        if (lastScreen == NavigationScreen.SPACE_COMBAT) {
            return new CinemaFrame(spaceCombatCinema.imageRevision());
        }
        return StaticScene.STILL;
    }

    /** Returns an immutable snapshot of desktop state that can change rendered pixels. */
    VisualSnapshot visualSnapshot() {
        return visualSnapshot(localModal != null);
    }

    VisualSnapshot visualSnapshot(boolean blockingModal) {
        var chrome = new ChromeVisualSnapshot(
                lastScreen,
                toolbarPage,
                toolbarTransition.visualState(),
                hoverCaption,
                statusFlashMessage(),
                isCreditsFlashActive(),
                visibleAlertFlashStep(),
                sceneFrames(),
                pointerSceneX,
                pointerSceneY,
                pointerInScene,
                cursorId,
                keyboardFocusVisible,
                focusTargetIndex);
        var overlays = new OverlayVisualSnapshot(
                localModal,
                discoveryModalStage,
                blockingModal && isModalBlinkPromptVisible(),
                inlineEditorKind,
                inlineEditSlot,
                inlineText(),
                (inlineEditorKind != InlineEditorKind.NONE || fleet.isInlineTextActive(lastScreen))
                        && isInlineUnderlineLit(),
                heroConfirmation.visualState(),
                sceneFadeTransition.visualState(),
                commandRoomDoor,
                isShipInfoDoorPhase2(),
                isShipInfoDoorReverse(),
                commandRoomDoorFrame(),
                typewriterKey,
                typewriterRevealedChars);
        var screens = new ScreenVisualSnapshot(
                personnelSubscreen,
                selectedHireRole,
                selectedCandidateId,
                hireStatusReply,
                advisorStaffKind,
                advisorMenuIndex,
                advisorHoverRow,
                advisorQuestionLine,
                advisorAnswerLine1,
                advisorAnswerLine2,
                surfaceShowingMine,
                surfaceMode,
                selectedFacilityKind,
                inspectedFacilityId,
                surfaceScrollX,
                surfaceScrollY,
                lastScreen == NavigationScreen.COLONY_SURFACE && !surfaceShowingMine && isSurfaceBlinkOn(),
                colonyInfoMode,
                planetInfoFromFleetControl,
                surfaceFromFleetControl,
                barHoverRow,
                alienTalkHoverRow,
                alienSceneFrame,
                prisonerIntroActive,
                prisonerIntroFrame,
                commandRoomHologram.phase(),
                commandRoomHologram.beamHeight(),
                commandRoomHologram.irisStep(),
                commandRoomHologram.angleXThirdDeg(),
                messagesReadTail,
                mainComputerTopIndex,
                scene9Phase,
                groundOrderMode,
                groundCombatPresentation.getClass(),
                groundCombatPresentation.visualStateStamp(),
                groundLossAnimFrame,
                defeatEndingSlide,
                defeatAnimFrame,
                victoryStage,
                victoryStageTick,
                victoryEndingPresentation.getClass());
        var disk = new DiskVisualSnapshot(
                diskSelectedSlot,
                diskMusicTrack,
                diskSoundFxState,
                diskMusicFormat,
                diskMusicDspEnabled,
                diskAudioBackendEnabled,
                diskTrayPhase,
                diskTrayFrameIndex(),
                diskDiscStep(),
                diskPressedButton());
        return new VisualSnapshot(
                chrome,
                overlays,
                screens,
                disk,
                survey.snapshot(lastScreen == NavigationScreen.RESEARCH),
                fleet.snapshot());
    }

    private record ChromeVisualSnapshot(
            NavigationScreen screen,
            int toolbarPage,
            ToolbarTransitionState.VisualState toolbarTransition,
            String hoverCaption,
            String statusFlashMessage,
            boolean creditsFlashActive,
            int alertFlashStep,
            SceneFrames frames,
            int pointerSceneX,
            int pointerSceneY,
            boolean pointerInScene,
            int cursorId,
            boolean keyboardFocusVisible,
            int focusTargetIndex) {}

    private record OverlayVisualSnapshot(
            BlockingModal localModal,
            DiscoveryModalStage discoveryModalStage,
            boolean modalBlinkVisible,
            InlineEditorKind inlineEditorKind,
            int inlineEditSlot,
            String inlineText,
            boolean inlineUnderlineLit,
            HeroConfirmationSequence.VisualState heroSplash,
            SceneFadeTransitionState.VisualState sceneFade,
            CommandRoomDoor commandRoomDoor,
            boolean shipInfoDoorPhase2,
            boolean shipInfoDoorReverse,
            int commandRoomDoorFrame,
            String typewriterKey,
            int typewriterRevealedChars) {}

    private record ScreenVisualSnapshot(
            PersonnelSubscreen personnelSubscreen,
            StaffRole selectedHireRole,
            String selectedCandidateId,
            String hireStatusReply,
            int advisorStaffKind,
            int advisorMenuIndex,
            int advisorHoverRow,
            String advisorQuestionLine,
            String advisorAnswerLine1,
            String advisorAnswerLine2,
            boolean surfaceShowingMine,
            SurfaceMode surfaceMode,
            int selectedFacilityKind,
            String inspectedFacilityId,
            int surfaceScrollX,
            int surfaceScrollY,
            boolean surfaceBlinkOn,
            int colonyInfoMode,
            boolean planetInfoFromFleetControl,
            boolean surfaceFromFleetControl,
            int barHoverRow,
            int alienTalkHoverRow,
            int alienSceneFrame,
            boolean prisonerIntroActive,
            int prisonerIntroFrame,
            CommandRoomHologramState.Phase hologramPhase,
            int hologramBeamHeight,
            int hologramIrisStep,
            int hologramAngleXThirdDeg,
            List<String> messagesReadTail,
            int mainComputerTopIndex,
            int scene9Phase,
            GroundOrderMode groundOrderMode,
            Class<?> groundCombatViewClass,
            long groundCombatVisualStamp,
            int groundLossAnimFrame,
            int defeatEndingSlide,
            int defeatAnimFrame,
            VictoryStage victoryStage,
            int victoryStageTick,
            Class<?> victoryEndingViewClass) {}

    private record DiskVisualSnapshot(
            int diskSelectedSlot,
            int diskMusicTrack,
            int diskSoundFxState,
            MusicFormat diskMusicFormat,
            boolean diskMusicDspEnabled,
            boolean diskAudioBackendEnabled,
            DiskTrayPhase diskTrayPhase,
            int diskTrayFrame,
            int diskDiscStep,
            int diskPressedButton) {}

    record VisualSnapshot(
            ChromeVisualSnapshot chrome,
            OverlayVisualSnapshot overlays,
            ScreenVisualSnapshot screens,
            DiskVisualSnapshot disk,
            SurveyUiState.SurveyVisualSnapshot survey,
            FleetUiState.FleetVisualSnapshot fleet) {}
}
