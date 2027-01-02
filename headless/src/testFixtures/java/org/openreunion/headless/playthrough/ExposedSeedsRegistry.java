package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;

/**
 * Authoritative registry of every exposed campaign seed excluded from fresh held-out qualification cohorts.
 *
 * <p>Programmatically combines all hardcoded unit/playthrough regression seeds,
 * {@code LiberationCohortPlaythroughTest}'s sampled seeds, the archived historical {@code ce8127f} 500-seed manifest,
 * and the retired {@code HELDOUT-v2} 500-seed manifest on the test-fixtures classpath.
 */
public final class ExposedSeedsRegistry {
    public static final String HISTORICAL_CE8127F_RESOURCE =
            "/org/openreunion/headless/playthrough/exposed-cohort-ce8127f.json";
    public static final String HISTORICAL_HELDOUT_V2_RESOURCE =
            "/org/openreunion/headless/playthrough/exposed-cohort-heldout-v2.json";

    private static final long LIBERATION_COHORT_SAMPLER_SEED = 0x5245_554E_494F_4E0FL;
    private static final int LIBERATION_COHORT_SIZE = 5;
    private static final HexFormat HEX = HexFormat.of();

    private static final Set<Long> HARDCODED_TEST_SEEDS = buildHardcodedTestSeeds();
    private static final Set<Long> HISTORICAL_COHORT_SEEDS = loadManifestSeeds(HISTORICAL_CE8127F_RESOURCE);
    private static final Set<Long> HELDOUT_V2_COHORT_SEEDS = loadManifestSeeds(HISTORICAL_HELDOUT_V2_RESOURCE);
    private static final Set<Long> ALL_EXPOSED_SEEDS = buildAllExposedSeeds();
    private static final String REGISTRY_SHA256 = computeSha256(ALL_EXPOSED_SEEDS);

    private ExposedSeedsRegistry() {}

    /** Returns the immutable sorted set of all exposed unsigned 32-bit seeds. */
    public static Set<Long> allExposedSeeds() {
        return ALL_EXPOSED_SEEDS;
    }

    /** Returns the immutable sorted set of hardcoded test and sampled cohort regression seeds. */
    public static Set<Long> hardcodedTestSeeds() {
        return HARDCODED_TEST_SEEDS;
    }

    /** Returns the immutable sorted set of historical {@code ce8127f} cohort seeds. */
    public static Set<Long> historicalCohortSeeds() {
        return HISTORICAL_COHORT_SEEDS;
    }

    /** Returns the immutable sorted set of retired {@code HELDOUT-v2} Official English CD cohort seeds. */
    public static Set<Long> heldOutV2CohortSeeds() {
        return HELDOUT_V2_COHORT_SEEDS;
    }

    /** Returns {@code true} if {@code seed} appears in the exposed registry. */
    public static boolean isExposed(long seed) {
        return ALL_EXPOSED_SEEDS.contains(seed);
    }

    /** Returns the lowercase SHA-256 digest over the sorted canonical decimal seed list. */
    public static String sha256() {
        return REGISTRY_SHA256;
    }

    private static Set<Long> buildHardcodedTestSeeds() {
        var seeds = new TreeSet<Long>();
        // Canonical Gate A/B, playthrough controls, and regression seeds
        seeds.addAll(List.of(
                1L, 211L, 501L, 502L, 503L, 504L, 505L, 506L, 733L, 777L, 808L, 824L, 909L, 919L, 941L, 942L, 961L,
                962L, 963L, 971L, 3013L, 3014L, 12_345L, 53_109L, 61_409L));
        // Additional headless integration/subprocess seeds
        seeds.addAll(List.of(
                5L, 29L, 31L, 55L, 77L, 111L, 123L, 222L, 333L, 555L, 606L, 707L, 888L, 999L, 1_111L, 1_234L, 2_025L,
                2_468L, 3_333L, 5_555L, 6_543L, 6_666L, 8_080L, 8_081L, 9_001L, 77_777L));
        // Retired WP-2.7 10-seed procedural smoke cohort seeds (drawn from DEFAULT_GENERATOR_SEED)
        seeds.addAll(List.of(
                0x246BA5C5L,
                0x5E1F393AL,
                0x7620FCDCL,
                0xBAABEF70L,
                0xF0CB4FD2L,
                0x858C183AL,
                0xAA1CE567L,
                0x3DF91554L,
                0xAF60CD40L,
                0x0B595129L));
        // Retired WP-3a inner-loop Slice 1 cohort seeds (generatorSeed 0x5750_3341_534C_0001L)
        seeds.addAll(List.of(
                0xD7CCB9ECL,
                0xF2D637C8L,
                0xA171977FL,
                0xC0AF26BBL,
                0xA675A88FL,
                0xCD6ADA21L,
                0xEB65BF45L,
                0x5E974D25L,
                0x0D3F6CA0L,
                0x7CD25FAAL,
                0x3664DC88L,
                0xF1058141L,
                0x42270B65L,
                0x33D0715FL,
                0x65D47DDEL));
        // Retired WP-3a inner-loop Slice 2 cohort seeds (generatorSeed 0x5750_3341_534C_0002L)
        seeds.addAll(List.of(
                0x6E9148EDL,
                0xC88E4F10L,
                0x877DE454L,
                0xA0E3BC1DL,
                0x2546B5E1L,
                0x1A6E7E54L,
                0xF6549D68L,
                0x0038D2EBL,
                0x209A6948L,
                0x08017569L,
                0xEADAB75CL,
                0x10A67F5EL,
                0x2411AB13L,
                0xEAA09F0FL,
                0xCF8E79F7L));
        // Retired WP-3a DEV-v2 cohort seeds (generatorSeed 0x5750_3341_4445_5602L)
        seeds.addAll(List.of(
                0xAF6ABD94L,
                0x858460F5L,
                0x79896967L,
                0xCCE2EA00L,
                0x04061CD6L,
                0xF29E76BFL,
                0x96A36A2DL,
                0x4AAE0FE0L,
                0x043D289FL,
                0xEF490AFDL,
                0xBEA892A5L,
                0x9BE8518AL,
                0x6445C4FCL,
                0x024F5A94L,
                0x6BE539D2L,
                0xBCDD3AC5L,
                0x79FF69B5L,
                0x72D1CE90L,
                0xAB906DF6L,
                0x1B495815L,
                0x74D72653L,
                0x88C3E6C5L,
                0x08FE151DL,
                0x32BA0E11L,
                0x7DED2BDFL,
                0x67EB44C1L,
                0xA8DA7D7AL,
                0x507D3CCCL,
                0x95D46D54L,
                0xEF67C772L,
                0x4EBC2995L,
                0xAC8718D6L,
                0xD9DD6EC4L,
                0x0A080803L,
                0xBAC5DD70L,
                0xDAEC4DC6L,
                0x00F0EB3BL,
                0x41EF92BFL,
                0x59FCD820L,
                0xA9FFD90CL,
                0xD624D6B5L,
                0x97DF2D85L,
                0xE21DD1B8L,
                0x316095E2L,
                0x20476444L,
                0xAB053961L,
                0x8CC643E9L,
                0x581E93EAL,
                0x06DD0130L,
                0x2FB6BE82L));
        // Retired WP-3a DEV-v2b cohort seeds (generatorSeed 0x5750_3341_4445_5603L)
        seeds.addAll(List.of(
                0x87D2D4FEL,
                0x77E17CA6L,
                0x1B25E6ECL,
                0xDB23DE44L,
                0x98189F56L,
                0xFDF0245DL,
                0xFD4FCCA4L,
                0xD63AC1ABL,
                0xE09F4AC2L,
                0xF85168C2L,
                0xB038D06AL,
                0x4711DDA3L,
                0x8349EB63L,
                0x5C7C9E5AL,
                0x8E5DB531L,
                0x0D568F86L,
                0x2DC16F11L,
                0xC522CAEDL,
                0x6451B1DEL,
                0x2AAEF181L,
                0x37ED8926L,
                0x4FBF0EDCL,
                0x5F6F20FCL,
                0x7474E67AL,
                0xCF6EFBAAL,
                0x4C862365L,
                0xF46D247BL,
                0x942DF754L,
                0xE73A971FL,
                0x507F6756L,
                0x4FB70882L,
                0xF4408FA2L,
                0xDCB07783L,
                0x56B48C40L,
                0x8533361FL,
                0x49E542B7L,
                0x8CCC72C7L,
                0xCF746630L,
                0xA23EA233L,
                0xA4A82DE5L,
                0x70505094L,
                0xB9F22516L,
                0x6D39DA6DL,
                0xD8807C6BL,
                0x372CD39CL,
                0xAFA33868L,
                0xEA8AEC33L,
                0x979F437DL,
                0x2FEAA53EL,
                0x811C0143L));
        // Retired WP-3a VAL-v2 one-shot frozen cohort seeds (generatorSeed 0x5750_3341_5641_4C02L)
        seeds.addAll(List.of(
                0x67285159L,
                0xDFF48003L,
                0x9D4B6F75L,
                0x3A6F695DL,
                0xBD91B632L,
                0xE447A4C8L,
                0x713E858BL,
                0x90271F2FL,
                0xBD906F9AL,
                0x44470472L,
                0xEA130C2CL,
                0x53889EBBL,
                0xF99FEC12L,
                0xB816AB50L,
                0x9ADAB1FFL,
                0x3789ED15L,
                0x7ADF185CL,
                0x3F8F281CL,
                0x551A80A9L,
                0xD6E6870FL,
                0xB2F6A96FL,
                0x464013D8L,
                0x12888DC1L,
                0x7F6B3E39L,
                0x74AE6E2AL,
                0x3869EF89L,
                0x317CEB13L,
                0x29396190L,
                0x93E004ECL,
                0xE2251849L,
                0xB5DB94DEL,
                0x9CED9DC4L,
                0xA122E2DFL,
                0x3F7A6DE9L,
                0x9941F6C2L,
                0x4E5B41B7L,
                0xD64428B3L,
                0xED0A0E0AL,
                0x6372A05CL,
                0xF414161DL,
                0xA84A9F11L,
                0xE4589D30L,
                0x443C3F34L,
                0xCE70FD77L,
                0x7AB0A00FL,
                0xEE15A6F1L,
                0x49807C7CL,
                0xCEB4E017L,
                0xC8CE5B60L,
                0x62E10079L,
                0xFEB578D0L,
                0xDA17D25BL,
                0xC5910566L,
                0xD104512CL,
                0xE2C41819L,
                0xADBE41DEL,
                0xB33EE68AL,
                0x87681A3BL,
                0x597455B1L,
                0x73FFA3B9L,
                0x9FAF8E2FL,
                0xFBD0F585L,
                0xF39116ECL,
                0x7DF98B1AL,
                0x76310842L,
                0xB4F2A17DL,
                0x78164559L,
                0x12F43590L,
                0x11340003L,
                0xC3EA08A2L,
                0x22A86C81L,
                0xD74C5E5AL,
                0xC5C589AEL,
                0x20318225L,
                0xC3711A25L,
                0x5E43F0B0L,
                0x5072C41BL,
                0x252B6348L,
                0x5B1CB1B4L,
                0x2BFDBF31L,
                0xA492D6C8L,
                0x7D865D03L,
                0x020A74B2L,
                0xC3AC6F34L,
                0xF4233E2CL,
                0x1D63A514L,
                0xCCFDC48FL,
                0x487EF984L,
                0x5FE4D59AL,
                0x644D9AFAL,
                0x25218AC6L,
                0x36F68819L,
                0x5342BE4EL,
                0xC3887B30L,
                0x12EEB6FDL,
                0x60F838AEL,
                0x0290EB49L,
                0xCA60B12FL,
                0x37A36094L,
                0xAB74E8FCL));
        // Retired WP-4 3-profile Improvement matrix cohort seeds (generatorSeed 0x5750_344D_4154_5801L)
        seeds.addAll(List.of(
                0x95D9E9A8L,
                0x17E30234L,
                0x43EDE2FDL,
                0x061AA268L,
                0x80668275L,
                0xFE2CD743L,
                0x78E6A94AL,
                0xAB42AAE5L,
                0xFC2D2BABL,
                0x118527D9L,
                0x0E9D76A9L,
                0x41A7D445L,
                0xFAEC3416L,
                0x38043C88L,
                0x5808580EL,
                0x8151FB4AL));
        // Retired WP-4 Procedural-Synthetic CI proxy cohort seeds (generatorSeed 0x5750_3443_4950_5801L)
        seeds.addAll(List.of(
                0xC23C25FEL,
                0x92424DE3L,
                0x43BA8B39L,
                0xA6328BD8L,
                0x2A7E3962L,
                0x273FFB11L,
                0x98D28D75L,
                0xA5779161L,
                0xA570608EL,
                0x4A81E110L,
                0xCF85E2F4L,
                0x2B6F989BL,
                0xF778D27BL,
                0x7BEC245DL,
                0x8B520BF9L,
                0xEA763BB5L,
                0x3926E880L,
                0x98C78DD3L,
                0xE93AA535L,
                0xC7F1FF7DL,
                0xC17B733FL,
                0x462B0816L,
                0x1230962FL,
                0xAA74A7F1L,
                0x4A013E5DL,
                0x281C19E2L,
                0x903B5036L,
                0x3138B36BL,
                0xBDC33E85L,
                0xD9410ADBL,
                0x16A3D794L,
                0x29E1FC8EL,
                0x1B16DCA0L,
                0x67F2994AL,
                0x86BDA5A9L,
                0x9C8253EEL,
                0x653D8778L,
                0x935BC590L,
                0x9049E8E7L,
                0x5577E586L,
                0x51861DF1L,
                0xDEA2AA13L,
                0xDF0D7E6EL,
                0xA8155895L,
                0x65533315L,
                0x610A8643L,
                0xF3F09A1CL,
                0x1645DC73L,
                0x0CDC1068L,
                0xE7642F40L,
                0xD5A4BAE3L,
                0x277677A1L,
                0x3FB0D0ACL,
                0x39461C95L,
                0x2A460615L,
                0x84FBBA96L,
                0x887B4ADDL,
                0x8A8846FAL,
                0x75DE1F48L,
                0xE62564C2L,
                0xE0D5F8D6L,
                0x3CCED6D2L,
                0xE1DEB813L,
                0x76D90E8CL,
                0x3D63DA5FL,
                0xEAC50C09L,
                0x4A74E12FL,
                0xD261812CL,
                0x5214CE57L,
                0xC6E13DD7L,
                0x6D3B1F21L,
                0x40081B29L,
                0x7D2093C9L,
                0x9582B2CFL,
                0x3F574BDFL,
                0xF0741D98L,
                0x17F58DDFL,
                0xB6E82172L,
                0xB49A9491L,
                0xE10DBAD1L,
                0x127924EBL,
                0xD81022C0L,
                0x83062844L,
                0x8315632FL,
                0xCBE5726FL,
                0x8A2CAF2DL,
                0xF696EE53L,
                0x30108B88L,
                0xBAF11B03L,
                0xC3AC35AAL,
                0xC4E7EE19L,
                0x845FDEBEL,
                0xF5767AB1L,
                0x376C8554L,
                0xD7092AB2L,
                0x70968D3BL,
                0x02F4F9C3L,
                0x49CFA8A8L,
                0x643BEDB4L,
                0x211AC1BFL));
        // ExtendedCampaignPlaythroughTest 20-seed survey robustness sweep
        seeds.addAll(List.of(
                2L,
                17L,
                42L,
                59L,
                101L,
                313L,
                1_001L,
                4_242L,
                65_535L,
                99_991L,
                1_048_576L,
                0x0102_0304L,
                0x1234_5678L,
                0x7FFF_FFFFL,
                0x8000_0001L,
                0xCAFE_BABEL,
                0xDEAD_BEEFL,
                0xFFFF_FFF0L));
        // LiberationCohortPlaythroughTest 5-seed sampled cohort
        var rng = new SplittableRandom(LIBERATION_COHORT_SAMPLER_SEED);
        for (int i = 0; i < LIBERATION_COHORT_SIZE; i++) {
            seeds.add(rng.nextLong(0x1_0000_0000L));
        }
        return Collections.unmodifiableSet(seeds);
    }

    private static Set<Long> loadManifestSeeds(String resourcePath) {
        String raw;
        try (InputStream in = ExposedSeedsRegistry.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("Missing exposed historical manifest resource: " + resourcePath);
            }
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed loading " + resourcePath, ex);
        }
        ParsedJsonObject parsed = StrictJson.parseObject(raw, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        var seeds = new TreeSet<Long>();
        for (ParsedJsonObject entry : parsed.requireObjectList("entries")) {
            long seed = entry.requireLong("seed");
            if (seed < 0L || seed > 0xFFFF_FFFFL) {
                throw new IllegalStateException("Historical seed outside [0, 0xFFFFFFFF]: " + seed);
            }
            seeds.add(seed);
        }
        return Collections.unmodifiableSet(seeds);
    }

    private static Set<Long> buildAllExposedSeeds() {
        var all = new TreeSet<Long>();
        all.addAll(HARDCODED_TEST_SEEDS);
        all.addAll(HISTORICAL_COHORT_SEEDS);
        all.addAll(HELDOUT_V2_COHORT_SEEDS);
        return Collections.unmodifiableSet(all);
    }

    private static String computeSha256(Set<Long> seeds) {
        Objects.requireNonNull(seeds, "seeds");
        var canonical = new StringBuilder();
        for (long seed : seeds) {
            canonical.append(seed).append('\n');
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(digest.digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }
}
