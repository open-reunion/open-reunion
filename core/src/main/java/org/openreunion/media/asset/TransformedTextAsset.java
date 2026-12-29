package org.openreunion.media.asset;

/** Handle for an encoded text asset ({@code .TXT}, {@code .AT}, {@code .LOC}, or {@code .SP}). */
public sealed interface TransformedTextAsset extends MediaAssetPath permits TextTableAsset, DialogueTextAsset {}
