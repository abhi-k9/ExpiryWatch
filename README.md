# ExpiryWatch

An Android app that keeps track of when your groceries, medicine and anything else expires, and
reminds you before things go off.

Built with Kotlin, Jetpack Compose and Material 3, following Google's recommended app architecture.

New contributors can [build a debug APK](#building) or [find the implementation and tests for a feature](CONTRIBUTING.md).

## Everyday use

- **Find an item.** Inventory groups products by expiry. Search ignores case and accents.
  Filter by status, category, location or custom group. Tap a group to expand it. Long-press
  a row to select items for snoozing, grouping or shopping.
- **Add stock.** Scan a barcode or enter the details by hand. Additional expiry dates create
  separate packages. For an opened package the earlier of the printed expiry and its opened
  shelf life wins. Set a price and a reminder lead time per item if needed.
- **Finish and restock.** Swipe right for **Used up** or left for **Thrown away**.
  Undo reverses the latest finish. In **My items → History**, search by name, brand, barcode,
  notes or labels. Restore a finished item or add it to shopping while keeping the outcome.
  **Insights** summarizes usage, waste and costs over time.
- **Act on reminders.** Tap an individual notification for quick actions, including **Edit item**.
  Snooze an item for a week, a month, until a date or indefinitely. The home-screen widget can
  filter by group or urgency and lets you finish items directly. Each widget has its own filter.
- **Check delivery.** Settings shows blocked notifications and battery or alarm restrictions.
  Android can delay background work. For **Exact time**, grant alarm access when prompted.
  Advanced options control which items appear in reminders, how **Snooze all** behaves and
  how inventory groups products.

## Shopping

Create lists for different shops. Type “2 l milk” or “eggs x12”, scan a barcode, paste text
or share a list from another app. **Buy again** suggests recent purchases to restock. Arrange
aisles by category, tap items to put them in the cart and long-press to edit quantities or notes.

**Put away** suggests expiry dates from previous purchases. Confirm each date and location
before saving. Purchases that changed or left the cart while the form was open stay out of
that save. Check the cart again for any remaining items.

## Data and privacy

The app stores inventory and shopping data on the device. Android can back up or transfer the
database and settings according to your system preferences. The scanner reads barcodes locally. If a
barcode has no saved match, online lookup sends it to [Open Food Facts](https://world.openfoodfacts.org).
Turn off online lookup in **Settings → Advanced options** to skip those requests. Previously
saved photos can still load over HTTPS from the catalog’s image servers. A blocked or missing
photo leaves the item usable.

[Backups](#backup-file-format) contain personal data in plain JSON. Choose a private folder,
especially with a cloud storage provider. Review [diagnostics](#diagnostics) before sharing them.

## Build flavors

| Flavor | Barcode scanner | Notes |
|--------|-----------------|-------|
| `play` | Google ML Kit (bundled on-device model) | For Google Play |
| `foss` | ZXing | Open-source scanner without ML Kit |

Both flavors share one scanner UI behind a `BarcodeAnalyzerFactory` interface. Each flavor
contributes its implementation through Hilt.

## Architecture

Compose screens collect state from Hilt ViewModels. Use cases in `core:domain` apply business
rules and depend on repository interfaces. The app binds those interfaces to Android storage,
network and scheduling implementations. The [contributor guide](CONTRIBUTING.md) pairs each
workflow with its source and tests.

| Module | Contents |
|--------|----------|
| `app` | Application, activity, navigation shell, flavor wiring |
| `feature:items` | Active inventory, finish and undo actions, item history and restocking |
| `feature:editor` | Add/edit screen and barcode lookup |
| `feature:shopping` | Shopping lists, putting away what was bought, adding items from text |
| `feature:insights` | Usage and waste statistics |
| `feature:settings` | Settings, categories, locations and groups, backup |
| `feature:widget` | Glance home-screen widget |
| `core:model` | Domain models (pure Kotlin) |
| `core:domain` | Use cases and repository interfaces (pure Kotlin) |
| `core:common` | Coroutine dispatchers, clock, deep links (pure Kotlin) |
| `core:network` | Open Food Facts client (pure Kotlin) |
| `core:data` | Repository implementations and weekly automatic backups |
| `core:database` | Room database |
| `core:datastore` | User settings |
| `core:notifications` | Daily reminder work, exact alarms, notifications and their buttons, reminder health |
| `core:diagnostics` | Diagnostics log and report |
| `core:scanner`, `core:scanner-mlkit`, `core:scanner-zxing` | CameraX scanner UI and the two analyzers |
| `core:designsystem` | Theme, colors and basic components |
| `core:ui` | Shared composables and formatting |
| `core:navigation` | Navigation keys and the navigator |
| `core:testing` | Fakes and test utilities |
| `build-logic` | Gradle convention plugins shared by all modules |

### Follow an item from reminder to shopping list

1. `ExpiryNotifier` puts an `expirywatch://items/{id}/actions` URI on each individual reminder.
   `MainActivity` parses it and `ExpiryWatchApp` shows `ReminderItemSheet` over inventory.
   The sheet observes the item by ID so a deletion or finish elsewhere updates the available actions.
   The sheet and Android notification buttons both call `ReminderActions` to update inventory and
   refresh the notification summary.
2. `FinishItemUseCase` records the outcome and local finish date on the existing Room row.
   `ItemDao.updateStatus` changes an active row once, so replaying an old action preserves the
   recorded outcome. Active inventory, dated statistics and all-time History each observe their
   own query. History loads when opened and shows undated records last. Its search uses the
   same matching rules as inventory and keeps a separate search term. See the
   [editor walkthrough](CONTRIBUTING.md#trace-an-edit-from-the-form-to-room) for what happens
   when a reminder finishes an item while its editor is open.
3. A finish from the inventory list emits `ItemsEvent.ItemFinished`. The screen replaces the
   preceding finish snackbar. Undo and History’s restore action both call `RestoreItemUseCase`,
   which puts that row back in stock and clears the finish date.
4. Adding a History entry to shopping calls `AddItemsToShoppingListUseCase`. It copies the product,
   quantity, unit and other saved details into the current list. A Room transaction covers matching
   the shopping row, merging quantities and recording purchase history. The inventory row keeps its outcome.

## Building

1. Install JDK 21 and Android SDK Platform **37.2** (`platforms;android-37.2`). Select JDK 21
   as the Gradle JDK in Android Studio or set `JAVA_HOME` and `ANDROID_HOME` in a terminal.
   The [version catalog](gradle/libs.versions.toml) pins dependencies and the
   [Gradle wrapper](gradle/wrapper/gradle-wrapper.properties) pins the build tool.
2. Clone the fork and build the FOSS debug app with the checked-in Gradle wrapper. On Windows
   use `gradlew.bat` in place of `./gradlew`.

   ```bash
   git clone https://github.com/abhi-k9/ExpiryWatch.git
   cd ExpiryWatch
   ./gradlew :app:assembleFossDebug
   ```

   The APK is at `app/build/outputs/apk/foss/debug/app-foss-debug.apk`. Gradle signs debug builds
   automatically. Choose `:app:assemblePlayDebug` to build the ML Kit scanner flavor.
3. To run it, connect a device with USB debugging enabled or start an emulator running Android
   8.0 (API 26) or newer. Run `./gradlew :app:installFossDebug` and open **ExpiryWatch** from the
   launcher. In Android Studio, open the repository root, sync Gradle, select the `fossDebug` app
   variant under **Build Variants**, then run the **app** configuration.

Debug builds use the application ID suffix `.debug`, so they can be installed alongside a release.
See the [release instructions](RELEASING.md) and [changelog](CHANGELOG.md).

## Testing and checks

```bash
./gradlew spotlessCheck                      # check formatting (spotlessApply fixes it)
./gradlew :core:model:test :core:common:test :core:domain:test :core:network:test \
    testDebugUnitTest testPlayDebugUnitTest testFossDebugUnitTest
./gradlew :app:lintPlayDebug :app:lintFossDebug
```

JVM tests cover shared rules. Robolectric runs the Android tests, including Room migrations
and Compose interactions. The Android 17 test runtime requires JDK 21. Its SDK setting is shared
in [test resources](build-logic/test-resources).
Use the [integration checklist](CONTRIBUTING.md#stabilization-checklist) before publishing.

[CI](.github/workflows/ci.yml) runs for code changes in pull requests and on `main`, or by
manual dispatch. One job runs formatting, tests, Room schema generation and lint in a single
Gradle invocation. A second job builds both minified APKs in parallel with those checks and
checks that R8 kept the ML Kit component classes and their constructors. Both jobs must
pass. A fast-forward to `main` skips both when the same commit already passed.

Repeat runs on the same branch or pull request can reuse Gradle's cache. GitHub also shares
caches from `main` with other branches. Fork pull requests and signed releases only read caches.

## Backup file format

Export or restore through the Android file picker. A restore **replaces inventory**.
Save a fresh copy before importing. Version 2 files use `"format": "expirywatch-backup"`
and include labels, remembered products, inventory and shopping information. An empty
inventory has an explicit `"items": []`. A missing inventory section in a v2 file is rejected.
Version 1 files keep existing shopping lists and reconnect categories and locations by name.

Room restores data in one transaction. If saving the aisle order separately fails,
open **Shopping → Arrange aisles** to set it again. Other restored data stays in place.

Automatic backups run weekly in the folder you choose. The first copy on a date is
`expirywatch-auto-backup-YYYY-MM-DD.json`. Same-day retries use a numbered suffix.
After a successful write the app keeps five automatic copies. Reserve these names for
the app and keep manual exports under different names.

## Diagnostics

Release builds record diagnostics only when enabled. In Settings, turn on **Record diagnostics**,
reproduce the problem, then stop recording. **Export log** saves a local report. Review it and
share only the relevant lines. **Clear log** removes the recorded events from the device.

The report includes versions, permissions, reminder schedules, process exits, counts, internal
record IDs and stack frames. Scans record outcomes without barcode values. Exception messages,
backup paths and dismissed product names are excluded. Recording uses two rotating files in
private storage outside backups. Upgrading retires logs written in the older format.

To read an obfuscated crash locally, download the matching version and flavor’s
`*-mapping.txt` from [Releases](https://github.com/abhi-k9/ExpiryWatch/releases).
Save the frames to a local file and run the Android SDK command-line tool
`retrace mapping.txt stacktrace.txt`. Keep raw reports and traces out of GitHub Actions and public issues.

## Credits

- Product data comes from [Open Food Facts](https://world.openfoodfacts.org), available under the
  [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/).
- Icons are [Material Icons](https://fonts.google.com/icons) (Apache License 2.0).
- Some feature ideas were inspired by [ExpiryWatcher](https://sourceforge.net/projects/expirywatcher/).
  ExpiryWatch shares no code with it.
