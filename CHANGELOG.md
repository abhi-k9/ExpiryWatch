# Changelog

[Published APKs and releases](https://github.com/abhi-k9/ExpiryWatch/releases) ·
[Earlier change notes](https://github.com/abhi-k9/ExpiryWatch/blob/v1.11.0/CHANGELOG.md)

## 1.11.1 (2026-12-21)

- Saving an item writes its packages and barcode history together. Storage errors leave the draft available to retry.
- Repeated automatic backups on the same day keep separate copies. Restore rejects incomplete v2 files and out-of-range dates.
- Pasting a shopping list saves all lines together. If the destination disappears or saving fails, the text stays available to retry.
- Pickers distinguish lists and labels with the same name.
- Inventory filters update with their matching rows. Items with large imported IDs keep separate notifications.
- Product photos load only from approved HTTPS hosts. Diagnostic exports omit barcode values, document paths and raw errors. The upgrade removes old-format diagnostic logs.

## 1.11.0 (2026-12-12)

- Search **My items → History** by product name, brand, barcode, notes, category, location or
  group. History shows the brand and storage location to help you pick the right item to restock.
- Both Save buttons scroll to the first field that needs attention, including quantities for
  extra expiry dates. A previous save confirmation no longer delays closing the next item.
- Saving an old draft after an item changes or is removed leaves the stored data intact. The
  editor keeps your unsaved text available to copy.
- Editing an item preserves the full precision of its quantity and price. Changing a barcode
  cancels the previous lookup so an outdated result cannot fill the form.
- Daily reminders use the first occurrence of a repeated hour when clocks go back.
- Import rejects a backup containing only a format and version. If the data is restored but
  the shopping aisle order cannot be saved, the app explains which setting to update.
- Inventory sorting does less work, and unrelated settings changes no longer rebuild the list.
