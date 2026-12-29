package org.openreunion.diplomacy.syonian;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.OriginalMediaTestPaths;

class SyonianTalkTest {
    @Test
    @DisplayName(
            "SyonianTalk defines Menus 1 through 6, sequential replies 2 through 7, and REVEAL_SOL_AND_SHIELD only on q6")
    void definesSixSequentialMenusAndRevelationEffectOnQuestionSix() {
        assertThat(SyonianTalk.TABLE.talkId()).isEqualTo(10);
        assertThat(SyonianTalk.TABLE.openingMenuNumber()).isEqualTo(1);
        for (int menu = 1; menu <= 6; menu++) {
            assertThat(SyonianTalk.TABLE.hasMenu(menu)).isTrue();
            assertThat(SyonianTalk.TABLE.questionIds(menu)).containsExactly(menu);
        }
        assertThat(SyonianTalk.TABLE.hasMenu(0)).isFalse();
        assertThat(SyonianTalk.TABLE.hasMenu(7)).isFalse();

        for (int menu = 1; menu <= 5; menu++) {
            var transition = SyonianTalk.TABLE.transition(menu, menu).orElseThrow();
            assertThat(transition.reply().line()).isEqualTo(menu + 1);
            assertThat(transition.reply().continuation()).isEqualTo(new OpenMenu(menu + 1));
            assertThat(transition.effect()).isEqualTo(Effect.NONE);
        }

        var finalChoice = SyonianTalk.TABLE.transition(6, 6).orElseThrow();
        assertThat(finalChoice.reply().line()).isEqualTo(7);
        assertThat(finalChoice.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(finalChoice.effect()).isEqualTo(Effect.REVEAL_SOL_AND_SHIELD);
    }

    @ParameterizedTest(name = "{0} edition")
    @MethodSource("mediaEditions")
    @DisplayName("KERDES10.AT and VALASZ10.AT 2-digit prefix codes match SyonianTalk menus and continuations")
    void originalMediaPrefixCodesMatchSyonianTalkTable(String edition, Path configuredDir) throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeMediaDir(edition, configuredDir);
        List<String> questions = decodeModularTextLines(resolveCaseInsensitive(mediaDir, "TEXT/KERDES10.AT"));
        List<String> replies = decodeModularTextLines(resolveCaseInsensitive(mediaDir, "TEXT/VALASZ10.AT"));

        assertThat(questions).hasSizeGreaterThanOrEqualTo(6);
        assertThat(replies).hasSizeGreaterThanOrEqualTo(7);
        assertThat(parseTwoDigitPrefix(replies.getFirst())).isEqualTo(SyonianTalk.TABLE.openingMenuNumber());

        for (int menu = 1; menu <= 6; menu++) {
            int expectedReplyLine = parseTwoDigitPrefix(questions.get(menu - 1));
            int nextMenuCode = parseTwoDigitPrefix(replies.get(expectedReplyLine - 1));
            var transition = SyonianTalk.TABLE.transition(menu, menu).orElseThrow();
            assertThat(transition.reply().line())
                    .as("Reply line for menu %d question %d", menu, menu)
                    .isEqualTo(expectedReplyLine);
            if (nextMenuCode == 0) {
                assertThat(transition.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
            } else {
                assertThat(transition.reply().continuation()).isEqualTo(new OpenMenu(nextMenuCode));
            }
        }
    }

    private static Stream<Arguments> mediaEditions() {
        return Stream.of(
                Arguments.of(
                        "Floppy", OriginalMediaTestPaths.configuredFloppyDir().orElse(null)),
                Arguments.of(
                        "Official English CD",
                        OriginalMediaTestPaths.configuredEnglishCdDir().orElse(null)));
    }

    private static Path resolveCaseInsensitive(Path root, String relativePath) throws IOException {
        Path current = root;
        for (String segment : relativePath.split("/")) {
            Path resolved = null;
            try (var children = Files.list(current)) {
                for (Path candidate : children.toList()) {
                    if (candidate.getFileName().toString().equalsIgnoreCase(segment)) {
                        resolved = candidate;
                        break;
                    }
                }
            }
            if (resolved == null) {
                throw new IOException("Missing media member: " + relativePath + " under " + root);
            }
            current = resolved;
        }
        return current;
    }

    private static int parseTwoDigitPrefix(String line) {
        assertThat(line).hasSizeGreaterThanOrEqualTo(2);
        return Integer.parseInt(line.substring(0, 2));
    }

    private static List<String> decodeModularTextLines(Path file) throws IOException {
        byte[] input = Files.readAllBytes(file);
        byte[] decoded = new byte[input.length];
        int p = 0;
        for (int i = 0; i < input.length; i++) {
            int raw = input[i] & 0xFF;
            if (raw == '\r' || raw == '\n') {
                decoded[i] = (byte) raw;
                p = 0;
            } else {
                p++;
                int value = ((raw + 22_400 - (79 * p)) % 224) - 32;
                decoded[i] = (byte) (value & 0xFF);
            }
        }
        var lines = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i < decoded.length; i++) {
            byte b = decoded[i];
            if (b == '\r' || b == '\n') {
                lines.add(new String(decoded, start, i - start, StandardCharsets.ISO_8859_1));
                if (b == '\r' && i + 1 < decoded.length && decoded[i + 1] == '\n') {
                    i++;
                }
                start = i + 1;
            }
        }
        if (start < decoded.length) {
            lines.add(new String(decoded, start, decoded.length - start, StandardCharsets.ISO_8859_1));
        }
        return lines;
    }
}
