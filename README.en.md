<p align="center">
  <a href="README.md">简体中文</a> ·
  <a href="README.en.md">English</a>
</p>

<p align="center">
  <img src="docs/assets/banner.svg" alt="Cardfolio — a private, offline-first card wallet" width="100%">
</p>

<p align="center">
  <a href="https://github.com/Yttehs-HDX/Cardfolio/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/Yttehs-HDX/Cardfolio/ci.yml?branch=main&label=CI&style=for-the-badge" alt="CI" height="28"></a>
  <a href="https://github.com/Yttehs-HDX/Cardfolio/releases/latest"><img src="https://img.shields.io/github/v/release/Yttehs-HDX/Cardfolio?display_name=tag&amp;label=Release&amp;color=1A2B4F&amp;logo=github&amp;logoColor=white&amp;style=for-the-badge" alt="Release" height="28"></a>
  <a href="https://github.com/Yttehs-HDX/Cardfolio/releases/latest"><img src="https://img.shields.io/badge/Download-APK-3DDC84?logo=android&logoColor=white&style=for-the-badge" alt="Download APK" height="28"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white&style=for-the-badge" alt="Android 8.0+" height="28">
  <img src="https://img.shields.io/badge/languages-13-6E56CF?style=for-the-badge" alt="13 languages" height="28">
  <a href="https://archive.softwareheritage.org/browse/origin/directory/?origin_url=https://github.com/Yttehs-HDX/Cardfolio"><img src="https://img.shields.io/badge/Software%20Heritage-Archived-F36A24?style=for-the-badge" alt="Software Heritage source code archive" height="28"></a>
</p>

<p align="center">
  <strong>Your bank, transit and membership cards, collected in a wallet that belongs to you.</strong><br>
  Offline-first · Custom card faces · Multiple profiles · Balances and ledgers · Encrypted backups
</p>

---

## Screenshots

<p align="center">
  <img src="docs/assets/screenshots/layouts.webp" width="100%" alt="One wallet in four layouts: overlapping cards in Stack, one column in Grid, a centered card in Carousel, and a fan of cards in Wheel">
</p>

<p align="center"><sub>Left to right: Stack, Grid, Carousel, and Wheel.</sub></p>

<p align="center">
  <img src="docs/assets/screenshots/detail.webp" width="250" alt="Card details showing the NOVA card face and its properties">
  &nbsp;&nbsp;
  <img src="docs/assets/screenshots/editor.webp" width="250" alt="Card-face editor showing a preset face preview and basic information fields">
  &nbsp;&nbsp;
  <img src="docs/assets/screenshots/balance-back.webp" width="250" alt="One month of local account balance history on the back of the NOVA card">
</p>

<p align="center"><sub>Left to right: card details, card-face editor, and balance history on the card back. All screenshots use the Light theme, the Indigo palette, and fictional demo data.</sub></p>

## What it is

Cardfolio is an **offline-first, private card wallet for Android and iOS**. It brings card faces, card details and optional account balances together, so you can browse your cards like a physical card album. It does not process payments and never reads real card numbers.

- **Not a banking app**: it does not connect to banks, initiate payments or authenticate bank cards.
- **Your data stays yours**: cards, accounts and ledgers live on this device by default. No account system, ads or telemetry.
- **Optional network access**: only when you configure Wealthfolio or need currency conversion.

## Features

### Card-face workbench
Import a card face from the system photo picker, then crop, zoom and adjust its corner radius. You can also start from a built-in preset face. Edit text size, color, alignment and position, and set the card's name, description, provider, debit/credit/prepaid type, network and tier. One card can be linked to multiple local or Wealthfolio accounts, with the card name and balance shown on the face.

### Four ways to browse
Tap the layout button at the top of the wallet to switch between Stack, Grid, Carousel, and Wheel. Each profile keeps its own layout, card order, and balance visibility. Stack opens with the first card fully visible at the bottom of the stack. Tap it to open its details. Scroll to browse other cards. Tap a card header to reveal the full card, then tap again for details. Grid uses one column on phones and adds columns when there is room on tablets and unfolded foldables. Carousel marks your position with dots and moves at most one card per swipe.

**Wheel** fans the cards out along the right side of the wallet. Swipe up or down to cycle through them without changing the saved order. Tap the current card to open its details. If the wallet has fewer than seven cards, selecting Wheel shows Carousel instead.

### Multiple profiles and a card library
Create separate profiles for different purposes, such as everyday, travel or collection, each with its own name, ordering and visible cards. Removing a card from a profile keeps it in the library, where you can add it back or delete it permanently. The library can be searched by name, provider, category or description.

### Balance overview
The top bar de-duplicates accounts and totals the balances of every card included in the summary. Accounts in the same currency are summed first, then converted **once** to your primary currency, so repeated conversion never accumulates rounding error. A card can use its own balance-display currency: every account on that card is converted to that one amount at current rates instead of being listed side by side, falling back to per-currency amounts only when a rate is missing. A card can also be excluded from the total; its display currency never changes the top-bar figure. Balances can be hidden globally, and archived accounts are excluded automatically.

When a linked account has no usable balance, the total covers only the accounts that do, the face gains a partial marker, and the detail page names each missing account with the reason upstream gave. A missing account is never counted as zero.

### Balance history
The back of a card charts balance changes over periods from one day to one year, for local accounts and Wealthfolio accounts alike. A card linked to both kinds shows both, and the footer names the source: local accounts, Wealthfolio, or both. Each day is sampled at the last instant of that day; days with no record are skipped rather than filled with zero, and the incomplete-day count is stated. Accounts sharing a currency are summed only on days where every one of them has data, so a partial subset can never produce a total that looks complete. A multi-currency card also offers an "All" currency that converts each series to the card's own currency at **current** rates, and the interface says so instead of implying historical rates.

### Wealthfolio integration
An optional Wealthfolio connection supports password sign-in or a read-only token. Accounts and card links are managed separately. Balances and daily valuations are read-only and never written back to the remote server. Whether a credit-card liability or a securities account reports a valuation is up to the server; when it does not, Cardfolio names the account instead of showing zero.

### Ledger
A manual account supports two ways to record money: a **snapshot** of the real balance at a point in time, or individual **income and expenses**. Both share the same ledger, so switching views never double-counts anything. Amounts are stored in the account's original currency and validated against that currency's decimal places.

### Backup and restore
Export a `.cardfolio` backup, optionally protected with a password (AES-256). Before restoring, Cardfolio validates the backup and then replaces the current data as a whole. Remote connection credentials are never included in backups and must be re-entered after a restore.

### Appearance and language
Use light, dark or system theme. Pick dynamic colors from the system wallpaper, or one of six brand palettes: Jade, Indigo, Plum, Slate, Ochre and Ink. The interface is available in 13 languages and regions, with amounts and dates formatted for the selected locale.

## Download and install

Choose the signed APK that matches your device from [GitHub Releases](https://github.com/Yttehs-HDX/Cardfolio/releases/latest):

| Item | Requirement |
|---|---|
| System | Android 8.0 (API 26) or newer |
| Installation | Allow "install unknown apps" in your browser or file manager |
| Updates | Install a newer build with the same signing key to keep your data |
| Store | Not on an app store yet; distributed through GitHub Releases |

Releases include APKs split by device architecture plus a universal APK:

| APK | Devices |
|---|---|
| `arm64-v8a` | Most recent phones and tablets |
| `armeabi-v7a` | Older 32-bit devices |
| `x86_64` / `x86` | Android emulators |
| `universal` | Use when unsure; larger, but compatible with every device |

Download `Cardfolio-<tag>-ios-sideload.ipa` from GitHub Releases and use AltStore or another sideloading tool to re-sign and install it on your iPhone or iPad. The IPA has no Apple distribution signature and cannot be installed directly.

Each APK and IPA comes with a matching `.sha256` file. Use it to verify the download before installing or re-signing the app.

> [!WARNING]
> Uninstalling the app deletes all data in its private storage. Export and keep backups regularly; a lost backup password cannot be recovered.

On first launch, Cardfolio guides you through creating your first profile. Then you can:

1. Create a card and choose a preset face or import an image.
2. Crop the face, add text and set the card type in the editor.
3. Optional: create a manual account and record snapshots or transactions in Balance management.
4. Optional: add a Wealthfolio connection and link a remote account.
5. Export your first backup from Settings → Backup and restore.

## Privacy and data

- **Local-first**: cards, accounts, ledgers and images are stored in the app's private Android or iOS storage and excluded from Android auto backup.
- **No telemetry**: no analytics, advertising or crash-reporting SDKs, and no account to create.
- **Limited network use**: Cardfolio requests European Central Bank reference rates from Frankfurter when currency conversion is needed, sending only currency codes. If you configure Wealthfolio, it accesses the server you entered.
- **No real card numbers**: Cardfolio does not process payments or authenticate bank cards, and never asks for a card number, CVV or expiry date.
- **Recoverable**: backups are unencrypted by default, so set a password. Restore replaces data rather than merging; a failed restore leaves the original data untouched.

## FAQ

**Does it read my card numbers or passwords?**
No. Cardfolio does not process payments, transfers or bank-card authentication, and never asks for a card number, CVV, expiry date or bank password.

**Does it need an internet connection?**
No. Cards, accounts and ledgers work offline by default. Cardfolio only goes online when currency conversion is needed or when you configure Wealthfolio.

**What happens if I uninstall the app?**
All local data is deleted. Export a backup from Settings → Backup and restore first; a lost backup password cannot be recovered.

**Which devices are supported?**
Android 8.0 and newer, plus iOS 15 and newer. Android releases provide arm64, armv7 and x86 builds. Choose universal if you are unsure. For a physical iOS device, re-sign the sideload IPA before installing it.

**Is my data uploaded to the cloud?**
No. There is no account system, advertising or telemetry, and remote connection credentials are not included in backups.

## Release notes

Cardfolio is under active development. New versions keep your existing data, but features and the interface may continue to change. Export backups regularly.

## License

Copyright © 2026 Shetty Yttehs.

Cardfolio is licensed under the [PolyForm Strict License 1.0.0](LICENSE). It permits noncommercial use but does not grant permission to redistribute, modify, or create derivative works.

---

<p align="center">
  <sub><strong>Cardfolio</strong> · Local-first, and built for a private collection.</sub>
</p>
