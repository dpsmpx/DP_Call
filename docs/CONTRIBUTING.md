# Contributing to DP Call

Start with the [current scope](STATUS.md), [roadmap](ROADMAP.md) and [active tasks](../TODO.md). The application covers internet calls, Android Telecom, a local encrypted archive and optional on-device speech and language models. Keep one product APK. Preserve user consent, Android role checks and the separation between DP Call codes and telephone numbers.

The current project uses [GPL-3.0-only](../LICENSE). Retain third-party notices and the [original MIT attribution](LICENSE_TRANSITION.md). Keep the critical path independent of developer-operated servers and proprietary services.

## Build and test

Follow the [native prerequisites and build order](../README.md#сборка). Use JDK 17, Android SDK 35 and the pinned NDK version. The product targets API 35 and supports API 26+. After preparing native libraries run the same checks as [CI](../.github/workflows/build.yml).

```bash
./gradlew :archive-core:test :app:testDebugUnitTest :app:lintDebug
python3 scripts/test-verify-string-resources.py
python3 scripts/verify-string-resources.py --res app/src/main/res
python3 scripts/check-docs.py
```

After changing UI components regenerate the [source index](design/UI_INVENTORY.md) with `python3 scripts/check-docs.py --write`. Check both locales and themes, large text, narrow screens and landscape against the [UI checklist](design/DESIGN.md). Test external intents and real call routes on authorized devices. Use synthetic data for screenshots. Do not include private recordings, invitations, identity keys or signing material in reports.

Live relay tests are opt-in and make external network requests.

```bash
DPCALL_LIVE_RELAYS=1 ./gradlew :app:testDebugUnitTest --tests '*Live*' -i | grep LIVE
```

## Where things live

See [architecture](ARCHITECTURE.md) and [structure](STRUCTURE.md). Keep signaling logic and archive domain models testable on the JVM. Keep Android context, permissions and device APIs in the application module.

## Releases

[Release procedure](RELEASING.md) · [Security reports](SECURITY.md) · [Changelog](../CHANGELOG.md). A successful build alone does not publish a release.
