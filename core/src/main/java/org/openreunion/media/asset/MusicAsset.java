package org.openreunion.media.asset;

/** Handle for a music track asset (either a ProTracker module or an AdLib FM tune). */
public sealed interface MusicAsset extends MediaAssetPath permits ModuleMusicAsset, AdlibTrackAsset {}
