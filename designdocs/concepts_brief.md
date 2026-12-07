# Optical Celestial Compass Calibration (Visual Alignment Test Module)

* **Author:** Diego Rodríguez Peregrín
* **Date:** 2026-11-10

## Overview

In Augmented Reality (AR) celestial observation mode, mobile compasses (magnetometers) frequently suffer from severe heading bias and drift due to local electromagnetic interference and sensor noise. This feature implements optical azimuth bias calibration by detecting bright celestial bodies (navigation stars with magnitude $\le 0.5$, visible naked-eye planets, and lunar phases) through the device camera. The system combines gravity-derived altitude gating (which provides stable pitch/roll from the accelerometer) with target-specific optical detectors matched against local astronomical ephemeris to compute a scalar azimuth offset. 

All design recommendations, architecture refinements, and experimental pipelines are targeted exclusively to the standalone `visualalignmenttest` testing module (`org.cosmosmataro.visualalignmenttest`) rather than the production application codebase or main branch.

## Analysis

### 1. Architectural Scope & Isolation in `visualalignmenttest`
The prototype and validation pipeline will be developed and benchmarked strictly inside the `visualalignmenttest` test harness module:
* `VisualAlignmentTestActivity.kt`: Manages CameraX preview lifecycle, on-screen HUD, and telemetry display.
* `StarCandidateDetector.kt`: Implements frame luminance extraction, connected-component clustering, and optical candidate filtering.
* `OrientationManager.kt`: Interacts with Android `SensorManager` to provide gravity vectors and raw magnetic heading.
* `VisualAlignmentOverlay.kt`: Renders real-time bounding boxes, candidate centroid reticles, and alignment status indicators.

Isolating this feature to `visualalignmenttest` eliminates backward compatibility hazards for existing production users, avoids main branch regressions, and allows rapid iteration on computer vision algorithms.

### 2. Inventive Contradictions & System Transforms (TRIZ)

* **Contradiction 1: Azimuth Freshness vs. Battery & Thermal Limits**
  * *Conflict*: Running continuous camera capture, connected-component clustering, and spatial filtering at 30–60 FPS rapidly exhausts battery and causes thermal throttling on mobile hardware.
  * *Inventive Transform*: **Dynamics** (Catalog Pattern 6) paired with **Inversion** (Catalog Pattern 5) and **Preliminary Action** (Catalog Pattern 3). Invert execution from an unthrottled push stream to an opportunistic, low-frequency duty cycle (1–2 Hz). Frame analysis executes only when device angular velocity satisfies a stillness gate ($\omega < 0.05\text{ rad/s}$). Ephemeris bounding boxes are pre-calculated to restrict computer vision to narrow horizontal elevation bands (almucantars).
  * *Secondary Trade-off*: Calibration updates commit only when the user pauses motion, introducing slight latency during rapid panning.
  * *Ideal Final Result (IFR)*: The system consumes near-zero vision compute during steady-state viewing, activating sparse ROI analysis only when orientation uncertainty accumulates and the device is held steady.

* **Contradiction 2: Jitter Suppression vs. Recovery Agility**
  * *Conflict*: Rigid time-based cooldown freezes trap the user in misaligned states when false locks occur. Conversely, physical device-shake gestures introduce severe phone drop hazards in darkness and saturate IMU registers ($> 1000^\circ/\text{s}$).
  * *Inventive Transform*: **Self-Service** (Catalog Pattern 9) and **Beforehand Cushioning** (Catalog Pattern 4). Eliminate physical shake gestures. Replace binary cooldown locks with continuous temporal smoothing (exponential moving average or SLERP across 300–500 ms) and an on-screen HUD control (tapping the AR alignment badge to release lock and reset azimuth bias to zero).
  * *Secondary Trade-off*: Requires tuning damping parameters to balance responsiveness against jitter rejection.
  * *Ideal Final Result (IFR)*: Heading bias continuously self-tunes via probabilistic sensor fusion, absorbing valid optical sightings and allowing instant reset via clean HUD touch controls.

* **Contradiction 3: Point-Source Detection vs. Extended Lunar Geometry**
  * *Conflict*: Point Spread Function (PSF) and compactness filters designed for unresolved point sources (stars and planets) fail on the Moon, which is an extended disk spanning hundreds of pixels. Applying luminance centroiding to non-full lunar phases causes systematic azimuth errors up to 15 arcminutes ($0.25^\circ$) due to photocenter shift along the terminator.
  * *Inventive Transform*: **Segmentation** (Catalog Pattern 1). Decouple the vision pipeline into two polymorphic detectors:
    1. *Point-Source Detector*: Wavelet / Difference-of-Gaussians (DoG) compactness filter tuned for unresolved point sources (magnitude $\le 0.5$ stars and planets).
    2. *Extended Lunar Detector*: Morphological edge/contour filter that fits the circular illuminated limb arc and calculates the geometric barycenter, independent of phase-dependent illumination.
  * *Secondary Trade-off*: Separate algorithmic paths and maintenance overhead for lunar image processing.
  * *Ideal Final Result (IFR)*: The detector dynamically routes frame data to the appropriate specialized filter based on the target celestial body category expected at that altitude.

### 3. Architecture, Sensor Fusion, and Decoupling
* **Unidirectional State Flow**: Decouple raw frame analysis from sensor model mutation. Optical detections emit normalized 2D ray vectors with confidence scores into an independent astrometry solver, which feeds bounded delta updates into the orientation controller.
* **1D Yaw Offset vs. 3D Matrix Distortion**: Compass error is primarily a 1D yaw rotation around the local gravity vector. Calibration must be applied strictly as a scalar azimuth offset around the gravity axis, avoiding pitch/roll distortion.
* **Degeneracy Near Zenith**: Azimuth calculations degenerate mathematically within $2^\circ$ of the zenith. Optical azimuth calibration is automatically inhibited when pointing above $85^\circ$ elevation.

### 4. Telemetry, Observability & Test Harness Integration
* **HUD Telemetry Panel**: Surface real-time metrics in `VisualAlignmentTestActivity` (applied azimuth offset, frame analysis execution time in ms, active detector type, and candidate confidence scores).
* **Ephemeral In-Memory State**: Azimuth bias is maintained as a transient runtime state in memory; it is not persisted across app restarts, preventing cross-session calibration contamination.

## Goals vs. Non-Goals

### In-Scope Goals
* **Isolated Implementation**: Target all development, testing, and benchmarking strictly to the `visualalignmenttest` module.
* **Target Categories**: Support navigational stars ($\text{mag} \le 0.5$: Sirius, Canopus, Vega, Arcturus, Rigel, Capella, Procyon, Betelgeuse, Achernar, Altair, Aldebaran, Spica, Antares, Pollux, Fomalhaut, Deneb), naked-eye planets (Venus, Jupiter, Mars, Saturn), and lunar phases.
* **Gravity Altitude Gating**: Use accelerometer-derived pitch/roll to restrict candidate search windows to narrow horizontal elevation bands.
* **Segmented Detectors**: Implement distinct pipelines for point sources (stars/planets) and extended bodies (Moon limb-fitting).
* **Low-Frequency Duty Cycling**: Throttle detection execution to 1–2 Hz with stillness motion gating ($\omega < 0.05\text{ rad/s}$).
* **HUD Touch Controls**: Provide in-HUD buttons for triggering calibration, viewing telemetry, and resetting the azimuth offset back to zero.

### Out-of-Scope Non-Goals
* **Production Main-Branch Deployment**: Production app module (`app`) integration is excluded until validation in `visualalignmenttest` is complete.
* **Full Lost-in-Space Star Tracking**: Full-sky plate solving across faint stars is excluded due to exposure constraints on mobile video streams.
* **Daylight Solar Tracking**: Excluded due to sensor bloom, optical glare, and safety risks.
* **Physical Device-Shake Gestures**: Accelerometer shake gestures are completely excluded.
* **Persistent Disk Storage of Azimuth Bias**: Bias persistence to `SharedPreferences` is excluded.

## Alternatives Weighed

* **Targeting Production Main Branch Immediately**:
  * *Status*: Rejected by author.
  * *Reason*: The optical calibration pipeline is experimental and requires tuning across real-world dark-sky and urban lighting conditions. Developing directly in `visualalignmenttest` protects main branch stability.
* **Continuous 30 FPS Full-Frame Camera Analysis**:
  * *Status*: Rejected.
  * *Reason*: Violates mobile thermal budgets and causes frame drops in AR rendering. Replaced by a 1–2 Hz low-frequency duty cycle with motion stillness gating.
* **Device-Shake Gesture for Lock Release**:
  * *Status*: Rejected.
  * *Reason*: Drop hazard when holding the device overhead in darkness; saturates accelerometer and gyroscope registers. Replaced by a HUD touch button.
* **Unified Monolithic PSF Filter for Stars and Moon**:
  * *Status*: Rejected.
  * *Reason*: Moon is an extended disk; phase-induced photocenter shifts create up to $0.25^\circ$ systematic bias. Replaced by segmented point-source and lunar limb-fitting detectors.
* **Persistent SharedPreferences Storage for Azimuth Bias**:
  * *Status*: Rejected.
  * *Reason*: Magnetic interference is local and transient; persisting across launches creates stale pointing errors in new environments. Replaced by ephemeral in-memory bias.

## Key Decisions & Staging for Next Steps

1. **Target Module**: All work will be developed and verified in `visualalignmenttest`.
2. **Interaction Model**: Calibration trigger and lock reset will be driven via HUD controls in `VisualAlignmentTestActivity`.
3. **Duty Cycling**: Vision analysis will run at 1–2 Hz, gated by IMU stillness.
4. **Detector Polymorphism**: `StarCandidateDetector` will be augmented or paired with a dedicated lunar limb/barycenter detector.
5. **Next Step**: Proceed to `/egm-draft` to construct the formal technical implementation plan for `visualalignmenttest`.
