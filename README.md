# BillUp

Offline billing app for Android (Kotlin + Jetpack Compose). Cash billing: no customer details.

## Features
- New Bill: type a product name, pick it from suggestions, type the quantity, save
- Bills: list of bills, edit, share, delete
- Products: name, purchase price, selling price, purchased from (add / edit / delete)
- Backup tab: JSON backup and restore, Excel import/export for products, bills export, sample Excel
- All data stays on the phone (works offline)

## Getting the APK
Every push to `main` builds an APK with GitHub Actions. Download `app-debug.apk` from the latest release:
https://github.com/SayedZahirAli/billup/releases/latest
(Allow "Install unknown apps" on the phone.)

Sample Excel file: `samples/BillUp-products-sample.xlsx`
