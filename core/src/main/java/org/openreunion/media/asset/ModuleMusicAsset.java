package org.openreunion.media.asset;

/** Handle for a ProTracker {@code .MOD} or {@code .SPD} music module asset. */
public sealed interface ModuleMusicAsset extends MusicAsset permits SoundtrackModuleAsset, CutsceneMusicAsset {}
