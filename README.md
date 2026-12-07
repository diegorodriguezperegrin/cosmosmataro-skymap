# Cosmos Sky Map

Android planetarium, astrophotography planner, and sky observation companion built upon the open-source Sky Map (`stardroid`) engine for **Cosmos Mataró**.

* **Release application ID:** `org.cosmosmataro.skymap`
* **Debug application ID:** `org.cosmosmataro.skymap.debug` (*Cosmos Sky Map Dev*, installable side-by-side)

## Project Structure

The Gradle build is organized into 4 modules:

* **`:app`** — Android application: OpenGL/GLSL sky renderer (`SkyRenderer`), sensor fusion, constellation art (Hevelius), custom objects, 2D map planner (`PlannerActivity`), 360° terrain horizon panorama (`Terrain3DActivity`), ephemeris & astrophotography calculators, and UI.
* **`:shared`** — Kotlin Multiplatform (`androidTarget` + `jvm`) pure-math and astronomical engine: VSOP87 planetary theory, ELP2000 lunar theory, comet physics, coordinate transforms, `EphemerisCalculator`, `PlannerMath`, and `PhotoCalculators`.
* **`:datamodel`** — Protobuf schema (`source.proto`) compiled with `protobuf-javalite` for binary sky catalogs (`stars.binary`, `constellations.binary`, `messier.binary`).
* **`:tools`** — Java catalog generator (`datagen`) and Python utilities for metadata and coordinate verification.
* **`store-assets/`** — Brand logo (`skymap_logo.svg`) and Google Play Store graphics.

## Requirements

* **JDK 21**
* **Android SDK 36** (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`)
* `local.properties` at the repository root pointing to your Android SDK:
  ```properties
  sdk.dir=/path/to/Android/Sdk
  ```

## Building

* **Debug APK:**
  ```bash
  ./gradlew :app:assembleDebug
  ```
  Output: `app/build/outputs/apk/debug/app-debug.apk`

* **Release APK:**
  Requires `keystore.properties` (kept untracked) at the repository root with `storeFile`, `storePassword`, `keyPassword`, and `keyAlias`:
  ```bash
  ./gradlew :app:assembleRelease
  ```
  Output: `app/build/outputs/apk/release/app-release.apk`

## Running Tests

* **Unit tests (JVM + Robolectric):**
  ```bash
  ./gradlew :shared:jvmTest :app:testDebugUnitTest
  ```

* **Instrumented tests (requires connected device or emulator):**
  ```bash
  ./gradlew :app:connectedDebugAndroidTest
  ```
