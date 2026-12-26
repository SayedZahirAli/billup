# BillUp

Offline billing app for Android (Kotlin + Jetpack Compose). Cash billing: no customer details.

## Features
- New Bill: type a product name, pick it from suggestions, type the quantity, save
- Bills: list of bills, edit, share, delete
- Products: name, purchase price, selling price, purchased from (add / edit / delete)
- Products can have a photo (camera or gallery, kept on that phone only); tap a product to see it enlarged with its details
- Web version: open the Vercel address on a computer, log in with the sync key (same data as the phones)
- Settings tab (each option has its own page): sync, JSON backup and restore, Excel or CSV bulk upload for products, export, sample file
- All data stays on the phone (works offline)

## Getting the APK
Every push to `main` builds an APK with GitHub Actions. Download `app-debug.apk` from the latest release:
https://github.com/SayedZahirAli/billup/releases/latest
(Allow "Install unknown apps" on the phone.)

Sample Excel file: `samples/BillUp-products-sample.xlsx`

## Backup and sync between phones
- **Backup and share** sends the backup file to WhatsApp / Drive / email.
- **Merge backup** adds products and bills from another phone's backup without deleting anything (clashing bill numbers are renumbered).
- **Restore** replaces everything with a backup.
- A copy is saved automatically once a day in `Downloads/BillUp` (Android 10+, last 7 kept).
- The New Bill screen reminds you if there is no recent backup.
