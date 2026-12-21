# BillUp

Offline billing app for Android (Kotlin + Jetpack Compose).

## Features
- New Bill: customer chuno/likho, products ya custom item jodo, quantity badlo, total dekho
- Bills: purane bills ki list, share (WhatsApp/SMS etc.), delete
- Products: naam + price save karo
- Customers: naam + phone save karo
- Sab data phone me hi save hota hai (internet ki zaroorat nahi)

## APK kaise milega
1. Code push hote hi GitHub Actions apne aap APK build karta hai (2-5 minute).
2. Repo ke **Releases** section me `app-debug.apk` milegi (ya Actions run ke **Artifacts** me).
3. Phone me APK download karke install karo (Install from unknown sources allow karna padega).

## Backup aur Excel
- **Backup tab** me: Backup (.json) banao / restore karo.
- Products aur Customers ka Excel (.xlsx) import/export, aur sample Excel download.
- Sample files `samples/` folder me bhi hain.
