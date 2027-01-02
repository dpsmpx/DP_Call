# Project structure

[Architecture](ARCHITECTURE.md) · [Build](../README.md#сборка) · [Documentation](README.md)

| Path | Responsibility |
|---|---|
| [app](../app) | Android application, Gradle build types, resource packaging and license notices |
| [app/src/dialer](../app/src/dialer) | Manifest declarations for Android Telecom and the system phone role |
| [app/src/main/res](../app/src/main/res) | Resources, English defaults in `values` and Russian overrides in `values-ru` |
| [archive-core](../archive-core) | JVM domain logic for archive, contacts, call routing, search, tasks, audio policies and model metadata |
| [carrier](../carrier) | Go integration for optional rooms and pluggable transports |
| [native](../native) | Native audio and local inference components |
| [third_party](../third_party) | Pinned upstream adaptations and attribution |
| [scripts](../scripts) | Dependency preparation, checks, measurements and release helpers |
| [.github/workflows](../.github/workflows) | CI, release packaging, source bundles and model audits |
| [app/src/test](../app/src/test) | Android JVM and Robolectric tests |
| [archive-core/src/test](../archive-core/src/test) | Pure JVM domain and regression tests |
| [docs/design](design) | Interaction standard, component index and SDP format |

## Android application

Relative to [com.dpsmpx.dpcall](../app/src/main/java/com/dpsmpx/dpcall).

| Package | Responsibility |
|---|---|
| `ui/home`, `ui/call` | Main sections, settings, invitations, user-facing call states and voice controls |
| `ui/theme`, `ui/components` | Typography, colors, shapes, actions, dialogs and shared navigation |
| `call`, `webrtc`, `audio` | Call lifecycle, notifications, transport and audio processing |
| `signaling`, `tor`, `carrier` | Invitations, relays, embedded Tor and optional room transport |
| `telephony` | Phone role, SIM dialer, call UI, contacts, screening and device-dependent audio |
| `archive/ui`, `archive/platform` | Protected activities, recording workflows, transcription, local models and Android storage |
| `data`, `domain`, `update`, `util` | Repositories, settings, identity, updates and utilities |

Use the [Compose source map](design/UI_INVENTORY.md) to locate a particular control. `app/src/experimentalLlm` and `app/src/screenshots` support dedicated test scenarios. Product capabilities and version fields are set in [app/build.gradle.kts](../app/build.gradle.kts).
