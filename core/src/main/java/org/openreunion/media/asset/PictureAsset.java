package org.openreunion.media.asset;

/**
 * Handle for a visual or palette {@code .PIC} asset.
 *
 * <p>Excludes {@code GRWAR/*.PIC} AdLib FM music files, which implement {@link AdlibTrackAsset} instead so they cannot
 * be passed to picture decoders.
 */
public sealed interface PictureAsset extends MediaAssetPath
        permits UiScreenPictureAsset,
                FacilityPictureAsset,
                InfoPictureAsset,
                AlienPictureAsset,
                DiplomacyScenePictureAsset,
                PlanetPictureAsset,
                CombatPictureAsset,
                CutsceneStillAsset,
                IntroMode12StripAsset {}
