package org.openreunion.io.preferences;

import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.GameplayPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MediaDirectoryPreference;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.preferences.WindowPreferences;

/**
 * Pure closed-schema UTF-8 JSON codec and validator for {@link ApplicationPreferences}.
 *
 * <p>Performs zero filesystem I/O and delegates Jackson-specific error compaction to {@link StrictJsonException}.
 */
final class PreferencesJsonCodec {
    static final int SCHEMA_VERSION = 1;
    private static final int MAX_FAILURE_SUMMARY_CHARS = 200;
    private static final Set<String> SUPPORTED_LANGUAGES = Set.copyOf(TextCatalogueLoader.bundledLocales());

    PreferencesJsonCodec() {}

    ApplicationPreferences decode(byte[] rawBytes) {
        Objects.requireNonNull(rawBytes, "rawBytes");
        PreferencesDto dto;
        try {
            dto = StrictJson.readStrict(rawBytes, PreferencesDto.class, JsonBudget.PREFERENCES, NullPolicy.FORBID_ALL);
        } catch (StrictJsonException ex) {
            throw new PreferencesException(
                    "Malformed preferences JSON: " + ex.getMessage(),
                    ex,
                    PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
        }

        int schemaVersion = requireField(dto.schemaVersion(), "preferences.schemaVersion");
        if (schemaVersion != SCHEMA_VERSION) {
            throw new PreferencesException(
                    "Unsupported preferences schemaVersion: " + schemaVersion,
                    PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
        }

        MediaDirectoryPreference mediaDir = new MediaDirectoryPreference.Unset();
        if (dto.mediaDirectory() != null) {
            if (dto.mediaDirectory().isBlank()) {
                throw new PreferencesException(
                        "preferences.mediaDirectory must be a non-blank string",
                        PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
            }
            try {
                mediaDir = new MediaDirectoryPreference.Remembered(Path.of(dto.mediaDirectory()));
            } catch (InvalidPathException ex) {
                throw new PreferencesException(
                        "preferences.mediaDirectory is not a valid filesystem path",
                        ex,
                        PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
            }
        }

        WindowDto windowDto = requireField(dto.window(), "preferences.window");
        AudioDto audioDto = requireField(dto.audio(), "preferences.audio");
        String language = requireSupportedLanguage(requireField(dto.language(), "preferences.language"));
        List<String> enabledIds = requireField(dto.improvements(), "preferences.improvements");
        try {
            ScalingMode scalingMode =
                    ScalingMode.fromStableId(requireField(windowDto.scalingMode(), "preferences.window.scalingMode"));
            WindowPreferences window = new WindowPreferences(
                    requireField(windowDto.width(), "preferences.window.width"),
                    requireField(windowDto.height(), "preferences.window.height"),
                    requireField(windowDto.maximized(), "preferences.window.maximized"),
                    scalingMode);
            int musicTrack = requireField(audioDto.musicTrack(), "preferences.audio.musicTrack");
            MusicFormat musicFormat =
                    MusicFormat.fromStableId(requireField(audioDto.musicFormat(), "preferences.audio.musicFormat"));
            boolean musicDspEnabled = requireField(audioDto.musicDspEnabled(), "preferences.audio.musicDspEnabled");
            AudioPreferences audio = new AudioPreferences(
                    requireField(audioDto.musicVolume(), "preferences.audio.musicVolume"),
                    requireField(audioDto.effectsVolume(), "preferences.audio.effectsVolume"),
                    requireField(audioDto.muted(), "preferences.audio.muted"),
                    musicTrack,
                    musicFormat,
                    musicDspEnabled);
            ImprovementSelections improvements = ImprovementSelections.fromStableIds(enabledIds);
            boolean introSeen = requireField(dto.introSeen(), "preferences.introSeen");
            GameplayPreferences gameplay = decodeGameplay(dto.gameplay());
            return new ApplicationPreferences(mediaDir, window, audio, language, improvements, introSeen, gameplay);
        } catch (IllegalArgumentException ex) {
            throw new PreferencesException(
                    "Invalid preferences configuration: " + ex.getMessage(),
                    ex,
                    PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
        }
    }

    byte[] encode(ApplicationPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");
        requireSupportedLanguage(preferences.language());
        String mediaPath = null;
        if (preferences.mediaDirectory() instanceof MediaDirectoryPreference.Remembered(Path directory)) {
            mediaPath = directory.toString();
        }
        var dto = new PreferencesDto(
                SCHEMA_VERSION,
                mediaPath,
                new WindowDto(
                        preferences.window().width(),
                        preferences.window().height(),
                        preferences.window().maximised(),
                        preferences.window().scalingMode().stableId()),
                new AudioDto(
                        preferences.audio().musicVolume(),
                        preferences.audio().effectsVolume(),
                        preferences.audio().muted(),
                        preferences.audio().musicTrack(),
                        preferences.audio().musicFormat().stableId(),
                        preferences.audio().musicDspEnabled()),
                preferences.language(),
                preferences.defaultImprovements().enabledIds(),
                preferences.introSeen(),
                new GameplayDto(
                        preferences.gameplay().playIntroOnLaunch(),
                        preferences.gameplay().classicHeroTransition(),
                        preferences.gameplay().classicHeroTransitionSeen(),
                        preferences.gameplay().classicToolbarInterlace(),
                        preferences.gameplay().classicToolbarPageScroll(),
                        preferences.gameplay().classicScreenFades()));
        try {
            String json = StrictJson.writePrettyJson(dto) + "\n";
            return json.getBytes(StandardCharsets.UTF_8);
        } catch (StrictJsonException ex) {
            throw new PreferencesException(
                    "Failed to serialise preferences", ex, PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
        }
    }

    static String summariseFailure(PreferencesException cause) {
        Objects.requireNonNull(cause, "cause");
        String raw;
        if (cause.getCause() instanceof StrictJsonException jsonEx) {
            raw = "Malformed preferences JSON: " + jsonEx.conciseMessage();
        } else {
            raw = cause.getMessage();
        }
        String singleLine = firstNonBlankLine(raw, cause.getClass().getSimpleName());
        String sanitised = sanitiseControlCharacters(singleLine);
        if (sanitised.length() > MAX_FAILURE_SUMMARY_CHARS) {
            return sanitised.substring(0, MAX_FAILURE_SUMMARY_CHARS - 3) + "...";
        }
        return sanitised;
    }

    private static String firstNonBlankLine(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        int start = 0;
        int len = raw.length();
        while (start < len) {
            int end = start;
            while (end < len && raw.charAt(end) != '\n' && raw.charAt(end) != '\r') {
                end++;
            }
            String candidate = raw.substring(start, end).trim();
            if (!candidate.isEmpty()) {
                return candidate;
            }
            start = end + 1;
        }
        return fallback;
    }

    private static String sanitiseControlCharacters(String text) {
        StringBuilder out = null;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isISOControl(ch)) {
                if (out == null) {
                    out = new StringBuilder(text.length()).append(text, 0, i);
                }
                out.append(' ');
            } else if (out != null) {
                out.append(ch);
            }
        }
        return out != null ? out.toString() : text;
    }

    private static String requireSupportedLanguage(String language) {
        if (!SUPPORTED_LANGUAGES.contains(language)) {
            throw new PreferencesException(
                    "Unsupported preferences language: '" + language + "'",
                    PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
        }
        return language;
    }

    private static <T> T requireField(T value, String fieldName) {
        if (value == null) {
            throw new PreferencesException(
                    fieldName + " is required", PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
        }
        return value;
    }

    private static GameplayPreferences decodeGameplay(GameplayDto dto) {
        if (dto == null) {
            // Optional-on-read in schemaVersion 1 so older schemaVersion 1 files omitting the gameplay block load
            // cleanly.
            return GameplayPreferences.DEFAULTS;
        }
        return new GameplayPreferences(
                requireField(dto.playIntroOnLaunch(), "preferences.gameplay.playIntroOnLaunch"),
                requireField(dto.classicHeroTransition(), "preferences.gameplay.classicHeroTransition"),
                requireField(dto.classicHeroTransitionSeen(), "preferences.gameplay.classicHeroTransitionSeen"),
                requireField(dto.classicToolbarInterlace(), "preferences.gameplay.classicToolbarInterlace"),
                requireField(dto.classicToolbarPageScroll(), "preferences.gameplay.classicToolbarPageScroll"),
                requireField(dto.classicScreenFades(), "preferences.gameplay.classicScreenFades"));
    }

    record PreferencesDto(
            Integer schemaVersion,
            String mediaDirectory,
            WindowDto window,
            AudioDto audio,
            String language,
            List<String> improvements,
            Boolean introSeen,
            GameplayDto gameplay) {}

    record GameplayDto(
            Boolean playIntroOnLaunch,
            Boolean classicHeroTransition,
            Boolean classicHeroTransitionSeen,
            Boolean classicToolbarInterlace,
            Boolean classicToolbarPageScroll,
            Boolean classicScreenFades) {}

    record WindowDto(Integer width, Integer height, Boolean maximized, String scalingMode) {}

    record AudioDto(
            Integer musicVolume,
            Integer effectsVolume,
            Boolean muted,
            Integer musicTrack,
            String musicFormat,
            Boolean musicDspEnabled) {}
}
