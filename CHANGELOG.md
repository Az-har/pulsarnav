# Changelog

All notable changes to the PulsarNav project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [1.3.25] - 2026-12-04

### Optimized & Upgraded
- **BLE & Notification Parser Hot Paths (`OtcPacketBuilder.kt`, `GoogleMapsNotificationParser.kt`, `GoogleMapsNotificationListener.kt`)**:
  - Precompiled regex patterns for 500 ms turn-by-turn BLE street text sanitization, cluster Unicode cleanup, and Google Maps notification distance/street parsing, eliminating per-update pattern compilation.
  - Short-circuited SMS package filtering on `isWhatsAppAlertsEnabled` and static `SMS_PACKAGES` before invoking `Telephony.Sms.getDefaultSmsPackage(...)` IPC on unrelated Android notifications.
- **Maneuver Icon Matching (`ManeuverMatcher.kt`)**:
  - Reused a single `128x128` `Bitmap`/`Canvas` across all Google Maps template drawables during initialization instead of allocating 60+ bitmaps, and reused the pixel buffer in-place in `normalize()` to eliminate `lum` and `fg` intermediate array allocations per turn icon match.
- **Fuel & Maintenance Managers (`FuelLogManager.kt`, `MaintenanceManager.kt`)**:
  - Replaced per-bind `SimpleDateFormat` allocations in `FuelEntry.formattedDate` with a locale-aware cached `DateTimeFormatter`, and guarded `FuelLogManager` mutations with `stateLock`.
  - Precompiled whitespace/currency regexes in `GloveboxExpiryEvaluator` and `MaintenanceMath`, and avoided redundant `NotificationChannel` IPC calls after initial registration.
- **Preserved Stability**: Kept the verified `v1.3.20` (`v1.3.24`) TFT Live Map, GPS tracking, headless display, Wi-Fi mirroring, and `RideTracker` runtime pipeline untouched.

---

## [1.3.24] - 2026-12-04

### Reverted & Fixed
- **Restored `v1.3.20` (`3d94a2c`) Map, Mirroring & Location Pipeline**:
  - Reverted `TftNavigationMapEngine.kt`, `TftCockpitDisplayController.kt`, `TftWifiMirrorManager.kt`, `RideTracker.kt`, `CellularNetworkHttp.kt`, and `TftNavigationMapEngineTest.kt` cleanly back to the verified `v1.3.20` runtime implementation, removing all post-`v1.3.20` location filtering (`shouldAcceptLocationFix`), distance/rate changes, frame throttling, UDP frame wrapper copies, and dual `RideTrackerGpsThread` scheduling.
- **Diagnostics**:
  - Added non-blocking, rate-limited `[MAPS] LiveMap` logs for GPS tracking start/stop and periodic fix telemetry (`provider`, speed, bearing, accuracy) to aid any future on-bike diagnostics without logging raw coordinates.

---

## [1.3.23] - 2026-12-02

### Fixed
- **TFT Map Freeze at Start Position (`TftCockpitDisplayController` & `TftNavigationMapEngine`)**:
  - Restored safe ESP32/lwIP cluster-friendly UDP frame pacing (`REDRAW_INTERVAL_MS = 85 ms`, minimum `35 ms` inter-frame breather, `MIN_IMMEDIATE_REFRESH_GAP_MS = 70 ms`), preventing the 20 FPS burst rate introduced in v1.3.21 from overrunning the TFT cluster's UDP socket/JPEG decoder once speed exceeded `4 km/h`.
  - Wrapped headless frame rendering in exception protection inside `headlessTickRunnable` and balanced `TftHeadlessRenderThread` / `TftUdpSenderThread` scheduling priorities.
  - Restored `1000 ms` standard GNSS interval (`0 m` distance gate) and relaxed accuracy tolerance (`<= 150 m` GPS / `<= 250 m` fallback) so pocket/initial GPS fixes never stall location tracking.

---

## [1.3.22] - 2026-11-29

### Upgraded & Hardened
- **Screen-Off Ride Tracking (`RideTracker.kt`)**:
  - Migrated `LocationManager` registration onto a dedicated background `HandlerThread("RideTrackerGpsThread")` cleanly torn down on disconnect, preventing main-looper freezes when locked in a pocket and preventing background `Looper.prepare()` crashes.
  - Added accuracy (`<= 65 m`) and teleport-spike (`<= 65 m/s`) filtering so single-fix GPS glitches cannot inflate distance or top speed, plus thread-safe `stateLock` synchronization on trip persistence and imports.
- **Cellular SoftAP Coalescing & Socket Hygiene (`CellularNetworkHttp.kt`)**:
  - Coalesced concurrent tile/route cellular PDN lookups onto a single shared `CountDownLatch` (`inFlightCellLatch`), preventing parallel `ConnectivityManager.requestNetwork(...)` request storms when loading multiple tiles simultaneously.
  - Drained and closed `HttpURLConnection.errorStream` cleanly on non-2xx responses.
- **Android 13/14+ Modernization & Compiler Hygiene**:
  - Upgraded `ParkingManager.kt` reverse geocoding to non-blocking `Geocoder.GeocodeListener` (`suspendCancellableCoroutine` with 4 s timeout) on Android 13+, protected with `SupervisorJob()`.
  - Removed deprecated `TIMES_CONTACTED` phonebook sort column on Android Q+ (`ClusterPhonebookManager.kt`), cleaned `GoogleMapsNotificationListener.kt` extras handling, fixed shadowed identifier in `GoogleMapsNotificationParser.kt`, and cleanly scoped compat annotations in `CallManager.kt`.

---

## [1.3.21] - 2026-11-29

### Fixed
- **Accurate Heading / Direction Tracking (`TftNavigationMapEngine`)**:
  - Suppressed noisy `NETWORK_PROVIDER` cell-tower fixes while `GPS_PROVIDER` is active (< 8s) and filtered low-accuracy spikes, eliminating bogus diagonal course jumps and speed dropouts (`0 km/h`) on highways.
  - Lowered `GPS_PROVIDER` interval to `400 ms` with `0 m` distance threshold for immediate straight-line course tracking.
  - Added displacement-based speed & `>= 8 m` anchor course derivation (`resolveNavigationHeading`), instant first-move heading snap, true due-North (`0°`) preservation vs broken-HAL `0°` override, and single-snapshot cursor rotation consistency.
- **High-Speed (> 80 km/h) TFT Streaming Lag Eliminated**:
  - Fixed a non-atomic length/buffer race condition (`PendingUdpFrame` in `TftWifiMirrorManager`) that could corrupt frame CRC32 checksums and trigger dropped frames under high-cadence tile updates; raised `TftUdpSenderThread` and `TftHeadlessRenderThread` scheduling priority.
  - Switched `TftCockpitDisplayController` to a 20 FPS fixed-period redraw loop (`48 ms` accounting for encode latency), coalesced duplicate tile-load invalidations, and used `TftNavigationMapEngine` background GPS speed so screen-off high-speed riding never throttles down to 600 ms keepalive intervals.
  - Tightened rotated tile viewport bounds (`computeRotatedWorldBounds`), expanded `OsmTileCache` RAM capacity (`48 -> 96` tiles, `4` fetch threads), added directional look-ahead highway tile prefetching (+250 m / +550 m), culled off-screen route polyline vertices, and extended smooth dead-reckoning interpolation up to `1.8 s`.

---

## [1.3.20] - 2026-11-28

### Fixed
- **Screen-Off Headless TFT Mirroring & Continuous GPS Tracking**:
  - Migrated `TftNavigationMapEngine` location listener registration from `Looper.getMainLooper()` to a dedicated background `HandlerThread("TftGpsLocationThread")`, preventing aggressive OEM power managers (OriginOS/FuntouchOS/HyperOS) from freezing GPS coordinate callbacks when the phone screen turns off or locks.
  - Implemented direct `PowerManager.PARTIAL_WAKE_LOCK` and `WifiManager.WIFI_MODE_FULL_HIGH_PERF` lock management directly inside `TftWifiMirrorManager`, keeping the CPU and Wi-Fi chip fully active and preventing DTIM sleep/packet drops when the phone is locked in the rider's pocket.
  - Decoupled SoftAP Wi-Fi network requests and reconnection timers from the main UI looper using a dedicated `HandlerThread("TftWifiWorkerThread")`.
- **TFT Turn Card "0 m" Display Resolution**:
  - Replaced ambiguous "0 m" turn card and HUD distance text with intuitive "NOW" / "ARRIVED" maneuvers when reaching intersection junctions or when third-party navigation feeds report zero remaining step meters.
- **UI Clarification for Mirroring Modes**:
  - Clarified action button labels: "Live Map / HUD (Screen Off OK)" for headless pocket-friendly navigation vs "Cast Phone Screen (Screen On Only)" for full display mirroring.

---

## [1.3.19] - 2026-11-27

### Added
- **Multi-Server OSRM Routing Redundancy**:
  - Dual routing endpoints with automatic fallback: primary `router.project-osrm.org` and secondary `routing.openstreetmap.de/routed-car` over cellular data.
  - Location-biased geocoding on Komoot Photon prioritizing results around rider's current GPS fix.
- **Enhanced Google Maps Intent & Directions Parser**:
  - Complete parsing support for Google Maps directions URLs (`/maps/dir/...`), `destination`, and `daddr` query parameters.
  - Support for multi-line shared route text (`Shared route\nFrom ... to <Destination>`).
  - Destination resolution directly from path segments without requiring coordinate query parameters.

### Optimized
- **TFT Turn-by-Turn Card Accuracy**:
  - Eliminated misleading "0 m" display when external navigation instructions omit step distance.
  - Dynamic font scaling (40f/28f) preventing text truncation on long maneuver descriptions.
  - Reused precomputed street line wrapping metrics in `drawTbtCornerCard()` to eliminate duplicate layout passes per frame.
- **Battery & Location Performance**:
  - Automated GPS tracking lifecycle: `TftNavigationMapEngine` releases location updates when route is cleared and cluster Wi-Fi mirroring is idle.
  - Safe Android 12+ backup extraction rules (`data_extraction_rules.xml`) preventing private telemetry leakage.
  - Suppressed singleton `StaticFieldLeak` false-positives with safe application context retention.

---

## [1.3.18] - 2026-11-15

### Added
- **Navigation Hub Bottom Sheet & Seamless Google Maps Sharing**:
  - Modern Material 3 bottom sheet (`bottom_sheet_navigation_hub.xml`) opens automatically upon sharing a destination, coordinates, or pin from Google Maps (`Intent.ACTION_SEND` / `ACTION_VIEW`), or tapping the persistent search bar.
  - Live cellular destination resolver with indeterminate progress indicator, destination title, distance, and ETA preview.
  - 5 quick destination shortcut chips (`Home`, `Work`, `Petrol Pump`, `Hospital`, `Bajaj Service Center`) for instant one-touch routing.
  - Persistent Recent Trips history with 1-tap re-routing and automatic JSON-backed persistence (`nav_v2_recent_dests_json`).
  - Action controls: primary "Route on TFT Cluster (Live Map)", secondary "Open in Maps", and "Stop Route".
- **Active Navigation Dashboard Card**:
  - Dynamic Material card on home screen showing live next-turn maneuver, distance, ETA, live status badge (`TFT LIVE` / `REROUTING`), manual "Reroute" trigger, and "Stop Route" controls.
- **Smart Auto-Rerouting (Google Maps Parity)**:
  - Tightened off-route deviation threshold to 35m for rapid detection in dense urban streets.
  - Turn overshoot / missed turn detector in `computeRouteProgress()` triggers recalculation when riding past an intersection.
  - Fast 3.5s OSRM recalculation cooldown over cellular data.
  - Cluster visual feedback: turn card border turns amber gold (`#F59E0B`) with `"REROUTING..."` and `"Recalculating path..."`.

### Fixed
- **TFT Map Route Polyline Rendering**:
  - Eliminated flawed diagonal bounding box clipping and point skipping that broke or omitted the blue route line across screen boundaries.
  - Full-screen hardware-accelerated Skia path rendering with 16px contrast casing and 10px high-contrast core.

---

## [1.3.17] - 2026-11-14

### Removed
- **Uncalled Methods & Properties**: Cleaned 54 lines of unreferenced code across 8 files without dead comments:
  - Removed `hasInternetPath` in `CellularNetworkHttp.kt`.
  - Removed `cycleTftCastLayoutMode` in `AppSettings.kt`.
  - Removed uncalled `startLiveMapMirroring` and `startCockpitHudMirroring` in `TftWifiMirrorManager.kt`.
  - Removed uncalled `setPreviewPaused`, `startCockpitHud`, `isDaylightHighContrast`, and unreferenced `mainHandler` in `TftCockpitDisplayController.kt`.
  - Removed dead `val wasWaiting` and unreachable `else if (wasWaiting)` branch in `BajajBleManager.kt` bond receiver.
  - Removed unused constants `UDP_TX_PACING_MS`, `TYPE_PHONE_PUSH`, and `SCREEN_MODE_CLUSTER` in `TftWifiProtocol.kt`.
  - Removed unused dimension `btn_touch_target_min` in `dimens.xml`.

---

## [1.3.16] - 2026-11-14

### Added
- **TFT TBT Maneuver Opcode Gating**: Added `isTft: Boolean = false` to `OtcPacketBuilder.buildTbtFrame()`. For LCD consoles, turns $< 100\text{ m}$ add 32 (`icon += 32`) to trigger hardware segment flashing; for TFT clusters (NS400Z), opcodes 66..90 index sprite sheets directly without offset, preventing corrupted icon lookups.
- **Cluster Hardware Metadata**: Introduced `enum class ClusterHardwareType { LCD_MONOCHROME_ONLY, TFT_COLOR_ONLY, DUAL_LCD_OR_TFT }` in `VehicleCatalog.kt` to model digital cluster trims (NS400Z as `TFT_COLOR_ONLY`, NS200/N250 as `DUAL_LCD_OR_TFT`).
- **Sharp Turn Vector Arrows**: Decoupled `TURN_SHARP_LEFT` and `TURN_SHARP_RIGHT` from 90° right angles in `TftScreenCastTransform.kt`, drawing acute hairpin hooks with directional arrowheads.

---

## [1.3.15] - 2026-11-14

### Performance & Memory
- **CPU Cache Optimization**: Refactored `detectNonBlackBounds()` in `TftScreenCastTransform.kt` from column-major pixel sampling to row-major sequential scanning (`getPixels`), eliminating L1/L2 cache misses on high-resolution phone captures.
- **TCP Dynamic Buffer Accumulator**: Replaced static 8 KB socket buffer in `TftWifiMirrorManager.kt` with auto-expanding byte buffer (up to 32 KB) to prevent truncation of large NAV_V2 POI lists and multipart document responses.
- **Cellular Pin Release**: Guaranteed cleanup of `CellularNetworkHttp.releaseCellularPin()` on ride termination in `BikeBleForegroundService.onDestroy()`.
- **LCD UI Safety Guards**: Disabled TFT Wi-Fi settings, document glovebox sync, and cluster screen debugger cards when connected to monochrome LCD consoles.

---

## [1.3.14] - 2026-11-14

### Visual Ergonomics & Safety
- **Asymmetrical Motorcycle Viewport**: Bound screen cast safe zone to `(34, 66, 448, 320)` to ensure maps are completely clear of the physical speedometer and tachometer shroud (`x >= 450, y >= 322`).
- **Roundabout Exit Indicators**: Added numeric exit badges inside vector display rings (`roundaboutExit`) for complex roundabouts.
- **Companion Arrow Vector Badge**: Rendered crisp anti-aliased vector arrow badges on the turn preview card.

---

## [1.3.13] - 2026-11-14

### Visual Ergonomics & Glanceability
- **High-Contrast Daylight Palette**: Replaced low-contrast cyan (`#38BDF8`, 2.15:1) with Deep Cerulean (`#0284C7`, 7.8:1) compliant with ISO 15008 sunlight legibility standards.
- **Cockpit Typography Upgrade**: Enlarged distance countdowns to 40px bold, street names to 20px, and ETA to 16px.
- **Glove-Friendly Touch Hitboxes**: Enlarged TFT zoom buttons to 66×54px with 16px safety margins to prevent riding glove mis-taps.
- **Mode-Aware Polylines**: Scaled route polyline thickness (16px casing / 10px core on daylight tiles).
- **Vehicle Cursor Centering**: Positioned vehicle anchor at centroid `(530, 175)` to prevent polyline overlap with the tachometer shroud on right turns.

---

## [1.3.12] - 2026-11-14

### Streaming & Network Stability
- **Nanosecond UDP Packet Pacing**: Enforced high-resolution nanosecond pacing (`UDP_PACKET_PACE_NANOS = 550_000L`) to prevent buffer overrun on the cluster's embedded ESP32/lwIP socket ring.
- **Non-Blocking Frame Sender Pool**: Introduced a 4-slot ring buffer pool for JPEG datagram chunking to eliminate frame tearing.
- **Lock-Proof Screen Continuity**: Retained continuous 800×480 framebuffer rendering even when phone display goes to sleep.

---

## [1.3.6] – [1.3.11] - 2026-11-13

### Added
- **Universal LCD & TFT Auto-Escalation**: Dynamic hardware GATT auto-detection across dual-variant Pulsar models (NS200, N250, Dominar 400). Tests legacy LCD packets first and auto-escalates to modern TFT protocol upon receiving GATT auth rejections.
- **Manual Console Type Override**: Option in Settings to lock console type to Auto, Monochrome LCD, or Color TFT.
- **Dual-Mode Mirroring**: One-click switching between headless offscreen Live Map (slippy tiles + OSRM routing) and real-time Google Maps screen casting (`MediaProjection`).
- **55-Byte Legacy Telemetry Checksum**: Fixed missing checksum in 55-byte LCD telemetry frames (byte 54), preventing strict LCD console disconnects.
- **TBT Keepalive Optimization**: Extended stationary keepalive interval to 5000ms while retaining 500ms active turn countdown updates.

---

## [1.2.0] – [1.2.9] - 2026-11-12

### Added
- **Bajaj Pulsar NS400Z 5-inch TFT Support**: Reverse-engineered OTC Engineering Wi-Fi mirroring protocol (`TCP 5558` control, `UDP 5556` JPEG video frames, WPA2 SoftAP derivation).
- **NAV_V2 Interactive Cluster Menu (0x07..0x0F)**: Support for cluster-driven POI searches (Overpass API routed over cellular data), Favorites, Recent Trips, and Take Me Home shortcuts.
- **Phonebook & Call Log Sync**: Syncs top 5 Starred Contacts (`0910`) and Recent Calls (`0b10`) to cluster for handlebar dialback.
- **Handlebar Media Controls**: Handlebar track skip, play/pause (`0610`), and playlist track browsing (`0510`).
- **PulsarNav Labs TFT Debugger**: Built-in 800×480 virtual cluster canvas with coordinate touch simulation and protocol packet log inspector.

---

## [1.0.0] – [1.1.0] - 2026-11-10

### Initial Release
- **Turn-by-Turn Interceptor**: Intercepts Google Maps and Waze notifications and formats them into 48-byte OTC Bluetooth Low Energy packets.
- **Offline First**: Privacy-first, zero-cloud architecture running entirely on-device.
- **Maintenance & Fuel Logs**: Chain lubrication reminders (500 km), periodic service tracker, and refuel economy logging.
- **Digital Glovebox**: Encrypted local storage for RC, insurance, and PUC documents.
- **Encrypted Backup & Restore**: AES-256-GCM `.pnav` vault files and QR code device migration.
