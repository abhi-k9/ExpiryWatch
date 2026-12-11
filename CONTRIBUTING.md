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
| What a barcode fills in | [EditorViewModel][editor-vm], [local and online lookup order][lookup] | [LookupProductUseCaseTest][lookup-test], [network responses][network-test] |
| How quantities merge or bought items enter inventory | [AddToShoppingListUseCase][add], [put-away drafts and save][put-away] | [concurrent additions in Room][room-test], [PutAwayTest][put-away-test] |
| Which outcomes count in a chart | [history query window][insight-window], [InsightsCalculator][insights] | [InsightsCalculatorTest][insights-test] |
| What appears on a home-screen widget | [shared expiry summary][summary], [widget and Glance entry point][widget] | [WidgetFilterTest][widget-test] |
| Which defaults an existing installation receives | [UserSettings][settings], [DataStore keys and decoding][datastore] | [UserSettingsDataSourceTest][datastore-test] |

The [module overview](README.md#architecture) lists the remaining modules. For build dependencies,
start with [the version catalog](gradle/libs.versions.toml). Shared Android and Kotlin settings
live in [build-logic](build-logic/convention/src/main/kotlin). The [app build file](app/build.gradle.kts)
selects the scanner implementation for each flavor.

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
- **Changing stored data.** A Room table change needs a version and migration in
  [ExpiryWatchDatabase][db]. Run `./gradlew :core:database:kspDebugKotlin`, review the new
  [exported schema](core/database/schemas), and exercise an upgrade with [MigrationTest][migration].
  Exported backup JSON has its own version and records. For a field that belongs in a backup,
  check old-file decoding and a restore into Room. [Backup codec][codec] ·
  [format compatibility tests][codec-test] · [repository restore tests][room-test]

For the full set of tests, formatting and lint commands, see [Testing and checks](README.md#testing-and-checks).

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
