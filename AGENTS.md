# Open Reunion project instructions

The public project is Open Reunion (`open-reunion`), with canonical Java package
namespace `org.openreunion`.

The language and API baseline is stable JDK 25. Preview features and incubator
APIs are disabled.

For this repository, Spotless is the authoritative formatting and lint pipeline.
After Java source edits, run `./gradlew spotlessApply`; before treating the work as
complete, require `./gradlew spotlessCheck` and the relevant tests, using
`./gradlew check` for repository-wide verification. Do not use ordinary or static
wildcard imports; use explicit JUnit assertion imports. Preserve established
qualified domain constants rather than replacing them with static enum imports.
Accept Palantir's canonical layout instead of hand-formatting around it.

Preserve established gameplay fixes unconditionally. Optional improvements
remain independent product choices with their own configuration flags,
requirements and tests.

Before implementing a gameplay rule, write discriminating tests covering
supported mechanics and expected outcomes. Surface unresolved requirements for
review rather than guessing behaviour.

Follow the independent implementation boundary in `CONTRIBUTING.md`. Do not commit original game
media, extracted or converted assets, copied proprietary source or local
developer filesystem paths. Media-backed tests must read
`-Dopenreunion.mediaDir` and `-Dopenreunion.cdMediaDir`, skipping cleanly via
JUnit `Assumptions` when unset.

Sign off every commit with `git commit -s` (DCO 1.1, per `CONTRIBUTING.md`).
Public artefacts and Git history use meaningful game-domain or infrastructure
names. Describe each cohesive behavioural or infrastructure change on its own
terms. Before publication, review affected artefacts and proposed metadata for
unintended local paths or proprietary terminology.

## Java engineering

These conventions guide Java changes and reviews; they do not require a
source-wide rewrite. Prefer, favour, avoid and should express strong defaults;
other directives are project requirements, subject to the product requirements
above.

### Language, naming and lifecycle hygiene

- Use uniform British English (`colour`, `behaviour`, `initialise`, `serialise`,
  `normalise`, `catalogue`, `defence`, `centre`, `licence` noun / `licensed`
  verb, `analyse`, `cancelled`, `labelled`, `artefact`) across identifiers,
  Javadoc, comments, docs, `@DisplayName`, and `en.json` / `en-classic.json`.
  Preserve frozen external and third-party tokens unchanged
  (`colonizationEditor`, `"COLONIZATION"`, `"ASSAULT_NOT_AUTHORIZED"`,
  `openColonization`, `confirmColonization`, `cancelColonization`,
  `synchronized`, `com.badlogic.gdx.graphics.Color`).
- Use Java 25 unnamed variables (`_`) for every intentionally unused local,
  `catch`, lambda, enhanced-`for`, `try`-with-resources, or record-pattern
  variable (enforced by Checkstyle).
- Finish migrations in the same change: when introducing a typed handle or
  domain vocabulary (`MediaAssetPath`, `org.openreunion.model` types, unified
  notification types), narrow or delete the superseded `String`, sentinel-`int`,
  or parallel path immediately. When a versioned external contract (Native Save
  v1, Preferences v1, Headless JSONL) requires retaining a legacy wire form,
  confine conversion strictly to the codec or DTO serialiser boundary and
  document the round-trip constraint there. Before formal `1.0.0` release,
  closed `schemaVersion: 1` / revision 1 contracts may evolve in place without
  adding transitional fallback readers (for example, `preferences.json`
  quarantines obsolete files cleanly to defaults while keeping
  already-implemented compatibility narrow); post-`1.0.0` releases lock the
  published v1 contract. Delete orphaned `*ForTesting` hooks
  when their callers are removed.
- Place test playthrough policies, landmarks, and synthetic fixtures in
  `src/test` or `src/testFixtures`, never `src/main`. Never add Checkstyle
  suppression filters (`SuppressionSingleFilter`, `SuppressionFilter`,
  `SuppressionXpathFilter`, `SuppressWarningsFilter`) to
  `config/checkstyle/checkstyle.xml`; fix package placement or update
  `config/checkstyle/import-control.xml` explicitly.
- Do not format structured runtime values into display prose and re-parse them
  downstream; pass typed fields and confine legacy string parsing to codec
  decode. Do not introduce silent collection truncation caps without an explicit
  product requirement. Name edition IDs, packages, and classes for their durable
  domain role rather than temporary development slices, and split
  multi-responsibility handlers, renderers, or CLI runners into package-private
  collaborators before they grow into monoliths.

### API clarity and readability

- Prefer primitives for required scalars without a stronger semantic contract.
  Use precise generics and domain types when otherwise identical primitive or
  string representations have materially different meanings; avoid wrappers
  without a useful contract.
- Use `UnmodifiableEnumMap` and `UnmodifiableEnumSet` (`org.openreunion.collections`)
  wherever an immutable enum-keyed map or enum set is needed across the
  codebase (required in `src/main` and preferred in tests and fixtures whenever
  convenient), keeping public domain signatures typed as `Map<K, V>` and
  `Set<E>`. Prefer zero-copy `UnmodifiableEnumMap.builder(Key.class)` /
  `UnmodifiableEnumSet.builder(Key.class)` for one-shot immutable construction
  alongside O(1) idempotent `copyOf`, cached `empty` and `allOf`, and `of`;
  reserve mutable `EnumMap` and `EnumSet` strictly for genuinely mutable
  internal state rather than hash or tree collections, `Map.copyOf`,
  `Set.copyOf`, `Map.of`, `Set.of`, or ad-hoc `Collections.unmodifiableMap` /
  `Collections.unmodifiableSet` wrappers. `UnmodifiableEnumMap` and
  `UnmodifiableEnumSet` preserve compact enum backing, deterministic
  declaration order, empty-collection safety, and full null-hostility matching
  `Map.copyOf` / `Set.copyOf`.
- Avoid null as an ordinary public argument or public state marker. Prefer
  explicit lifecycle states, named operations or meaningful overloads without
  manufacturing state hierarchies. Preserve intentional null rejection and safe,
  contained private nullable details.
- Avoid telescoping optional constructors. Strongly prefer builders for four or
  more nontrivial construction arguments, especially repeated types or optional
  fields; simple conventional records, compact values and self-explanatory
  factories remain appropriate. Validate completed builder products. Prefer
  semantic grouping over builders that conceal oversized flat aggregates.
- Do not write nested ternaries. Extract meaningful state decisions into named
  operations or ordinary control flow. Favour exhaustive sealed switches or
  suitable polymorphism over large repeated `instanceof` command dispatch;
  isolated pattern checks remain appropriate. Do not mandate Visitor or Chain of
  Responsibility.
- Use the narrowest viable visibility; favour private or package-private
  collaborators. Public nested types must express a deliberate API relationship,
  including cohesive sealed-command variants. Prefer simple class names with
  explicit imports; retain qualification for collisions or meaningful clarity.
- Write concise Javadoc for public types and non-obvious public operations in
  plain, direct engineering language. Explain class purpose immediately. Explain
  the ordinary behaviour first. Explain the surprising behaviour next. Leave
  implementation details to the relevant methods. Put detailed preconditions,
  unusual algorithms and failure semantics near the operations that implement
  them. Preserve important behavioural, compatibility and ownership contracts;
  avoid needless jargon, formalism, repetition and boilerplate. Preserve record
  value semantics and defensive ownership of mutable arrays, collections and
  elements; account for arrays' equality semantics.

### Package boundaries

`org.openreunion.collections` holds reusable, zero-dependency immutable enum
collection primitives (`UnmodifiableEnumMap`, `UnmodifiableEnumSet`) usable
across all layers and packages.

`org.openreunion.model` holds pure, immutable, behaviour-free cross-domain
vocabulary enums and value types shared across layers, with zero internal
`org.openreunion.*` dependencies (specifically no `i18n`, `definitions`,
`forces`, `random`, or `persistence`). Display-label lookup and tactical
balance rules stay outside `org.openreunion.model` in their owning layers.

`org.openreunion.definitions` owns `DefinitionCatalogue`, the shared
identity/value kernel (`DefinitionKey`, `DefinitionKind`), and the bundled
standard campaign key constants (`StandardCampaignKeys`). Cross-domain
vocabulary enums and value carriers (`UnitClass`, `HeroId`, `OreKind`,
`OreAmounts`, `ResearchDiscipline`, `DisciplineLevels`, and the ground/fleet/
personnel/research/colony/space-local/politics enums) live in
`org.openreunion.model`. Authored domain definitions live in sibling-isolated
subpackages (`definitions.universe`, `definitions.facilities`,
`definitions.technology`, `definitions.manufacturing`, `definitions.forces`, and
future domain subpackages) that depend only on the root identity/value kernel
(never on `DefinitionCatalogue` or `StandardCampaignKeys`). Mutable
campaign-runtime entity identity and registry infrastructure lives in
`org.openreunion.entity`, isolated from definitions and outer modules.

`org.openreunion.diplomacy` owns `AlienTalkTable` with zero internal engine
dependencies. Individual conversation tables live in sibling-isolated
per-faction subpackages (`diplomacy.eran`, `diplomacy.jaanosian`,
`diplomacy.kall`, `diplomacy.morgrul`, `diplomacy.phelonian`,
`diplomacy.syonian`), and `diplomacy.catalogue` exposes `AlienTalkCatalogue`
to index them. `org.openreunion.persistence` depends on `diplomacy` only
through `AlienTalkCatalogue`; `session.workflow` may depend on `diplomacy`, and
outer modules may not.

`org.openreunion.forces` holds shared strategic force state and disallows
`forces.space` and `forces.ground`. Tactical simulation and battle booking live
in mutually isolated sibling subpackages (`forces.space` and `forces.ground`),
each allowed to depend on `org.openreunion.forces` but never on the other.
`org.openreunion.desktop` and `org.openreunion.headless` disallow
`forces.space`, `forces.ground`, `spacelocal`, and `colonies`.

`org.openreunion.media` is split into four lifecycle and format layers:
`media.asset` (zero internal `org.openreunion.*` dependencies; sealed
`MediaAssetPath` handle algebra and `MediaAssetPaths` registry),
`media.admission` (depends only on `media.asset`; read-only directory
verification, pure `MediaRecipe` value model, and rejection diagnostics),
sibling-isolated pure format decoders under `media.format.*`
(`pic`, `map`, `icon`, `text`, `init`, `smp`, `mod`, `adlib`, `vec`),
and `media.presentation` (role resolution, palette/mask/crop preparation, and
CPU caches). Session and headless code may depend only on `media.asset` and
`media.admission`; desktop rendering may depend on `media.asset`,
`media.admission`, and `media.presentation` without bypassing into
`media.format.*`. `org.openreunion.io.media` loads and validates bundled
closed-schema JSON media manifests and may depend only on `io.json`,
`media.admission`, and `media.asset`; the rest of `org.openreunion.io` disallows
`org.openreunion.media`.

`org.openreunion.session` owns the serialised session host (`PlaySession`),
`CommandGateway`, `SessionId`, `SessionHealth`, and package-private projection
assembly (`SessionProjectionAssembler`). Public command contracts live in
`session.command`, immutable read models live in `session.projection` (isolated
from commands and workflows), and internal workflow state and handlers live in
`session.workflow` (isolated from UI, rendering, headless, and outer modules).
Session packages do not depend on `org.openreunion.ui`.

`org.openreunion.ui` holds reusable primitives in `ui.geometry`
(scene/viewport transforms), `ui.hit` (packed hit regions), and `ui.input`
(pointer buttons and release-then-press gating), which never depend on screens,
`org.openreunion.i18n`, or `org.openreunion.media`; shared top-toolbar,
command-catalogue, and hotspot-table primitives (`ToolbarCommand`, `ToolbarSlots`,
`ScreenToolbar`, `ScreenHotspot`, `ScreenHotspotTable`) live in
`ui.screen.toolbar`, while screen-specific hotspot tables, actions, and pointer
bindings live in sibling-isolated `ui.screen.*` packages (`entry`, `colony`,
`fleet`, `survey`). `ui.screen.toolbar` and `ui.screen.entry` depend on no
sibling screen package; `colony`, `fleet`, and `survey` may depend only on
`ui.screen.toolbar` (never on one another or `entry`). All `ui.screen.*`
packages may reference `org.openreunion.i18n` for text keys and
`org.openreunion.media.asset` for typed asset handles (never `media.admission`,
`media.format`, or `media.presentation`). UI packages do not depend on session,
definitions, or outer modules; front ends map UI actions to commands.

`org.openreunion.i18n` owns `TextCatalogue`, `TextKey`, `TextInterpolator`,
`LocalisedText`, and `TextSlotSpec` with zero internal engine dependencies.
`org.openreunion.io.i18n` loads and validates UTF-8 JSON locale bundles and may
depend only on `org.openreunion.i18n` and `org.openreunion.io.json`.
`org.openreunion.media`, `org.openreunion.definitions`, `org.openreunion.entity`,
`org.openreunion.diplomacy`, `org.openreunion.treasury`, `org.openreunion.stores`,
`org.openreunion.manufacturing`, and `org.openreunion.ui.{geometry,hit,input}`
do not depend on `org.openreunion.i18n`.

`org.openreunion.io.platform` isolates host OS classification (`OperatingSystem`)
and OS user directory resolution (`UserDirectories`) with zero internal engine
dependencies. `org.openreunion.desktop.platform` owns the `DirectoryChooser`
contract, `NativeDirectoryChooser` facade, and package-private per-OS directory
picker implementations; it may depend only on `io.platform`, `diagnostics`, and
`i18n`, never upwards on `org.openreunion.desktop` or inwards on `session`,
`media`, `definitions`, or `ui`. `org.openreunion.desktop.scaling` isolates
scaling catalogues/contracts and mutually isolated `regular`, `highend`, and
`experimental` filter subpackages (no libGDX or LWJGL imports; allowed only
`preferences`, `ui.geometry`, `diagnostics`, and `i18n`).
`org.openreunion.desktop.settings` holds pure overlay state/layout (disallowing
`settings.render`, libGDX, LWJGL, AWT, and Swing; allowed `desktop.scaling`,
`preferences`, `ui.input`, `diagnostics`, and `i18n`), while
`desktop.settings.render` renders via libGDX and `DesktopUiFont`.
`org.openreunion.desktop.cutscene` owns the declarative opening timeline and
backend seams (disallowing `cutscene.classic`, `media.presentation`, libGDX,
LWJGL, AWT, and Swing; allowed `media.admission`, `ui.geometry`, `ui.input`, and
`i18n`), while `desktop.cutscene.classic` implements classic playback (adding
`media.presentation`, still isolated from upward `desktop`, `ui.input`, libGDX,
LWJGL, AWT, and Swing). None of those desktop subpackages import
`org.openreunion.io.i18n`.

Package boundaries are build-enforced via `config/checkstyle/import-control.xml`
(without `SuppressionSingleFilter` exemptions). The test-only package
`org.openreunion.integration` hosts cross-layer `:io` integration tests bridging
`io.media` and `media.presentation`/`media.format`; `diplomacy` and `io.media`
permit `org.openreunion.testing` for tests, while Gradle's `testFixtures`
classpath keeps `org.openreunion.testing` unavailable to `src/main`.

### Tests and behavioural verification

- Require expressive JUnit `@DisplayName` descriptions on every executable test
  method, including parameterised tests. Describe behaviour and relevant conditions
  rather than generic labels; use display-name patterns when parameter values
  distinguish cases.
- Prefer AssertJ fluent assertions for behavioural and structural checks; retain
  JUnit lifecycle and parameterised-test capabilities. Keep tests discriminating
  against plausible incorrect implementations and preserve specified edge
  cases. Do not replace deliberate invalid-input tests to eliminate null literals.
- Structural refactors must preserve currently approved gameplay,
  persistence, RNG and deterministic execution semantics. Changes required
  by approved product decisions are not regressions; other behavioural
  changes require independent authorisation and evidence.
  Preserve approved corrected behaviour and independently selected Improvements.

### Operational diagnostics

Use SLF4J as the application logging API and Logback as the desktop runtime
backend. Keep facade dependencies separate from the desktop's concrete backend;
the semantic core must not depend on Logback. Diagnostic logging must provide:

- User-writable, persistent, bounded rotating application logs; appropriate INFO,
  WARN and ERROR events with selective DEBUG/TRACE diagnostics and no per-frame
  flooding.
- Full original exception stack traces, including causes and suppressed
  exceptions, at meaningful operational failure boundaries.
- An application-level fatal exception backstop covering desktop launch and
  relevant libGDX lifecycle boundaries, with best-effort controlled shutdown and
  log flushing. This does not guarantee recovery from JVM errors, process
  termination or native crashes. Do not introduce blanket exception swallowing.
- Preservation of established campaign fault containment and recovery semantics;
  logging must never disguise an invalid gameplay session as healthy.
- A fallback diagnostic path if file logging cannot initialise. Diagnostic paths
  must not dump sensitive state, credentials or proprietary media contents, or
  unnecessarily disclose user-specific paths.

Keep diagnostic logging, including fallback diagnostics, separate from
machine-readable stdout such as JSON Lines traces.

### Structured JSON

Format human-maintained JSON, including authored world definitions, consistently
for review and diffs. Native saves should be human-readable where compatible with
established persistence contracts. Canonical payload bytes, integrity hashes,
ordering, schema and interoperability take precedence over presentation.
Production serialisation must not invoke external formatters such as `jq`.
Compact JSON Lines remain appropriate for machine-readable traces. These rules
do not authorise bulk reformatting of existing JSON.
