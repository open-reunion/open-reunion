package org.openreunion.media.asset;

/**
 * Format-typed canonical handle for an admitted original-game media asset.
 *
 * <p>Permitted subtypes separate visual pictures, animations, music modules, AdLib FM tunes, sound effects, vector
 * models, surface maps, text resources, and binary data tables at compile time so callers cannot pass an asset to an
 * incompatible decoder.
 */
public sealed interface MediaAssetPath
        permits PictureAsset,
                AnimAsset,
                MusicAsset,
                SfxAsset,
                VectorAsset,
                SurfaceMapAsset,
                TransformedTextAsset,
                RawTextTableAsset,
                BinaryDataAsset {
    /** Returns the uppercase forward-slash canonical path relative to the admitted media root. */
    String canonicalRelativePath();
}
