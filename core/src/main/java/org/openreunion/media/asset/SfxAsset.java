package org.openreunion.media.asset;

/** Handle for a sampled {@code .SMP} sound effect asset. */
public sealed interface SfxAsset extends MediaAssetPath permits UiSfxAsset, SpaceWarSfxAsset, GroundWarSfxAsset {}
