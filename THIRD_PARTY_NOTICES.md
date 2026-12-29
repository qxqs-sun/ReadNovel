# Third-Party Notices

ReadNovel is licensed under GPL-3.0-or-later. It uses the following third-party components. All runtime components are compatible with GPL-3.0; the full license texts are shipped with the components and available from their upstream projects.

## Runtime dependencies (included in the APK)

| Component | License | Usage |
|---|---|---|
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization | Apache License 2.0 | Language runtime, coroutines, JSON serialization |
| AndroidX Core KTX, Activity Compose, Lifecycle, Navigation Compose | Apache License 2.0 | App lifecycle, navigation, system integration |
| Jetpack Compose (UI, Foundation, Material 3, Material Icons Core), Graphics Path | Apache License 2.0 | Declarative UI |
| AndroidX Room (runtime, KTX) | Apache License 2.0 | Local SQLite database |
| AndroidX DataStore Preferences | Apache License 2.0 | Local settings storage |
| AndroidX DocumentFile | Apache License 2.0 | SAF folder traversal |
| AndroidX ProfileInstaller | Apache License 2.0 | Baseline profile installation receiver |
| jsoup | MIT License | Tolerant HTML/XHTML parsing and sanitization for EPUB |

Native libraries in the APK, both from AndroidX (Apache-2.0), built by their upstream projects:
`libandroidx.graphics.path.so` (androidx.graphics:graphics-path) and `libdatastore_shared_counter.so` (androidx.datastore). No other native libraries are packaged.

No advertising, analytics, crash-reporting, push-notification, cloud-storage, or network-client SDKs are included. No Google Play Services or Firebase components are included.

## Build and test only (not in the APK)

| Component | License | Usage |
|---|---|---|
| Android Gradle Plugin, Gradle | Apache License 2.0 | Build system |
| JUnit 4 | Eclipse Public License 1.0 | Unit test runner |
| Robolectric | MIT License | Android runtime tests on the JVM |
| AndroidX Test (Core, Ext JUnit), Compose UI Test | Apache License 2.0 | Instrumentation / Compose tests on Robolectric |
| kotlinx-coroutines-test | Apache License 2.0 | Coroutine tests |

## Platform APIs

`StaticLayout`, `TextPaint`, `ImageDecoder`, `BitmapFactory`, `PdfRenderer` (planned), `TextToSpeech` (planned), `MediaSession` (planned), and the Storage Access Framework are Android platform APIs and are not third-party components of this project.

## Upstream license texts

- Apache License 2.0 — https://www.apache.org/licenses/LICENSE-2.0
- MIT License (jsoup) — https://jsoup.org/license
- MIT License (Robolectric) — https://github.com/robolectric/robolectric/blob/master/LICENSE
- Eclipse Public License 1.0 (JUnit 4) — https://www.eclipse.org/legal/epl-v10.html
- GNU General Public License v3.0 — see [LICENSE](../LICENSE)
