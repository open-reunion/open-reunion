package org.openreunion.media.asset;

/** Handle for a multi-frame {@code .ANI} animation stream. */
public sealed interface AnimAsset extends MediaAssetPath
        permits CommandRoomAnimAsset, CutsceneAnimAsset, CombatAnimAsset {}
