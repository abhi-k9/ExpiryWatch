# Contributing to ExpiryWatch

Start with the [debug build instructions](README.md#building). For a quick tour, add an item with
today’s expiry date, mark it **Used up**, then open **My items → History**. Add that item to the
shopping list and check that its entry is still in History. This exercises the inventory, history
and shopping screens with a single item. [How those actions reach the database](README.md#follow-an-item-from-reminder-to-shopping-list)

## Follow a rule from code to test

An item expiring today appears under **Expiring soon**. To see where that decision is made, open
`Item.expiryStatus` in [ItemExpiry.kt][expiry]. It uses the earlier of the printed date and the
opened-package deadline, then applies the item’s reminder lead time or the default from settings.
The list, reminder and widget share that rule. Run the boundary cases from the repository root.

```bash
./gradlew :core:model:test --tests '*ItemExpiryTest'
```

To change what users see, follow the result into [ItemsViewModel][items-vm] and [ItemsRoute][items-ui].
The ViewModel combines the inventory query, current filters and selection into screen state. The
route collects it while visible, passes values and callbacks into the composables, and handles
events such as an Undo prompt. The Compose tests drive the same route under Robolectric.

```bash
./gradlew :feature:items:testDebugUnitTest --tests '*ItemsScreenTest'
```

## Find the implementation for a change

| If you’re changing… | Start here | Check with |
| --- | --- | --- |
| What opens from a reminder or shortcut | [Deep-link parser][deep-link], [back-stack handling][navigator], [app shell and reminder sheet entry][shell] | [DeepLinkTest][deep-link-test], [ReminderItemSheetTest][sheet-test] |
| When the daily reminder fires and what its buttons do | [ReminderCheck][reminder], [ReminderActions][actions] | [ReminderCheckTest][reminder-test], [ReminderActionsTest][actions-test] |
| A field, validation rule or save action | [EditorScreen][editor-screen], [EditorViewModel][editor-vm], [SaveItemUseCase][save-item] | [Compact screen and navigation tests][editor-ui-test], [draft tests][editor-vm-test] |
| Inventory ordering and History search | [Overview builder][overview], [shared matching rules][search], [History rows][history] | [Grouping and sorting tests][overview-test], [search and restock tests][items-screen-test] |
| What a barcode fills in | [EditorViewModel][editor-vm], [local and online lookup order][lookup] | [LookupProductUseCaseTest][lookup-test], [network responses][network-test] |
| How quantities merge or bought items enter inventory | [AddToShoppingListUseCase][add], [put-away drafts and save][put-away] | [concurrent additions in Room][room-test], [PutAwayTest][put-away-test] |
| Which outcomes count in a chart | [history query window][insight-window], [InsightsCalculator][insights] | [InsightsCalculatorTest][insights-test] |
| What appears on a home-screen widget | [shared expiry summary][summary], [widget and Glance entry point][widget] | [WidgetFilterTest][widget-test] |
| Which defaults an existing installation receives | [UserSettings][settings], [DataStore keys and decoding][datastore] | [UserSettingsDataSourceTest][datastore-test] |

The [module overview](README.md#architecture) lists the remaining modules. For build dependencies,
start with [the version catalog](gradle/libs.versions.toml). Shared Android and Kotlin settings
live in [build-logic](build-logic/convention/src/main/kotlin). The [app build file](app/build.gradle.kts)
selects the scanner implementation for each flavor.

## Trace an edit from the form to Room

1. Open an item and change its notes. [EditorViewModel][editor-vm] reads one snapshot and
   keeps the draft separate. An external update cannot replace text while someone is typing.
   [Formatting][numbers] keeps the full decimal value in an editable field, even when the
   list displays a shorter number.
2. Press Save. The ViewModel validates all fields synchronously. Extra packages use stable row
   keys so an error stays with its package after another row is removed. [EditorScreen][editor-screen]
   scrolls to the first error for that attempt. If you add a field, include its position in that
   order and test both Save buttons with the keyboard and a compact display.
3. [SaveItemUseCase][save-item] validates the batch. For an edit, [RoomItemRepository][room-items]
   compares the original row with the stored row inside the write transaction. A finish, snooze
   or group change can leave the edit timestamp unchanged, so comparing timestamps would miss
   a conflict. Room commits the item, extra packages and barcode entry together. A conflict or
   storage failure keeps the draft open. A retry starts from the same fields.
4. To reproduce the race, open a draft, mark the same item used up from a reminder, then save
   the draft. Check that the finish date remains in History. The [Room tests][room-test] also
   cover deletion during an edit and two edits made from the same snapshot.

Run these checks from the repository root after changing the editor.

```sh
./gradlew :feature:editor:testDebugUnitTest :core:domain:test
./gradlew :core:data:testDebugUnitTest --tests '*RoomRepositoriesTest'
```

## Work across modules

- **Opening a screen.** The app installs its process-wide reminder and widget observers in
  [AppStartup][startup]. [MainActivity][activity] loads the theme and passes incoming intents to
  the [app shell][shell]. For a new destination, define its serializable arguments with the other
  [navigation keys][keys], register the entry in its feature, and include the entry provider in the
  shell. The [editor entry][editor-entry] shows how an item ID reaches a screen-scoped ViewModel.
- **Reading and writing inventory.** A feature asks a domain use case or repository for data.
  Follow the [ItemRepository contract][item-repo] through the [Hilt bindings][bindings] to
  [RoomItemRepository][room-items]. Room’s observable queries emit again after writes. For a
  repository contract change, also update the [in-memory fake][fake-items] used by feature tests.
  Tests for `WhileSubscribed` state need a collector before asserting the latest value.
  [ItemsViewModelTest][items-vm-test] shows how to collect in the test’s background scope.
- **Moving purchases into inventory.** The put-away form holds a snapshot so people can edit dates
  and locations. At save time, compare each selected row with the live cart. The Room transaction
  covers that comparison, the inventory and barcode writes, and removal of the saved rows. Use
  the [domain tests][put-away-test] for draft selection and the [Room tests][room-test] for
  rollback and simultaneous submissions.
- **Updating a date-sensitive screen.** Use the date emitted by `ObserveTodayUseCase` for an open
  screen. Its clock uses the duration to the next midnight in the local zone. The
  [clock-change test][midnight-test] advances virtual time across both daylight-saving transitions.
  The [reminder timing tests][reminder-timing] check the daily alarm separately. A skipped local
  time moves forward by the gap. A repeated local time uses its first occurrence for the whole day.
- **Changing stored data.** A Room table change needs a version and migration in
  [ExpiryWatchDatabase][db]. Run `./gradlew :core:database:kspDebugKotlin`, review the new
  [exported schema](core/database/schemas), and exercise an upgrade with [MigrationTest][migration].
  Exported backup JSON has its own version and records. For a field that belongs in a backup,
  check old-file decoding and a restore into Room. [Backup codec][codec] ·
  [format compatibility tests][codec-test] · [repository restore tests][room-test]
  The [import tests][backup-test] also simulate a failed aisle-order write. Room has already
  committed the restored data when DataStore saves this preference, so the UI reports which
  setting still needs attention.

## Stabilization checklist

- [ ] Run [formatting, JVM and Android tests, and lint](README.md#testing-and-checks).
      Check both flavors. Keep SDK and dependency changes in the conventions and version catalog.
- [ ] Rebuild the Room schema with `./gradlew :core:database:kspDebugKotlin`. Inspect
      `git status --short core/database/schemas` and retain historical migration inputs.
- [ ] Exercise the reminder, quick actions, Undo, History, shopping and put-away flow.
      Test repeated taps, a stale editor, failed storage and a retry with multiple packages.
- [ ] Change a filter while data is loading. [ItemsOverview][overview] carries the query
      used for its rows. Sorting runs on an injected dispatcher. In tests, provide the
      dispatcher installed by the main-dispatcher rule.
- [ ] Check both legacy and current backup imports. Test a failed write before rotation,
      a same-day retry and a missing document permission. Keep provider paths, barcodes,
      item names and exception messages out of diagnostics and CI output.
- [ ] Run `./gradlew assemblePlayRelease assembleFossRelease` with test credentials.
      On a device, check camera permission and scanning in both flavors, alarm delivery,
      widget updates and the system file picker. See [release verification](RELEASING.md#verify-an-update).
- [ ] Review the tracked diff, local documentation links, workflow permissions and ignored
      secrets. Keep generated artifacts out of commits. Use one CI run for the reviewed commit.

[midnight-test]: core/domain/src/test/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/ObserveTodayUseCaseTest.kt
[expiry]: core/model/src/main/kotlin/io/github/abhik9/expirywatch/core/model/ItemExpiry.kt
[items-vm]: feature/items/src/main/kotlin/io/github/abhik9/expirywatch/feature/items/ItemsViewModel.kt
[items-ui]: feature/items/src/main/kotlin/io/github/abhik9/expirywatch/feature/items/ItemsScreen.kt
[deep-link]: core/common/src/main/kotlin/io/github/abhik9/expirywatch/core/common/navigation/DeepLink.kt
[navigator]: core/navigation/src/main/kotlin/io/github/abhik9/expirywatch/core/navigation/Navigator.kt
[shell]: app/src/main/kotlin/io/github/abhik9/expirywatch/ui/ExpiryWatchApp.kt
[deep-link-test]: core/common/src/test/kotlin/io/github/abhik9/expirywatch/core/common/navigation/DeepLinkTest.kt
[sheet-test]: app/src/test/kotlin/io/github/abhik9/expirywatch/ui/ReminderItemSheetTest.kt
[reminder]: core/notifications/src/main/kotlin/io/github/abhik9/expirywatch/core/notifications/ReminderCheck.kt
[actions]: core/notifications/src/main/kotlin/io/github/abhik9/expirywatch/core/notifications/ReminderActions.kt
[reminder-test]: core/notifications/src/test/kotlin/io/github/abhik9/expirywatch/core/notifications/ReminderCheckTest.kt
[actions-test]: core/notifications/src/test/kotlin/io/github/abhik9/expirywatch/core/notifications/ReminderActionsTest.kt
[editor-vm]: feature/editor/src/main/kotlin/io/github/abhik9/expirywatch/feature/editor/EditorViewModel.kt
[lookup]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/LookupProductUseCase.kt
[lookup-test]: core/domain/src/test/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/LookupProductUseCaseTest.kt
[network-test]: core/network/src/test/kotlin/io/github/abhik9/expirywatch/core/network/OpenFoodFactsDataSourceTest.kt
[add]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/shopping/AddToShoppingListUseCase.kt
[put-away]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/shopping/PutAway.kt
[room-test]: core/data/src/test/kotlin/io/github/abhik9/expirywatch/core/data/RoomRepositoriesTest.kt
[put-away-test]: core/domain/src/test/kotlin/io/github/abhik9/expirywatch/core/domain/shopping/PutAwayTest.kt
[insight-window]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/ObserveInsightsUseCase.kt
[insights]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/insights/InsightsCalculator.kt
[insights-test]: core/domain/src/test/kotlin/io/github/abhik9/expirywatch/core/domain/insights/InsightsCalculatorTest.kt
[summary]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/GetExpirySummaryUseCase.kt
[widget]: feature/widget/src/main/kotlin/io/github/abhik9/expirywatch/feature/widget/ExpiryWidget.kt
[widget-test]: feature/widget/src/test/kotlin/io/github/abhik9/expirywatch/feature/widget/WidgetFilterTest.kt
[settings]: core/model/src/main/kotlin/io/github/abhik9/expirywatch/core/model/UserSettings.kt
[datastore]: core/datastore/src/main/kotlin/io/github/abhik9/expirywatch/core/datastore/UserSettingsDataSource.kt
[datastore-test]: core/datastore/src/test/kotlin/io/github/abhik9/expirywatch/core/datastore/UserSettingsDataSourceTest.kt
[startup]: app/src/main/kotlin/io/github/abhik9/expirywatch/AppStartup.kt
[activity]: app/src/main/kotlin/io/github/abhik9/expirywatch/MainActivity.kt
[keys]: core/navigation/src/main/kotlin/io/github/abhik9/expirywatch/core/navigation/NavKeys.kt
[editor-entry]: feature/editor/src/main/kotlin/io/github/abhik9/expirywatch/feature/editor/navigation/EditorEntry.kt
[item-repo]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/repository/ItemRepository.kt
[bindings]: core/data/src/main/kotlin/io/github/abhik9/expirywatch/core/data/di/DataModule.kt
[room-items]: core/data/src/main/kotlin/io/github/abhik9/expirywatch/core/data/repository/RoomItemRepository.kt
[fake-items]: core/testing/src/main/kotlin/io/github/abhik9/expirywatch/core/testing/repository/FakeItemRepository.kt
[items-vm-test]: feature/items/src/test/kotlin/io/github/abhik9/expirywatch/feature/items/ItemsViewModelTest.kt
[db]: core/database/src/main/kotlin/io/github/abhik9/expirywatch/core/database/ExpiryWatchDatabase.kt
[migration]: core/database/src/test/kotlin/io/github/abhik9/expirywatch/core/database/MigrationTest.kt
[codec]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/backup/BackupCodec.kt
[codec-test]: core/domain/src/test/kotlin/io/github/abhik9/expirywatch/core/domain/backup/BackupCodecTest.kt
[editor-screen]: feature/editor/src/main/kotlin/io/github/abhik9/expirywatch/feature/editor/EditorScreen.kt
[editor-ui-test]: feature/editor/src/test/kotlin/io/github/abhik9/expirywatch/feature/editor/EditorScreenTest.kt
[editor-vm-test]: feature/editor/src/test/kotlin/io/github/abhik9/expirywatch/feature/editor/EditorViewModelTest.kt
[save-item]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/SaveItemUseCase.kt
[numbers]: core/ui/src/main/kotlin/io/github/abhik9/expirywatch/core/ui/Formatting.kt
[reminder-timing]: core/notifications/src/test/kotlin/io/github/abhik9/expirywatch/core/notifications/ReminderTimingTest.kt
[overview]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/ObserveItemsUseCase.kt
[search]: core/domain/src/main/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/ItemSearch.kt
[history]: feature/items/src/main/kotlin/io/github/abhik9/expirywatch/feature/items/ItemHistoryScreen.kt
[overview-test]: core/domain/src/test/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/ItemsOverviewTest.kt
[items-screen-test]: feature/items/src/test/kotlin/io/github/abhik9/expirywatch/feature/items/ItemsScreenTest.kt
[backup-test]: core/domain/src/test/kotlin/io/github/abhik9/expirywatch/core/domain/usecase/BackupUseCasesTest.kt
