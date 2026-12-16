# PROJECT: LIFEVERSE — Technology Stack & Cross-Platform Strategy

> **Document Status**: Stage 1 Architecture Baseline  
> **Project Root**: `LIFEVERSE` (`com.lifeverse.app`)  
> **Primary Target**: Offline-first Android (`minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`)  
> **Long-Term Portability**: Kotlin Multiplatform (KMP) shared core + SwiftUI iOS client

---

## 1. Framework Evaluation & Comparison

PROJECT: LIFEVERSE is a data-dense, long-horizon life, career, business, and political simulation game with deep relational persistence (22 normalized tables per save slot), deterministic simulation runs spanning 100+ simulated years, and crisp Material 3 UI typography, forms, timelines, and charts.

Because the game is **UI-and-simulation driven** rather than 3D-rendered, choosing a heavyweight game engine or JavaScript bridge would penalize APK size, cold-start latency, RAM usage, and battery life without delivering visual value.

### 1.1 Candidate Stack Matrix

| Criterion | **Native Kotlin + Jetpack Compose + KMP-Ready Core (Selected)** | **Flutter (Dart + Impeller/Skia)** | **React Native (TS + Hermes + JSI)** | **Unity / Godot (C# / GDScript)** |
| :--- | :--- | :--- | :--- | :--- |
| **Simulation & UI Performance** | **Excellent.** ART AOT-compiled Kotlin bytecode + Compose skippable recomposition + `Dispatchers.Default` background simulation ticks (<100 ms typical, <500 ms ceiling). | **Very Good.** AOT-compiled Dart with Impeller/Skia rendering; heavy simulation ticks require Isolate spawning and serialized message passing. | **Moderate.** UI layout/rendering via Fabric/Native views; JS thread computation and serialization across JSI add overhead under large state updates. | **Mixed.** Fast frame loop for 2D/3D canvases, but continuous 60/120 FPS tick loop wastes CPU/battery for turn-based UI screens and text-heavy forms. |
| **RAM Footprint (Idle / Active)** | **Low (~65–110 MB).** Direct ART heap + platform `AndroidSQLiteDriver` without secondary VM or rendering engine duplication. | **Medium (~110–170 MB).** Dart VM + Impeller/Skia engine textures sit alongside ART heap. | **Medium-High (~130–210 MB).** Hermes JS VM + native view hierarchy + bridge/JSI shadow tree. | **High (~180–350+ MB).** Engine runtime, asset pipeline, scene graph, and custom UI font atlases remain resident. |
| **Release APK / Download Size** | **Ultra-Compact (~3.0–5.5 MB universal APK; ~3–4 MB AAB download).** Zero bundled engine binaries; uses Android system SQLite. *(Pre-build estimate; see Section 3.)* | **Moderate-Large (~16–24 MB universal; ~8–12 MB per ABI).** Bundles `libflutter.so` and Impeller/Skia engine binaries. | **Large (~18–28 MB universal; ~9–14 MB per ABI).** Bundles `libhermes.so`, React Native C++ runtime, and native modules. | **Very Large (~25–60+ MB).** Bundles Unity/Godot native runtime libraries, Mono/.NET IL2CPP or engine modules. |
| **Offline Capability** | **First-Class.** 100% local SQLite (`lifeverse_master.db` + `<slotId>.db`), local deterministic PRNG, zero network permissions required. | **Good.** Offline via `sqflite`/`drift` plugins, though requires platform channel wrappers and bundled SQLite libs on some setups. | **Good.** Offline via community native SQLite packages; higher dependency churn across Android OS upgrades. | **Good.** Offline via embedded SQLite DLLs/SOs, adding native binary complexity across ABIs. |
| **Development Complexity** | **Low-Moderate.** Single language (Kotlin 2.3.20), single build system (Gradle), Compose previews, Navigation 3, pure-JVM unit testing for core modules. | **Moderate.** Fast UI iteration, but non-native text/accessibility feel and platform channel maintenance for backups/filesystem. | **High.** Dual JS/Native toolchain (Metro + Gradle + Podfile), frequent native dependency incompatibilities on new AGP/Android SDKs. | **High for UI.** Poor native form, scrolling list, accessibility, and Material theming ergonomics compared to declarative mobile UI toolkits. |
| **Long-Term Maintainability** | **Very High.** First-party Google/JetBrains stack (`androidx.*`, `kotlinx.*`), zero third-party DI or ORM magic, strict module boundaries. | **Good.** Strong widget ecosystem, but coupled to Flutter engine breaking changes and third-party plugin maintenance. | **Moderate-Low.** Rapid ecosystem churn, JS toolchain fragility, major upgrade friction between RN versions. | **Moderate for App-Style UI.** Scene/prefab coupling makes complex data tables, multi-tab forms, and responsive Material layouts harder to maintain. |
| **Android Compatibility** | **Native Best-in-Class.** Direct edge-to-edge support, `minSdk = 24` through `compileSdk = 36`, predictive back, Material 3 dynamic styling, system accessibility. | **Good.** Custom-drawn widgets track Material 3 approximately, occasionally lagging behind new Android platform behaviors. | **Good with Effort.** Native views respect OS features, but keyboard insets, edge-to-edge, and Navigation behavior require extra tuning. | **Fair.** Non-standard keyboard/IME behavior, poor screen-reader accessibility, high thermal/battery draw on budget Android devices. |
| **Future iOS Compatibility** | **Clean KMP Path.** `:core:model`, `:core:countries`, `:core:events`, `:core:engine` have zero `android.*`/`java.*` APIs; `:core:database` uses `androidx.sqlite` KMP driver abstractions -> SwiftUI UI. | **Immediate Cross-Platform.** Single Dart codebase compiles to iOS and Android, at the cost of non-native iOS/Android UI primitives. | **Immediate Cross-Platform.** Shared JS logic/UI, at the cost of bridge/native module parity bugs on both platforms. | **Cross-Platform.** Compiles to iOS/Android, but requires maintaining non-native game-engine UI across Apple/Google guidelines. |

### 1.2 Decision Summary

**Native Kotlin + Jetpack Compose + KMP-Ready Pure-Kotlin Core** wins decisively for LIFEVERSE because:
1. It delivers the **smallest possible Android footprint** (targeting `<5.5 MB` release universal APK / `~3–4 MB` per-ABI AAB download) and lowest idle RAM usage for long simulation sessions.
2. It provides **pure-JVM unit testability** for the entire simulation, country rules, event engine, and SQLite database layers without needing Android emulators or UI runners.
3. It keeps all domain, RNG, calendar math, simulation, and persistence code **structurally portable to iOS** via Kotlin Multiplatform (`XCFramework` + SwiftUI) without sacrificing authentic Material 3 UX on Android today.

---

## 2. Selected Technology Stack Details

All versions below are pinned in `gradle/libs.versions.toml` and configured in `build.gradle.kts`, `settings.gradle.kts`, `app/build.gradle.kts`, and `core/*/build.gradle.kts`.

### 2.1 Core Language, Toolchain & Build System

| Component | Artifact / Configuration | Version | Role in LIFEVERSE |
| :--- | :--- | :--- | :--- |
| **Kotlin** | `org.jetbrains.kotlin.jvm` / `compose` / `serialization` | `2.3.20` | Primary language across all 6 Gradle modules (`:app` and `:core:*`). |
| **Android Gradle Plugin (AGP)** | `com.android.application` / `com.android.library` | `9.0.1` | Android compilation, R8 full-mode shrinking, resource shrinking, and packaging. |
| **JVM Toolchain** | `kotlin { jvmToolchain(21) }` | JDK `21` | Host compilation toolchain; `:app` targets `JavaVersion.VERSION_17` bytecode compatibility. |
| **Android SDK Targets** | `compileSdk` / `targetSdk` / `minSdk` | `36` / `36` / `24` | Supports Android 7.0 (API 24) through Android 16 (API 36), covering >99% of active devices. |
| **Coroutines** | `org.jetbrains.kotlinx:kotlinx-coroutines-core` | `1.10.2` | Structured concurrency (`Dispatchers.Default` for simulation, `Dispatchers.IO` for SQLite, `StateFlow` for UI). |
| **Serialization** | `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.8.1` | Compile-time `@Serializable` codegen (no reflection) for Navigation 3 keys, JSON snapshots, and seed payloads. |

### 2.2 Presentation & Navigation Layer (`:app`)

| Component | Artifact | Version | Role in LIFEVERSE |
| :--- | :--- | :--- | :--- |
| **Compose BOM** | `androidx.compose:compose-bom` | `2026.03.01` | Aligns `ui`, `ui-tooling-preview`, `material3`, `material-icons-core`, and Compose test artifacts. |
| **Material 3** | `androidx.compose.material3:material3` | BOM-managed | Adaptive dark/light editorial simulation theme, cards, bottom navigation bar, modal sheets, chips, and typography. |
| **Activity Compose** | `androidx.activity:activity-compose` | `1.13.0` | Edge-to-edge host (`enableEdgeToEdge()`) in `MainActivity`. |
| **Lifecycle & ViewModel** | `androidx.lifecycle:lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`, `lifecycle-runtime-ktx` | `2.10.0` | Lifecycle-aware `collectAsStateWithLifecycle()` state observation and screen-scoped ViewModels. |
| **Navigation 3** | `androidx.navigation3:navigation3-runtime`, `navigation3-ui` | `1.0.1` | Type-safe back stack (`rememberNavBackStack`, `NavDisplay`, `@Serializable NavKey`) for multi-step flows and sub-screens. |
| **Navigation 3 ViewModel** | `androidx.lifecycle:lifecycle-viewmodel-navigation3` | `2.10.0` | Scopes ViewModels directly to Navigation 3 back-stack entries for clean screen state retention and disposal. |
| **Core KTX** | `androidx.core:core-ktx` | `1.18.0` | Idiomatic Android core utilities. |

### 2.3 Persistence & SQLite Driver Architecture (`:core:database` & `:app`)

LIFEVERSE uses the **`androidx.sqlite` (`2.7.1`)** KMP-compatible SQLite abstraction rather than Room or raw `android.database.sqlite.SQLiteOpenHelper`:

| Environment | Library / Driver | Version | Why Chosen |
| :--- | :--- | :--- | :--- |
| **Shared SQLite API** | `androidx.sqlite:sqlite` | `2.7.1` | Provides `SQLiteDriver`, `SQLiteConnection`, and `SQLiteStatement` in `:core:database` with zero `android.*` imports. |
| **Android Production Runtime** | `androidx.sqlite:sqlite-framework` (`AndroidSQLiteDriver`) | `2.7.1` | Delegates to the Android OS native SQLite engine in `:app`, adding **0 KB of bundled C/C++ SQLite binaries**. |
| **JVM Unit Tests** | `androidx.sqlite:sqlite-bundled` (`BundledSQLiteDriver`) | `2.7.1` | Included solely via `testImplementation` in `:core:database` so full schema, migration, WAL, and backup-recovery tests execute in milliseconds on the JVM without an Android device. |
| **Future iOS Runtime** | `NativeSQLiteDriver` (Apple `androidx.sqlite` target) | `2.7.1+` | Uses system `libsqlite3` on iOS with the exact same Kotlin persistence layer in `:core:database`. |

### 2.4 Dependency Injection: Manual `AppContainer`

LIFEVERSE deliberately uses a **manual `AppContainer` dependency graph** instead of Hilt/Dagger/Koin:
- **Zero annotation-processing / KSP build overhead**: Keeps Gradle incremental builds fast.
- **Zero reflection or generated DI factories in APK**: Reduces DEX size and avoids ProGuard/R8 reflection rules.
- **Explicit singleton & repository wiring**: `AppContainer` instantiates `CountryRepository`, `EventRepository`, `SaveRepository` (backed by `AndroidSQLiteDriver`), and `SimulationEngine`, injecting them directly into ViewModel factories and Navigation 3 entries.
- **Trivial test substitution**: Unit tests construct engines and repositories directly with in-memory or `BundledSQLiteDriver` temp databases.

### 2.5 Deterministic PRNG & Portable Calendar Math (`:core:model`)

Defined in `core/model/src/main/kotlin/com/lifeverse/core/model/SimTimeAndRng.kt`:
- **`DeterministicRng` (`Xoroshiro128+` seeded via `SplitMix64`)**:
  - Two 64-bit state lanes (`RngState(state0: Long, state1: Long)`).
  - Supports `nextLong()`, `nextInt(bound)`, `nextInt(minInclusive, maxInclusive)`, `nextDouble()`, `chance(probability)`, `pick(items)`, and `pickWeighted(items, weightSelector)`.
  - Persisting `RngState` inside `world_state` guarantees that loading any save slot reproduces the exact simulation sequence across devices and future platforms.
- **`SimDate(year, month, day)`**:
  - Pure-Kotlin integer calendar math (`ageAt()`, `advanceYears()`, `advanceMonths()`, `isLeapYear()`, `daysInMonth()`, `formatIso()`, `formatReadable()`).
  - Eliminates `java.time.*` / `java.util.Calendar`, avoiding desugaring library bloat on API 24–25 and keeping date logic 100% iOS-compatible.

### 2.6 Testing & Quality Stack

| Scope | Dependencies | Purpose |
| :--- | :--- | :--- |
| **Core Unit Tests** | `junit:junit:4.13.2`, `kotlinx-coroutines-test:1.10.2`, `androidx.sqlite:sqlite-bundled:2.7.1` | Tests deterministic RNG, `SimDate`, country catalogs, event selection weights, 100-year simulation stability & `<500 ms` tick budget, and SQLite CRUD/WAL/corruption recovery on pure JVM. |
| **Compose & Android Instrumentation Tests** | `androidx.compose.ui:ui-test-junit4`, `androidx.test:core:1.7.0`, `ext:junit:1.3.0`, `runner:1.7.0`, `espresso-core:3.7.0` | Verifies end-to-end UI flows, Navigation 3 state restoration, and `AndroidSQLiteDriver` persistence on real Android API levels. |

---

## 3. APK / AAB Size Engineering & Estimates

`app/build.gradle.kts` explicitly enforces lean binary packaging:
- `isMinifyEnabled = true` and `isShrinkResources = true` in `release` with `proguard-android-optimize.txt`
- `buildFeatures { compose = true; aidl = false; buildConfig = false; shaders = false }`
- `packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"`
- WebP launcher icons (`ic_launcher.webp`, `ic_launcher_round.webp`) and vector drawables instead of large PNG/audio/video asset bundles
- `AndroidSQLiteDriver` (OS SQLite) instead of bundling native SQLite `.so` binaries across 4 ABIs
- `kotlinx-serialization` compile-time serializers instead of reflection-heavy JSON/ORM frameworks (Gson/Moshi/Room codegen overhead minimized)

### 3.1 APK & AAB Size Estimation Table

> **Important**: The figures below are **pre-build engineering estimates** grounded in the selected dependency graph and R8 configuration. Exact post-shrink byte counts will be verified via `./gradlew :app:assembleRelease` / `:app:bundleRelease` and Android Studio APK Analyzer measurements in **Stage 6**.

| Build Artifact | Estimated Size Range | Primary Contributors & Optimization Notes |
| :--- | :--- | :--- |
| **Debug Universal APK** | **~12.0 – 20.0 MB** | Unminified DEX across `:app` + 5 `:core:*` modules, Compose `ui-tooling` & `ui-test-manifest` (`debugImplementation`), debug symbols, unstripped Material icons and resources. |
| **Release Universal APK** (`isMinifyEnabled = true`, `isShrinkResources = true`) | **~3.0 – 5.5 MB** | R8 full-mode tree-shaking strips unused Compose/Material3/Coroutines/Serialization code; resource shrinker removes unused drawables/strings; zero bundled native C++ game engine or SQLite `.so` files. |
| **Release Per-ABI AAB Download** (Google Play App Bundle split) | **~3.0 – 4.0 MB** | Pure Kotlin/DEX + compact WebP/XML resources; ABI splits exclude unused architectures, while `AndroidSQLiteDriver` avoids per-ABI `.so` duplication (leaving negligible native ABI variance from Jetpack Graphics/Lifecycle if any). |

---

## 4. Future iOS Migration Path (Kotlin Multiplatform)

LIFEVERSE was architected from Day 1 so Android ships fast now without requiring a rewrite when expanding to iOS.

### 4.1 Pure-Kotlin Boundary Verification

The four domain and simulation modules currently use `kotlin("jvm")` in Gradle solely for ultra-fast JVM compilation and testing during Android Stage 1–6 development, while enforcing **strict zero-Android and zero-JDK-specific API discipline**:

| Module | Current Plugin | Platform API Dependencies (`android.*` / `java.*`) | KMP Readiness |
| :--- | :--- | :--- | :--- |
| **`:core:model`** | `kotlin-jvm` | **None.** Pure Kotlin + `kotlinx.coroutines` + `kotlinx.serialization`. Uses `SimDate` (not `java.time`), `DeterministicRng` (not `java.util.Random`), manual comma formatting in `CurrencyConfig` (not `java.text.NumberFormat`). | **100% KMP-Ready** (`commonMain`) |
| **`:core:countries`** | `kotlin-jvm` | **None.** Pure Kotlin country/region/city/office/tax/party configuration catalogs (`IN`, `US`, `UK`). | **100% KMP-Ready** (`commonMain`) |
| **`:core:events`** | `kotlin-jvm` | **None.** Pure Kotlin event definitions, condition evaluator, and procedural event builder. | **100% KMP-Ready** (`commonMain`) |
| **`:core:engine`** | `kotlin-jvm` | **None.** Pure Kotlin `TimeEngine`, `CharacterEngine`, `EconomyEngine`, `WorldEngine`, `ActivityEngine`, and `SimulationEngine`. | **100% KMP-Ready** (`commonMain`) |
| **`:core:database`** | `kotlin-jvm` | Minimal platform touchpoints restricted behind `androidx.sqlite:sqlite` (`SQLiteDriver`) and abstract file-path operations (`SaveStorageDriver` / path provider). | **95% KMP-Ready** (`commonMain` SQL + `androidMain`/`iosMain` file ops & driver) |
| **`:app`** | `android-application` | Android-only Jetpack Compose, Material 3, Navigation 3, `AndroidSQLiteDriver`, `MainActivity`. | Replaced on iOS by a native SwiftUI app |

### 4.2 Step-by-Step iOS Expansion Blueprint

1. **Convert Core Modules to `kotlin("multiplatform")`**:
   - Switch `:core:model`, `:core:countries`, `:core:events`, `:core:engine`, and `:core:database` from `kotlin("jvm")` to `kotlin("multiplatform")` declaring `jvm()` (or `androidTarget()`), `iosArm64()`, and `iosSimulatorArm64()`.
   - Move existing `src/main/kotlin` and `src/test/kotlin` directly into `src/commonMain/kotlin` and `src/commonTest/kotlin` with virtually zero source changes.
2. **Plug in iOS SQLite & File Backup Expect/Actual**:
   - In `:core:database/src/iosMain`, supply `NativeSQLiteDriver` (backed by iOS system `libsqlite3`) and `NSFileManager` atomic file move/copy helpers for `.db.bak` backups inside `Application Support/lifeverse/`.
   - Keep `BundledSQLiteDriver` on JVM tests and `AndroidSQLiteDriver` on Android.
3. **Export Shared Umbrella `XCFramework`**:
   - Add an umbrella KMP module (e.g. `:shared-ios`) exporting `LifeverseCore.xcframework` with a clean Swift-friendly facade (or SKIE for Swift `async/await` & `AsyncSequence` bridging over `StateFlow<GameSnapshot>` and `Result`).
4. **Build Native SwiftUI Presentation Layer**:
   - Mirror the 5-tab navigation shell (`LIFE`, `PROFILE`, `CAREER`, `POLITICS`, `MORE`) and 10 sub-screens in idiomatic SwiftUI using Apple Human Interface Guidelines while sharing 100% of simulation math, events, country rules, and SQLite save schemas across iOS and Android.
